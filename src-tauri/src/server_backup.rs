//! 整服备份：把服务端目录（世界 + 插件 + 配置 + 核心）打成 zip。
//!
//! 与 `world_backup.rs` 的区别：那个是**实例存档**（`saves/<世界>`）的备份，
//! 目标是玩家的单人存档；这里是**服务端整目录**，目标是「插件炸服 / 换核心失败 /
//! 改配置改坏」之后能把整台服务器退回去。两者共用 `world_backup::write_file_to_zip`
//! 写条目、共用 `util::extract_zip` 解压，不重复实现 zip 逻辑。
//!
//! # 几条硬规矩
//!
//! - **运行中不给备份**：服务端还在写 region 文件时打包，会得到撕裂的世界（读出来
//!   一片空洞）。宁可报错让用户先停服。
//! - **恢复前先自动备份一次**：恢复本身也是破坏性操作，失败或恢复错了还能退回来。
//! - **备份自己不进备份**：`backups/` 必须排除，否则每备一次体积翻倍。

use serde_json::{json, Value};
use std::path::{Path, PathBuf};

const BACKUP_DIR: &str = "backups";

/// 不打包的顶层目录。
///
/// `logs` / `crash-reports` 是排障产物，恢复它们没有意义；
/// `cache` 是核心的下载/解包缓存，服务端会自己重建。
const SKIP_TOP: &[&str] = &["backups", "logs", "crash-reports", "cache"];

fn backup_dir(id: &str) -> Result<PathBuf, String> {
    let dir = crate::servers::server_dir(id)?.join(BACKUP_DIR);
    std::fs::create_dir_all(&dir).map_err(|e| format!("创建备份目录失败：{e}"))?;
    Ok(dir)
}

/// 备份文件名只允许单层 `.zip`（防目录穿越）。
fn checked_name(file_name: &str) -> Result<String, String> {
    if !crate::util::is_safe_filename(file_name) || !file_name.ends_with(".zip") {
        return Err("非法的备份文件名".into());
    }
    Ok(file_name.to_string())
}

fn info_from_path(path: &Path) -> Option<Value> {
    let meta = std::fs::metadata(path).ok()?;
    if !meta.is_file() {
        return None;
    }
    let name = path.file_name()?.to_string_lossy().to_string();
    let modified = meta
        .modified()
        .ok()
        .and_then(|t| t.duration_since(std::time::UNIX_EPOCH).ok())
        .map(|d| d.as_secs())
        .unwrap_or(0);
    Some(json!({
        "fileName": name,
        "size": meta.len(),
        "modified": modified,
    }))
}

/// 列备份（新的在前）。
pub fn list_backups(id: &str) -> Result<Vec<Value>, String> {
    let dir = backup_dir(id)?;
    let mut out: Vec<Value> = std::fs::read_dir(&dir)
        .map(|rd| {
            rd.flatten()
                .map(|e| e.path())
                .filter(|p| p.extension().map(|x| x == "zip").unwrap_or(false))
                .filter_map(|p| info_from_path(&p))
                .collect()
        })
        .unwrap_or_default();
    out.sort_by(|a, b| b["modified"].as_u64().cmp(&a["modified"].as_u64()));
    Ok(out)
}

/// 递归写 zip；只跳过**顶层**的几个目录。
fn zip_dir(
    zw: &mut zip::ZipWriter<std::fs::File>,
    dir: &Path,
    prefix: &str,
    top: bool,
) -> Result<(), String> {
    let rd = std::fs::read_dir(dir).map_err(|e| format!("读取目录失败：{e}"))?;
    for entry in rd.flatten() {
        let path = entry.path();
        let name = path
            .file_name()
            .map(|n| n.to_string_lossy().to_string())
            .unwrap_or_default();
        if top && SKIP_TOP.contains(&name.as_str()) {
            continue;
        }
        let rel = if prefix.is_empty() {
            name.clone()
        } else {
            format!("{prefix}/{name}")
        };
        if path.is_dir() {
            zip_dir(zw, &path, &rel, false)?;
        } else if path.is_file() {
            crate::world_backup::write_file_to_zip(zw, &path, &rel)?;
        }
    }
    Ok(())
}

fn timestamp() -> String {
    chrono::Local::now().format("%Y%m%d-%H%M%S").to_string()
}

fn sanitize_label(raw: &str) -> String {
    let cleaned: String = raw
        .chars()
        .filter(|c| c.is_alphanumeric() || matches!(c, '-' | '_'))
        .take(16)
        .collect();
    cleaned.trim_matches(['-', '_']).to_string()
}

