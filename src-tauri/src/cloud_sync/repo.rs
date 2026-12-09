//! 云仓库：检查 / 创建 `Qookix-Saves` 私有仓库与 `qookix.json` 标识文件读写。

use super::github;
use super::store;
use base64::Engine as _;
use serde_json::json;

pub const DEFAULT_REPO: &str = "Qookix-Saves";
pub const MARKER: &str = "qookix.json";
pub const MARKER_TYPE_SAVE: &str = "qookix-cloud-save";

pub async fn ensure(data_dir: &str) -> Result<serde_json::Value, String> {
    let (token, cs) = super::auth::ensure_context(data_dir).await?;
    let account = cs.account.clone();
    let repo = if cs.repo_name.is_empty() {
        DEFAULT_REPO.to_string()
    } else {
        cs.repo_name.clone()
    };

    if !cs.repository_id.is_empty() {
        if let Ok(Some(m)) = read_marker(&token, &account, &repo).await {
            let rid = m
                .get("repository_id")
                .and_then(|v| v.as_str())
                .unwrap_or("");
            if !rid.is_empty() && rid != cs.repository_id {
                return Err("该仓库与本地记录的仓库 id 不一致，请确认账号或仓库是否正确".into());
            }
        }
    }

    let get_url = format!("{}/repos/{account}/{repo}", github::API);
    let existing = github::get(&get_url, &token).await?;
    if existing.is_none() {
        let create_url = format!("{}/user/repos", github::API);
        github::send_json(
            reqwest::Method::POST,
            &create_url,
            &token,
            Some(&json!({
                "name": repo,
                "private": true,
                "auto_init": true,
                "description": "Qookix Launcher 云存档（自动创建；请勿手动修改 qookix.json）"
            })),
        )
        .await
        .map_err(|e| format!("创建云存档私有仓库失败: {e}"))?;
    }

    let rid = match read_marker(&token, &account, &repo).await? {
        Some(m) => {
            let kind = m.get("type").and_then(|v| v.as_str()).unwrap_or("");
            if !kind.is_empty() && kind != MARKER_TYPE_SAVE {
                return Err(format!("仓库 {repo} 已被其他用途占用（type={kind}）"));
            }
            m.get("repository_id")
                .and_then(|v| v.as_str())
                .unwrap_or("")
                .to_string()
        }
        None => {
            let new_rid = uuid::Uuid::new_v4().simple().to_string();
            let marker = json!({
                "type": MARKER_TYPE_SAVE,
                "repository_id": new_rid,
                "version": 1,
            });
            let encoded = base64::engine::general_purpose::STANDARD
                .encode(serde_json::to_string_pretty(&marker).unwrap_or_default());
            let put_url = format!("{}/repos/{account}/{repo}/contents/{MARKER}", github::API);
            github::send_json(
                reqwest::Method::PUT,
                &put_url,
                &token,
                Some(&json!({
                    "message": "chore: 初始化 Qookix 云存档仓库",
                    "content": encoded,
                })),
            )
            .await
            .map_err(|e| format!("写入云存档标识文件失败: {e}"))?;
            new_rid
        }
    };

    store::edit(data_dir, |current| {
        current.check_session(&cs)?;
        current.repo_name.clone_from(&repo);
        current.repository_id.clone_from(&rid);
        Ok(())
    })?;

    Ok(json!({ "repoName": repo, "repositoryId": rid }))
}

async fn read_marker(
    token: &str,
    account: &str,
    repo: &str,
) -> Result<Option<serde_json::Value>, String> {
    let url = format!("{}/repos/{account}/{repo}/contents/{MARKER}", github::API);
    let Some(v) = github::get(&url, token).await? else {
        return Ok(None);
    };
    let b64 = v
        .get("content")
        .and_then(|x| x.as_str())
        .unwrap_or("")
        .replace(['\n', '\r'], "");
    let raw = base64::engine::general_purpose::STANDARD
        .decode(b64)
        .map_err(|e| format!("解码 qookix.json 失败: {e}"))?;
    let parsed: serde_json::Value = serde_json::from_slice(&raw)
        .map_err(|e| format!("解析 qookix.json 失败: {e}"))?;
    Ok(Some(parsed))
}
