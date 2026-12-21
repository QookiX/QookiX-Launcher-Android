use std::collections::HashMap;
use std::path::Path;
use tokio::fs;
use anyhow::{Context, Result};
use serde_json::Value;
use crate::models::*;

const MODRINTH_API: &str = "https://api.modrinth.com/api/v2";
const CURSEFORGE_API: &str = "https://api.cfaddon.com/v1";

// ==================== Modrinth API ====================

#[derive(Debug, Clone)]
pub struct ModrinthMod {
    pub slug: String,
    pub id: String,
    pub title: String,
    pub description: String,
    pub authors: Vec<String>,
    pub downloads: i64,
    pub icon_url: Option<String>,
    pub categories: Vec<String>,
    pub project_type: String,
    pub date_created: String,
    pub date_modified: String,
}

#[derive(Debug, Clone)]
pub struct ModrinthVersion {
    pub id: String,
    pub version_number: String,
    pub changelog: String,
    pub download_url: String,
    pub file_name: String,
    pub game_versions: Vec<String>,
    pub loaders: Vec<String>,
    pub date_published: String,
}

pub async fn search_modrinth(query: &str, limit: i32, offset: i32, project_type: Option<&str>) -> Result<Vec<ModrinthMod>> {
    let client = crate::util::http_client().await;
    
    let mut url = format!("{}/search", MODRINTH_API);
    let params = format!(
        "?query={}&limit={}&offset={}&indexed=false",
        urlencoding::encode(query),
        limit,
        offset
    );
    url = format!("{}{}", url, params);
    
    if let Some(pt) = project_type {
        url = format!("{}&project_type={}", url, pt);
    }

    let response = client.get(&url).send().await
        .context("Failed to search Modrinth")?;

    let result: Value = response.json().await
        .context("Failed to parse Modrinth response")?;

    let hits = result["hits"].as_array()
        .ok_or_else(|| anyhow::anyhow!("No hits in response"))?;

    let mut mods = Vec::new();
    for hit in hits {
        mods.push(ModrinthMod {
            slug: hit["slug"].as_str().unwrap_or("").to_string(),
            id: hit["project_id"].as_str().unwrap_or("").to_string(),
            title: hit["title"].as_str().unwrap_or("").to_string(),
            description: hit["description"].as_str().unwrap_or("").to_string(),
            authors: hit["authors"].as_array().unwrap_or(&vec![])
                .iter().filter_map(|a| a["name"].as_str().map(|s| s.to_string()))
                .collect(),
            downloads: hit["downloads"].as_i64().unwrap_or(0) as i64,
            icon_url: hit["icon_url"].as_str().map(|s| s.to_string()),
            categories: hit["categories"].as_array().unwrap_or(&vec![])
                .iter().filter_map(|c| c.as_str().map(|s| s.to_string()))
                .collect(),
            project_type: hit["project_type"].as_str().unwrap_or("").to_string(),
            date_created: hit["date_created"].as_str().unwrap_or("").to_string(),
            date_modified: hit["date_modified"].as_str().unwrap_or("").to_string(),
        });
    }
    Ok(mods)
}

pub async fn get_modrinth_mod(mod_id: &str) -> Result<ModrinthMod> {
    let client = crate::util::http_client().await;
    let response = client.get(format!("{}/project/{}", MODRINTH_API, mod_id))
        .send().await.context("Failed to get Modrinth mod")?;
    let result: Value = response.json().await.context("Failed to parse Modrinth response")?;
    Ok(ModrinthMod {
        slug: result["slug"].as_str().unwrap_or("").to_string(),
        id: result["id"].as_str().unwrap_or("").to_string(),
        title: result["title"].as_str().unwrap_or("").to_string(),
        description: result["description"].as_str().unwrap_or("").to_string(),
        authors: result["authors"].as_array().unwrap_or(&vec![])
            .iter().filter_map(|a| a["name"].as_str().map(|s| s.to_string()))
            .collect(),
        downloads: result["downloads"].as_i64().unwrap_or(0) as i64,
        icon_url: result["icon_url"].as_str().map(|s| s.to_string()),
        categories: result["categories"].as_array().unwrap_or(&vec![])
            .iter().filter_map(|c| c.as_str().map(|s| s.to_string()))
            .collect(),
        project_type: result["project_type"].as_str().unwrap_or("").to_string(),
        date_created: result["date_created"].as_str().unwrap_or("").to_string(),
        date_modified: result["date_modified"].as_str().unwrap_or("").to_string(),
    })
}

pub async fn get_modrinth_versions(project_id: &str) -> Result<Vec<ModrinthVersion>> {
    let client = crate::util::http_client().await;
    let response = client.get(format!("{}/project/{}/version", MODRINTH_API, project_id))
        .send().await.context("Failed to get Modrinth versions")?;
    let result: Value = response.json().await.context("Failed to parse Modrinth versions response")?;
    let versions = result.as_array().ok_or_else(|| anyhow::anyhow!("No versions in response"))?;
    let mut mod_versions = Vec::new();
    for version in versions {
        let downloads = version["files"].as_array().and_then(|f| f.first())
            .and_then(|f| f["url"].as_str()).unwrap_or("").to_string();
        mod_versions.push(ModrinthVersion {
            id: version["id"].as_str().unwrap_or("").to_string(),
            version_number: version["version_number"].as_str().unwrap_or("").to_string(),
            changelog: version["changelog"].as_str().unwrap_or("").to_string(),
            download_url: downloads,
            file_name: version["files"].as_array().and_then(|f| f.first())
                .and_then(|f| f["filename"].as_str()).unwrap_or("").to_string(),
            game_versions: version["game_versions"].as_array().unwrap_or(&vec![])
                .iter().filter_map(|v| v.as_str().map(|s| s.to_string())).collect(),
            loaders: version["loaders"].as_array().unwrap_or(&vec![])
                .iter().filter_map(|l| l["name"].as_str().map(|s| s.to_string())).collect(),
            date_published: version["date_published"].as_str().unwrap_or("").to_string(),
        });
    }
    Ok(mod_versions)
}

// ==================== CurseForge API ====================

#[derive(Debug, Clone)]
pub struct CurseforgeMod {
    pub id: u64,
    pub name: String,
    pub summary: String,
    pub authors: Vec<String>,
    pub downloads: i64,
    pub icon_url: Option<String>,
    pub categories: Vec<String>,
    pub date_created: String,
    pub date_modified: String,
}

#[derive(Debug, Clone)]
pub struct CurseforgeFile {
    pub id: u64,
    pub file_name: String,
    pub download_url: String,
    pub game_versions: Vec<String>,
    pub release_type: String,
    pub date_created: String,
}

pub async fn search_curseforge(query: &str, game_id: u32, category_id: Option<u32>, page_size: i32, page: i32) -> Result<Vec<CurseforgeMod>> {
    let client = crate::util::http_client().await;
    let mut body = HashMap::new();
    body.insert("gameId", Value::Number(game_id.into()));
    body.insert("searchFilter", Value::String(query.to_string()));
    body.insert("pageSize", Value::Number(page_size.into()));
    body.insert("page", Value::Number(page.into()));
    body.insert("sort", Value::String("Featured".to_string()));
    if let Some(cat_id) = category_id {
        body.insert("classId", Value::Number(cat_id.into()));
    }
    let response = client.post(format!("{}/mods/search", CURSEFORGE_API)).json(&body)
        .send().await.context("Failed to search CurseForge")?;
    let result: Value = response.json().await.context("Failed to parse CurseForge response")?;
    let data = result["data"].as_array().ok_or_else(|| anyhow::anyhow!("No data in response"))?;
    let mut mods = Vec::new();
    for item in data {
        mods.push(CurseforgeMod {
            id: item["id"].as_i64().unwrap_or(0) as u64,
            name: item["name"].as_str().unwrap_or("").to_string(),
            summary: item["summary"].as_str().unwrap_or("").to_string(),
            authors: item["authors"].as_array().unwrap_or(&vec![])
                .iter().filter_map(|a| a["name"].as_str().map(|s| s.to_string()))
                .collect(),
            downloads: item["downloadCount"].as_i64().unwrap_or(0) as i64,
            icon_url: item["logo"].as_object().and_then(|v| v["thumbnailUrl"].as_str()).map(|s| s.to_string()),
            categories: item["categories"].as_array().unwrap_or(&vec![])
                .iter().filter_map(|c| c["name"].as_str().map(|s| s.to_string()))
                .collect(),
            date_created: item["dateCreated"].as_str().unwrap_or("").to_string(),
            date_modified: item["dateModified"].as_str().unwrap_or("").to_string(),
        });
    }
    Ok(mods)
}

