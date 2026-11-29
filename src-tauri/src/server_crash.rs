//! 服务端崩溃报告：汇总 `crash-reports/` 与 JVM 的 `hs_err_pid*.log`。
//!
//! 两类产物来源不同，得分开找：
//!
//! 1. `<服务器>/crash-reports/crash-*.txt` —— Minecraft 自己写的，含完整线程栈
//!    （Paper 的 Watchdog 超时也就落在这里）；
//! 2. `<服务器>/hs_err_pid*.log` —— JVM 自己崩的（原生层 OOM / SIGSEGV），
//!    这时服务端还没走到写 crash-report 那一步。
//!
//! 只做「列出 + 读取」，不做归因：归因需要解析栈帧，先让用户能看到原文，
//! 比给一个猜出来的结论有用。

use serde_json::{json, Value};
use std::path::Path;

/// 单份报告最多读这么多（`hs_err` 能到几 MB，全塞进 UI 会卡）。
const MAX_READ_BYTES: u64 = 512 * 1024;

fn checked_name(file_name: &str) -> Result<String, String> {
    if !crate::util::is_safe_filename(file_name) {
        return Err("非法的报告文件名".into());
    }
    let lower = file_name.to_ascii_lowercase();
    if !(lower.ends_with(".txt") || lower.ends_with(".log")) {
        return Err("只支持 .txt / .log 格式的崩溃报告".into());
    }
    Ok(file_name.to_string())
}

fn push_info(out: &mut Vec<Value>, path: &Path, source: &str) {
    let Ok(meta) = std::fs::metadata(path) else {
        return;
    };
    if !meta.is_file() {
        return;
    }
    let Some(name) = path.file_name().map(|n| n.to_string_lossy().to_string()) else {
        return;
    };
    let modified = meta
        .modified()
        .ok()
        .and_then(|t| t.duration_since(std::time::UNIX_EPOCH).ok())
        .map(|d| d.as_secs())
        .unwrap_or(0);
    out.push(json!({
        "fileName": name,
        "size": meta.len(),
        "modified": modified,
        "source": source,
    }));
}

/// 列崩溃报告（新的在前）。目录不存在就返回空列表，不算错误。
pub fn list_reports(id: &str) -> Result<Value, String> {
    let dir = crate::servers::server_dir(id)?;
    let mut out: Vec<Value> = Vec::new();

    if let Ok(rd) = std::fs::read_dir(dir.join("crash-reports")) {
        for entry in rd.flatten() {
            let path = entry.path();
            if path.extension().map(|e| e == "txt").unwrap_or(false) {
                push_info(&mut out, &path, "minecraft");
            }
        }
    }
    if let Ok(rd) = std::fs::read_dir(&dir) {
        for entry in rd.flatten() {
            let path = entry.path();
            let name = path
                .file_name()
                .map(|n| n.to_string_lossy().to_string())
                .unwrap_or_default();
            if name.starts_with("hs_err_pid") && name.ends_with(".log") {
                push_info(&mut out, &path, "jvm");
            }
        }
    }

    out.sort_by(|a, b| b["modified"].as_u64().cmp(&a["modified"].as_u64()));
    Ok(json!({ "reports": out }))
}

/// 读一份报告全文（超过上限只返回前 512KB 并标记 `truncated`）。
pub fn read_report(id: &str, file_name: &str) -> Result<Value, String> {
    let file_name = checked_name(file_name)?;
    let dir = crate::servers::server_dir(id)?;
    let path = dir.join("crash-reports").join(&file_name);
    let path = if path.is_file() {
        path
    } else {
        dir.join(&file_name)
    };
    if !path.is_file() {
        return Err(format!("报告不存在：{file_name}"));
    }
    let size = std::fs::metadata(&path).map(|m| m.len()).unwrap_or(0);
    let mut text = crate::servers::read_tail_text(&path, MAX_READ_BYTES)?;
    let truncated = size > MAX_READ_BYTES;
    if truncated {
        text = format!("（报告共 {} 字节，以下为最后 {} 字节）\n{text}", size, MAX_READ_BYTES);
    }
    Ok(json!({ "fileName": file_name, "text": text, "truncated": truncated }))
}
