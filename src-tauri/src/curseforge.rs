//! CurseForge API Key 管理（用户自填 → 服务端轮询下发缓存 → MCIM 免 Key 兜底）。
//!
//! 契约：
//!   GET https://service.qookix.cn/api/v1/config/curseforge-key
//!   Authorization: Bearer <QookiX access_token>
//!   200: { "apiKey": "xxxx" }（裸 JSON，Cache-Control: no-store）
//!   401/403: 鉴权/账号问题，不覆盖本地缓存
//!   429/503: 限流/池子不可用，不覆盖本地缓存，回退 MCIM

use std::sync::{Mutex, OnceLock};
use std::time::{Duration, Instant};

use anyhow::{anyhow, Context, Result};
use serde_json::{json, Value};

pub const CF_OFFICIAL_BASE: &str = "https://api.curseforge.com/v1";
pub const CF_MCIM_BASE: &str = "https://mod.mcimirror.top/curseforge/v1";
const SERVER_KEY_URL: &str = "https://service.qookix.cn/api/v1/config/curseforge-key";
const CACHE_FILE_NAME: &str = "qookix_cf_key.txt";
/// 防止 401/403/429 时反复打服务端（服务端限流 10 次/分钟）。
const REFRESH_COOLDOWN: Duration = Duration::from_secs(10);
/// 官方 API 探测超时（避免 `http_client()` 的 3600s 默认超时把界面卡死）。
const OFFICIAL_TIMEOUT: Duration = Duration::from_secs(8);
/// MCIM 镜像请求超时（搜索结果未开 gzip 时约 577KB，手机弱网下 15s 容易截断）。
const MCIM_TIMEOUT: Duration = Duration::from_secs(30);

struct KeyState {
    qookix_token: Option<String>,
    cached_server_key: Option<String>,
    cache_loaded: bool,
    last_refresh_attempt: Option<Instant>,
}

fn state() -> &'static Mutex<KeyState> {
    static STATE: OnceLock<Mutex<KeyState>> = OnceLock::new();
    STATE.get_or_init(|| {
        Mutex::new(KeyState {
            qookix_token: None,
            cached_server_key: None,
            cache_loaded: false,
            last_refresh_attempt: None,
        })
    })
}

fn cache_path() -> Option<std::path::PathBuf> {
    crate::settings::data_dir_sync()
        .filter(|d| !d.is_empty())
        .map(|d| std::path::PathBuf::from(d).join(CACHE_FILE_NAME))
}

fn load_cached_key() -> Option<String> {
    {
        let g = crate::util::lock_recover(state());
        if g.cache_loaded {
            return g.cached_server_key.clone();
        }
    }
    let from_disk = cache_path()
        .and_then(|p| std::fs::read_to_string(p).ok())
        .map(|s| s.trim().to_string())
        .filter(|s| !s.is_empty());
    let mut g = crate::util::lock_recover(state());
    if !g.cache_loaded {
        g.cached_server_key = from_disk;
        g.cache_loaded = true;
    }
    g.cached_server_key.clone()
}

fn save_cached_key(key: &str) {
    let trimmed = key.trim();
    if trimmed.is_empty() {
        return;
    }
    {
        let mut g = crate::util::lock_recover(state());
        g.cached_server_key = Some(trimmed.to_string());
        g.cache_loaded = true;
    }
    if let Some(path) = cache_path() {
        let _ = std::fs::write(&path, trimmed);
    }
}

/// 同步 QookiX 登录态 access_token（仅放内存）。
/// - 传空/None（退出登录）：只清内存 token，**保留**本地缓存的 CurseForge Key。
/// - 传非空 token（登录/启动恢复）：保存 token，并在本地尚无缓存 Key 时立刻拉一次。
pub async fn sync_qookix_token(token: Option<String>, force_fetch: bool) -> Result<bool, String> {
    let clean = token
        .map(|t| t.trim().to_string())
        .filter(|t| !t.is_empty());
    {
        let mut g = crate::util::lock_recover(state());
        g.qookix_token = clean.clone();
    }
    let Some(tok) = clean else {
        return Ok(false);
    };
    if !force_fetch && load_cached_key().is_some() {
        return Ok(true);
    }
    Ok(fetch_server_key_with_token(&tok).await.is_some())
}