pub async fn get_curseforge_mod(mod_id: u64) -> Result<CurseforgeMod> {
    let client = crate::util::http_client().await;
    let response = client.get(format!("{}/mod/{}", CURSEFORGE_API, mod_id))
        .send().await.context("Failed to get CurseForge mod")?;
    let result: Value = response.json().await.context("Failed to parse CurseForge response")?;
    Ok(CurseforgeMod {
        id: result["id"].as_i64().unwrap_or(0) as u64,
        name: result["name"].as_str().unwrap_or("").to_string(),
        summary: result["summary"].as_str().unwrap_or("").to_string(),
        authors: result["authors"].as_array().unwrap_or(&vec![])
            .iter().filter_map(|a| a["name"].as_str().map(|s| s.to_string()))
            .collect(),
        downloads: result["downloadCount"].as_i64().unwrap_or(0) as i64,
        icon_url: result["logo"].as_object().and_then(|v| v["thumbnailUrl"].as_str()).map(|s| s.to_string()),
        categories: result["categories"].as_array().unwrap_or(&vec![])
            .iter().filter_map(|c| c["name"].as_str().map(|s| s.to_string()))
            .collect(),
        date_created: result["dateCreated"].as_str().unwrap_or("").to_string(),
        date_modified: result["dateModified"].as_str().unwrap_or("").to_string(),
    })
}

pub async fn get_curseforge_files(mod_id: u64) -> Result<Vec<CurseforgeFile>> {
    let client = crate::util::http_client().await;
    let response = client.get(format!("{}/mod/{}/files", CURSEFORGE_API, mod_id))
        .send().await.context("Failed to get CurseForge files")?;
    let result: Value = response.json().await.context("Failed to parse CurseForge files response")?;
    let files = result["data"].as_array().ok_or_else(|| anyhow::anyhow!("No files in response"))?;
    let mut curseforge_files = Vec::new();
    for file in files {
        let download_url = file["downloadUrl"].as_str().unwrap_or("").to_string();
        curseforge_files.push(CurseforgeFile {
            id: file["id"].as_i64().unwrap_or(0) as u64,
            file_name: file["fileName"].as_str().unwrap_or("").to_string(),
            download_url: if download_url.is_empty() {
                format!("{}/mod/{}/file/{}/download", CURSEFORGE_API, mod_id, file["id"].as_i64().unwrap_or(0))
            } else { download_url },
            game_versions: file["gameVersions"].as_array().unwrap_or(&vec![])
                .iter().filter_map(|v| v.as_str().map(|s| s.to_string())).collect(),
            release_type: file["releaseType"].as_i64().unwrap_or(0).to_string(),
            date_created: file["fileDate"].as_str().unwrap_or("").to_string(),
        });
    }
    Ok(curseforge_files)
}

// ==================== Modpack Import ====================

/// 解析整合包的加载器与版本，兼容两种 manifest：
///
/// - **CurseForge**：`minecraft.modLoaders = [{"id": "forge-47.2.0", "primary": true}]`
///   —— 是**对象数组**。旧代码按字符串数组读（`loaders[0].as_str()`）永远得到 None，
///   于是**所有整合包都被识别成 Vanilla**。
/// - **Modrinth**：`dependencies = {"forge": "47.2.0"}` / `{"fabric-loader": "0.15.0"}`。
fn parse_loader(info: &Value) -> (Loader, Option<String>) {
    if let Some(list) = info["minecraft"]["modLoaders"].as_array() {
        for entry in list {
            let id = entry
                .as_str()
                .map(|s| s.to_string())
                .or_else(|| entry["id"].as_str().map(|s| s.to_string()));
            let Some(id) = id else { continue };
            if id.is_empty() {
                continue;
            }
            let lower = id.to_ascii_lowercase();
            let (loader, prefix) = if lower.starts_with("neoforge") {
                (Loader::NeoForge, "neoforge")
            } else if lower.starts_with("forge") {
                (Loader::Forge, "forge")
            } else if lower.starts_with("fabric") {
                (Loader::Fabric, "fabric")
            } else if lower.starts_with("quilt") {
                (Loader::Quilt, "quilt")
            } else {
                continue;
            };
            let version = id[prefix.len()..].trim_start_matches(['-', '_']).trim();
            return (
                loader,
                if version.is_empty() { None } else { Some(version.to_string()) },
            );
        }
    }

    if let Some(deps) = info["dependencies"].as_object() {
        for (key, value) in deps {
            let loader = match key.as_str() {
                "forge" => Loader::Forge,
                "neoforge" => Loader::NeoForge,
                "fabric-loader" => Loader::Fabric,
                "quilt-loader" => Loader::Quilt,
                _ => continue,
            };
            let version = value.as_str().unwrap_or("").trim().to_string();
            return (loader, if version.is_empty() { None } else { Some(version) });
        }
    }

    (Loader::Vanilla, None)
}
/// 整合包清单的常见文件名，**按优先级**尝试。
///
/// 以前只认 `modpack.json` —— 那只是本项目自定义的格式。真实整合包用的是模组平台的
/// 标准清单，于是「导入真实整合包必失败」：
///   - Modrinth   → `modrinth.index.json`
///   - CurseForge → `manifest.json`
const MODPACK_MANIFESTS: [&str; 3] = ["modrinth.index.json", "manifest.json", "modpack.json"];

/// 清单里一条需要联网下载的文件（Modrinth `files[]` 的形态）。
/// 把整合包清单里的 `path` 净化成**纯粹的相对路径**。
///
/// 2026-11-04（审计 BE-02）：清单是第三方提供的，`path` 可能是绝对路径或带 `..`。
/// 只调 `resolve_in_dir` 判 is_err 是不够的 —— 那个函数会把前导 `/` 去掉再校验，
/// 于是绝对路径「通过了校验」，而落盘时 `Path::join` 却会丢掉 root。
/// 这里统一：反斜杠换斜杠、去掉空段 / `.` / `..` 越界、拒绝控制字符，
/// 之后校验和落盘都用返回值。
fn sanitize_pack_rel(raw: &str) -> Option<String> {
    let cleaned = raw.trim().replace('\\', "/");
    let mut segs: Vec<&str> = Vec::new();
    for seg in cleaned.split('/') {
        match seg {
            "" | "." => {}
            ".." => {
                segs.pop()?;
            }
            s if s.chars().any(|c| c.is_control()) => return None,
            s => segs.push(s),
        }
    }
    if segs.is_empty() {
        None
    } else {
        Some(segs.join("/"))
    }
}

struct PackFile {
    /// 包内相对路径，同时也是落盘位置（如 `mods/xxx.jar`）
    rel_path: String,
    url: String,
    sha1: Option<String>,
}

/// 去掉重复的 `rel_path`，保留第一条；返回 (去重后, 丢掉的数量)。
///
/// ⚠️ 2026-11-30：清单是第三方给的，重复路径有两类来源 ——
/// ① 手改过的 CurseForge 清单里同一个 `fileID` 被列两次；
/// ② `files[]` 与 CurseForge 解析结果的落点撞在一起（同名不同源）。
/// 这两条都会进同一个 `buffer_unordered` 并发池，**两个 future 写同一个
/// `<dest>.part`**：一个 rename 之后另一个还在写，结果要么 SHA1 校验失败，
/// 要么（清单没给 sha1 时）把一个交错写坏的 jar 当成装好了。
fn dedupe_pack_files(files: Vec<PackFile>) -> (Vec<PackFile>, usize) {
    let before = files.len();
    let mut seen = std::collections::HashSet::with_capacity(before);
    let out: Vec<PackFile> = files
        .into_iter()
        .filter(|f| seen.insert(f.rel_path.clone()))
        .collect();
    let dropped = before - out.len();
    (out, dropped)
}

#[derive(Debug, Clone, PartialEq, Eq)]
struct CfFileRef {
    project_id: u64,
    file_id: u64,
}

fn curseforge_cdn_fallback_url(file_id: u64, file_name: &str) -> String {
    format!(
        "https://edge.forgecdn.net/files/{}/{}/{}",
        file_id / 1000,
        file_id % 1000,
        urlencoding::encode(file_name)
    )
}

fn extract_cf_sha1(item: &Value) -> Option<String> {
    item["hashes"]
        .as_array()?
        .iter()
        .find(|h| h["algo"].as_i64() == Some(1))
        .and_then(|h| h["value"].as_str())
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(ToString::to_string)
}

