//! 世界存档备份：把 `saves/<world>` 打包为 zip 快照，支持恢复与删除。
//! 备份存放于 `instances/<id>/backups/<world>/`，文件名形如 `<world>-<unix>.zip`。

use crate::models::BackupInfo;
use std::io::Read;
use std::path::{Path, PathBuf};

/// 备份目录，**相对实例目录**（调用方负责拼上 `instances/<id>`）。
///
/// 以前这里返回的是 `PathBuf::from(instance_id).join("backups")`，而调用方又把它
/// 接到 `instances/<id>` 后面 —— 于是实际路径变成 `instances/<id>/<id>/backups/...`，
/// 备份列表永远为空、创建永远失败、恢复/删除都找不到文件。
fn backups_dir(world: &str) -> PathBuf {
    PathBuf::from("backups").join(world)
}

/// 存档目录，**相对实例目录**（同上）。
fn world_dir(world: &str) -> PathBuf {
    PathBuf::from("saves").join(world)
}

fn timestamp() -> String {
    // unix 秒作为唯一后缀；前端展示时转本地时间
    std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .unwrap_or_default()
        .as_secs()
        .to_string()
}

/// 在 `dir` 下写一个 `<stem>.zip`，返回真实落盘路径。
///
/// 两个必须一起解决的问题（2026-11-30 审查）：
///
/// 1. **同一秒内连续备份会挑到同一个文件名**（文件名只到秒），直接写会把上一份
///    备份覆盖掉 —— 用户刚做的备份还没用上就没退路了。所以探测空闲名，重名加序号。
/// 2. **半截包会被当成可恢复的备份**：直接写最终文件时，进程被杀/磁盘满会留下
///    一个能列出来、但解压必然失败的 zip。所以先写唯一命名的 `.part`，写完再改名；
///    失败把 `.part` 删掉（列表按 `.zip` 过滤，`.part` 不会显示）。
///
/// 「探测空闲名 → 改名」必须串行，否则并发备份仍会挑到同一个名字，故整段加锁。
pub(crate) fn write_zip_atomic<F>(dir: &Path, stem: &str, build: F) -> Result<PathBuf, String>
where
    F: FnOnce(&mut zip::ZipWriter<std::fs::File>) -> Result<(), String>,
{
    static LOCK: std::sync::Mutex<()> = std::sync::Mutex::new(());
    let _guard = LOCK.lock().unwrap_or_else(|e| e.into_inner());
    std::fs::create_dir_all(dir).map_err(|e| format!("创建备份目录失败: {e}"))?;
    let mut out = dir.join(format!("{stem}.zip"));
    let mut n = 2u32;
    while out.exists() {
        out = dir.join(format!("{stem}-{n}.zip"));
        n += 1;
    }
    let part = out.with_extension("part");
    let result = (|| -> Result<(), String> {
        let file = std::fs::File::create(&part).map_err(|e| format!("创建备份文件失败: {e}"))?;
        let mut zw = zip::ZipWriter::new(file);
        build(&mut zw)?;
        zw.finish().map_err(|e| format!("完成 zip 失败: {e}"))?;
        std::fs::rename(&part, &out).map_err(|e| format!("备份落盘失败: {e}"))?;
        Ok(())
    })();
    if let Err(e) = result {
        let _ = std::fs::remove_file(&part);
        return Err(e);
    }
    Ok(out)
}

fn info_from_file(p: &Path) -> Option<BackupInfo> {
    let meta = std::fs::metadata(p).ok()?;
    let modified = meta
        .modified()
        .ok()?
        .duration_since(std::time::UNIX_EPOCH)
        .ok()?
        .as_secs();
    Some(BackupInfo {
        filename: p.file_name()?.to_string_lossy().to_string(),
        size: meta.len(),
        modified,
    })
}

async fn instance_dir(instance_id: &str) -> Result<PathBuf, String> {
    crate::fsutil::validate_id(instance_id, "实例")?;
    // 走统一的游戏数据目录解析：兼容自定义根目录与 FCL / ZL2 导入的外部 `.minecraft`。
    crate::settings::instance_game_dir(instance_id)
        .await
        .map_err(|e| e.to_string())
}

/// 列出某个世界的全部备份（按修改时间倒序）
pub async fn list_backups(instance_id: &str, world: &str) -> Vec<BackupInfo> {
    if crate::fsutil::validate_name(world).is_err() {
        return Vec::new();
    }
    let Ok(inst_dir) = instance_dir(instance_id).await else {
        return Vec::new();
    };
    let dir = inst_dir.join(backups_dir(world));
    let mut out: Vec<BackupInfo> = std::fs::read_dir(&dir)
        .map(|rd| {
            rd.flatten()
                .map(|e| e.path())
                .filter(|p| p.extension().map(|x| x == "zip").unwrap_or(false))
                .filter_map(|p| info_from_file(&p))
                .collect()
        })
        .unwrap_or_default();
    out.sort_by(|a, b| b.modified.cmp(&a.modified));
    out
}

