//! GitHub OAuth Device Flow：授权、令牌刷新与断连。
//! Client ID 与桌面端共用（无 Client Secret）。

use super::github;
use super::store::{self, CloudState};
use serde_json::json;
use std::sync::Mutex;
use uuid::Uuid;

const CLIENT_ID: &str = "Ov23liANpccEHSzQmJs1";

#[derive(Default)]
struct DeviceFlow {
    generation: Option<Uuid>,
    code: String,
}

impl DeviceFlow {
    fn check(&self, generation: Uuid) -> Result<(), String> {
        (self.generation == Some(generation))
            .then_some(())
            .ok_or_else(|| "GitHub 设备授权已变化，请重新开始".into())
    }
}

static DEVICE_FLOW: Mutex<DeviceFlow> = Mutex::new(DeviceFlow {
    generation: None,
    code: String::new(),
});

fn parse_account(v: &serde_json::Value) -> Result<String, String> {
    v.get("login")
        .and_then(|v| v.as_str())
        .filter(|login| {
            !login.is_empty()
                && login.len() <= 100
                && login
                    .bytes()
                    .all(|b| b.is_ascii_alphanumeric() || matches!(b, b'-' | b'_'))
        })
        .map(str::to_owned)
        .ok_or_else(|| "GitHub 返回了无效的账号名，请重新授权".into())
}

fn now_secs() -> u64 {
    std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_secs())
        .unwrap_or(0)
}

fn expires_at(response: &serde_json::Value) -> u64 {
    response
        .get("expires_in")
        .and_then(|v| v.as_u64())
        .filter(|seconds| *seconds > 0)
        .map(|seconds| now_secs().saturating_add(seconds))
        .unwrap_or(0)
}

/// 设备流程第一步：申请设备码与用户码。
pub async fn start_device_flow() -> Result<serde_json::Value, String> {
    let generation = Uuid::new_v4();
    *crate::util::lock_recover(&DEVICE_FLOW) = DeviceFlow {
        generation: Some(generation),
        code: String::new(),
    };
    let resp = github::client()
        .post("https://github.com/login/device/code")
        .header("User-Agent", github::UA)
        .header("Accept", "application/json")
        .timeout(std::time::Duration::from_secs(20))
        .form(&[("client_id", CLIENT_ID), ("scope", "repo")])
        .send()
        .await
        .map_err(|e| format!("请求 GitHub 设备授权失败: {e}"))?;
    if !resp.status().is_success() {
        return Err(format!("GitHub 授权请求失败: HTTP {}", resp.status().as_u16()));
    }
    let v: serde_json::Value = resp.json().await.map_err(|e| format!("解析设备码失败: {e}"))?;
    let device_code = v
        .get("device_code")
        .and_then(|x| x.as_str())
        .ok_or("GitHub 未返回设备码")?
        .to_string();
    let user_code = v
        .get("user_code")
        .and_then(|x| x.as_str())
        .ok_or("GitHub 未返回用户码")?
        .to_string();
    let interval = v.get("interval").and_then(|x| x.as_u64()).unwrap_or(5);
    let expires_in = v.get("expires_in").and_then(|x| x.as_u64()).unwrap_or(900);
    let verification_uri = v
        .get("verification_uri")
        .and_then(|x| x.as_str())
        .unwrap_or("https://github.com/login/device")
        .to_string();

    {
        let mut guard = crate::util::lock_recover(&DEVICE_FLOW);
        guard.check(generation)?;
        guard.code = device_code.clone();
    }

    Ok(json!({
        "deviceCode": device_code,
        "userCode": user_code,
        "verificationUri": verification_uri,
        "interval": interval,
        "expiresIn": expires_in,
    }))
}