fn parse_manifest_files(
    modpack_info: &Value,
    instance_dir: &Path,
) -> (Vec<PackFile>, Vec<CfFileRef>, usize) {
    let mut pack_files: Vec<PackFile> = Vec::new();
    let mut cf_refs: Vec<CfFileRef> = Vec::new();
    let mut no_url_files = 0usize;

    let Some(arr) = modpack_info["files"].as_array() else {
        return (pack_files, cf_refs, no_url_files);
    };

    for it in arr {
        let rel = it["path"].as_str().unwrap_or("").trim().to_string();
        // ⚠️ 2026-11-30：Modrinth 规范里的 `env.client` / `env.server` 标出「这一条
        // 能不能在客户端跑」。`client = "unsupported"` 的是**纯服务端**内容
        // （服务端插件式模组、数据包之类），装进客户端 `mods/` 会直接崩在启动阶段
        // （`This mod is not compatible with the client`）。Modrinth 官方启动器在
        // 客户端安装时就是按这个字段跳过的，我们照做；`env` 缺失保持原行为（照装）。
        let client_unsupported = it["env"]["client"]
            .as_str()
            .is_some_and(|c| c.eq_ignore_ascii_case("unsupported"));
        if !rel.is_empty() {
            if client_unsupported {
                crate::util::log_line(&format!(
                    "[modpack] 跳过仅服务端条目（env.client=unsupported）：{rel}"
                ));
                continue;
            }
            let url = it["downloads"]
                .as_array()
                .and_then(|a| a.iter().find_map(|u| u.as_str()))
                .or_else(|| it["downloadUrl"].as_str())
                .unwrap_or("")
                .trim()
                .to_string();
            if url.is_empty() {
                no_url_files += 1;
                continue;
            }
            // ⚠️ 2026-11-04（审计 BE-02）：原来这里只判 `is_err()` 就丢掉
            // `resolve_in_dir` 返回的规范路径，下载时仍用**原始 rel** 去
            // `root.join(&rel)`。而 `resolve_in_dir` 内部会
            // `trim_start_matches('/')`，让 `/data/data/...` 这种绝对路径「校验通过」；
            // Rust 的 `Path::join` 遇到绝对路径又会丢掉 root → 清单能写任意文件。
            // 现在先把 rel 净化成纯粹的相对路径，校验与落盘用同一个值。
            let rel = match sanitize_pack_rel(&rel) {
                Some(r) => r,
                None => {
                    tracing::warn!("跳过不安全的整合包条目 {rel}");
                    continue;
                }
            };
            if crate::fsutil::resolve_in_dir(instance_dir, &rel, "实例").is_err() {
                tracing::warn!("跳过不安全的整合包条目 {rel}");
                continue;
            }
            let sha1 = it["hashes"]["sha1"]
                .as_str()
                .map(|s| s.to_string())
                .or_else(|| it["sha1"].as_str().map(|s| s.to_string()));
            pack_files.push(PackFile {
                rel_path: rel,
                url,
                sha1,
            });
        } else if let Some(file_id) = it["fileID"].as_u64() {
            let project_id = it["projectID"].as_u64().unwrap_or(0);
            cf_refs.push(CfFileRef {
                project_id,
                file_id,
            });
        } else {
            no_url_files += 1;
        }
    }

    (pack_files, cf_refs, no_url_files)
}

async fn cf_post_json(
    client: &reqwest::Client,
    mcim_url: &str,
    official_url: &str,
    body: &Value,
    api_key: Option<&str>,
) -> Option<Value> {
    for attempt in 0..2 {
        let mcim_resp = tokio::time::timeout(
            std::time::Duration::from_secs(30),
            client.post(mcim_url).json(body).send(),
        )
        .await;
        match mcim_resp {
            Ok(Ok(resp)) => {
                let status = resp.status();
                if status.is_success() {
                    if let Ok(val) = resp.json::<Value>().await {
                        return Some(val);
                    }
                    crate::util::log_line(&format!("[modpack] MCIM 响应 JSON 解析失败: {mcim_url}"));
                } else {
                    crate::util::log_line(&format!("[modpack] MCIM 请求失败 ({status}): {mcim_url}"));
                }
            }
            Ok(Err(e)) => {
                crate::util::log_line(&format!("[modpack] MCIM 网络错误 (attempt={attempt}): {e}"));
            }
            Err(_) => {
                crate::util::log_line(&format!("[modpack] MCIM 请求超时 (attempt={attempt}): {mcim_url}"));
            }
        }
        if attempt == 0 {
            tokio::time::sleep(std::time::Duration::from_secs(1)).await;
        }
    }

    let key = api_key?;
    let off_resp = tokio::time::timeout(
        std::time::Duration::from_secs(30),
        client
            .post(official_url)
            .header("x-api-key", key)
            .json(body)
            .send(),
    )
    .await;
    match off_resp {
        Ok(Ok(resp)) => {
            let status = resp.status();
            if status.is_success() {
                if let Ok(val) = resp.json::<Value>().await {
                    return Some(val);
                }
            } else {
                crate::util::log_line(&format!("[modpack] CurseForge 官方 API 失败 ({status}): {official_url}"));
            }
        }
        Ok(Err(e)) => {
            crate::util::log_line(&format!("[modpack] CurseForge 官方 API 网络错误: {e}"));
        }
        Err(_) => {
            crate::util::log_line(&format!("[modpack] CurseForge 官方 API 超时: {official_url}"));
        }
    }
    None
}

async fn resolve_curseforge_files(
    ctx: &crate::progress::TaskCtx,
    cf_refs: &[CfFileRef],
    instance_dir: &Path,
) -> (Vec<PackFile>, usize) {
    let mut unique_ids: Vec<u64> = Vec::with_capacity(cf_refs.len());
    let mut seen_ids = std::collections::HashSet::with_capacity(cf_refs.len());
    for r in cf_refs {
        if seen_ids.insert(r.file_id) {
            unique_ids.push(r.file_id);
        }
    }

    let total = unique_ids.len().max(1);
    crate::progress::emit_install(
        ctx,
        "resolve",
        &format!("正在解析模组清单… 0%（0/{total}）"),
        0,
        total,
    );

    let api_key = crate::settings::get_settings()
        .await
        .ok()
        .and_then(|s| s.curseforge_api_key)
        .map(|k| k.trim().to_string())
        .filter(|k| !k.is_empty());

    let client = crate::util::http_client().await;
    let mut file_map: HashMap<u64, Value> = HashMap::new();
    let mut resolved_count = 0usize;

    for chunk in unique_ids.chunks(100) {
        if ctx.check_cancelled().is_err() {
            break;
        }
        let body = serde_json::json!({ "fileIds": chunk });
        if let Some(val) = cf_post_json(
            &client,
            "https://mod.mcimirror.top/curseforge/v1/mods/files",
            "https://api.curseforge.com/v1/mods/files",
            &body,
            api_key.as_deref(),
        )
        .await
        {
            if let Some(arr) = val["data"].as_array() {
                for item in arr {
                    if let Some(id) = item["id"].as_u64() {
                        file_map.insert(id, item.clone());
                    }
                }
            }
        } else {
            // 整批 100 个失败时拆分成 25 个再试一次，避免单批超时或单个坏 ID 拖垮整批
            for sub in chunk.chunks(25) {
                if ctx.check_cancelled().is_err() {
                    break;
                }
                let sub_body = serde_json::json!({ "fileIds": sub });
                if let Some(val) = cf_post_json(
                    &client,
                    "https://mod.mcimirror.top/curseforge/v1/mods/files",
                    "https://api.curseforge.com/v1/mods/files",
                    &sub_body,
                    api_key.as_deref(),
                )
                .await
                {
                    if let Some(arr) = val["data"].as_array() {
                        for item in arr {
                            if let Some(id) = item["id"].as_u64() {
                                file_map.insert(id, item.clone());
                            }
                        }
                    }
                }
            }
        }
        resolved_count = (resolved_count + chunk.len()).min(total);
        let pct = ((resolved_count * 100) / total).min(100);
        crate::progress::emit_install(
            ctx,
            "resolve",
            &format!("正在解析模组清单… {pct}%（{resolved_count}/{total}）"),
            resolved_count,
            total,
        );
    }

    let mut non_jar_mod_ids: Vec<u64> = Vec::new();
    let mut seen_mods = std::collections::HashSet::new();
    for item in file_map.values() {
        let fname = item["fileName"].as_str().unwrap_or("");
        if !fname.to_ascii_lowercase().ends_with(".jar") {
            if let Some(mid) = item["modId"].as_u64() {
                if seen_mods.insert(mid) {
                    non_jar_mod_ids.push(mid);
                }
            }
        }
    }

    let mut class_map: HashMap<u64, u64> = HashMap::new();
    for chunk in non_jar_mod_ids.chunks(100) {
        if ctx.check_cancelled().is_err() {
            break;
        }
        let body = serde_json::json!({ "modIds": chunk });
        if let Some(val) = cf_post_json(
            &client,
            "https://mod.mcimirror.top/curseforge/v1/mods",
            "https://api.curseforge.com/v1/mods",
            &body,
            api_key.as_deref(),
        )
        .await
        {
            if let Some(arr) = val["data"].as_array() {
                for m in arr {
                    if let (Some(id), Some(cid)) = (m["id"].as_u64(), m["classId"].as_u64()) {
                        class_map.insert(id, cid);
                    }
                }
            }
        }
    }

    let mut out = Vec::with_capacity(cf_refs.len());
    let mut unresolved = 0usize;
    for r in cf_refs {
        let Some(item) = file_map.get(&r.file_id) else {
            unresolved += 1;
            crate::util::log_line(&format!(
                "[modpack] CurseForge 文件解析失败: projectID={}, fileID={}",
                r.project_id, r.file_id
            ));
            continue;
        };
        let file_name = item["fileName"].as_str().unwrap_or("").trim();
        if file_name.is_empty() {
            unresolved += 1;
            continue;
        }
        let folder = if file_name.to_ascii_lowercase().ends_with(".jar") {
            "mods"
        } else {
            let mod_id = item["modId"].as_u64().unwrap_or(r.project_id);
            match class_map.get(&mod_id).copied() {
                Some(12) => "resourcepacks",
                Some(6552) => "shaderpacks",
                _ => "mods",
            }
        };
        let raw_rel = format!("{folder}/{file_name}");
        let Some(rel) = sanitize_pack_rel(&raw_rel) else {
            unresolved += 1;
            continue;
        };
        if crate::fsutil::resolve_in_dir(instance_dir, &rel, "实例").is_err() {
            unresolved += 1;
            continue;
        }
        let dl_url = item["downloadUrl"].as_str().unwrap_or("").trim();
        let url = if dl_url.is_empty() {
            curseforge_cdn_fallback_url(r.file_id, file_name)
        } else {
            dl_url.to_string()
        };
        out.push(PackFile {
            rel_path: rel,
            url,
            sha1: extract_cf_sha1(item),
        });
    }

    (out, unresolved)
}

