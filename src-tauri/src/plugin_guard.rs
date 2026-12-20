//! 插件最低兼容版本护栏：防止过旧的 `qookix-components-lwjgl341` 覆盖 APK 内置新补丁。

/// 含 MC 26.1 `GLFWErrorScope` 与 MC 26.2 `GLFW.getLibrary()` 补丁的最低插件版本。
pub const MIN_LWJGL341_PLUGIN_VERSION: &str = "3.4.1-4";

fn parse_nums(v: &str) -> Vec<u32> {
    v.split(['.', '-', '_'])
        .map(|s| s.parse::<u32>().unwrap_or(0))
        .collect()
}

pub fn plugin_version_lt(ver: &str, min: &str) -> bool {
    let a = parse_nums(ver);
    let b = parse_nums(min);
    let len = a.len().max(b.len());
    for i in 0..len {
        let x = *a.get(i).unwrap_or(&0);
        let y = *b.get(i).unwrap_or(&0);
        if x != y {
            return x < y;
        }
    }
    false
}

/// 若已安装的 `qookix-components-lwjgl341` 低于最低要求版本，返回 true（启动时改用 APK 内置组件）。
pub fn is_stale_lwjgl_plugin(id: &str, version: &str) -> bool {
    id == "qookix-components-lwjgl341" && plugin_version_lt(version, MIN_LWJGL341_PLUGIN_VERSION)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn detects_outdated_lwjgl_plugin() {
        assert!(is_stale_lwjgl_plugin("qookix-components-lwjgl341", "3.4.1-2"));
        assert!(is_stale_lwjgl_plugin("qookix-components-lwjgl341", "3.4.1-3"));
        assert!(!is_stale_lwjgl_plugin("qookix-components-lwjgl341", "3.4.1-4"));
        assert!(!is_stale_lwjgl_plugin("qookix-components-lwjgl341", "3.4.2-1"));
        assert!(!is_stale_lwjgl_plugin("other-plugin", "1.0.0"));
    }
}
