//! 本地 JAR 模组元数据与图标读取器。
//!
//! 覆盖格式（按优先级）：
//! 1. `fabric.mod.json`（含 `icon` 字符串或 `{ "64": "...", "128": "..." }` 尺寸映射）
//! 2. `quilt.mod.json`（标准 `quilt_loader.*` 结构，兼容旧顶层字段）
//! 3. `META-INF/neoforge.mods.toml` / `META-INF/mods.toml`（支持多行字符串、`#` 注释、`${file.jarVersion}`）
//! 4. `mcmod.info`（Forge 1.7.10–1.12.2：支持顶层数组及 `{ "modList": [...] }`）
//! 5. `litemod.json`（LiteLoader）
//! 6. `META-INF/MANIFEST.MF` 兜底（OptiFine / Tweaker 等）
//!
//! 图标提取按内容 SHA-1 前 16 位去重落盘到 `<data>/icons/mod-icons/`，避免每次列表刷新
//! 都生成新的 UUID 垃圾文件；同时校验 PNG/JPEG/WEBP 魔数。

use std::collections::HashMap;
use std::io::Read;
use std::path::Path;

use sha1::{Digest, Sha1};

use crate::util::ModJarMeta;

const MAX_META_ENTRY: u64 = 16 * 1024 * 1024;
const MAX_ICON_ENTRY: u64 = 4 * 1024 * 1024;

/// 从 JAR/ZIP 内部解析模组元数据与图标。
pub fn parse_mod_jar(path: &Path) -> Option<ModJarMeta> {
    let file = std::fs::File::open(path).ok()?;
    let mut archive = zip::ZipArchive::new(file).ok()?;
    let manifest = read_manifest(&mut archive);

    let (mut meta, icon_ref) = if let Some(m) = read_fabric_mod(&mut archive) {
        m
    } else if let Some(m) = read_quilt_mod(&mut archive) {
        m
    } else if let Some(m) = read_toml_mod(&mut archive, &manifest, "META-INF/neoforge.mods.toml") {
        m
    } else if let Some(m) = read_toml_mod(&mut archive, &manifest, "META-INF/mods.toml") {
        m
    } else if let Some(m) = read_mcmod_info(&mut archive) {
        m
    } else if let Some(m) = read_litemod(&mut archive) {
        m
    } else if let Some(m) = manifest_to_meta(&manifest) {
        (m, None)
    } else {
        return None;
    };

    meta.icon = resolve_icon(&mut archive, icon_ref.as_deref());
    Some(meta)
}

/// 读取 zip 中某个条目文本（受大小上限保护）。
fn read_entry_bytes(archive: &mut zip::ZipArchive<std::fs::File>, name: &str, limit: u64) -> Option<Vec<u8>> {
    let clean = name.trim().trim_start_matches('/').trim_start_matches("./");
    if clean.is_empty() || clean.contains("..") {
        return None;
    }
    let mut entry = archive.by_name(clean).ok()?;
    if entry.is_dir() {
        return None;
    }
    let mut buf = Vec::new();
    Read::read_to_end(&mut (&mut entry).take(limit), &mut buf).ok()?;
    Some(buf)
}

/// 识别图片格式并返回扩展名（仅放行 PNG / JPEG / WEBP）。
fn image_ext(bytes: &[u8]) -> Option<&'static str> {
    if bytes.len() >= 8 && &bytes[0..8] == b"\x89PNG\r\n\x1a\n" {
        Some("png")
    } else if bytes.len() >= 3 && &bytes[0..3] == b"\xff\xd8\xff" {
        Some("jpg")
    } else if bytes.len() >= 12 && &bytes[0..4] == b"RIFF" && &bytes[8..12] == b"WEBP" {
        Some("webp")
    } else {
        None
    }
}

/// 按内容哈希去重保存图标到 `<data>/icons/mod-icons/<sha1_16>.<ext>`。
pub(crate) fn save_icon_buf_dedup(buf: Vec<u8>) -> Option<String> {
    let ext = image_ext(&buf)?;
    let dir = Path::new(&crate::settings::data_dir_sync()?)
        .join("icons")
        .join("mod-icons");
    save_icon_buf_to_dir(&buf, ext, &dir)
}