/// 把 zip 里 `prefix` 下的条目**流式**解压到实例目录，返回文件数。
///
/// 同步实现，由 `spawn_blocking` 调用（原因见 `import_modpack` 里那段注释）。
fn extract_overrides_sync(
    ctx: &crate::progress::TaskCtx,
    zip_path: &Path,
    instance_dir: &Path,
    prefix: &str,
) -> Result<usize, String> {
    let file = std::fs::File::open(zip_path).map_err(|e| format!("打开整合包失败: {e}"))?;
    let mut archive = zip::ZipArchive::new(file).map_err(|e| format!("解析整合包失败: {e}"))?;

    let mut total_files = 0usize;
    let mut total_bytes = 0u64;
    for i in 0..archive.len() {
        let Ok(entry) = archive.by_index_raw(i) else {
            continue;
        };
        if entry.is_dir() {
            continue;
        }
        let entry_name = entry.name().replace('\\', "/");
        let Some(rel) = entry_name.strip_prefix(prefix) else {
            continue;
        };
        if !rel.trim_start_matches('/').is_empty() {
            total_files += 1;
            total_bytes = total_bytes.saturating_add(entry.size());
        }
    }

    let total_units = if total_bytes > 0 { 1000 } else { total_files.max(1) };
    crate::progress::emit_install(
        ctx,
        "extract",
        &format!("正在解压整合包内容… 0%（0/{total_files}）"),
        0,
        total_units,
    );

    // 2026-10-29（审计 B13）：整合包是**用户从网上下载**的东西，最容易被塞
    // zip bomb（解压后几十 GB / 上百万个小文件）把手机存储写满。
    let mut budget = crate::zip_guard::ZipBudget::new();

    let mut extracted = 0usize;
    let mut extracted_bytes = 0u64;
    let mut last_emit = std::time::Instant::now();
    for i in 0..archive.len() {
        ctx.check_cancelled().map_err(|e| e.to_string())?;
        let mut entry = match archive.by_index(i) {
            Ok(e) => e,
            Err(_) => continue,
        };
        let entry_name = entry.name().replace('\\', "/");
        let Some(rel) = entry_name.strip_prefix(prefix) else {
            continue;
        };
        let rel = rel.trim_start_matches('/');
        if rel.is_empty() {
            continue;
        }

        let dest_path = match crate::fsutil::resolve_in_dir(instance_dir, rel, "实例") {
            Ok(p) => p,
            Err(e) => {
                tracing::warn!("跳过不安全的整合包条目 {entry_name}: {e}");
                continue;
            }
        };

        budget.admit(&entry_name, entry.size())?;

        if entry.is_dir() {
            let _ = std::fs::create_dir_all(&dest_path);
        } else {
            if let Some(parent) = dest_path.parent() {
                let _ = std::fs::create_dir_all(parent);
            }
            let mut out = std::fs::File::create(&dest_path)
                .map_err(|e| format!("创建文件失败 {}: {e}", dest_path.display()))?;
            let files_so_far = extracted;
            budget.copy_entry_with_progress(&mut entry, &mut out, |n| {
                extracted_bytes = extracted_bytes.saturating_add(n);
                if last_emit.elapsed() >= std::time::Duration::from_millis(150) {
                    last_emit = std::time::Instant::now();
                    let pct = if total_bytes > 0 {
                        ((extracted_bytes * 100) / total_bytes).min(100)
                    } else if total_files > 0 {
                        ((files_so_far * 100) / total_files).min(100) as u64
                    } else {
                        100
                    };
                    let done = if total_bytes > 0 {
                        ((extracted_bytes * 1000) / total_bytes).min(1000) as usize
                    } else {
                        files_so_far
                    };
                    crate::progress::emit_install(
                        ctx,
                        "extract",
                        &format!("正在解压整合包内容… {pct}%（{files_so_far}/{total_files}）"),
                        done,
                        total_units,
                    );
                }
            })?;
            extracted += 1;
        }
    }

    crate::progress::emit_install(
        ctx,
        "extract",
        &format!("解压完成 100%（{extracted}/{total_files}）"),
        total_units,
        total_units,
    );
    Ok(extracted)
}

/// 导入中途失败时的回滚守卫：未 `defuse()` 就 drop 会删掉这个目录。
///
/// 只在**结构性失败**（包坏了 / 解压炸了）时生效 —— 那时留下的目录是个打不开的半成品，
/// 只会在实例列表里多出一个点不动的条目。内容下载阶段的失败不走回滚，见 `import_modpack`。
struct IncompleteInstance {
    dir: Option<std::path::PathBuf>,
}

impl IncompleteInstance {
    fn new(dir: &std::path::Path) -> Self {
        Self { dir: Some(dir.to_path_buf()) }
    }
    /// 实例已经可用，不要再回滚
    fn defuse(&mut self) {
        self.dir = None;
    }
}

impl Drop for IncompleteInstance {
    fn drop(&mut self) {
        if let Some(dir) = self.dir.take() {
            tracing::warn!("整合包导入中断，回滚实例目录 {}", dir.display());
            let _ = std::fs::remove_dir_all(&dir);
        }
    }
}

/// 整合包导入结果。
///
/// `failed` / `skipped_no_url` 不为 0 时界面必须如实提示：只写日志的后果就是
/// 用户拿着一个缺 mod 的包去启动、进游戏才炸，而错误信息指不到真凶。
#[derive(serde::Serialize)]
#[serde(rename_all = "camelCase")]
pub struct ModpackImportResult {
    pub instance: MinecraftProfile,
    /// overrides 里解出来的文件数
    pub extracted: usize,
    /// `files[]` 下载成功的数量
    pub downloaded: usize,
    /// `files[]` 下载失败的数量
    pub failed: usize,
    /// CurseForge 之类只有 projectID/fileID、拿不到直链而跳过的数量
    pub skipped_no_url: usize,
}

