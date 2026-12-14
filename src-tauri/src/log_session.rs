//! 启动日志的会话归档。
//!
//! 为什么单独放这里：`android_env.rs` 整个文件带 `#![cfg(target_os = "android")]`，
//! 归档逻辑是纯文件操作、与平台无关，抽出来才能在 host 上跑单测。

use std::path::Path;

/// 保留的历史会话数。
pub const SESSION_KEEP: usize = 3;

/// 把当前日志归档成带时间戳的文件，并清理过旧会话（保留最近 [`SESSION_KEEP`] 份）。
///
/// 只处理 `launch-<id>.log` 这一种命名；归档名是
/// `launch-<id>-<yyyyMMdd-HHmmss>.log`，按文件名排序即可等价于按时间排序。
pub fn archive_previous_session(log_path: &Path) {
    if !log_path.exists() {
        return;
    }
    let Some(parent) = log_path.parent() else { return };
    let Some(stem) = log_path.file_stem().and_then(|s| s.to_str()) else { return };
    let ts = chrono::Local::now().format("%Y%m%d-%H%M%S");
    let archive = parent.join(format!("{stem}-{ts}.log"));
    // 改名失败就放弃归档，不能因此阻止启动。
    if std::fs::rename(log_path, &archive).is_err() {
        return;
    }
    // 清理：只保留最近的 SESSION_KEEP 份归档。
    let mut archives: Vec<std::path::PathBuf> = std::fs::read_dir(parent)
        .ok()
        .into_iter()
        .flatten()
        .flatten()
        .map(|e| e.path())
        .filter(|p| {
            p.file_name()
                .and_then(|n| n.to_str())
                .map(|n| n.starts_with(&format!("{stem}-")) && n.ends_with(".log"))
                .unwrap_or(false)
        })
        .collect();
    archives.sort();
    while archives.len() > SESSION_KEEP {
        let oldest = archives.remove(0);
        let _ = std::fs::remove_file(oldest);
    }
}

#[cfg(test)]
mod tests {
    use super::archive_previous_session;

    fn temp_dir(tag: &str) -> std::path::PathBuf {
        let dir = std::env::temp_dir().join(format!(
            "qk-session-{tag}-{}",
            std::time::SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .unwrap()
                .as_nanos()
        ));
        std::fs::create_dir_all(&dir).unwrap();
        dir
    }

    /// 归档时把当前日志改名成带时间戳的文件，并按数量上限清理最旧的。
    #[test]
    fn archive_moves_current_and_prunes_oldest() {
        let dir = temp_dir("prune");
        let current = dir.join("launch-test.log");
        // 预置 5 份旧会话
        for i in 0..5 {
            std::fs::write(
                dir.join(format!("launch-test-2026010{i}-000000.log")),
                b"old session",
            )
            .unwrap();
        }
        std::fs::write(&current, b"current session").unwrap();

        archive_previous_session(&current);

        assert!(!current.exists(), "当前日志应被改名归档");
        let count = std::fs::read_dir(&dir)
            .unwrap()
            .flatten()
            .filter(|e| {
                e.file_name()
                    .to_str()
                    .map(|n| n.starts_with("launch-test-") && n.ends_with(".log"))
                    .unwrap_or(false)
            })
            .count();
        assert!(count <= 3, "归档应保留最近 3 份，实际 {count}");
        std::fs::remove_dir_all(&dir).ok();
    }

    /// 没有旧日志时不应报错、也不应创建归档。
    #[test]
    fn archive_without_current_is_noop() {
        let dir = temp_dir("none");
        let current = dir.join("launch-none.log");
        archive_previous_session(&current);
        assert!(!current.exists());
        std::fs::remove_dir_all(&dir).ok();
    }
}