fn save_icon_buf_to_dir(buf: &[u8], ext: &str, dir: &Path) -> Option<String> {
    let digest = Sha1::digest(buf);
    let mut hex = String::with_capacity(16);
    for b in &digest[..8] {
        use std::fmt::Write;
        let _ = write!(&mut hex, "{b:02x}");
    }
    let file_path = dir.join(format!("{hex}.{ext}"));
    if !file_path.is_file() {
        std::fs::create_dir_all(dir).ok()?;
        std::fs::write(&file_path, buf).ok()?;
    }
    Some(file_path.to_string_lossy().to_string())
}

fn resolve_icon(
    archive: &mut zip::ZipArchive<std::fs::File>,
    icon_ref: Option<&str>,
) -> Option<String> {
    if let Some(icon) = icon_ref.map(str::trim).filter(|s| !s.is_empty()) {
        if icon.starts_with("http://") || icon.starts_with("https://") {
            return Some(icon.to_string());
        }
        if let Some(bytes) = read_entry_bytes(archive, icon, MAX_ICON_ENTRY) {
            if let Some(saved) = save_icon_buf_dedup(bytes) {
                return Some(saved);
            }
        }
    }
    // 兜底：部分老模组 / 资源包只在根目录放 icon.png 或 pack.png。
    for fallback in ["icon.png", "pack.png"] {
        if let Some(bytes) = read_entry_bytes(archive, fallback, MAX_ICON_ENTRY) {
            if let Some(saved) = save_icon_buf_dedup(bytes) {
                return Some(saved);
            }
        }
    }
    None
}

fn non_empty(v: Option<&str>) -> Option<String> {
    v.map(str::trim).filter(|s| !s.is_empty()).map(str::to_string)
}

fn parse_icon_value(val: Option<&serde_json::Value>) -> Option<String> {
    match val? {
        serde_json::Value::String(s) => non_empty(Some(s)),
        serde_json::Value::Object(map) => {
            // Fabric / Quilt 允许 `{ "32": "...", "64": "...", "128": "..." }`；挑尺寸最合适（优先最大 <= 256，否则最大）。
            let mut entries: Vec<(u32, String)> = map
                .iter()
                .filter_map(|(k, v)| {
                    let size = k.parse::<u32>().ok()?;
                    let path = non_empty(v.as_str())?;
                    Some((size, path))
                })
                .collect();
            if entries.is_empty() {
                return map.values().find_map(|v| non_empty(v.as_str()));
            }
            entries.sort_by_key(|(s, _)| *s);
            entries
                .iter()
                .rev()
                .find(|(s, _)| *s <= 256)
                .or_else(|| entries.last())
                .map(|(_, p)| p.clone())
        }
        _ => None,
    }
}

fn parse_json_authors(val: Option<&serde_json::Value>) -> Option<Vec<String>> {
    let a = val?;
    let list: Vec<String> = match a {
        serde_json::Value::Array(arr) => arr
            .iter()
            .filter_map(|x| {
                x.as_str()
                    .map(str::to_string)
                    .or_else(|| x.get("name").and_then(|n| n.as_str()).map(str::to_string))
            })
            .map(|s| s.trim().to_string())
            .filter(|s| !s.is_empty())
            .collect(),
        serde_json::Value::String(s) => s
            .split(',')
            .map(|x| x.trim().to_string())
            .filter(|x| !x.is_empty())
            .collect(),
        serde_json::Value::Object(map) => map
            .keys()
            .map(|k| k.trim().to_string())
            .filter(|k| !k.is_empty())
            .collect(),
        _ => Vec::new(),
    };
    if list.is_empty() { None } else { Some(list) }
}