pub async fn import_modpack(file_path: &str) -> Result<ModpackImportResult> {
    use std::io::Read;

    // 兜底：安卓文件选择器给的是 SAF 的 `content://` URI，对它 `File::open` 必然 ENOENT。
    // 正常路径上前端已用 `filePicker` 把内容落地成真实文件，这里只保证万一漏掉时
    // 报错是看得懂的，而不是一句 "Failed to open modpack file"。
    if file_path.starts_with("content://") {
        anyhow::bail!("整合包路径未被落地为真实文件（收到 content:// URI，请从应用内选择文件）");
    }

    // 打开 zip 与读取清单是同步磁盘 IO，且清单来自用户可下载文件：放进
    // spawn_blocking，并复用 modpack_install 的 1 MiB 上限（防高压缩比清单打爆内存）。
    let manifest_path = file_path.to_string();
    let (manifest_name, json_content) = tokio::task::spawn_blocking(
        move || -> Result<(String, String)> {
            let file = std::fs::File::open(&manifest_path).context("Failed to open modpack file")?;
            let mut archive = zip::ZipArchive::new(file).context("Failed to open zip archive")?;
            for name in MODPACK_MANIFESTS {
                let Ok(entry) = archive.by_name(name) else {
                    continue;
                };
                let mut raw = String::new();
                let mut limited = entry.take(crate::modpack_install::MANIFEST_READ_LIMIT + 1);
                if limited.read_to_string(&mut raw).is_ok() {
                    if raw.len() as u64 > crate::modpack_install::MANIFEST_READ_LIMIT {
                        anyhow::bail!("整合包清单 {name} 过大（超过 1 MiB），已拒绝");
                    }
                    if !raw.trim().is_empty() {
                        return Ok((name.to_string(), raw));
                    }
                }
            }
            anyhow::bail!(
                "无法识别整合包格式：包内没有 modrinth.index.json / manifest.json / modpack.json"
            )
        },
    )
    .await
    .map_err(|e| anyhow::anyhow!("读取整合包清单任务失败: {e}"))??;
    tracing::info!("整合包清单：{manifest_name}");

    let modpack_info: Value = serde_json::from_str(&json_content)
        .with_context(|| format!("解析 {manifest_name} 失败"))?;
    let instance_name = modpack_info["name"]
        .as_str()
        .or_else(|| modpack_info["title"].as_str())
        .unwrap_or("Modpack")
        .to_string();
    // 三种格式的字段位置都覆盖：
    //   Modrinth   → `dependencies.minecraft`
    //   CurseForge → `minecraft.version`
    //   本项目格式 → 两者之一
    let mc_version = modpack_info["minecraft"]["version"]
        .as_str()
        .or_else(|| modpack_info["dependencies"]["minecraft"].as_str())
        .unwrap_or("1.20.1")
        .to_string();
    let (loader, loader_version) = parse_loader(&modpack_info);
    // 走 `instances::create_instance` 而不是自己建目录 —— 它会**同时**写 `instance.json`。
    // 这一步以前漏了：本函数建了目录、铺了 overrides，却没写 `instance.json`，
    // 结果是「导入成功但实例列表里根本没有这个实例」= 白导一场。
    // 复用创建流程还顺带拿到创建时间、默认分辨率/内存、渲染器「自动」等一整套默认值，
    // 不必在这条路径上再抄一遍（抄出来的副本迟早和创建页不一致）。
    let instance = crate::instances::create_instance(serde_json::json!({
        "name": instance_name.clone(),
        "mcVersion": mc_version.clone(),
        "loader": serde_json::to_value(&loader).unwrap_or(serde_json::json!("vanilla")),
        "loaderVersion": loader_version,
    }))
    .await
    .context("创建实例失败")?;
    let instance_id = instance.id.clone();
    let instance_dir = std::path::PathBuf::from(&instance.game_dir);

    // 结构性失败（清单解析不了 / 包坏了 / 解压炸了）要**回滚**：留一个半成品目录
    // 只会在实例列表里多出一个打不开的条目。内容下载阶段的失败不走这里（见下面）。
    let mut rollback = IncompleteInstance::new(&instance_dir);
    // `overrides` 字段是**目录名**（默认 "overrides"），不是相对路径，所以前缀是 `{名字}/`。
    // 旧代码拼成 "overrides/overrides"，只靠后面 `starts_with("overrides/")` 兜底才歪打正着。
    let overrides_dir = modpack_info["overrides"]
        .as_str()
        .unwrap_or("overrides")
        .trim_matches('/');
    let prefix = format!(
        "{}/",
        if overrides_dir.is_empty() { "overrides" } else { overrides_dir }
    );

    // ── 解析 `files[]`（以前完全没有这一步 → 装出来是个空整合包）──────────
    // Modrinth 的条目带真实直链（`downloads[]`）；
    // CurseForge 的条目只有 projectID/fileID，通过 MCIM（免 API Key）或用户自配 Key 批量换取直链。
    let (mut pack_files, cf_refs, mut no_url_files) =
        parse_manifest_files(&modpack_info, &instance_dir);

    // 解压 overrides。三件事：
    //   1. **zip-slip**：目标路径经 `fsutil::resolve_in_dir` 校验，条目名里的 `../..`
    //      不能再把文件写到实例目录之外（`overrides/../../settings.json`）；
    //   2. **内存**：`std::io::copy` 流式落盘，不把所有条目先 read_to_end 进 Vec
    //      （整合包动辄几百 MB，那样手机上直接 OOM）；
    //   3. **不阻塞**：整段是同步 IO，挪进 `spawn_blocking` —— 以前它占着 tokio worker，
    //      解压期间前端连进度都刷不动。
    // 这里重新打开一次 zip 而不是把 `archive` move 进闭包：闭包要求 `Send`，
    // 而重开只读一次目录头，代价可忽略。
    let ctx = crate::progress::TaskCtx::new(&instance_id, &instance_name, "整合包导入");
    let zip_path = std::path::PathBuf::from(file_path);
    let instance_dir_for_extract = instance_dir.clone();
    let prefix_for_extract = prefix.clone();
    let ctx_for_extract = ctx.clone();
    let extracted = tokio::task::spawn_blocking(move || {
        extract_overrides_sync(
            &ctx_for_extract,
            &zip_path,
            &instance_dir_for_extract,
            &prefix_for_extract,
        )
    })
    .await
    .map_err(|e| anyhow::anyhow!("解压任务失败: {e}"))?
    // `String` 不是 `StdError`，anyhow 不会自动转换，得显式包一层
    .map_err(|e| anyhow::anyhow!("{e}"))?;
    tracing::info!("整合包 overrides 解压完成：{extracted} 个文件");

    if !cf_refs.is_empty() {
        let (cf_pack_files, unresolved) =
            resolve_curseforge_files(&ctx, &cf_refs, &instance_dir).await;
        crate::util::log_line(&format!(
            "[modpack] CurseForge 清单解析完成: 总计={}, 成功={}, 失败={}",
            cf_refs.len(),
            cf_pack_files.len(),
            unresolved
        ));
        pack_files.extend(cf_pack_files);
        no_url_files += unresolved;
    }

    // 去重必须在进入并发池**之前**（见 `dedupe_pack_files` 的注释：同一路径并发写
    // 会互踩 `.part`）。只影响落盘位置重复的条目，正常清单一条都不会少。
    let (pack_files, duplicate_paths) = dedupe_pack_files(pack_files);
    if duplicate_paths > 0 {
        crate::util::log_line(&format!(
            "[modpack] 清单里有 {duplicate_paths} 条重复路径，已按第一条下载"
        ));
    }

    // ── 下载 `files[]` 里的远程内容（mods / resourcepacks / shaderpacks…）──
    // 走 `download::download_file` 而不是自己发请求，是为了复用镜像改写、SHA1 校验
    // 和「镜像失败回退官方源」那套逻辑。
    //
    // 失败**不再只是写日志**：数量如实报给调用方，界面据此提示「有 N 个文件没下下来」。
    // 但实例不再回滚 —— 几百 MB 的包因为最后两个文件失败就整个丢掉太亏，而且实例本身
    // 已经可用（游戏本体由 `check_files_on_launch` 在启动时补全，缺的 mod 可在内容页补装）。
    let mut downloaded = 0usize;
    let mut failed = 0usize;
    if !pack_files.is_empty() {
        let total = pack_files.len();
        crate::progress::emit_install(&ctx, "content", "正在下载模组与资源…", 0, total);
        // **并发下载**（这里原先是逐个 `.await` 的串行循环）：整合包动辄几十上百个内容
        // 文件，串行意味着每个都要等一次完整往返 —— 几十个文件就是几分钟白等。
        // 桌面端同一段走的就是并发（`download_many`），安卓这边落下了。
        // 并发数沿用设置里的「同时下载文件数」，进度仍按**完成文件数**报（并发下按秒刷屏没意义）。
        let concurrency = crate::download::file_concurrency().await;
        // 计数器与上下文都**自持**（Arc / clone）而不是借局部变量：借出去的引用会让
        // 这组 future 带上函数内的生命周期，`import_modpack` 的调用方（命令层）接不住
        // （实测报 `implementation of FnOnce is not general enough`）。
        let ok = std::sync::Arc::new(std::sync::atomic::AtomicUsize::new(0));
        let bad = std::sync::Arc::new(std::sync::atomic::AtomicUsize::new(0));
        let done = std::sync::Arc::new(std::sync::atomic::AtomicUsize::new(0));
        let root = instance_dir.clone();
        let files: Vec<(String, String, Option<String>)> = pack_files
            .iter()
            .map(|pf| (pf.url.clone(), pf.rel_path.clone(), pf.sha1.clone()))
            .collect();
        use futures::StreamExt;
        futures::stream::iter(files.into_iter().map(|(url, rel, sha1)| {
            let (ok, bad, done, ctx, root) =
                (ok.clone(), bad.clone(), done.clone(), ctx.clone(), root.clone());
            async move {
                // 取消后不再发起新请求（已下好的部分保留）
                if ctx.check_cancelled().is_err() {
                    return;
                }
                let dest = root.join(&rel);
                if let Some(parent) = dest.parent() {
                    let _ = std::fs::create_dir_all(parent);
                }
                match crate::download::download_file(&url, &dest.to_string_lossy(), sha1).await {
                    Ok(_) => {
                        ok.fetch_add(1, std::sync::atomic::Ordering::Relaxed);
                    }
                    Err(e) => {
                        tracing::warn!("整合包文件下载失败 {rel}: {e}");
                        // ⚠️ 2026-10-27：用户报「导入后少了 21 个模组，且没有任何提示」。
                        // 光靠 tracing 用户拿不到（导出日志里没有），所以同时写进
                        // 可导出的诊断日志 —— 只有文件名 + 原因才能判断是
                        // URL 失效、镜像抽风还是磁盘写不进去。
                        crate::util::log_line(&format!("[modpack] 下载失败 {rel}: {e}"));
                        bad.fetch_add(1, std::sync::atomic::Ordering::Relaxed);
                    }
                }
                let n = done.fetch_add(1, std::sync::atomic::Ordering::Relaxed) + 1;
                if n % 3 == 0 || n == total {
                    crate::progress::emit_install(
                        &ctx,
                        "content",
                        "正在下载模组与资源…",
                        n,
                        total,
                    );
                }
            }
        }))
        .buffer_unordered(concurrency)
        .collect::<Vec<()>>()
        .await;
        downloaded = ok.load(std::sync::atomic::Ordering::Relaxed);
        failed = bad.load(std::sync::atomic::Ordering::Relaxed);
        crate::progress::emit_install_done(
            &ctx,
            failed == 0,
            &format!("整合包内容：成功 {downloaded} / 失败 {failed}"),
            downloaded,
            total,
        );
        tracing::info!("整合包内容下载完成：{downloaded} 个，失败 {failed} 个");
    }
    if no_url_files > 0 {
        tracing::warn!(
            "整合包有 {no_url_files} 个文件没有下载直链（CurseForge 格式需要官方 API），已跳过"
        );
    }
    // 整包没有 `files[]`（纯 overrides 的离线包）也要把任务收尾，否则下载中心里
    // 这条任务会一直挂在「进行中」。
    if pack_files.is_empty() {
        crate::progress::emit_install_done(&ctx, true, "整合包导入完成", 1, 1);
    }

    // 把「导入来源」写回 `instance.json`（`create_instance` 不知道这些）。
    // 其余默认值沿用创建流程那一套，不再手抄一遍。
    let mut instance = instance;
    instance.source_path = Some(file_path.to_string());
    // ⚠️ 2026-10-23 改：导入完**直接把游戏装好**，不再只留一个"启动时补全"的标记。
    //
    // 原来的做法（check_files_on_launch = true）在实现上没错，但用户看到的是
    // 「游戏文件不完整（已就绪 2/5）· 缺 1.21.1 版本信息 / neoforge 本体 / Java」
    // → 第一反应是「导入失败了」，然后点「补全」，还容易再撞上补全那边的历史问题。
    // 这里复用 `repair_instance_files`（装本体 + 加载器 + Java 运行时），进度走同一条
    // install://progress，导入页的进度条能一路走到"完成"。
    instance.check_files_on_launch = Some(false);
    crate::instances::write_instance(&instance).await?;

    // 失败不掩盖"导入成功"：mod 已经落地了，这里只记日志，用户仍可点「补全」重试。
    let install_id = instance.id.clone();
    if let Err(e) = crate::instance_files::repair_instance_files(install_id.clone()).await {
        crate::util::log_line(&format!(
            "[modpack] 导入后的游戏文件安装失败（{install_id}）：{e}"
        ));
    }
    // 走到这里实例已经完整可用，不再需要回滚
    rollback.defuse();

    Ok(ModpackImportResult {
        instance,
        extracted,
        downloaded,
        failed,
        skipped_no_url: no_url_files,
    })
}

