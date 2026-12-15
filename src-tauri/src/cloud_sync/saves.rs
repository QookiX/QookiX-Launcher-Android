//! 世界存档打包与恢复（适配 Android zip 0.6 与数据目录）。

use super::store::{self, WorldLink};
use sha2::{Digest, Sha256};
use std::io::{Read, Write};
use std::path::{Component, Path, PathBuf};

pub const MAX_ASSET_BYTES: u64 = 2 * 1024 * 1024 * 1024;
const PART_TARGET_BYTES: u64 = 1900 * 1024 * 1024;

pub struct TempWorkDir {
    path: PathBuf,
}

impl TempWorkDir {
    pub fn new(data_dir: &str) -> Result<Self, String> {
        let base = PathBuf::from(data_dir).join("cloud_sync").join("tmp");
        std::fs::create_dir_all(&base).map_err(|e| format!("创建临时目录失败: {e}"))?;
        let dir = base.join(format!("snap-{}", uuid::Uuid::new_v4().simple()));
        std::fs::create_dir_all(&dir).map_err(|e| format!("创建快照暂存目录失败: {e}"))?;
        Ok(Self { path: dir })
    }

    pub fn path(&self) -> &Path {
        &self.path
    }
}

impl Drop for TempWorkDir {
    fn drop(&mut self) {
        let _ = std::fs::remove_dir_all(&self.path);
    }
}

fn is_excluded(name: &str) -> bool {
    matches!(name, "session.lock")
}

pub fn world_link(
    data_dir: &str,
    expected: &store::CloudState,
    instance_id: &str,
    world: &str,
) -> Result<WorldLink, String> {
    store::edit(data_dir, |cs| {
        cs.check_session(expected)?;
        if let Some(link) = cs
            .worlds
            .iter()
            .find(|w| w.instance_id == instance_id && w.world_dir == world)
        {
            return Ok(link.clone());
        }
        let link = WorldLink {
            instance_id: instance_id.to_string(),
            world_dir: world.to_string(),
            world_id: uuid::Uuid::new_v4().simple().to_string(),
            auto_sync: false,
        };
        cs.worlds.push(link.clone());
        Ok(link)
    })
}

pub fn set_auto_sync(
    data_dir: &str,
    instance_id: &str,
    world: &str,
    enabled: bool,
) -> Result<(), String> {
    store::edit(data_dir, |cs| {
        if let Some(link) = cs
            .worlds
            .iter_mut()
            .find(|w| w.instance_id == instance_id && w.world_dir == world)
        {
            link.auto_sync = enabled;
        } else {
            cs.worlds.push(WorldLink {
                instance_id: instance_id.to_string(),
                world_dir: world.to_string(),
                world_id: uuid::Uuid::new_v4().simple().to_string(),
                auto_sync: enabled,
            });
        }
        Ok(())
    })
}

pub struct PackedPart {
    pub path: PathBuf,
    pub asset_name: String,
    pub size: u64,
}

pub struct PackedWorld {
    pub parts: Vec<PackedPart>,
    pub size: u64,
    _temp: TempWorkDir,
}

fn collect_files(
    dir: &Path,
    prefix: &str,
    out: &mut Vec<(PathBuf, String, u64)>,
) -> Result<(), String> {
    let rd = std::fs::read_dir(dir).map_err(|e| format!("读取世界目录失败: {e}"))?;
    for entry in rd.flatten() {
        let name = entry.file_name().to_string_lossy().to_string();
        if is_excluded(&name) {
            continue;
        }
        let path = entry.path();
        let Ok(ft) = entry.file_type() else { continue };
        if ft.is_symlink() {
            continue;
        }
        let rel = if prefix.is_empty() {
            name
        } else {
            format!("{prefix}/{name}")
        };
        if ft.is_dir() {
            collect_files(&path, &rel, out)?;
        } else if ft.is_file() {
            let sz = entry.metadata().map(|m| m.len()).unwrap_or(0);
            out.push((path, rel, sz));
        }
    }
    Ok(())
}