fn read_fabric_mod(archive: &mut zip::ZipArchive<std::fs::File>) -> Option<(ModJarMeta, Option<String>)> {
    let buf = read_entry_bytes(archive, "fabric.mod.json", MAX_META_ENTRY)?;
    let val: serde_json::Value = serde_json::from_slice(&buf).ok()?;
    let meta = ModJarMeta {
        mod_id: non_empty(val.get("id").and_then(|v| v.as_str())),
        name: non_empty(val.get("name").and_then(|v| v.as_str())),
        version: non_empty(val.get("version").and_then(|v| v.as_str())),
        authors: parse_json_authors(val.get("authors")),
        description: non_empty(val.get("description").and_then(|v| v.as_str())),
        icon: None,
    };
    if meta.mod_id.is_none() && meta.name.is_none() {
        return None;
    }
    Some((meta, parse_icon_value(val.get("icon"))))
}

fn read_quilt_mod(archive: &mut zip::ZipArchive<std::fs::File>) -> Option<(ModJarMeta, Option<String>)> {
    let buf = read_entry_bytes(archive, "quilt.mod.json", MAX_META_ENTRY)?;
    let val: serde_json::Value = serde_json::from_slice(&buf).ok()?;
    let loader = val.get("quilt_loader");
    let metadata = loader.and_then(|l| l.get("metadata"));

    let mod_id = non_empty(loader.and_then(|l| l.get("id")).and_then(|v| v.as_str()))
        .or_else(|| non_empty(val.get("id").and_then(|v| v.as_str())));
    let version = non_empty(loader.and_then(|l| l.get("version")).and_then(|v| v.as_str()))
        .or_else(|| non_empty(val.get("version").and_then(|v| v.as_str())));
    let name = non_empty(metadata.and_then(|m| m.get("name")).and_then(|v| v.as_str()))
        .or_else(|| non_empty(val.get("name").and_then(|v| v.as_str())));
    let description = non_empty(metadata.and_then(|m| m.get("description")).and_then(|v| v.as_str()))
        .or_else(|| non_empty(val.get("description").and_then(|v| v.as_str())));
    let authors = parse_json_authors(metadata.and_then(|m| m.get("contributors")))
        .or_else(|| parse_json_authors(val.get("authors")));
    let icon_ref = parse_icon_value(metadata.and_then(|m| m.get("icon")))
        .or_else(|| parse_icon_value(val.get("icon")));

    if mod_id.is_none() && name.is_none() {
        return None;
    }
    Some((
        ModJarMeta {
            mod_id,
            name,
            version,
            authors,
            description,
            icon: None,
        },
        icon_ref,
    ))
}

fn read_toml_mod(
    archive: &mut zip::ZipArchive<std::fs::File>,
    manifest: &HashMap<String, String>,
    entry_name: &str,
) -> Option<(ModJarMeta, Option<String>)> {
    let buf = read_entry_bytes(archive, entry_name, MAX_META_ENTRY)?;
    let text = String::from_utf8_lossy(&buf);
    let (mut meta, icon_ref) = parse_mods_toml(&text)?;
    if matches!(meta.version.as_deref(), Some("${file.jarVersion}")) {
        meta.version = manifest
            .get("implementation-version")
            .cloned()
            .or(None);
    }
    Some((meta, icon_ref))
}

/// 剥离 TOML 行尾 `#` 注释（忽略引号内的 `#`）。
fn strip_toml_comment(line: &str) -> &str {
    let mut in_single = false;
    let mut in_double = false;
    let mut escaped = false;
    for (i, ch) in line.char_indices() {
        if escaped {
            escaped = false;
            continue;
        }
        if in_double && ch == '\\' {
            escaped = true;
            continue;
        }
        match ch {
            '\'' if !in_double => in_single = !in_single,
            '"' if !in_single => in_double = !in_double,
            '#' if !in_single && !in_double => return &line[..i],
            _ => {}
        }
    }
    line
}

fn parse_toml_value(s: &str) -> Option<String> {
    let s = s.trim();
    if s.is_empty() {
        return None;
    }
    if s.starts_with('[') && s.ends_with(']') && s.len() >= 2 {
        let inner = &s[1..s.len() - 1];
        let items: Vec<String> = inner.split(',').filter_map(parse_toml_value).collect();
        return Some(items.join(", "));
    }
    if s.starts_with('"') && s.ends_with('"') && s.len() >= 2 {
        return Some(s[1..s.len() - 1].replace("\\\"", "\"").replace("\\n", "\n"));
    }
    if s.starts_with('\'') && s.ends_with('\'') && s.len() >= 2 {
        return Some(s[1..s.len() - 1].to_string());
    }
    Some(s.to_string())
}