/// 把单个文件写进 zip 里的 `rel` 路径。
///
/// 独立出来是因为「世界备份」与「导出整合包」都要写文件，只是来源不同
/// （一个是 `saves/<世界>` 整目录，一个是散在 `mods/`、`config/` 里的零散文件）。
pub(crate) fn write_file_to_zip(
    zw: &mut zip::ZipWriter<std::fs::File>,
    src: &Path,
    rel: &str,
) -> Result<(), String> {
    let mut f = std::fs::File::open(src).map_err(|e| format!("打开 {} 失败: {e}", src.display()))?;
    let opts = zip::write::FileOptions::default()
        .compression_method(zip::CompressionMethod::Deflated);
    zw.start_file(rel.to_string(), opts)
        .map_err(|e| format!("写入 zip 条目 {rel} 失败: {e}"))?;
    std::io::copy(&mut f, zw).map_err(|e| format!("写入 {rel} 内容失败: {e}"))?;
    Ok(())
}

/// 递归把 `dir` 下的文件写入 zip（zip 内路径相对 `dir`）
pub(crate) fn write_dir_to_zip(
    zw: &mut zip::ZipWriter<std::fs::File>,
    dir: &Path,
    prefix: &str,
) -> Result<(), String> {
    let rd = std::fs::read_dir(dir).map_err(|e| format!("读取目录失败: {e}"))?;
    for e in rd.flatten() {
        let p = e.path();
        let name = p
            .file_name()
            .map(|n| n.to_string_lossy().to_string())
            .unwrap_or_default();
        let rel = if prefix.is_empty() { name.clone() } else { format!("{prefix}/{name}") };
        if p.is_dir() {
            write_dir_to_zip(zw, &p, &rel)?;
        } else if p.is_file() {
            write_file_to_zip(zw, &p, &rel)?;
        }
    }
    Ok(())
}

/// 创建备份：把 `saves/<world>` 打包为 zip。返回备份信息。
pub async fn create_backup(instance_id: &str, world: &str) -> Result<BackupInfo, String> {
    crate::fsutil::validate_name(world)?;
    if !crate::util::is_safe_filename(world) {
        return Err("非法的世界目录名".into());
    }
    let inst_dir = instance_dir(instance_id).await?;
    let src = inst_dir.join(world_dir(world));
    if !src.is_dir() {
        return Err(format!("世界目录不存在: {}", src.display()));
    }
    let dir = inst_dir.join(backups_dir(world));
    let world_owned = world.to_string();
    // 打包整个世界是纯同步 IO（几百 MB 的存档很常见），必须挪出 tokio worker，
    // 否则打包期间同 worker 上的其它 invoke 全部排队。
    tokio::task::spawn_blocking(move || create_backup_sync(&src, &dir, &world_owned))
        .await
        .map_err(|e| format!("备份任务失败: {e}"))?
}

fn create_backup_sync(src: &Path, dir: &Path, world: &str) -> Result<BackupInfo, String> {
    // 文件名 <world>-<unix_secs>.zip；重名避让与 `.part` 落盘都在 write_zip_atomic 里。
    let stem = format!("{}-{}", world, timestamp());
    let zip_path = write_zip_atomic(dir, &stem, |zw| write_dir_to_zip(zw, src, ""))?;
    info_from_file(&zip_path).ok_or_else(|| "读取备份信息失败".into())
}

/// 递归判断目录下是否至少有一个普通文件。
///
/// 不能只看 `extract_zip` 的返回值：它只统计**文件**条目，条目全是目录的 zip
/// 会返回 0 —— 那会把「备份是好的、只是条目都是目录」误判成空备份。
fn has_any_file(dir: &Path) -> bool {
    let Ok(rd) = std::fs::read_dir(dir) else {
        return false;
    };
    for e in rd.flatten() {
        let p = e.path();
        if p.is_dir() {
            if has_any_file(&p) {
                return true;
            }
        } else {
            return true;
        }
    }
    false
}

