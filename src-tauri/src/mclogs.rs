//! mclo.gs 日志脱敏上传。
//!
//! 复用 `log_export::redact` 抹除 token/密码，同时隐藏本机用户名路径，
//! 方便用户在提 Issue 或群内求助时直接复制链接。

use serde::Deserialize;
use serde_json::{json, Value};
use std::sync::OnceLock;
use std::time::Duration;

const MCLOGS_API_URL: &str = "https://api.mclo.gs/1/log";
const MAX_UPLOAD_BYTES: usize = 4 * 1024 * 1024;

#[derive(Deserialize)]
struct MclogsResponse {
    success: bool,
    id: Option<String>,
    url: Option<String>,
    error: Option<String>,
}

/// 对文本进行脱敏（凭据 + 本机用户名路径）并按行截断末尾 `MAX_UPLOAD_BYTES`。
pub(crate) fn sanitize_for_upload(text: &str) -> String {
    let tail = if text.len() > MAX_UPLOAD_BYTES {
        let mut start = text.len() - MAX_UPLOAD_BYTES;
        while start < text.len() && !text.is_char_boundary(start) {
            start += 1;
        }
        let rest = text[start..]
            .split_once('\n')
            .map_or(&text[start..], |(_, r)| r);
        format!("[仅保留末尾 {} MiB]\n{rest}", MAX_UPLOAD_BYTES / (1024 * 1024))
    } else {
        text.to_string()
    };

    let redacted = crate::log_export::redact(&tail);
    static HOME_PATH: OnceLock<regex::Regex> = OnceLock::new();
    HOME_PATH
        .get_or_init(|| {
            regex::Regex::new(r"([A-Za-z]:\\Users\\|/home/|/Users/)[^\\/\s]+").unwrap()
        })
        .replace_all(&redacted, "${1}<user>")
        .into_owned()
}

/// 上传日志文本到 mclo.gs，返回 `{ id, url }`。
pub(crate) async fn upload(content: &str) -> anyhow::Result<Value> {
    anyhow::ensure!(!content.trim().is_empty(), "日志内容为空");
    let sanitized = sanitize_for_upload(content);
    let client = crate::util::http_client().await;
    let body = format!("content={}", urlencoding::encode(&sanitized));
    let resp = client
        .post(MCLOGS_API_URL)
        .timeout(Duration::from_secs(20))
        .header("content-type", "application/x-www-form-urlencoded")
        .body(body)
        .send()
        .await
        .map_err(|e| anyhow::anyhow!("上传 mclo.gs 失败: {e}"))?;

    let parsed: MclogsResponse = resp
        .json()
        .await
        .map_err(|e| anyhow::anyhow!("解析 mclo.gs 响应失败: {e}"))?;
    if !parsed.success {
        anyhow::bail!(
            "{}",
            parsed.error.unwrap_or_else(|| "mclo.gs 上传被拒绝".into())
        );
    }
    let url = parsed
        .url
        .ok_or_else(|| anyhow::anyhow!("mclo.gs 未返回链接"))?;
    let id = parsed.id.unwrap_or_default();
    Ok(json!({ "id": id, "url": url }))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn sanitize_redacts_secrets_and_home_paths() {
        let raw = "user=/home/alice/game --accessToken abc123 C:\\Users\\Bob\\mc\nBearer xyz";
        let out = sanitize_for_upload(raw);
        assert!(!out.contains("alice"));
        assert!(!out.contains("Bob"));
        assert!(!out.contains("abc123"));
        assert!(!out.contains("xyz"));
        assert!(out.contains("/home/<user>/game"));
        assert!(out.contains("C:\\Users\\<user>\\mc"));
        assert!(out.contains("[REDACTED]"));
    }
}