// ==================== 导出：实例 → .mrpack ====================

/// 内容类型 ↔ 实例内目录。导出只认这三类（与 `instances::kind_folder` 一致）。
const EXPORT_KINDS: [&str; 3] = ["mod", "resourcepack", "shader"];

/// 「非内容」里可选的配置类条目（目录或单文件）。
const CONFIG_EXTRAS: [&str; 4] = ["config", "defaultconfigs", "options.txt", "servers.dat"];
const SAVE_EXTRAS: [&str; 1] = ["saves"];
const SHOT_EXTRAS: [&str; 1] = ["screenshots"];

#[derive(serde::Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ExportOptions {
    /// 存档：体积大且含个人内容，默认不带
    ///
    /// ⚠️ 2026-10-29（外部审计 B07 核实成立）：结构体是 camelCase 序列化，
    /// 而前端 `PageHost` 发的是 `include_saves` / `include_screenshots` /
    /// `include_config`（snake_case）—— serde 会**静默忽略**未知键，
    /// 三个开关全部落成默认 false。用户勾了「包含存档」导出，包里却没有存档，
    /// 而且导出成功、毫无提示。
    /// 这里补 alias 让两种写法都认（历史版本前端也发 snake_case）。
    #[serde(default, alias = "include_saves")]
    pub include_saves: bool,
    #[serde(default, alias = "include_screenshots")]
    pub include_screenshots: bool,
    #[serde(default, alias = "include_config")]
    pub include_config: bool,
}

#[derive(serde::Serialize)]
#[serde(rename_all = "camelCase")]
pub struct ExportPlanItem {
    pub label: String,
    pub count: usize,
    pub bytes: u64,
}

/// 导出前的「体检」：先让用户看清包里有什么、大概多大，再决定导不导。
/// 纯本地统计（不联网），所以点开就能立刻显示。
#[derive(serde::Serialize)]
#[serde(rename_all = "camelCase")]
pub struct ExportPlan {
    /// 建议的包名（同时也作文件名）
    pub file_name: String,
    pub mc_version: String,
    pub loader: String,
    /// 能对上来源记录、导出时**只存下载链接**的内容数量
    pub linked: usize,
    /// 必须把文件本体打进包的部分
    pub bundled: Vec<ExportPlanItem>,
    pub bundled_bytes: u64,
    pub has_saves: bool,
    pub has_screenshots: bool,
    pub has_config: bool,
}

#[derive(serde::Serialize)]
#[serde(rename_all = "camelCase")]
pub struct ExportResult {
    pub path: String,
    pub file_name: String,
    pub linked: usize,
    pub bundled: usize,
    pub bytes: u64,
}

/// 这条内容记录能不能「只存链接」：得同时有来源和版本号，才能反查出下载直链。
fn can_link(rec: &InstalledContent) -> bool {
    matches!(rec.source.as_str(), "modrinth" | "curseforge") && rec.version_id.is_some()
}

/// 目录/文件的（条目数, 字节数）；不存在就是 0。
fn path_stats(p: &Path) -> (usize, u64) {
    if p.is_file() {
        return (1, std::fs::metadata(p).map(|m| m.len()).unwrap_or(0));
    }
    let mut count = 0usize;
    let mut bytes = 0u64;
    let mut stack = vec![p.to_path_buf()];
    while let Some(dir) = stack.pop() {
        let Ok(rd) = std::fs::read_dir(&dir) else { continue };
        for e in rd.flatten() {
            let path = e.path();
            if path.is_dir() {
                stack.push(path);
            } else if path.is_file() {
                count += 1;
                bytes += std::fs::metadata(&path).map(|m| m.len()).unwrap_or(0);
            }
        }
    }
    (count, bytes)
}

/// 建议的包文件名：`<实例名>-<MC 版本>-<加载器>.mrpack`。
fn export_file_name(inst: &MinecraftProfile) -> String {
    let loader = serde_json::to_value(&inst.loader)
        .ok()
        .and_then(|v| v.as_str().map(|s| s.to_string()))
        .unwrap_or_else(|| "vanilla".to_string());
    format!(
        "{}-{}-{}.mrpack",
        crate::util::safe_stem(&inst.name),
        crate::util::safe_stem(&inst.mc_version),
        loader
    )
}