/// 收拾上次恢复中断留下的 `.restore-<world>-old`。
///
/// - `dest` 在：残留只是个旧副本，删掉；
/// - `dest` 不在：残留**就是**用户唯一的存档，搬回原位（绝不能删）。
fn recover_leftover(old: &Path, dest: &Path) -> Result<(), String> {
    if !old.exists() {
        return Ok(());
    }
    if dest.exists() {
        return std::fs::remove_dir_all(old).map_err(|e| format!("清理残留目录失败: {e}"));
    }
    if let Some(parent) = dest.parent() {
        std::fs::create_dir_all(parent).map_err(|e| format!("创建存档目录失败: {e}"))?;
    }
    std::fs::rename(old, dest).map_err(|e| {
        format!(
            "发现上次恢复失败遗留的存档目录 {}，但搬回 {} 失败（内容仍在原处，请手动改名）: {e}",
            old.display(),
            dest.display()
        )
    })
}

/// 恢复备份：用快照内容替换 `saves/<world>`。
///
/// 关键在**顺序**。原实现是「删掉原存档 → 建空目录 → 解压」，于是解压一旦失败
/// （zip 损坏、磁盘满、中途被杀）存档就已经被清空，而且那个「安全备份」写失败是
/// 被静默忽略的（`if let Ok(f)` + `let _ =`），用户以为有保底其实没有。现在的顺序：
///
///  0. 先处理上次恢复留下的 `.restore-old`（它可能是用户唯一的存档，见下）；
///  1. 先解压到**临时目录**，失败或为空直接中止 —— 这时原存档一个字节都没动；
///  2. 再写「恢复前快照」，**写不出来就中止**（不再静默忽略）；
///  3. 最后才替换：原存档 `rename` 到 `.restore-old`，临时目录 `rename` 就位。
///     两步 rename 都在同一父目录内、是原子的；第二步失败会把原存档 rename 回去。
pub async fn restore_backup(instance_id: &str, world: &str, filename: &str) -> Result<(), String> {
    crate::fsutil::validate_name(world)?;
    if !crate::util::is_safe_filename(world) || !crate::util::is_safe_filename(filename) {
        return Err("非法的路径参数".into());
    }
    let inst_dir = instance_dir(instance_id).await?;
    let zip_path = inst_dir.join(backups_dir(world)).join(filename);
    if !zip_path.is_file() {
        return Err("备份文件不存在".into());
    }
    let dest = inst_dir.join(world_dir(world));
    let old = inst_dir.join(format!(".restore-{world}-old"));

    // ── ⓪ 上次恢复中途失败留下的现场 ──────────────────────────────────
    // 上次「原存档 rename 到 .restore-old」之后失败、且回滚也失败时，这个目录就是
    // 用户**唯一的存档**。原实现在替换前无条件 remove_dir_all，等于把用户的世界
    // 直接删掉；而且此时 dest 不存在、步骤② 也不会做快照，彻底没退路。
    recover_leftover(&old, &dest)?;

    // ── ① 先解压到临时目录 ────────────────────────────────────────────
    let staging = inst_dir.join(format!(".restore-{world}-tmp"));
    if staging.exists() {
        std::fs::remove_dir_all(&staging).map_err(|e| format!("清理临时目录失败: {e}"))?;
    }
    std::fs::create_dir_all(&staging).map_err(|e| format!("创建临时目录失败: {e}"))?;
    let n = match crate::util::extract_zip(&zip_path, &staging, &[]) {
        Ok(n) => n,
        Err(e) => {
            let _ = std::fs::remove_dir_all(&staging);
            return Err(format!("解压备份失败（当前存档未改动）: {e}"));
        }
    };
    if n == 0 && !has_any_file(&staging) {
        let _ = std::fs::remove_dir_all(&staging);
        return Err("备份内容为空，已中止（当前存档未改动）".into());
    }

    // ── ② 恢复前快照：写不出来必须中止 ───────────────────────────────
    if dest.is_dir() {
        // 复用 create_backup_sync（同一份打包 + 重名避让 + `.part` 落盘），
        // 不能再手写一遍 zip；快照文件名和原备份撞车时也不能覆盖它。
        if let Err(e) = create_backup_sync(&dest, &inst_dir.join(backups_dir(world)), world) {
            let _ = std::fs::remove_dir_all(&staging);
            return Err(format!("写入恢复前快照失败，已中止（当前存档未改动）: {e}"));
        }
    }

    // ── ③ 原子替换 ───────────────────────────────────────────────────
    let had_dest = dest.exists();
    if had_dest {
        std::fs::rename(&dest, &old).map_err(|e| format!("移开当前存档失败: {e}"))?;
    }
    if let Err(e) = std::fs::rename(&staging, &dest) {
        // 回滚：把原存档放回原位，别让用户两头落空。
        // 回滚也可能失败（磁盘满/权限），那原存档就只剩 `.restore-old` 一份 ——
        // 这时**不能**谎报「已回滚」，必须把真实位置告诉用户。
        if had_dest {
            if let Err(rollback) = std::fs::rename(&old, &dest) {
                let _ = std::fs::remove_dir_all(&staging);
                return Err(format!(
                    "替换存档失败，且回滚也失败：原存档目前还在 {}，请手动改名回 saves/{world}（{rollback}）",
                    old.display()
                ));
            }
        }
        let _ = std::fs::remove_dir_all(&staging);
        return Err(format!("替换存档失败，已回滚到原存档: {e}"));
    }
    if had_dest {
        let _ = std::fs::remove_dir_all(&old);
    }
    Ok(())
}

