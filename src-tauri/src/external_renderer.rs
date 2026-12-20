//! FCL / Zalith Launcher 2 外置渲染器插件（V1 `fclPlugin` / V2 `fclPlugin_V2`）的运行时注入。
//!
//! Kotlin 侧扫描已安装插件 APK 后，通过 `set_external_renderer` 把选中插件的
//! `nativeLibraryDir`、`glLib`、`eglLib`、`pojavEnv` 写入 `<data_dir>/external_renderer.json`；
//! `launch.rs` 在启动时若发现 `renderer` 以 `ext:` 开头，即调用 [`apply_if_active`] 注入环境。

use serde_json::{json, Value};
use std::collections::HashMap;
use std::path::PathBuf;

fn state_path(data_dir: &str) -> PathBuf {
    PathBuf::from(data_dir).join("external_renderer.json")
}

/// 保存当前选中的外置渲染器插件配置。
pub fn save_active(data_dir: &str, payload: &Value) -> Result<Value, String> {
    let id = payload
        .get("id")
        .and_then(|v| v.as_str())
        .filter(|s| s.starts_with("ext:"))
        .ok_or_else(|| "无效的外置渲染器 ID".to_string())?;
    let native_dir = payload
        .get("nativeLibraryDir")
        .and_then(|v| v.as_str())
        .unwrap_or("")
        .to_string();
    if native_dir.is_empty() {
        return Err("外置渲染器缺少 nativeLibraryDir".into());
    }
    let path = state_path(data_dir);
    if let Some(parent) = path.parent() {
        std::fs::create_dir_all(parent).map_err(|e| e.to_string())?;
    }
    let text = serde_json::to_string_pretty(payload).map_err(|e| e.to_string())?;
    std::fs::write(&path, text).map_err(|e| format!("保存外置渲染器配置失败：{e}"))?;
    Ok(json!({ "id": id }))
}

/// 清除当前选中的外置渲染器配置（切回内置渲染器时调用）。
pub fn clear_active(data_dir: &str) -> Result<(), String> {
    let path = state_path(data_dir);
    if path.exists() {
        std::fs::remove_file(&path).map_err(|e| format!("清除外置渲染器配置失败：{e}"))?;
    }
    Ok(())
}

/// 若当前渲染器是 `ext:` 外置插件，把它的库路径与 `pojavEnv` 注入启动环境变量。
pub fn apply_if_active(
    data_dir: &str,
    renderer: &str,
    env_map: &mut HashMap<String, String>,
) {
    if !renderer.starts_with("ext:") {
        return;
    }
    let Ok(raw) = std::fs::read_to_string(state_path(data_dir)) else {
        tracing::warn!("[launcher] 未找到 external_renderer.json，外置渲染器可能无法加载");
        return;
    };
    let Ok(cfg) = serde_json::from_str::<Value>(&raw) else {
        tracing::warn!("[launcher] 解析 external_renderer.json 失败");
        return;
    };
    if cfg.get("id").and_then(|v| v.as_str()) != Some(renderer) {
        return;
    }
    let native_dir = cfg
        .get("nativeLibraryDir")
        .and_then(|v| v.as_str())
        .unwrap_or("")
        .trim_end_matches('/');
    if !native_dir.is_empty() {
        let prev = env_map.get("LD_LIBRARY_PATH").cloned().unwrap_or_default();
        let next = if prev.is_empty() {
            native_dir.to_string()
        } else {
            format!("{native_dir}:{prev}")
        };
        env_map.insert("LD_LIBRARY_PATH".to_string(), next);
    }
    if let Some(gl) = cfg.get("glLib").and_then(|v| v.as_str()).filter(|s| !s.is_empty()) {
        env_map.insert("SDL_OPENGL_LIBRARY".to_string(), gl.to_string());
        env_map.insert("LIBGL_NAME".to_string(), gl.to_string());
    }
    if let Some(egl) = cfg.get("eglLib").and_then(|v| v.as_str()).filter(|s| !s.is_empty()) {
        env_map.insert("LIBEGL_NAME".to_string(), egl.to_string());
    }
    if let Some(rname) = cfg
        .get("renderer")
        .and_then(|v| v.as_str())
        .filter(|s| !s.is_empty())
    {
        env_map.insert("POJAV_RENDERER".to_string(), rname.to_string());
    }
    if let Some(envs) = cfg.get("pojavEnv").and_then(|v| v.as_object()) {
        for (k, v) in envs {
            if let Some(s) = v.as_str() {
                env_map.insert(k.clone(), s.to_string());
            }
        }
    }
    tracing::info!(
        "[launcher] 已注入外置渲染器插件: id={renderer} dir={native_dir}"
    );
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn saves_and_applies_external_renderer_env() {
        let dir = std::env::temp_dir().join(format!("qookix-ext-test-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        let ds = dir.to_string_lossy().to_string();

        let payload = json!({
            "id": "ext:com.example.mg:opengles_mg",
            "nativeLibraryDir": "/data/app/com.example.mg/lib/arm64",
            "renderer": "opengles_mg",
            "glLib": "/data/app/com.example.mg/lib/arm64/libmobileglues.so",
            "pojavEnv": { "GALLIUM_DRIVER": "zink" }
        });
        save_active(&ds, &payload).unwrap();

        let mut env = HashMap::new();
        env.insert("LD_LIBRARY_PATH".to_string(), "/system/lib64".to_string());
        apply_if_active(&ds, "ext:com.example.mg:opengles_mg", &mut env);

        assert_eq!(env.get("GALLIUM_DRIVER").map(String::as_str), Some("zink"));
        assert!(env.get("LD_LIBRARY_PATH").unwrap().starts_with("/data/app/com.example.mg/lib/arm64:"));
        assert_eq!(env.get("POJAV_RENDERER").map(String::as_str), Some("opengles_mg"));

        clear_active(&ds).unwrap();
        let _ = std::fs::remove_dir_all(&dir);
    }
}
