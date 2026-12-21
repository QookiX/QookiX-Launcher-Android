//! 扫描并导入已有 `.minecraft/versions/`（兼容 FCL / PCL / HMCL 目录结构）。
//!
//! 不会复制或删除用户的存档与模组，只把版本 JSON（及 jar）同步到 `<data_dir>/versions/<id>/`
//! 并在 `instances_root()/<uuid>/` 生成对应的 `instance.json`。

use std::path::{Path, PathBuf};

use chrono::Utc;
use serde::{Deserialize, Serialize};
use serde_json::Value;
use uuid::Uuid;

use crate::models::{Loader, MinecraftProfile};

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct DetectedMcVersion {
    pub name: String,
    pub version_dir: String,
    pub mc_version: String,
    pub loader: String,
    pub loader_version: Option<String>,
    pub has_jar: bool,
    pub has_mods: bool,
    pub has_saves: bool,
}

fn find_versions_dir(root: &Path) -> Option<PathBuf> {
    let candidates = [
        root.join(".minecraft").join("versions"),
        root.join("versions"),
        root.to_path_buf(),
    ];
    for c in candidates {
        if c.is_dir() && c.file_name().and_then(|n| n.to_str()) == Some("versions") {
            return Some(c);
        }
    }
    None
}

fn detect_loader(json: &Value, id: &str) -> (String, Option<String>) {
    let lower_id = id.to_ascii_lowercase();
    if let Some(libs) = json.get("libraries").and_then(|v| v.as_array()) {
        for lib in libs {
            let name = lib.get("name").and_then(|v| v.as_str()).unwrap_or("");
            if let Some(ver) = name.strip_prefix("net.fabricmc:fabric-loader:") {
                return ("fabric".into(), Some(ver.into()));
            }
            if let Some(ver) = name.strip_prefix("org.quiltmc:quilt-loader:") {
                return ("quilt".into(), Some(ver.into()));
            }
            if let Some(ver) = name.strip_prefix("net.neoforged:neoforge:") {
                return ("neoforge".into(), Some(ver.into()));
            }
            if let Some(ver) = name.strip_prefix("net.minecraftforge:forge:") {
                return ("forge".into(), Some(ver.into()));
            }
        }
    }
    for (needle, loader) in [
        ("neoforge", "neoforge"),
        ("fabric", "fabric"),
        ("quilt", "quilt"),
        ("forge", "forge"),
    ] {
        if lower_id.contains(needle) {
            return (loader.into(), None);
        }
    }
    ("vanilla".into(), None)
}

pub fn scan_versions(root: &str) -> Result<Vec<DetectedMcVersion>, String> {
    let trimmed = root.trim();
    if trimmed.is_empty() {
        return Ok(Vec::new());
    }
    let Some(versions_dir) = find_versions_dir(Path::new(trimmed)) else {
        return Ok(Vec::new());
    };
    let entries = std::fs::read_dir(&versions_dir)
        .map_err(|e| format!("无法读取目录 {}：{e}", versions_dir.display()))?;
    let mc_root = versions_dir.parent().unwrap_or(&versions_dir);

    let mut out = Vec::new();
    for entry in entries.flatten() {
        let dir = entry.path();
        if !dir.is_dir() {
            continue;
        }
        let Some(name) = dir.file_name().and_then(|n| n.to_str()).map(str::to_string) else {
            continue;
        };
        let json_path = dir.join(format!("{name}.json"));
        if !json_path.is_file() {
            continue;
        }
        let Ok(text) = std::fs::read_to_string(&json_path) else {
            continue;
        };
        let Ok(json) = serde_json::from_str::<Value>(&text) else {
            continue;
        };
        let id = json.get("id").and_then(|v| v.as_str()).unwrap_or(&name);
        let mc_version = json
            .get("inheritsFrom")
            .and_then(|v| v.as_str())
            .filter(|s| !s.trim().is_empty())
            .unwrap_or(id)
            .to_string();
        let (loader, loader_version) = detect_loader(&json, id);
        let has_jar = dir.join(format!("{name}.jar")).is_file()
            || versions_dir
                .join(&mc_version)
                .join(format!("{mc_version}.jar"))
                .is_file();
        let has_mods = dir.join("mods").is_dir() || mc_root.join("mods").is_dir();
        let has_saves = dir.join("saves").is_dir() || mc_root.join("saves").is_dir();
        out.push(DetectedMcVersion {
            name: name.clone(),
            version_dir: dir.to_string_lossy().to_string(),
            mc_version,
            loader,
            loader_version,
            has_jar,
            has_mods,
            has_saves,
        });
    }
    out.sort_by(|a, b| a.name.cmp(&b.name));
    Ok(out)
}

