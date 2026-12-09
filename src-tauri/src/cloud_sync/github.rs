//! GitHub REST API 最小封装（共享 reqwest::Client、统一 UA 与错误处理）。

use serde_json::Value;
use std::sync::OnceLock;

pub const API: &str = "https://api.github.com";
pub const UPLOADS: &str = "https://uploads.github.com";
pub const UA: &str = concat!("QookiX-Launcher-Android/", env!("CARGO_PKG_VERSION"));

static CLIENT: OnceLock<reqwest::Client> = OnceLock::new();

pub fn client() -> &'static reqwest::Client {
    CLIENT.get_or_init(|| {
        reqwest::Client::builder()
            .connect_timeout(std::time::Duration::from_secs(20))
            .build()
            .unwrap_or_else(|_| reqwest::Client::new())
    })
}

/// 带令牌的 GET（返回 JSON）；404 返回 Ok(None)。
pub async fn get(url: &str, token: &str) -> Result<Option<Value>, String> {
    let resp = client()
        .get(url)
        .header("User-Agent", UA)
        .header("Accept", "application/vnd.github+json")
        .bearer_auth(token)
        .send()
        .await
        .map_err(|e| format!("GitHub 请求失败: {e}"))?;
    match resp.status().as_u16() {
        200 => Ok(Some(
            resp.json().await.map_err(|e| format!("解析响应失败: {e}"))?,
        )),
        404 => Ok(None),
        s => Err(format!("GitHub 返回 HTTP {s}: {}", short_body(resp).await)),
    }
}

/// 分页拉取完整 GitHub 列表。
pub async fn get_collection(url: &str, token: &str) -> Result<Option<Vec<Value>>, String> {
    let mut output = Vec::new();
    for page in 1u64.. {
        let next = format!("{url}?per_page=100&page={page}");
        let Some(value) = get(&next, token).await? else {
            return if page == 1 {
                Ok(None)
            } else {
                Err("GitHub 列表在分页读取期间消失".into())
            };
        };
        let entries = match value {
            Value::Array(entries) => entries,
            _ => return Err("GitHub 列表响应格式无效".into()),
        };
        let done = entries.len() < 100;
        output.extend(entries);
        if done {
            return Ok(Some(output));
        }
    }
    unreachable!()
}

/// 带令牌的 POST / PATCH / DELETE（JSON body），返回响应 JSON（204 返回 null）。
pub async fn send_json(
    method: reqwest::Method,
    url: &str,
    token: &str,
    body: Option<&Value>,
) -> Result<Value, String> {
    let mut req = client()
        .request(method, url)
        .header("User-Agent", UA)
        .header("Accept", "application/vnd.github+json")
        .bearer_auth(token);
    if let Some(b) = body {
        req = req.json(b);
    }
    let resp = req.send().await.map_err(|e| format!("GitHub 请求失败: {e}"))?;
    let status = resp.status().as_u16();
    if status == 204 {
        return Ok(Value::Null);
    }
    if !(200..300).contains(&status) {
        return Err(format!("GitHub 返回 HTTP {status}: {}", short_body(resp).await));
    }
    resp.json()
        .await
        .map_err(|e| format!("解析响应失败: {e}"))
}

pub async fn short_body(resp: reqwest::Response) -> String {
    resp.text()
        .await
        .unwrap_or_default()
        .chars()
        .take(240)
        .collect()
}