fn create_sync(id: &str, label: Option<&str>) -> Result<Value, String> {
    let src = crate::servers::server_dir(id)?;
    let dir = backup_dir(id)?;
    let suffix = label
        .map(sanitize_label)
        .filter(|s| !s.is_empty())
        .map(|s| format!("-{s}"))
        .unwrap_or_default();
    let file_name = format!("{}{}.zip", timestamp(), suffix);
    let out = dir.join(&file_name);
    // 先写 `.part` 再改名：中途被杀不会留下一个「看起来能恢复」的半截包。
    let part = dir.join(format!("{file_name}.part"));
    let file = std::fs::File::create(&part).map_err(|e| format!("创建备份文件失败：{e}"))?;
    let mut zw = zip::ZipWriter::new(file);
    zip_dir(&mut zw, &src, "", true)?;
    zw.finish().map_err(|e| format!("完成 zip 失败：{e}"))?;
    std::fs::rename(&part, &out).map_err(|e| {
        let _ = std::fs::remove_file(&part);
        format!("备份落盘失败：{e}")
    })?;
    info_from_path(&out).ok_or_else(|| "读取备份信息失败".into())
}

/// 只保留最近 `keep` 份（0 = 不清理）。
fn prune_sync(dir: &Path, keep: u32) {
    if keep == 0 {
        return;
    }
    let mut files: Vec<(u64, PathBuf)> = std::fs::read_dir(dir)
        .map(|rd| {
            rd.flatten()
                .map(|e| e.path())
                .filter(|p| p.extension().map(|x| x == "zip").unwrap_or(false))
                .filter_map(|p| {
                    let modified = std::fs::metadata(&p)
                        .ok()
                        .and_then(|m| m.modified().ok())
                        .and_then(|t| t.duration_since(std::time::UNIX_EPOCH).ok())
                        .map(|d| d.as_secs())
                        .unwrap_or(0);
                    Some((modified, p))
                })
                .collect()
        })
        .unwrap_or_default();
    files.sort_by(|a, b| b.0.cmp(&a.0));
    for (_, path) in files.into_iter().skip(keep as usize) {
        let _ = std::fs::remove_file(path);
    }
}

/// 创建整服备份（要求已停服）。
pub async fn create_backup(
    id: String,
    label: Option<String>,
    keep: Option<u32>,
) -> Result<Value, String> {
    if crate::servers::is_hosted_server_running(id.clone()) {
        return Err("服务器正在运行：请先停止服务器再备份（运行中打包会得到撕裂的世界）".into());
    }
    let keep = keep.unwrap_or(0);
    let id_for_task = id.clone();
    let label_owned = label.clone();
    let made = tokio::task::spawn_blocking(move || {
        create_sync(&id_for_task, label_owned.as_deref())
    })
    .await
    .map_err(|e| format!("备份任务失败：{e}"))??;
    let dir = backup_dir(&id)?;
    tokio::task::spawn_blocking(move || prune_sync(&dir, keep))
        .await
        .map_err(|e| format!("清理旧备份失败：{e}"))?;
    Ok(made)
}

/// 恢复备份：先自动备份当前状态，再把 zip 覆盖解压回服务器目录。
pub async fn restore_backup(id: String, file_name: String) -> Result<Value, String> {
    let file_name = checked_name(&file_name)?;
    if crate::servers::is_hosted_server_running(id.clone()) {
        return Err("服务器正在运行：请先停止服务器再恢复备份".into());
    }
    let dir = backup_dir(&id)?;
    let zip_path = dir.join(&file_name);
    if !zip_path.is_file() {
        return Err(format!("备份不存在：{file_name}"));
    }
    let id_for_task = id.clone();
    tokio::task::spawn_blocking(move || -> Result<Value, String> {
        // 恢复前先留一份现场：恢复错了还能退回来。
        let _ = create_sync(&id_for_task, Some("prerestore"));
        let dest = crate::servers::server_dir(&id_for_task)?;
        let count = crate::util::extract_zip(&zip_path, &dest, &[])?;
        Ok(json!({ "restoredFiles": count }))
    })
    .await
    .map_err(|e| format!("恢复任务失败：{e}"))?
}

/// 删一份备份。
pub fn delete_backup(id: &str, file_name: &str) -> Result<(), String> {
    let file_name = checked_name(file_name)?;
    let path = backup_dir(id)?.join(&file_name);
    std::fs::remove_file(&path).map_err(|e| format!("删除备份失败：{e}"))
}
