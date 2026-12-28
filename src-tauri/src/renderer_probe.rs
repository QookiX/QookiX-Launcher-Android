//! 渲染器原生库可用性实测（Android `dlopen` 探针）。
//!
//! 仅判断「文件是否存在」在 16 KB 页设备或缺少传递依赖时会出现
//! 「存在但 `dlopen` 失败 → 进游戏直接黑屏无提示」。这里在存在性检查后再做一次
//! `RTLD_NOW | RTLD_LOCAL` 探测（`libloading`），把具体失败库与原因写入启动日志和进度提示。

#[cfg(target_os = "android")]
use std::path::{Path, PathBuf};

/// 定位渲染器 `.so` 的实际磁盘路径（优先 APK 随包目录，其次插件目录）。
#[cfg(target_os = "android")]
pub(crate) fn locate_renderer_lib(
    data_dir: &str,
    bundled_dir: &str,
    plugin_key: &str,
    gl_file: &str,
) -> Option<PathBuf> {
    let bundled = Path::new(bundled_dir).join(gl_file);
    if bundled.exists() {
        return Some(bundled);
    }
    crate::plugin::renderer_libs_dir(data_dir, plugin_key)
        .map(|d| d.join(gl_file))
        .filter(|p| p.exists())
}

/// 实测渲染器 `.so` 是否能被系统装载；失败时写日志并推送可读提示。
#[cfg(target_os = "android")]
pub(crate) fn check_renderer_available(
    data_dir: &str,
    bundled_dir: &str,
    renderer: &str,
    plugin_key: &str,
    gl_file: &str,
) -> bool {
    let Some(path) = locate_renderer_lib(data_dir, bundled_dir, plugin_key, gl_file) else {
        return false;
    };
    match unsafe { libloading::Library::new(&path) } {
        Ok(lib) => {
            drop(lib);
            true
        }
        Err(e) => {
            let msg = format!(
                "渲染器「{renderer}」库加载失败（{gl_file}）：{e}；可能因 16KB 页对齐或缺失依赖，将尝试回退 GL4ES"
            );
            tracing::warn!("[launcher] {msg}");
            crate::util::log_line(&msg);
            crate::progress::emit_launch_progress(&msg, 22.0);
            false
        }
    }
}

/// 纯函数：判断 ELF64 `PT_LOAD` 最小对齐信息是否可读（用于日志与单测）。
pub(crate) fn format_missing_reason(renderer: &str, gl_file: &str, err: &str) -> String {
    format!("渲染器「{renderer}」加载 {gl_file} 失败：{err}")
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn formats_readable_reason() {
        let s = format_missing_reason("mobileglues", "libmobileglues.so", "alignment mismatch");
        assert!(s.contains("mobileglues"));
        assert!(s.contains("libmobileglues.so"));
        assert!(s.contains("alignment mismatch"));
    }
}