fn split_authors(s: &str) -> Vec<String> {
    s.split(',')
        .map(|x| x.trim().to_string())
        .filter(|x| !x.is_empty())
        .collect()
}

/// 解析 Forge/NeoForge 的 `mods.toml`：取第一个 `[[mods]]` 块，支持多行 `'''...'''` / `"""..."""`。
pub(crate) fn parse_mods_toml(text: &str) -> Option<(ModJarMeta, Option<String>)> {
    let mut in_mods = false;
    let mut meta = ModJarMeta::default();
    let mut found_mod_id = false;
    let mut logo_file: Option<String> = None;

    let mut lines = text.lines();
    while let Some(raw_line) = lines.next() {
        let trimmed = strip_toml_comment(raw_line).trim();
        if trimmed.is_empty() {
            continue;
        }
        if trimmed.starts_with("[[") {
            in_mods = trimmed == "[[mods]]" && !found_mod_id;
            continue;
        }
        if trimmed.starts_with('[') {
            in_mods = false;
            continue;
        }
        if !in_mods {
            continue;
        }
        let Some(eq) = trimmed.find('=') else { continue };
        let key = trimmed[..eq].trim();
        let raw_val = trimmed[eq + 1..].trim();

        let value = if let Some(delim) = ["'''", "\"\"\""].into_iter().find(|d| raw_val.starts_with(d)) {
            let rest = &raw_val[delim.len()..];
            if let Some(end) = rest.find(delim) {
                rest[..end].trim().to_string()
            } else {
                let mut acc = String::new();
                if !rest.is_empty() {
                    acc.push_str(rest);
                }
                for cont in lines.by_ref() {
                    if let Some(end) = cont.find(delim) {
                        if !acc.is_empty() {
                            acc.push('\n');
                        }
                        acc.push_str(&cont[..end]);
                        break;
                    }
                    if !acc.is_empty() {
                        acc.push('\n');
                    }
                    acc.push_str(cont);
                }
                acc.trim().to_string()
            }
        } else {
            match parse_toml_value(raw_val) {
                Some(v) => v,
                None => continue,
            }
        };

        if value.is_empty() {
            continue;
        }
        match key {
            "modId" => {
                meta.mod_id = Some(value);
                found_mod_id = true;
            }
            "displayName" => meta.name = Some(value),
            "version" => meta.version = Some(value),
            "authors" => {
                let list = split_authors(&value);
                if !list.is_empty() {
                    meta.authors = Some(list);
                }
            }
            "description" => meta.description = Some(value),
            "logoFile" | "logo" => logo_file = Some(value),
            _ => {}
        }
    }

    if found_mod_id {
        Some((meta, logo_file))
    } else {
        None
    }
}

fn read_mcmod_info(archive: &mut zip::ZipArchive<std::fs::File>) -> Option<(ModJarMeta, Option<String>)> {
    let buf = read_entry_bytes(archive, "mcmod.info", MAX_META_ENTRY)?;
    let val: serde_json::Value = serde_json::from_slice(&buf).ok()?;
    let entry = match &val {
        serde_json::Value::Array(arr) => arr.first()?,
        serde_json::Value::Object(obj) => obj
            .get("modList")
            .and_then(|v| v.as_array())
            .and_then(|arr| arr.first())?,
        _ => return None,
    };
    let meta = ModJarMeta {
        mod_id: non_empty(entry.get("modid").and_then(|v| v.as_str())),
        name: non_empty(entry.get("name").and_then(|v| v.as_str())),
        version: non_empty(entry.get("version").and_then(|v| v.as_str())),
        authors: parse_json_authors(entry.get("authorList"))
            .or_else(|| parse_json_authors(entry.get("authors"))),
        description: non_empty(entry.get("description").and_then(|v| v.as_str())),
        icon: None,
    };
    if meta.mod_id.is_none() && meta.name.is_none() {
        return None;
    }
    let icon_ref = non_empty(entry.get("logoFile").and_then(|v| v.as_str()));
    Some((meta, icon_ref))
}