/// 删除备份
pub async fn delete_backup(instance_id: &str, world: &str, filename: &str) -> Result<(), String> {
    crate::fsutil::validate_name(world)?;
    if !crate::util::is_safe_filename(world) || !crate::util::is_safe_filename(filename) {
        return Err("非法的路径参数".into());
    }
    let inst_dir = instance_dir(instance_id).await?;
    let p = inst_dir.join(backups_dir(world)).join(filename);
    if !p.is_file() {
        return Err("备份文件不存在".into());
    }
    std::fs::remove_file(&p).map_err(|e| format!("删除失败: {e}"))
}

/// 读取 zip 中的单个条目（保留，便于后续扩展）
#[allow(dead_code)]
fn read_entry(archive: &mut zip::ZipArchive<std::fs::File>, name: &str) -> Result<Vec<u8>, String> {
    let mut e = archive
        .by_name(name)
        .map_err(|e| format!("zip 内缺少 {name}: {e}"))?;
    let mut buf = Vec::new();
    Read::read_to_end(&mut e, &mut buf).map_err(|e| e.to_string())?;
    Ok(buf)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn temp_root(tag: &str) -> PathBuf {
        let nanos = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map(|d| d.as_nanos())
            .unwrap_or(0);
        let dir = std::env::temp_dir().join(format!("qookix-world-backup-{tag}-{}-{nanos}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).unwrap();
        dir
    }

    fn count_zips(dir: &Path) -> usize {
        std::fs::read_dir(dir)
            .map(|rd| {
                rd.flatten()
                    .filter(|e| e.path().extension().map(|x| x == "zip").unwrap_or(false))
                    .count()
            })
            .unwrap_or(0)
    }

    /// 同一秒内连续备份不能互相覆盖（文件名只到秒，原来第二份会把第一份覆盖掉）。
    #[test]
    fn two_backups_in_the_same_second_both_survive() {
        let root = temp_root("unique");
        let src = root.join("saves").join("world");
        std::fs::create_dir_all(&src).unwrap();
        std::fs::write(src.join("level.dat"), b"x").unwrap();
        let dir = root.join("backups").join("world");

        let a = create_backup_sync(&src, &dir, "world").unwrap();
        let b = create_backup_sync(&src, &dir, "world").unwrap();

        assert_ne!(a.filename, b.filename, "同一秒的两次备份撞名了");
        assert!(dir.join(&a.filename).is_file());
        assert!(dir.join(&b.filename).is_file());
        assert_eq!(count_zips(&dir), 2);
        let _ = std::fs::remove_dir_all(&root);
    }

    /// 打包失败不能留下一个「能列出来但解压必失败」的半截 zip。
    #[test]
    fn failed_archive_leaves_no_restorable_zip() {
        let root = temp_root("failed");
        let dir = root.join("backups");
        let err = write_zip_atomic(&dir, "world-1", |_zw| Err("boom".to_string())).unwrap_err();
        assert!(err.contains("boom"));
        assert_eq!(count_zips(&dir), 0, "失败后不该留下 .zip");
        let _ = std::fs::remove_dir_all(&root);
    }

    /// 上次恢复失败留下的 `.restore-<world>-old` 可能就是用户唯一存档：
    /// 必须搬回原位，不能像原来那样在替换前无条件删掉。
    #[test]
    fn leftover_old_is_recovered_not_deleted() {
        let root = temp_root("leftover");
        let old = root.join(".restore-world-old");
        let dest = root.join("saves").join("world");
        std::fs::create_dir_all(&old).unwrap();
        std::fs::write(old.join("level.dat"), b"precious").unwrap();

        recover_leftover(&old, &dest).unwrap();
        assert!(!old.exists(), "残留目录没搬走");
        assert_eq!(
            std::fs::read(dest.join("level.dat")).unwrap(),
            b"precious",
            "唯一存档被删掉了"
        );

        // dest 在的情况下，残留才是可清理的旧副本
        std::fs::create_dir_all(&old).unwrap();
        std::fs::write(old.join("junk"), b"x").unwrap();
        recover_leftover(&old, &dest).unwrap();
        assert!(!old.exists());
        assert!(dest.join("level.dat").is_file(), "现有存档被误删");

        let _ = std::fs::remove_dir_all(&root);
    }
}