pub async fn plan_modpack_export(instance_id: &str) -> Result<ExportPlan> {
    let inst = crate::instances::get_instance(instance_id).await?;
    let root = std::path::PathBuf::from(&inst.game_dir);

    let mut linked = 0usize;
    let mut bundled: Vec<ExportPlanItem> = Vec::new();
    let mut bundled_bytes = 0u64;

    for kind in EXPORT_KINDS {
        let folder = crate::instances::kind_folder(kind);
        let mut count = 0usize;
        let mut bytes = 0u64;
        for rec in crate::instances::list_content_records(instance_id, kind).await {
            let p = root.join(folder).join(&rec.filename);
            if !p.is_file() {
                continue;
            }
            if can_link(&rec) {
                linked += 1;
            } else {
                count += 1;
                bytes += std::fs::metadata(&p).map(|m| m.len()).unwrap_or(0);
            }
        }
        if count > 0 {
            bundled.push(ExportPlanItem { label: folder.to_string(), count, bytes });
            bundled_bytes += bytes;
        }
    }

    for (label, rel) in [
        ("config", "config"),
        ("config", "defaultconfigs"),
        ("config", "options.txt"),
        ("config", "servers.dat"),
        ("saves", "saves"),
        ("screenshots", "screenshots"),
    ] {
        let (count, bytes) = path_stats(&root.join(rel));
        if count > 0 {
            bundled.push(ExportPlanItem { label: label.to_string(), count, bytes });
            bundled_bytes += bytes;
        }
    }

    Ok(ExportPlan {
        file_name: export_file_name(&inst),
        mc_version: inst.mc_version.clone(),
        loader: serde_json::to_value(&inst.loader)
            .ok()
            .and_then(|v| v.as_str().map(|s| s.to_string()))
            .unwrap_or_else(|| "vanilla".to_string()),
        linked,
        bundled,
        bundled_bytes,
        has_saves: root.join("saves").is_dir(),
        has_screenshots: root.join("screenshots").is_dir(),
        has_config: root.join("config").is_dir() || root.join("options.txt").is_file(),
    })
}

/// 导出为 **`.mrpack`**（`modrinth.index.json` + `overrides/`）。
///
/// 为什么是这个格式而不是自定义包：
///   - 已登记的 mod/资源包/光影在 `files[]` 里**只存下载链接**，包能小一个数量级
///     （手机上分享几百 MB 的包不现实）；
///   - 它同时能被 Modrinth App、PojavLauncher 等第三方启动器读，导出给朋友不用附带说明；
///   - 我们自己的导入器本来就认这个格式（`MODPACK_MANIFESTS` 里第一位），**导入导出天然自洽**，
///     不用再维护一套「本项目格式」的读写两份实现。
/// 对不上来源的内容（手动塞进去的、来源记录丢了的）进 `overrides/`，否则包会缺东西。
pub async fn export_modpack(instance_id: &str, options: ExportOptions) -> Result<ExportResult> {
    crate::fsutil::validate_id(instance_id, "实例").map_err(|e| anyhow::anyhow!(e))?;
    let inst = crate::instances::get_instance(instance_id).await?;
    let root = std::path::PathBuf::from(&inst.game_dir);
    let ctx = crate::progress::TaskCtx::new(instance_id, &inst.name, "导出整合包");

    // ── 1) 内容：能反查出直链的进 files[]，其余进 overrides ──────────────
    crate::progress::emit_install(&ctx, "export", "正在整理内容…", 0, 1);
    let mut index_files: Vec<Value> = Vec::new();
    let mut override_files: Vec<(std::path::PathBuf, String)> = Vec::new();
    let mut linked = 0usize;

    for kind in EXPORT_KINDS {
        let folder = crate::instances::kind_folder(kind);
        for rec in crate::instances::list_content_records(instance_id, kind).await {
            let src = root.join(folder).join(&rec.filename);
            if !src.is_file() {
                continue;
            }
            let rel = format!("{folder}/{}", rec.filename);
            let mut done = false;
            if can_link(&rec) {
                let version_id = rec.version_id.clone().unwrap_or_default();
                // 反查直链失败（下架/网络不通）就退回「打进包」，绝不能假装它还下得到
                if let Ok((url, _)) =
                    crate::browse::resolve_content_file(&rec.source, &version_id).await
                {
                    if !url.is_empty() {
                        let sha1 = crate::util::file_sha1(&src).unwrap_or_default();
                        index_files.push(serde_json::json!({
                            "path": rel,
                            "hashes": { "sha1": sha1 },
                            "downloads": [url],
                            "fileSize": std::fs::metadata(&src).map(|m| m.len()).unwrap_or(0),
                        }));
                        linked += 1;
                        done = true;
                    }
                }
            }
            if !done {
                override_files.push((src, format!("overrides/{rel}")));
            }
        }
    }

    // ── 2) 额外条目：配置 / 存档 / 截图（按用户勾选）────────────────────
    let mut extras: Vec<&str> = Vec::new();
    if options.include_config {
        extras.extend(CONFIG_EXTRAS);
    }
    if options.include_saves {
        extras.extend(SAVE_EXTRAS);
    }
    if options.include_screenshots {
        extras.extend(SHOT_EXTRAS);
    }
    let mut override_dirs: Vec<(std::path::PathBuf, String)> = Vec::new();
    for rel in extras {
        let p = root.join(rel);
        if p.is_file() {
            override_files.push((p, format!("overrides/{rel}")));
        } else if p.is_dir() {
            override_dirs.push((p, format!("overrides/{rel}")));
        }
    }

    // ── 3) 清单 ─────────────────────────────────────────────────────────
    let mut deps = serde_json::Map::new();
    deps.insert("minecraft".to_string(), serde_json::json!(inst.mc_version));
    if let Some(v) = &inst.loader_version {
        let key = match inst.loader {
            Loader::Fabric => Some("fabric-loader"),
            Loader::Quilt => Some("quilt-loader"),
            Loader::Forge => Some("forge"),
            Loader::NeoForge => Some("neoforge"), Loader::OptiFine => Some("optifine"),
            Loader::Vanilla => None,
        };
        if let Some(k) = key {
            deps.insert(k.to_string(), serde_json::json!(v));
        }
    }
    let index = serde_json::json!({
        "formatVersion": 1,
        "game": "minecraft",
        // 用实例 id 当版本号：导入方（含我们自己）只把它当标识，不解释内容
        "versionId": inst.id,
        "name": inst.name,
        "files": index_files,
        "dependencies": Value::Object(deps),
    });
    let index_json = serde_json::to_string_pretty(&index)?;

    // ── 4) 落盘到 `<files>/exports/`（FileProvider 已映射该目录，见 file_paths.xml）
    let data_dir = crate::settings::get_data_dir().await?;
    let exports_dir = std::path::Path::new(&data_dir).join("exports");
    fs::create_dir_all(&exports_dir).await.ok();
    // 先清掉上一次的产物：分享完就没用了，留着只会在手机上白占存储
    if let Ok(mut rd) = fs::read_dir(&exports_dir).await {
        while let Ok(Some(e)) = rd.next_entry().await {
            let _ = fs::remove_file(e.path()).await;
        }
    }
    let file_name = export_file_name(&inst);
    let zip_path = exports_dir.join(&file_name);

    crate::progress::emit_install(&ctx, "export", "正在打包…", 0, 1);
    let zip_for_task = zip_path.clone();
    let bundled = override_files.len() + override_dirs.iter().map(|(p, _)| path_stats(p).0).sum::<usize>();
    let bytes = tokio::task::spawn_blocking(move || -> Result<u64, String> {
        let f = std::fs::File::create(&zip_for_task).map_err(|e| format!("创建导出包失败: {e}"))?;
        let mut zw = zip::ZipWriter::new(f);
        let opts = zip::write::FileOptions::default()
            .compression_method(zip::CompressionMethod::Deflated);
        zw.start_file("modrinth.index.json", opts)
            .map_err(|e| format!("写入清单失败: {e}"))?;
        std::io::Write::write_all(&mut zw, index_json.as_bytes())
            .map_err(|e| format!("写入清单失败: {e}"))?;
        for (src, rel) in &override_files {
            crate::world_backup::write_file_to_zip(&mut zw, src, rel)?;
        }
        for (src, rel) in &override_dirs {
            crate::world_backup::write_dir_to_zip(&mut zw, src, rel)?;
        }
        zw.finish().map_err(|e| format!("收尾失败: {e}"))?;
        Ok(std::fs::metadata(&zip_for_task).map(|m| m.len()).unwrap_or(0))
    })
    .await
    .map_err(|e| anyhow::anyhow!("打包任务失败: {e}"))?
    .map_err(|e| anyhow::anyhow!("{e}"))?;

    crate::progress::emit_install_done(&ctx, true, "导出完成", 1, 1);
    tracing::info!("整合包导出完成：{}（{bytes} 字节）", zip_path.display());

    // 交给系统分享：用户既能直接发给别人，也能在分享面板里「保存到文件」
    crate::android_bridge::share_file(&zip_path.to_string_lossy(), "application/zip");

    Ok(ExportResult {
        path: zip_path.to_string_lossy().to_string(),
        file_name,
        linked,
        bundled,
        bytes,
    })
}