fn read_litemod(archive: &mut zip::ZipArchive<std::fs::File>) -> Option<(ModJarMeta, Option<String>)> {
    let buf = read_entry_bytes(archive, "litemod.json", MAX_META_ENTRY)?;
    let val: serde_json::Value = serde_json::from_slice(&buf).ok()?;
    let name = non_empty(val.get("name").and_then(|v| v.as_str()))?;
    let authors = parse_json_authors(val.get("author"))
        .or_else(|| parse_json_authors(val.get("authors")));
    let meta = ModJarMeta {
        mod_id: Some(name.to_lowercase().replace(' ', "_")),
        name: Some(name),
        version: non_empty(val.get("version").and_then(|v| v.as_str()))
            .or_else(|| non_empty(val.get("revision").and_then(|v| v.as_str()))),
        authors,
        description: non_empty(val.get("description").and_then(|v| v.as_str())),
        icon: None,
    };
    Some((meta, None))
}

/// 解析 `META-INF/MANIFEST.MF`（处理续行与大小写不敏感键名）。
fn read_manifest(archive: &mut zip::ZipArchive<std::fs::File>) -> HashMap<String, String> {
    let mut map = HashMap::new();
    let Some(buf) = read_entry_bytes(archive, "META-INF/MANIFEST.MF", 256 * 1024) else {
        return map;
    };
    let text = String::from_utf8_lossy(&buf);
    let mut last_key: Option<String> = None;
    for raw in text.lines() {
        let line = raw.trim_end_matches('\r');
        if let Some(cont) = line.strip_prefix(' ') {
            if let Some(k) = &last_key {
                if let Some(v) = map.get_mut(k) {
                    v.push_str(cont);
                }
            }
            continue;
        }
        if let Some((k, v)) = line.split_once(':') {
            let key = k.trim().to_ascii_lowercase();
            let val = v.trim().to_string();
            if !key.is_empty() && !val.is_empty() {
                map.insert(key.clone(), val);
                last_key = Some(key);
            }
        }
    }
    map
}

