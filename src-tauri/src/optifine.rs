//! OptiFine 版本查询与安装辅助（通过 BMCLAPI 镜像）。

use anyhow::{Context, Result};
use serde_json::Value;

/// 将 `HD_U_J3` 或 `HD_U_J3_pre1` 拆分为 `(type, patch)`。
pub fn split_type_patch(version: &str) -> Result<(String, String)> {
    let v = version.trim();
    let Some((t, p)) = v.rsplit_once('_') else {
        anyhow::bail!("无效的 OptiFine 版本号：{v}");
    };
    if t.is_empty() || p.is_empty() {
        anyhow::bail!("无效的 OptiFine 版本号：{v}");
    }
    Ok((t.to_string(), p.to_string()))
}

/// BMCLAPI OptiFine 下载地址。
pub fn download_url(mc_version: &str, ver_type: &str, patch: &str) -> String {
    format!(
        "{}/optifine/{mc_version}/{ver_type}/{patch}",
        crate::mirror::BMCLAPI_BASE
    )
}

/// 通过 BMCLAPI 拉取指定 MC 版本的 OptiFine 版本列表（如 `["HD_U_J3", ...]`）。
pub async fn list_versions(client: &reqwest::Client, mc_version: &str) -> Result<Vec<String>> {
    if mc_version.trim().is_empty() {
        return Ok(vec![]);
    }
    let url = format!("{}/optifine/{}", crate::mirror::BMCLAPI_BASE, mc_version.trim());
    let resp = client
        .get(&url)
        .send()
        .await
        .context("获取 OptiFine 版本列表失败")?;
    if resp.status() == reqwest::StatusCode::NOT_FOUND {
        return Ok(vec![]);
    }
    if !resp.status().is_success() {
        anyhow::bail!("获取 OptiFine 版本列表失败：HTTP {}", resp.status());
    }
    let items: Vec<Value> = resp.json().await.context("解析 OptiFine 版本列表失败")?;
    let mut versions = Vec::new();
    for item in items {
        let t = item.get("type").and_then(|v| v.as_str()).unwrap_or("").trim();
        let p = item.get("patch").and_then(|v| v.as_str()).unwrap_or("").trim();
        if !t.is_empty() && !p.is_empty() {
            versions.push(format!("{t}_{p}"));
        }
    }
    Ok(versions)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn splits_optifine_version_and_builds_url() {
        assert_eq!(
            split_type_patch("HD_U_J3").unwrap(),
            ("HD_U".into(), "J3".into())
        );
        assert_eq!(
            split_type_patch("HD_U_J3_pre1").unwrap(),
            ("HD_U_J3".into(), "pre1".into())
        );
        assert!(split_type_patch("invalid").is_err());
        assert_eq!(
            download_url("1.21.4", "HD_U", "J3"),
            "https://bmclapi2.bangbang93.com/optifine/1.21.4/HD_U/J3"
        );
    }
}