// ==================== Mod Installation ====================

pub async fn install_mod(instance_id: &str, mod_id: &str, mod_url: &str, file_name: Option<&str>) -> Result<InstalledContent> {
    crate::fsutil::validate_id(instance_id, "实例").map_err(|e| anyhow::anyhow!(e))?;
    crate::fsutil::validate_id(mod_id, "模组").map_err(|e| anyhow::anyhow!(e))?;
    let instance_dir = crate::settings::instance_dir(instance_id).await?;
    let mods_dir = instance_dir.join("mods");
    fs::create_dir_all(&mods_dir).await.context("Failed to create mods directory")?;
    let file_name = file_name.unwrap_or(&format!("{}.jar", mod_id)).to_string();
    let dest = mods_dir.join(&file_name);
    crate::download::download_file(mod_url, &dest.to_string_lossy(), None).await
        .context("Failed to download mod")?;
    let size = std::fs::metadata(&dest).map(|m| m.len()).unwrap_or(0);
    let mut record = InstalledContent::manual(file_name.clone());
    record.project_id = Some(mod_id.to_string());
    record.size = size as i64;
    // 记录写入实例元数据
    let _ = crate::instances::add_content(instance_id, "mod", record.clone()).await;
    Ok(record)
}

pub async fn uninstall_mod(instance_id: &str, mod_id: &str) -> Result<()> {
    crate::fsutil::validate_id(instance_id, "实例").map_err(|e| anyhow::anyhow!(e))?;
    let instance_dir = crate::settings::instance_dir(instance_id).await?;
    let file_path = instance_dir.join("mods").join(format!("{}.jar", mod_id));
    if file_path.exists() {
        fs::remove_file(&file_path).await.context("Failed to remove mod file")?;
    }
    Ok(())
}

pub async fn get_installed_mods(instance_id: &str) -> Result<Vec<InstalledContent>> {
    crate::fsutil::validate_id(instance_id, "实例").map_err(|e| anyhow::anyhow!(e))?;
    let instance_dir = crate::settings::instance_dir(instance_id).await?;
    let mods_dir = instance_dir.join("mods");
    let mut mods = Vec::new();
    let mut entries = fs::read_dir(&mods_dir).await.context("Failed to read mods directory")?;
    while let Some(entry) = entries.next_entry().await.context("Failed to read next entry")? {
        let path = entry.path();
        if path.extension().map_or(false, |ext| ext == "jar") {
            if let Ok(metadata) = fs::metadata(&path).await {
                let file_name = path.file_name().and_then(|s| s.to_str()).unwrap_or("").to_string();
                let mut record = InstalledContent::manual(file_name.clone());
                record.size = metadata.len() as i64;
                record.installed_at = metadata.modified().ok()
                    .and_then(|t| t.duration_since(std::time::UNIX_EPOCH).ok())
                    .map(|d| d.as_secs()).unwrap_or(0) as i64;
                mods.push(record);
            }
        }
    }
    Ok(mods)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn curseforge_cdn_fallback_url_encodes_filename() {
        assert_eq!(
            curseforge_cdn_fallback_url(4672226, "waystones-fabric-1.20-14.1.19.jar"),
            "https://edge.forgecdn.net/files/4672/226/waystones-fabric-1.20-14.1.19.jar"
        );
        assert_eq!(
            curseforge_cdn_fallback_url(123456, "My Mod [1.20.1].jar"),
            "https://edge.forgecdn.net/files/123/456/My%20Mod%20%5B1.20.1%5D.jar"
        );
    }

    #[test]
    fn extract_cf_sha1_picks_algo_1() {
        let with_sha1 = serde_json::json!({
            "hashes": [
                { "algo": 2, "value": "md5val" },
                { "algo": 1, "value": "abc123sha1" }
            ]
        });
        assert_eq!(extract_cf_sha1(&with_sha1).as_deref(), Some("abc123sha1"));

        let only_md5 = serde_json::json!({
            "hashes": [{ "algo": 2, "value": "md5val" }]
        });
        assert_eq!(extract_cf_sha1(&only_md5), None);
        assert_eq!(extract_cf_sha1(&serde_json::json!({})), None);
    }

    #[test]
    fn parse_manifest_files_handles_modrinth_and_curseforge() {
        let dir = std::env::temp_dir().join(format!("qookix_mp_test_{}", uuid::Uuid::new_v4()));
        std::fs::create_dir_all(&dir).unwrap();

        let manifest = serde_json::json!({
            "files": [
                {
                    "path": "mods/sodium.jar",
                    "downloads": ["https://cdn.modrinth.com/data/x/sodium.jar"],
                    "hashes": { "sha1": "deadbeef" }
                },
                {
                    "projectID": 245755,
                    "fileID": 4672226,
                    "required": true
                },
                {
                    "unknown": true
                }
            ]
        });

        let (pack_files, cf_refs, no_url) = parse_manifest_files(&manifest, &dir);
        assert_eq!(pack_files.len(), 1);
        assert_eq!(pack_files[0].rel_path, "mods/sodium.jar");
        assert_eq!(pack_files[0].sha1.as_deref(), Some("deadbeef"));
        assert_eq!(
            cf_refs,
            vec![CfFileRef {
                project_id: 245755,
                file_id: 4672226
            }]
        );
        assert_eq!(no_url, 1);

        let _ = std::fs::remove_dir_all(&dir);
    }

    /// Modrinth 的 `env.client = "unsupported"` 是纯服务端内容，装进客户端会崩在启动。
    #[test]
    fn parse_manifest_files_skips_client_unsupported_entries() {
        let dir = std::env::temp_dir().join(format!("qookix_mp_env_{}", uuid::Uuid::new_v4()));
        std::fs::create_dir_all(&dir).unwrap();

        let manifest = serde_json::json!({
            "files": [
                {
                    "path": "mods/client-mod.jar",
                    "downloads": ["https://cdn.modrinth.com/data/x/client.jar"],
                    "env": { "client": "required", "server": "optional" }
                },
                {
                    "path": "mods/server-only.jar",
                    "downloads": ["https://cdn.modrinth.com/data/y/server.jar"],
                    "env": { "client": "unsupported", "server": "required" }
                },
                {
                    // 没有 env 字段：老清单 / CF 清单都这样，必须照装
                    "path": "mods/legacy.jar",
                    "downloads": ["https://cdn.modrinth.com/data/z/legacy.jar"]
                }
            ]
        });

        let (pack_files, cf_refs, no_url) = parse_manifest_files(&manifest, &dir);
        let rels: Vec<&str> = pack_files.iter().map(|p| p.rel_path.as_str()).collect();
        assert_eq!(rels, vec!["mods/client-mod.jar", "mods/legacy.jar"]);
        assert!(cf_refs.is_empty());
        assert_eq!(no_url, 0, "跳过服务端条目不该被算成「没有直链」");

        let _ = std::fs::remove_dir_all(&dir);
    }

    /// 同一 rel_path 进并发池会两个 future 抢同一个 `.part`。
    #[test]
    fn dedupe_pack_files_keeps_first_per_path() {
        let f = |rel: &str, url: &str| PackFile {
            rel_path: rel.to_string(),
            url: url.to_string(),
            sha1: None,
        };
        let (out, dropped) = dedupe_pack_files(vec![
            f("mods/a.jar", "https://a"),
            f("mods/b.jar", "https://b"),
            f("mods/a.jar", "https://a-second"),
        ]);
        assert_eq!(dropped, 1);
        assert_eq!(out.len(), 2);
        assert_eq!(out[0].rel_path, "mods/a.jar");
        assert_eq!(out[0].url, "https://a", "保留第一条，不要被第二条覆盖");

        // 无重复时原样返回（不能顺手丢掉任何条目）
        let (same, none) = dedupe_pack_files(vec![f("mods/a.jar", "u"), f("mods/b.jar", "v")]);
        assert_eq!((same.len(), none), (2, 0));
    }
}