fn manifest_to_meta(manifest: &HashMap<String, String>) -> Option<ModJarMeta> {
    let name = manifest
        .get("implementation-title")
        .or_else(|| manifest.get("specification-title"))
        .cloned()?;
    let version = manifest
        .get("implementation-version")
        .or_else(|| manifest.get("specification-version"))
        .cloned();
    let authors = manifest
        .get("implementation-vendor")
        .map(|v| split_authors(v))
        .filter(|v| !v.is_empty());
    Some(ModJarMeta {
        mod_id: None,
        name: Some(name),
        version,
        authors,
        description: None,
        icon: None,
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write;
    use tempfile::NamedTempFile;

    fn make_jar(entries: &[(&str, &[u8])]) -> NamedTempFile {
        let tmp = NamedTempFile::new().unwrap();
        {
            let mut zip = zip::ZipWriter::new(tmp.reopen().unwrap());
            let opts = zip::write::FileOptions::default();
            for (name, data) in entries {
                zip.start_file(*name, opts).unwrap();
                zip.write_all(data).unwrap();
            }
            zip.finish().unwrap();
        }
        tmp
    }

    #[test]
    fn parses_quilt_mod_json_nested_schema() {
        let json = br#"{
            "schema_version": 1,
            "quilt_loader": {
                "id": "sodium_q",
                "version": "0.5.8",
                "metadata": {
                    "name": "Sodium Quilt",
                    "description": "Fast renderer",
                    "contributors": { "jellysquid3": "Owner", "Alice": "Maintainer" },
                    "icon": { "64": "assets/s/64.png", "128": "assets/s/128.png" }
                }
            }
        }"#;
        let jar = make_jar(&[("quilt.mod.json", json)]);
        let meta = parse_mod_jar(jar.path()).unwrap();
        assert_eq!(meta.mod_id.as_deref(), Some("sodium_q"));
        assert_eq!(meta.name.as_deref(), Some("Sodium Quilt"));
        assert_eq!(meta.version.as_deref(), Some("0.5.8"));
        assert_eq!(meta.description.as_deref(), Some("Fast renderer"));
        assert!(meta.authors.as_ref().unwrap().iter().any(|a| a == "jellysquid3"));
    }

    #[test]
    fn parses_fabric_icon_map() {
        let val: serde_json::Value = serde_json::from_str(
            r#"{"32":"a.png","128":"b.png","512":"c.png"}"#,
        )
        .unwrap();
        assert_eq!(parse_icon_value(Some(&val)).as_deref(), Some("b.png"));
    }

    #[test]
    fn parses_mods_toml_multiline_and_jar_version() {
        let toml = br#"
modLoader="javafml" # inline comment
[[mods]]
modId="examplemod"
version="${file.jarVersion}"
displayName="Example Mod" # with # comment
authors="Dev A, Dev B"
description='''
Line one
Line two
'''
"#;
        let mf = b"Manifest-Version: 1.0\r\nImplementation-Version: 2.3.4\r\n";
        let jar = make_jar(&[("META-INF/mods.toml", toml), ("META-INF/MANIFEST.MF", mf)]);
        let meta = parse_mod_jar(jar.path()).unwrap();
        assert_eq!(meta.mod_id.as_deref(), Some("examplemod"));
        assert_eq!(meta.version.as_deref(), Some("2.3.4"));
        assert_eq!(meta.name.as_deref(), Some("Example Mod"));
        assert_eq!(meta.description.as_deref(), Some("Line one\nLine two"));
        assert_eq!(meta.authors.unwrap(), vec!["Dev A", "Dev B"]);
    }

    #[test]
    fn parses_mcmod_info_array_and_wrapper() {
        let arr = br#"[{"modid":"jei","name":"Just Enough Items","version":"4.16.1","authorList":["mezz"],"description":"View recipes"}]"#;
        let jar = make_jar(&[("mcmod.info", arr)]);
        let meta = parse_mod_jar(jar.path()).unwrap();
        assert_eq!(meta.mod_id.as_deref(), Some("jei"));
        assert_eq!(meta.name.as_deref(), Some("Just Enough Items"));
        assert_eq!(meta.authors.unwrap(), vec!["mezz"]);

        let wrapped = br#"{"modList":[{"modid":"botania","name":"Botania","version":"r1.10"}]}"#;
        let jar2 = make_jar(&[("mcmod.info", wrapped)]);
        let meta2 = parse_mod_jar(jar2.path()).unwrap();
        assert_eq!(meta2.mod_id.as_deref(), Some("botania"));
        assert_eq!(meta2.name.as_deref(), Some("Botania"));
    }

    #[test]
    fn parses_litemod_and_manifest_fallback() {
        let lite = br#"{"name":"VoxelMap","version":"1.7.0","author":"MamiyaOtaru","description":"Minimap"}"#;
        let jar = make_jar(&[("litemod.json", lite)]);
        let meta = parse_mod_jar(jar.path()).unwrap();
        assert_eq!(meta.name.as_deref(), Some("VoxelMap"));
        assert_eq!(meta.version.as_deref(), Some("1.7.0"));

        let mf = b"Manifest-Version: 1.0\nImplementation-Title: OptiFine\nImplementation-Version: HD_U_I5\nImplementation-Vendor: sp614x\n";
        let jar2 = make_jar(&[("META-INF/MANIFEST.MF", mf)]);
        let meta2 = parse_mod_jar(jar2.path()).unwrap();
        assert_eq!(meta2.name.as_deref(), Some("OptiFine"));
        assert_eq!(meta2.version.as_deref(), Some("HD_U_I5"));
        assert_eq!(meta2.authors.unwrap(), vec!["sp614x"]);
    }

    #[test]
    fn saves_icon_deduplicated_by_hash() {
        let dir = tempfile::tempdir().unwrap();
        let png = b"\x89PNG\r\n\x1a\nfake_png_bytes";
        assert_eq!(image_ext(png), Some("png"));
        let p1 = save_icon_buf_to_dir(png, "png", dir.path()).unwrap();
        let p2 = save_icon_buf_to_dir(png, "png", dir.path()).unwrap();
        assert_eq!(p1, p2);
        assert_eq!(std::fs::read_dir(dir.path()).unwrap().count(), 1);
    }
}