/// 使用指定 Bearer token 从服务端拉取 CurseForge Key。
/// 仅在 200 且拿到非空 `apiKey` 时更新本地缓存；其余状态一律保留原缓存。
pub async fn fetch_server_key_with_token(token: &str) -> Option<String> {
    let client = crate::util::http_client().await;
    let resp = tokio::time::timeout(
        Duration::from_secs(12),
        client
            .get(SERVER_KEY_URL)
            .header("Authorization", format!("Bearer {token}"))
            .header("Accept", "application/json")
            .send(),
    )
    .await;

    match resp {
        Ok(Ok(r)) => {
            let status = r.status();
            if status.is_success() {
                if let Ok(val) = r.json::<Value>().await {
                    if let Some(key) = parse_server_key(&val) {
                        save_cached_key(&key);
                        crate::util::log_line("[curseforge] 已从服务端更新 CF Key 缓存");
                        return Some(key);
                    }
                }
                crate::util::log_line("[curseforge] 服务端 CF Key 响应缺少 apiKey");
            } else {
                crate::util::log_line(&format!(
                    "[curseforge] 拉取服务端 CF Key 失败: HTTP {status}"
                ));
            }
            None
        }
        Ok(Err(e)) => {
            crate::util::log_line(&format!("[curseforge] 拉取服务端 CF Key 网络错误: {e}"));
            None
        }
        Err(_) => {
            crate::util::log_line("[curseforge] 拉取服务端 CF Key 超时");
            None
        }
    }
}

/// 若当前有登录态 token 且超过冷却时间，重新拉取一把服务端 Key（用于 CF 返回 401/403 后轮换）。
async fn refresh_server_key() -> Option<String> {
    let token = {
        let mut g = crate::util::lock_recover(state());
        let tok = g.qookix_token.clone()?;
        if let Some(last) = g.last_refresh_attempt {
            if last.elapsed() < REFRESH_COOLDOWN {
                return None;
            }
        }
        g.last_refresh_attempt = Some(Instant::now());
        tok
    };
    fetch_server_key_with_token(&token).await
}

fn parse_server_key(val: &Value) -> Option<String> {
    val.get("apiKey")
        .and_then(|v| v.as_str())
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(str::to_string)
}

/// 返回 `(api_key, is_server_key)`：
/// 1. 用户自填 Key（最高优先级）
/// 2. 服务端下发并本地缓存的 Key
/// 3. `None`（直接走 MCIM 免 Key 兜底）
pub async fn resolve_key() -> Option<(String, bool)> {
    if let Ok(s) = crate::settings::get_settings().await {
        if let Some(k) = s.curseforge_api_key {
            let k = k.trim().to_string();
            if !k.is_empty() {
                return Some((k, false));
            }
        }
    }
    load_cached_key().map(|k| (k, true))
}

fn emit_status(msg: &str) {
    crate::progress::push("browse://status", json!({ "message": msg }));
}

/// 向 CurseForge 发起 GET 请求：
/// 有 Key 时优先直连官方（服务端 Key 遇 401/403 自动重拉一次并重试），
/// 无 Key 或官方失败时自动回退到 MCIM 免 Key 镜像。
pub async fn cf_get_json(client: &reqwest::Client, path_and_query: &str) -> Result<Value> {
    let official_url = format!("{CF_OFFICIAL_BASE}{path_and_query}");
    let mcim_url = format!("{CF_MCIM_BASE}{path_and_query}");

    if let Some((key, is_server)) = resolve_key().await {
        emit_status("正在连接 CurseForge 官方 API…");
        if let Some((status, val)) = try_official_get(client, &official_url, &key).await {
            if let Some(json) = val {
                return Ok(json);
            }
            if is_server && (status == 401 || status == 403) {
                emit_status("官方返回 403，正在尝试获取新 Key…");
                if let Some(new_key) = refresh_server_key().await {
                    if new_key != key {
                        emit_status("已换取新 Key，正在重试 CurseForge 官方 API…");
                        if let Some((_, Some(json))) =
                            try_official_get(client, &official_url, &new_key).await
                        {
                            return Ok(json);
                        }
                    }
                }
            }
        }
        emit_status("官方 API 不可用，正在切换到 MCIM 镜像…");
        crate::util::log_line(&format!(
            "[curseforge] 官方 API 不可用，回退 MCIM: {path_and_query}"
        ));
    } else {
        emit_status("未配置 API Key，正在通过 MCIM 镜像加载…");
    }

    let resp = match client.get(&mcim_url).timeout(MCIM_TIMEOUT).send().await {
        Ok(r) => r,
        Err(e) => {
            crate::util::log_line(&format!("[curseforge] MCIM 请求失败 {path_and_query}: {e}"));
            return Err(anyhow!("MCIM CurseForge 请求失败: {e}"));
        }
    };
    if !resp.status().is_success() {
        let status = resp.status();
        crate::util::log_line(&format!("[curseforge] MCIM 状态异常 {status}: {path_and_query}"));
        return Err(anyhow!("CurseForge 镜像返回状态 {status}"));
    }
    resp.json::<Value>().await.map_err(|e| {
        crate::util::log_line(&format!("[curseforge] MCIM JSON 解析失败 {path_and_query}: {e}"));
        anyhow!("Failed to parse CurseForge MCIM response: {e}")
    })
}