pub fn pack_world(
    data_dir: &str,
    inst_dir: &Path,
    instance_id: &str,
    world: &str,
    progress: &(dyn Fn(u64, u64) + Send + Sync),
) -> Result<PackedWorld, String> {
    crate::fsutil::validate_id(instance_id, "实例")?;
    crate::fsutil::validate_name(world)?;
    let src = inst_dir.join("saves").join(world);
    if !src.is_dir() {
        return Err(format!("世界目录不存在: {}", src.display()));
    }
    let tmp_dir = TempWorkDir::new(data_dir)?;

    let mut files: Vec<(PathBuf, String, u64)> = Vec::new();
    collect_files(&src, "", &mut files)?;
    if files.is_empty() {
        return Err("世界存档没有可上传的内容".into());
    }
    let total = files
        .iter()
        .try_fold(0u64, |acc, f| acc.checked_add(f.2))
        .ok_or("世界存档大小超出限制")?;
    files.sort_by(|a, b| b.2.cmp(&a.2));

    if let Some((p, _, sz)) = files.iter().find(|(_, _, s)| *s > MAX_ASSET_BYTES) {
        return Err(format!(
            "存档内单文件 {}（{} MB）超过 GitHub 2GB 上限，无法上传",
            p.display(),
            *sz / (1024 * 1024)
        ));
    }

    let need_parts = if total > MAX_ASSET_BYTES {
        (total / PART_TARGET_BYTES + 1).max(2) as usize
    } else {
        1
    };
    let mut parts: Vec<(Vec<(PathBuf, String, u64)>, u64)> = vec![(Vec::new(), 0u64); need_parts];
    for f in &files {
        let placed = parts
            .iter_mut()
            .find(|(_, sz)| *sz + f.2 <= PART_TARGET_BYTES)
            .map(|(list, sz)| {
                list.push(f.clone());
                *sz += f.2;
            })
            .is_some();
        if !placed {
            parts.push((vec![f.clone()], f.2));
        }
    }

    let mut out = Vec::new();
    let mut done = 0u64;
    let total_parts = parts.iter().filter(|(l, _)| !l.is_empty()).count();
    let mut part_idx = 0usize;
    for (list, _) in parts {
        if list.is_empty() {
            continue;
        }
        part_idx += 1;
        let asset_name = if total_parts > 1 {
            format!("save-part{part_idx}.zip")
        } else {
            "save.zip".to_string()
        };
        let zip_path = tmp_dir.path().join(&asset_name);
        let file = std::fs::File::create(&zip_path).map_err(|e| format!("创建压缩包失败: {e}"))?;
        let mut zw = zip::ZipWriter::new(file);
        for (abs, rel, sz) in list {
            let mut f = std::fs::File::open(&abs)
                .map_err(|e| format!("打开 {} 失败: {e}", abs.display()))?;
            let opts = zip::write::FileOptions::default()
                .compression_method(zip::CompressionMethod::Stored);
            zw.start_file(rel.clone(), opts)
                .map_err(|e| format!("写入 zip 条目 {rel} 失败: {e}"))?;
            std::io::copy(&mut f, &mut zw).map_err(|e| format!("写入 {rel} 内容失败: {e}"))?;
            done += sz;
            progress(done.min(total), total);
        }
        zw.finish().map_err(|e| format!("完成压缩失败: {e}"))?;
        let size = std::fs::metadata(&zip_path).map_err(|e| e.to_string())?.len();
        if size > MAX_ASSET_BYTES {
            return Err("压缩分卷超过附件大小限制".into());
        }
        out.push(PackedPart {
            path: zip_path,
            asset_name,
            size,
        });
    }

    let size = out.iter().map(|p| p.size).sum();
    Ok(PackedWorld {
        parts: out,
        size,
        _temp: tmp_dir,
    })
}

