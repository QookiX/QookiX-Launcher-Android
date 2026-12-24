//! 外置扩展插件（GPU 驱动 / FFmpeg / NativeLib）的持久化与启动环境变量注入。
//!
//! 延续 `external_renderer.rs` 的同构设计：Kotlin 侧扫描已安装的第三方插件 APK，
//! 通过桥接命令把选中的插件目录写入 `<data_dir>/external_plugins.json`；
//! `launch.rs` 在启动游戏时调用 [`apply_if_active`] 注入 `LD_LIBRARY_PATH`、`PATH`
//! 及驱动/FFmpeg 路径环境变量。

use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use std::collections::HashMap;
use std::path::{Path, PathBuf};

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ExternalPluginEntry {
    pub id: String,
    pub package_name: String,
    pub native_library_dir: String,
    #[serde(default)]
    pub name: String,
    #[serde(default)]
    pub library_name: String,
    #[serde(default)]
    pub binary_name: String,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ExternalPluginsState {
    #[serde(default)]
    pub driver: Option<ExternalPluginEntry>,
    #[serde(default)]
    pub ffmpeg: Option<ExternalPluginEntry>,
    #[serde(default)]
    pub native_libs: Vec<ExternalPluginEntry>,
}

fn state_path(data_dir: &str) -> PathBuf {
    PathBuf::from(data_dir).join("external_plugins.json")
}

pub fn load_state(data_dir: &str) -> ExternalPluginsState {
    let Ok(raw) = std::fs::read_to_string(state_path(data_dir)) else {
        return ExternalPluginsState::default();
    };
    serde_json::from_str(&raw).unwrap_or_default()
}

pub fn save_state(data_dir: &str, state: &ExternalPluginsState) -> Result<(), String> {
    let path = state_path(data_dir);
    if let Some(parent) = path.parent() {
        std::fs::create_dir_all(parent).map_err(|e| e.to_string())?;
    }
    let text = serde_json::to_string_pretty(state).map_err(|e| e.to_string())?;
    crate::fsutil::write_text_atomic(&path, &text).map_err(|e| e.to_string())
}

pub fn set_driver(data_dir: &str, entry: Option<ExternalPluginEntry>) -> Result<Value, String> {
    let mut state = load_state(data_dir);
    state.driver = entry.filter(|e| !e.native_library_dir.trim().is_empty());
    save_state(data_dir, &state)?;
    Ok(json!({ "driver": state.driver }))
}

pub fn set_ffmpeg(data_dir: &str, entry: Option<ExternalPluginEntry>) -> Result<Value, String> {
    let mut state = load_state(data_dir);
    state.ffmpeg = entry.filter(|e| !e.native_library_dir.trim().is_empty());
    save_state(data_dir, &state)?;
    Ok(json!({ "ffmpeg": state.ffmpeg }))
}

pub fn set_native_libs(
    data_dir: &str,
    entries: Vec<ExternalPluginEntry>,
) -> Result<Value, String> {
    let mut state = load_state(data_dir);
    state.native_libs = entries
        .into_iter()
        .filter(|e| !e.native_library_dir.trim().is_empty())
        .collect();
    save_state(data_dir, &state)?;
    Ok(json!({ "nativeLibs": state.native_libs }))
}

fn prepend_env_path(env_map: &mut HashMap<String, String>, key: &str, dir: &str) {
    let clean = dir.trim().trim_end_matches('/');
    if clean.is_empty() {
        return;
    }
    let prev = env_map.get(key).cloned().unwrap_or_default();
    let parts: Vec<&str> = prev.split(':').filter(|s| !s.is_empty()).collect();
    if parts.contains(&clean) {
        return;
    }
    let next = if prev.is_empty() {
        clean.to_string()
    } else {
        format!("{clean}:{prev}")
    };
    env_map.insert(key.to_string(), next);
}

#[cfg(unix)]
fn prepare_ffmpeg_bin_dir(data_dir: &str, entry: &ExternalPluginEntry) -> Option<PathBuf> {
    let lib_dir = Path::new(entry.native_library_dir.trim());
    let bin_name = if entry.binary_name.trim().is_empty() {
        "libffmpeg.so"
    } else {
        entry.binary_name.trim()
    };
    let src = lib_dir.join(bin_name);
    if !src.is_file() {
        return None;
    }
    let out_dir = PathBuf::from(data_dir).join("ffmpeg_bin");
    if std::fs::create_dir_all(&out_dir).is_err() {
        return None;
    }
    let link = out_dir.join("ffmpeg");
    if link.exists() || std::fs::symlink_metadata(&link).is_ok() {
        let _ = std::fs::remove_file(&link);
    }
    if std::os::unix::fs::symlink(&src, &link).is_ok() {
        Some(out_dir)
    } else {
        None
    }
}

#[cfg(not(unix))]
fn prepare_ffmpeg_bin_dir(_data_dir: &str, _entry: &ExternalPluginEntry) -> Option<PathBuf> {
    None
}

/// 在游戏启动前将已启用的 Driver / FFmpeg / NativeLib 插件注入环境变量。
pub fn apply_if_active(data_dir: &str, env_map: &mut HashMap<String, String>) {
    let state = load_state(data_dir);

    for lib in &state.native_libs {
        prepend_env_path(env_map, "LD_LIBRARY_PATH", &lib.native_library_dir);
        tracing::info!("[plugins] 已注入 NativeLib 插件: {}", lib.id);
    }

    if let Some(driver) = &state.driver {
        let dir = driver.native_library_dir.trim().trim_end_matches('/');
        prepend_env_path(env_map, "LD_LIBRARY_PATH", dir);
        env_map.insert("QOOKIX_DRIVER_PLUGIN_DIR".to_string(), dir.to_string());
        if !driver.library_name.trim().is_empty() {
            let full = Path::new(dir).join(driver.library_name.trim());
            env_map.insert(
                "DRIVER_PATH".to_string(),
                full.to_string_lossy().to_string(),
            );
        }
        tracing::info!("[plugins] 已注入驱动插件: {} ({})", driver.id, dir);
    }

    if let Some(ffmpeg) = &state.ffmpeg {
        prepend_env_path(env_map, "LD_LIBRARY_PATH", &ffmpeg.native_library_dir);
        if let Some(bin_dir) = prepare_ffmpeg_bin_dir(data_dir, ffmpeg) {
            let dir_str = bin_dir.to_string_lossy().to_string();
            prepend_env_path(env_map, "PATH", &dir_str);
            env_map.insert(
                "QOOKIX_FFMPEG_PATH".to_string(),
                bin_dir.join("ffmpeg").to_string_lossy().to_string(),
            );
        }
        tracing::info!("[plugins] 已注入 FFmpeg 插件: {}", ffmpeg.id);
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn saves_and_injects_driver_and_native_libs() {
        let dir = std::env::temp_dir().join(format!("qookix-ext-plugins-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        let ds = dir.to_string_lossy().to_string();

        set_driver(
            &ds,
            Some(ExternalPluginEntry {
                id: "drv:com.example.turnip".into(),
                package_name: "com.example.turnip".into(),
                native_library_dir: "/data/app/turnip/lib/arm64".into(),
                name: "Turnip".into(),
                library_name: "libvulkan_freedreno.so".into(),
                binary_name: String::new(),
            }),
        )
        .unwrap();
        set_native_libs(
            &ds,
            vec![ExternalPluginEntry {
                id: "nat:com.example.extra".into(),
                package_name: "com.example.extra".into(),
                native_library_dir: "/data/app/extra/lib/arm64".into(),
                name: "Extra".into(),
                library_name: String::new(),
                binary_name: String::new(),
            }],
        )
        .unwrap();

        let mut env = HashMap::new();
        env.insert("LD_LIBRARY_PATH".into(), "/system/lib64".into());
        apply_if_active(&ds, &mut env);

        let ld = env.get("LD_LIBRARY_PATH").unwrap();
        assert!(ld.contains("/data/app/turnip/lib/arm64"));
        assert!(ld.contains("/data/app/extra/lib/arm64"));
        assert_eq!(
            env.get("DRIVER_PATH").map(String::as_str),
            Some("/data/app/turnip/lib/arm64/libvulkan_freedreno.so")
        );

        let _ = std::fs::remove_dir_all(&dir);
    }
}
