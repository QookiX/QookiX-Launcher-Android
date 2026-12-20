//! MobileGlues（MG）渲染器配置文件读写。
//!
//! 与 `launch.rs::ensure_mobileglues_dir` 共用同一份文件：
//! `<data_dir>/mobileglues/config.json`。

use serde_json::{json, Value};
use std::path::PathBuf;

/// 默认配置（与 `launch.rs` 保持一致）。
pub fn default_config() -> Value {
    json!({
        "maxGlslCacheSize": 32,
        "enableExtTimerQuery": true,
        "enableExtDirectStateAccess": true,
        "enableExtComputeShader": false,
        "enableAngle": 0,
        "enableNoError": 2,
        "angleDepthClearFixMode": 0,
        "customGLVersion": "4.0.0",
        "fsr1Setting": 0,
        "hideMGEnvLevel": 0
    })
}

fn config_path(data_dir: &str) -> PathBuf {
    PathBuf::from(data_dir).join("mobileglues").join("config.json")
}

/// 读取 `<data_dir>/mobileglues/config.json`；不存在时返回默认配置（并补齐缺省字段）。
pub fn read_config(data_dir: &str) -> Value {
    let mut cfg = default_config();
    let path = config_path(data_dir);
    let Ok(raw) = std::fs::read_to_string(&path) else {
        return cfg;
    };
    let Ok(parsed) = serde_json::from_str::<Value>(&raw) else {
        return cfg;
    };
    if let (Some(base), Some(overlay)) = (cfg.as_object_mut(), parsed.as_object()) {
        for (k, v) in overlay {
            base.insert(k.clone(), v.clone());
        }
    }
    cfg
}

/// 保存配置到 `<data_dir>/mobileglues/config.json`。
pub fn save_config(data_dir: &str, incoming: &Value) -> Result<Value, String> {
    let mut merged = read_config(data_dir);
    if let (Some(base), Some(overlay)) = (merged.as_object_mut(), incoming.as_object()) {
        for (k, v) in overlay {
            base.insert(k.clone(), v.clone());
        }
    } else {
        return Err("MobileGlues 配置必须是 JSON 对象".into());
    }
    let path = config_path(data_dir);
    if let Some(parent) = path.parent() {
        std::fs::create_dir_all(parent).map_err(|e| format!("创建 MobileGlues 目录失败：{e}"))?;
    }
    let text = serde_json::to_string_pretty(&merged).map_err(|e| e.to_string())?;
    std::fs::write(&path, text).map_err(|e| format!("写入 MobileGlues 配置失败：{e}"))?;
    Ok(merged)
}

/// 恢复默认配置并落盘。
pub fn reset_config(data_dir: &str) -> Result<Value, String> {
    let cfg = default_config();
    let path = config_path(data_dir);
    if let Some(parent) = path.parent() {
        std::fs::create_dir_all(parent).map_err(|e| format!("创建 MobileGlues 目录失败：{e}"))?;
    }
    let text = serde_json::to_string_pretty(&cfg).map_err(|e| e.to_string())?;
    std::fs::write(&path, text).map_err(|e| format!("写入 MobileGlues 配置失败：{e}"))?;
    Ok(cfg)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn roundtrip_save_and_reset() {
        let dir = std::env::temp_dir().join(format!("qookix-mg-test-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        let ds = dir.to_string_lossy().to_string();

        let def = read_config(&ds);
        assert_eq!(def["enableNoError"], 2);
        assert_eq!(def["customGLVersion"], "4.0.0");

        let saved = save_config(&ds, &json!({ "enableAngle": 1, "maxGlslCacheSize": 64 })).unwrap();
        assert_eq!(saved["enableAngle"], 1);
        assert_eq!(saved["maxGlslCacheSize"], 64);
        assert_eq!(saved["enableNoError"], 2);

        let reread = read_config(&ds);
        assert_eq!(reread["enableAngle"], 1);

        let reset = reset_config(&ds).unwrap();
        assert_eq!(reset["enableAngle"], 0);
        let _ = std::fs::remove_dir_all(&dir);
    }
}