pub fn sha256_file(path: &Path) -> Result<String, String> {
    let mut file = std::fs::File::open(path).map_err(|e| format!("打开文件失败: {e}"))?;
    let mut hasher = Sha256::new();
    let mut buf = [0u8; 64 * 1024];
    loop {
        let n = file.read(&mut buf).map_err(|e| format!("读取文件失败: {e}"))?;
        if n == 0 {
            break;
        }
        hasher.update(&buf[..n]);
    }
    Ok(format!("{:x}", hasher.finalize()))
}

fn safe_rel_path(name: &str) -> Result<PathBuf, String> {
    let p = Path::new(name);
    let mut out = PathBuf::new();
    for c in p.components() {
        match c {
            Component::Normal(seg) => out.push(seg),
            Component::CurDir => {}
            _ => return Err(format!("压缩包包含非法路径: {name}")),
        }
    }
    if out.as_os_str().is_empty() {
        return Err("压缩包包含空路径".into());
    }
    Ok(out)
}

/// 恢复世界：先自动备份本地现有目录（若存在），再将所有分卷解压到 `saves/<world>`。
pub fn restore_world_parts(
    inst_dir: &Path,
    world: &str,
    zip_paths: &[PathBuf],
) -> Result<Option<String>, String> {
    crate::fsutil::validate_name(world)?;
    let saves_dir = inst_dir.join("saves");
    std::fs::create_dir_all(&saves_dir).map_err(|e| format!("创建 saves 目录失败: {e}"))?;
    let target = saves_dir.join(world);

    let backup_name = if target.exists() {
        let ts = chrono::Utc::now().format("%Y%m%d-%H%M%S");
        let bname = format!("{world}-backup-{ts}");
        let backup = saves_dir.join(&bname);
        std::fs::rename(&target, &backup).map_err(|e| format!("备份现有世界失败: {e}"))?;
        Some(bname)
    } else {
        None
    };

    if let Err(err) = unpack_parts(&target, zip_paths) {
        // 恢复失败时尽力回滚
        let _ = std::fs::remove_dir_all(&target);
        if let Some(ref bname) = backup_name {
            let _ = std::fs::rename(saves_dir.join(bname), &target);
        }
        return Err(err);
    }

    Ok(backup_name)
}

fn unpack_parts(target: &Path, zip_paths: &[PathBuf]) -> Result<(), String> {
    std::fs::create_dir_all(target).map_err(|e| format!("创建世界目录失败: {e}"))?;
    // 与其他解压入口同口径：按条目数/单文件/总量限额，防 zip 炸弹写满手机存储。
    let mut budget = crate::zip_guard::ZipBudget::new();
    for zp in zip_paths {
        let f = std::fs::File::open(zp).map_err(|e| format!("打开快照分卷失败: {e}"))?;
        let mut archive = zip::ZipArchive::new(f).map_err(|e| format!("损坏的快照压缩包: {e}"))?;
        for i in 0..archive.len() {
            let mut entry = archive.by_index(i).map_err(|e| format!("读取压缩条目失败: {e}"))?;
            let name = entry.name().to_string();
            let rel = safe_rel_path(&name)?;
            budget.admit(&name, entry.size())?;
            let dest = target.join(rel);
            if entry.is_dir() {
                std::fs::create_dir_all(&dest).map_err(|e| format!("创建目录失败: {e}"))?;
                continue;
            }
            if let Some(parent) = dest.parent() {
                std::fs::create_dir_all(parent).map_err(|e| format!("创建父目录失败: {e}"))?;
            }
            let mut out = std::fs::File::create(&dest).map_err(|e| format!("创建文件失败: {e}"))?;
            budget.copy_entry(&mut entry, &mut out)
                .map_err(|e| format!("解压文件失败（{name}）: {e}"))?;
            out.flush().map_err(|e| format!("写入磁盘失败: {e}"))?;
        }
    }
    Ok(())
}
