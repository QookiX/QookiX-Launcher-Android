//! 修改现有实例的 Minecraft 版本或加载器（类似 ZL2「管理版本 - 修改版本」）。
//!
//! 直接更新 `instance.json` 中的 `mc_version` / `loader` / `loader_version`（原子写入），
//! 并重新调用 `browse::install_game` 下载/校验对应核心与加载器配置，保留存档、模组、配置等用户数据。
//! 若安装失败，自动回滚 `instance.json` 到修改前的状态。

use serde_json::{json, Value};

fn normalize_loader(raw: &str) -> Result<String, String> {
    let l = raw.trim().to_ascii_lowercase();
    match l.as_str() {
        "" | "vanilla" => Ok("vanilla".into()),
        "fabric" | "quilt" | "forge" | "neoforge" | "optifine" => Ok(l),
        other => Err(format!("暂不支持的加载器：{other}")),
    }
}

/// 修改实例的 MC 版本与加载器，并触发 `install_game` 补齐对应文件。
pub async fn modify_instance_version(
    instance_id: &str,
    mc_version: Option<&str>,
    loader: Option<&str>,
    loader_version: Option<&str>,
) -> Result<Value, String> {
    crate::fsutil::validate_id(instance_id, "实例")?;
    let file_path = crate::settings::instance_dir(instance_id)
        .await
        .map_err(|e| format!("{e:#}"))?
        .join("instance.json");
    let prev_raw = std::fs::read_to_string(&file_path)
        .map_err(|e| format!("读取 instance.json 失败：{e}"))?;
    let mut doc: Value = serde_json::from_str(&prev_raw)
        .map_err(|e| format!("解析 instance.json 失败：{e}"))?;

    let cur_mc = doc
        .get("mc_version")
        .or_else(|| doc.get("mcVersion"))
        .and_then(|v| v.as_str())
        .unwrap_or("")
        .to_string();
    let cur_loader = doc
        .get("loader")
        .and_then(|v| v.as_str())
        .unwrap_or("vanilla")
        .to_ascii_lowercase();
    let cur_loader_ver = doc
        .get("loader_version")
        .or_else(|| doc.get("loaderVersion"))
        .and_then(|v| v.as_str())
        .unwrap_or("")
        .to_string();

    let target_mc = mc_version
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(str::to_string)
        .unwrap_or_else(|| cur_mc.clone());
    let target_loader = match loader {
        Some(l) => normalize_loader(l)?,
        None => cur_loader.clone(),
    };
    let target_loader_ver = if target_loader == "vanilla" {
        String::new()
    } else {
        loader_version
            .map(str::trim)
            .map(str::to_string)
            .unwrap_or_else(|| {
                if target_loader == cur_loader && target_mc == cur_mc {
                    cur_loader_ver.clone()
                } else {
                    String::new()
                }
            })
    };

    doc["mc_version"] = json!(target_mc);
    doc["loader"] = json!(target_loader);
    if target_loader == "vanilla" || target_loader_ver.is_empty() {
        doc["loader_version"] = Value::Null;
    } else {
        doc["loader_version"] = json!(target_loader_ver);
    }

    let next_raw = serde_json::to_string_pretty(&doc).map_err(|e| format!("{e:#}"))?;
    crate::fsutil::write_text_atomic(&file_path, &next_raw)
        .map_err(|e| format!("写入 instance.json 失败：{e:#}"))?;
    crate::util::log_line(&format!(
        "[version_modify] 已更新 {instance_id}: mc={target_mc} loader={target_loader} ver={target_loader_ver}"
    ));
    crate::app_state::mark_instances_dirty();

    // 重新安装/校验核心与加载器，保留已有 mods / saves / config。
    let install_result = match crate::browse::install_game(instance_id).await {
        Ok(v) => v,
        Err(e) => {
            // 安装失败时回滚 instance.json，避免实例停在未装好的中间状态。
            let _ = crate::fsutil::write_text_atomic(&file_path, &prev_raw);
            crate::app_state::mark_instances_dirty();
            return Err(format!("安装核心/加载器失败（已回滚）：{e:#}"));
        }
    };

    crate::app_state::mark_instances_dirty();
    let fresh = crate::instances::get_instance(instance_id)
        .await
        .map_err(|e| format!("{e:#}"))?;

    Ok(json!({
        "instance": fresh,
        "install": install_result,
    }))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn normalizes_supported_loaders() {
        assert_eq!(normalize_loader("").unwrap(), "vanilla");
        assert_eq!(normalize_loader("Vanilla").unwrap(), "vanilla");
        assert_eq!(normalize_loader("FABRIC").unwrap(), "fabric");
        assert_eq!(normalize_loader("neoforge").unwrap(), "neoforge");
        assert_eq!(normalize_loader("OptiFine").unwrap(), "optifine");
        assert!(normalize_loader("unknown").is_err());
    }
}