/// 获取单个文件信息：
/// 官方支持 `GET /v1/mods/files/{id}`，但 MCIM 该路径返回 404，
/// 回退时改用 MCIM 已验证可用的批量接口 `POST /v1/mods/files`。
pub async fn cf_get_file_json(client: &reqwest::Client, file_id: &str) -> Result<Value> {
    let official_url = format!("{CF_OFFICIAL_BASE}/mods/files/{file_id}");
    if let Some((key, is_server)) = resolve_key().await {
        emit_status("正在获取 CurseForge 文件信息…");
        if let Some((status, val)) = try_official_get(client, &official_url, &key).await {
            if let Some(json) = val {
                return Ok(json);
            }
            if is_server && (status == 401 || status == 403) {
                emit_status("官方返回 403，正在尝试获取新 Key…");
                if let Some(new_key) = refresh_server_key().await {
                    if new_key != key {
                        emit_status("已换取新 Key，正在重试官方 API…");
                        if let Some((_, Some(json))) =
                            try_official_get(client, &official_url, &new_key).await
                        {
                            return Ok(json);
                        }
                    }
                }
            }
        }
    }

    emit_status("正在通过 MCIM 镜像获取文件信息…");

    let id_num: u64 = file_id
        .trim()
        .parse()
        .with_context(|| format!("无效的 CurseForge fileId: {file_id}"))?;
    let resp = client
        .post(format!("{CF_MCIM_BASE}/mods/files"))
        .timeout(MCIM_TIMEOUT)
        .json(&json!({ "fileIds": [id_num] }))
        .send()
        .await
        .context("Failed to get CurseForge file via MCIM")?;
    if !resp.status().is_success() {
        return Err(anyhow!("CurseForge 镜像返回状态 {}", resp.status()));
    }
    let val: Value = resp
        .json()
        .await
        .context("Failed to parse CurseForge MCIM file response")?;
    let first = val["data"]
        .as_array()
        .and_then(|arr| arr.first())
        .cloned()
        .ok_or_else(|| anyhow!("CurseForge 镜像未找到文件 {file_id}"))?;
    Ok(json!({ "data": first }))
}

async fn try_official_get(
    client: &reqwest::Client,
    url: &str,
    key: &str,
) -> Option<(u16, Option<Value>)> {
    let resp = client
        .get(url)
        .timeout(OFFICIAL_TIMEOUT)
        .header("x-api-key", key)
        .send()
        .await
        .ok()?;
    let status = resp.status().as_u16();
    if !resp.status().is_success() {
        return Some((status, None));
    }
    let json = resp.json::<Value>().await.ok();
    Some((status, json))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parse_server_key_reads_bare_json() {
        assert_eq!(
            parse_server_key(&json!({ "apiKey": " $2a$10$abc " })),
            Some("$2a$10$abc".to_string())
        );
        assert_eq!(parse_server_key(&json!({ "apiKey": "   " })), None);
        assert_eq!(parse_server_key(&json!({ "ok": true })), None);
    }
}
