//! 首次启动游戏前自动补齐 `options.txt` 默认项：
//! - `onboardAccessibility:false`（跳过 Minecraft 1.19.4+ 的无障碍/叙述者引导页）
//! - `lang:<mc_lang>`（按系统语言自动设置，仅在缺失时写入，不覆盖玩家手动选择）

use std::path::Path;

/// 把系统 locale（如 `zh-Hans-CN`、`zh_TW`、`en-US`、`ja-JP`）映射为 MC `options.txt` 语言代码。
pub fn map_locale_to_mc_lang(raw: &str) -> &'static str {
    let s = raw.trim().to_ascii_lowercase().replace('_', "-");
    if s.starts_with("zh") {
        if s.contains("hant") || s.contains("-tw") || s.contains("-mo") {
            "zh_tw"
        } else if s.contains("-hk") {
            "zh_hk"
        } else {
            "zh_cn"
        }
    } else if s.starts_with("ja") {
        "ja_jp"
    } else if s.starts_with("ko") {
        "ko_kr"
    } else if s.starts_with("fr") {
        "fr_fr"
    } else if s.starts_with("de") {
        "de_de"
    } else if s.starts_with("ru") {
        "ru_ru"
    } else if s.starts_with("es") {
        "es_es"
    } else if s.starts_with("pt-br") {
        "pt_br"
    } else if s.starts_with("pt") {
        "pt_pt"
    } else {
        "en_us"
    }
}

/// 探测系统当前语言：优先环境变量，安卓端读取 `persist.sys.locale` / `ro.product.locale`。
pub fn detect_system_mc_lang() -> &'static str {
    for key in ["LC_ALL", "LC_MESSAGES", "LANG"] {
        if let Ok(v) = std::env::var(key) {
            if !v.trim().is_empty() && v != "C" && v != "POSIX" {
                return map_locale_to_mc_lang(&v);
            }
        }
    }
    #[cfg(target_os = "android")]
    for prop in ["persist.sys.locale", "ro.product.locale"] {
        if let Ok(out) = std::process::Command::new("getprop").arg(prop).output() {
            let text = String::from_utf8_lossy(&out.stdout).trim().to_string();
            if !text.is_empty() {
                return map_locale_to_mc_lang(&text);
            }
        }
    }
    "en_us"
}

/// 若 `options.txt` 缺少 `onboardAccessibility` 或 `lang`，自动补齐（不覆盖已有值）。
pub fn ensure_options_defaults(game_dir: &Path) {
    let path = game_dir.join("options.txt");
    let existing = std::fs::read_to_string(&path).unwrap_or_default();
    let has_onboard = existing
        .lines()
        .any(|l| l.starts_with("onboardAccessibility:"));
    let has_lang = existing.lines().any(|l| l.starts_with("lang:"));

    let mut append = String::new();
    let mut added = Vec::new();
    if !has_onboard {
        append.push_str("onboardAccessibility:false\n");
        added.push("onboardAccessibility:false".to_string());
    }
    if !has_lang {
        let lang = detect_system_mc_lang();
        append.push_str(&format!("lang:{lang}\n"));
        added.push(format!("lang:{lang}"));
    }
    if append.is_empty() {
        return;
    }

    let mut next = existing;
    if !next.is_empty() && !next.ends_with('\n') {
        next.push('\n');
    }
    next.push_str(&append);
    let _ = std::fs::create_dir_all(game_dir);
    match std::fs::write(&path, next) {
        Ok(()) => crate::util::log_line(&format!(
            "[launcher] options.txt 已补齐默认项：{}",
            added.join(", ")
        )),
        Err(e) => crate::util::log_line(&format!("[launcher] options.txt 默认项写入失败：{e}")),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn maps_common_locales_and_preserves_existing() {
        assert_eq!(map_locale_to_mc_lang("zh-Hans-CN"), "zh_cn");
        assert_eq!(map_locale_to_mc_lang("zh-Hant-TW"), "zh_tw");
        assert_eq!(map_locale_to_mc_lang("zh_HK"), "zh_hk");
        assert_eq!(map_locale_to_mc_lang("en-US"), "en_us");
        assert_eq!(map_locale_to_mc_lang("ja_JP.UTF-8"), "ja_jp");

        let dir = std::env::temp_dir().join(format!("qookix-opt-test-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).unwrap();
        ensure_options_defaults(&dir);
        let text = std::fs::read_to_string(dir.join("options.txt")).unwrap();
        assert!(text.contains("onboardAccessibility:false"));
        assert!(text.contains("lang:"));

        // 不覆盖玩家已有设置
        std::fs::write(dir.join("options.txt"), "lang:fr_fr\nonboardAccessibility:true\n").unwrap();
        ensure_options_defaults(&dir);
        let after = std::fs::read_to_string(dir.join("options.txt")).unwrap();
        assert_eq!(after, "lang:fr_fr\nonboardAccessibility:true\n");
        let _ = std::fs::remove_dir_all(&dir);
    }
}