pub async fn import_version(version_dir: &str) -> Result<MinecraftProfile, String> {
    let dir = Path::new(version_dir.trim());
    if !dir.is_dir() {
        return Err("版本目录不存在".into());
    }
    let name = dir
        .file_name()
        .and_then(|n| n.to_str())
        .ok_or("无效的版本目录名")?
        .to_string();
    let src_json = dir.join(format!("{name}.json"));
    if !src_json.is_file() {
        return Err(format!("找不到版本描述文件：{name}.json"));
    }
    let text = std::fs::read_to_string(&src_json).map_err(|e| format!("读取版本 JSON 失败：{e}"))?;
    let json: Value = serde_json::from_str(&text).map_err(|e| format!("解析版本 JSON 失败：{e}"))?;

    let id = json.get("id").and_then(|v| v.as_str()).unwrap_or(&name);
    let mc_version = json
        .get("inheritsFrom")
        .and_then(|v| v.as_str())
        .filter(|s| !s.trim().is_empty())
        .unwrap_or(id)
        .to_string();
    let (loader_str, loader_version) = detect_loader(&json, id);

    // 把版本 JSON（和 jar 若存在）同步进启动器 versions/<mc_version>/
    let data_dir = crate::settings::get_data_dir().await.map_err(|e| e.to_string())?;
    let dst_ver_dir = Path::new(&data_dir).join("versions").join(&mc_version);
    let _ = std::fs::create_dir_all(&dst_ver_dir);
    let dst_json = dst_ver_dir.join(format!("{mc_version}.json"));
    if !dst_json.is_file() {
        let _ = std::fs::copy(&src_json, &dst_json);
    }
    let src_jar = dir.join(format!("{name}.jar"));
    let dst_jar = dst_ver_dir.join(format!("{mc_version}.jar"));
    if src_jar.is_file() && !dst_jar.is_file() {
        let _ = std::fs::copy(&src_jar, &dst_jar);
    }

    // 隔离目录（版本目录内有 saves/mods）直接指向它；否则指向外层 .minecraft 目录
    let mc_root = dir
        .parent()
        .and_then(|p| p.parent())
        .filter(|p| p.is_dir())
        .unwrap_or(dir);
    let isolated = dir.join("saves").is_dir() || dir.join("mods").is_dir();
    let target_game_dir = if isolated { dir } else { mc_root };

    let instances_root = crate::settings::instances_root().await.map_err(|e| e.to_string())?;
    let instance_id = Uuid::new_v4().to_string();
    let inst_dir = instances_root.join(&instance_id);
    std::fs::create_dir_all(&inst_dir).map_err(|e| format!("创建实例目录失败：{e}"))?;

    let profile = MinecraftProfile {
        id: instance_id,
        name,
        mc_version,
        loader: match loader_str.as_str() {
            "fabric" => Loader::Fabric,
            "quilt" => Loader::Quilt,
            "forge" => Loader::Forge,
            "neoforge" => Loader::NeoForge,
            "optifine" => Loader::OptiFine,
            _ => Loader::Vanilla,
        },
        loader_version,
        alias: None,
        created: Utc::now().timestamp(),
        last_played: None,
        total_play_time: 0,
        game_dir: target_game_dir.to_string_lossy().to_string(),
        java_dir: String::new(),
        java_args: None,
        game_args: None,
        resolution: Some((854, 480)),
        max_memory_mb: None,
        memory_mode: None,
        account_id: None,
        icon: None,
        mods: Vec::new(),
        resource_packs: Vec::new(),
        shaders: Vec::new(),
        group: None,
        is_symlink: Some(true),
        source_path: Some(version_dir.trim().to_string()),
        installed: true,
        renderer: None,
        check_files_on_launch: Some(true),
    };
    let content = serde_json::to_string_pretty(&profile).map_err(|e| e.to_string())?;
    crate::fsutil::write_text_atomic(&inst_dir.join("instance.json"), &content)
        .map_err(|e| e.to_string())?;
    crate::app_state::mark_dirty("instances");
    Ok(profile)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn detects_loader_from_libraries() {
        let j = serde_json::json!({
            "id": "1.20.1-Fabric",
            "inheritsFrom": "1.20.1",
            "libraries": [{ "name": "net.fabricmc:fabric-loader:0.16.9" }]
        });
        assert_eq!(detect_loader(&j, "1.20.1-Fabric"), ("fabric".into(), Some("0.16.9".into())));
    }
}