/// 轮询设备授权结果：`{ status: "pending" | "ok" }`。
pub async fn poll_device_flow(data_dir: &str, device_code: &str) -> Result<serde_json::Value, String> {
    let generation = {
        let guard = crate::util::lock_recover(&DEVICE_FLOW);
        if guard.code != device_code {
            return Err("GitHub 设备授权已变化，请重新开始".into());
        }
        guard.generation.ok_or("GitHub 设备授权已失效")?
    };

    let resp = github::client()
        .post("https://github.com/login/oauth/access_token")
        .header("User-Agent", github::UA)
        .header("Accept", "application/json")
        .timeout(std::time::Duration::from_secs(20))
        .form(&[
            ("client_id", CLIENT_ID),
            ("device_code", device_code),
            ("grant_type", "urn:ietf:params:oauth:grant-type:device_code"),
        ])
        .send()
        .await
        .map_err(|e| format!("轮询 GitHub 授权失败: {e}"))?;
    let v: serde_json::Value = resp.json().await.map_err(|e| format!("解析授权响应失败: {e}"))?;

    if let Some(err) = v.get("error").and_then(|x| x.as_str()) {
        return match err {
            "authorization_pending" => Ok(json!({ "status": "pending" })),
            "slow_down" => Ok(json!({ "status": "pending", "slowDown": true })),
            "expired_token" => Err("授权码已过期，请重新获取".into()),
            "access_denied" => Err("已取消授权".into()),
            other => Err(format!("GitHub 授权错误: {other}")),
        };
    }

    let token = v
        .get("access_token")
        .and_then(|x| x.as_str())
        .filter(|s| !s.is_empty())
        .ok_or("GitHub 未返回访问令牌")?
        .to_string();
    let refresh_token = v
        .get("refresh_token")
        .and_then(|x| x.as_str())
        .unwrap_or("")
        .to_string();
    let exp = expires_at(&v);

    let user = github::get(&format!("{}/user", github::API), &token)
        .await?
        .ok_or("无法获取 GitHub 用户信息")?;
    let account = parse_account(&user)?;

    {
        let guard = crate::util::lock_recover(&DEVICE_FLOW);
        guard.check(generation)?;
    }

    store::edit(data_dir, |cs| {
        cs.session_id = Uuid::new_v4().simple().to_string();
        cs.access_token = token;
        cs.refresh_token = refresh_token;
        cs.expires_at = exp;
        cs.account = account.clone();
        Ok(())
    })?;

    Ok(json!({ "status": "ok", "account": account }))
}

/// 校验并返回当前有效的 access_token 与 CloudState（若临近过期则自动刷新）。
pub async fn ensure_context(data_dir: &str) -> Result<(String, CloudState), String> {
    let cs = store::load(data_dir);
    if !cs.connected() {
        return Err("尚未连接 GitHub，请先授权".into());
    }
    let now = now_secs();
    if cs.expires_at > 0 && now + 120 >= cs.expires_at && !cs.refresh_token.is_empty() {
        let resp = github::client()
            .post("https://github.com/login/oauth/access_token")
            .header("User-Agent", github::UA)
            .header("Accept", "application/json")
            .form(&[
                ("client_id", CLIENT_ID),
                ("grant_type", "refresh_token"),
                ("refresh_token", cs.refresh_token.as_str()),
            ])
            .send()
            .await
            .map_err(|e| format!("刷新 GitHub 令牌失败: {e}"))?;
        let v: serde_json::Value = resp.json().await.map_err(|e| format!("解析刷新响应失败: {e}"))?;
        if let Some(new_token) = v.get("access_token").and_then(|x| x.as_str()).filter(|s| !s.is_empty()) {
            let new_refresh = v
                .get("refresh_token")
                .and_then(|x| x.as_str())
                .unwrap_or(&cs.refresh_token)
                .to_string();
            let exp = expires_at(&v);
            let updated = store::edit(data_dir, |cur| {
                cur.check_session(&cs)?;
                cur.access_token = new_token.to_string();
                cur.refresh_token = new_refresh;
                cur.expires_at = exp;
                Ok(cur.clone())
            })?;
            return Ok((updated.access_token.clone(), updated));
        }
    }
    Ok((cs.access_token.clone(), cs))
}

/// 用细粒度个人访问令牌（fine-grained PAT）替代设备码授权。
///
/// 设备码授权走 OAuth App 的 `repo` scope，等于所有私有仓库的读写权限；
/// 在意权限的用户可以在 GitHub 上建一个只勾选云存档仓库、只给
/// `Contents: Read and write` 的 PAT，粘到这里。PAT 没有 refresh token，
/// 因此 `expires_at` 置 0 表示不自动刷新（过期后需重新粘贴）。
pub async fn set_personal_token(data_dir: &str, token: &str) -> Result<serde_json::Value, String> {
    let token = token.trim();
    if token.is_empty() {
        return Err("令牌不能为空".into());
    }
    if token.len() > 255 {
        return Err("令牌格式不正确".into());
    }
    let user = github::get(&format!("{}/user", github::API), token)
        .await?
        .ok_or("令牌无效或已过期，请重新生成")?;
    let account = parse_account(&user)?;

    store::edit(data_dir, |cs| {
        cs.session_id = Uuid::new_v4().simple().to_string();
        cs.access_token = token.to_string();
        // PAT 不会自动刷新：清空 refresh_token，expires_at=0 让 ensure_context 跳过刷新。
        cs.refresh_token.clear();
        cs.expires_at = 0;
        cs.account = account.clone();
        // 仓库信息由 init_repo 重新校验：PAT 可能无权访问上一次的仓库。
        cs.repo_name.clear();
        cs.repository_id.clear();
        Ok(())
    })?;

    Ok(json!({ "account": account }))
}

pub fn disconnect(data_dir: &str) -> Result<(), String> {
    store::edit(data_dir, |cs| {
        cs.session_id.clear();
        cs.access_token.clear();
        cs.refresh_token.clear();
        cs.expires_at = 0;
        cs.account.clear();
        cs.repo_name.clear();
        cs.repository_id.clear();
        Ok(())
    })
}
