//! 从本地 MC 客户端 jar 提取投影预览用的材质资源（安卓版）。
//!
//! 与桌面端 `commands/schematic_resources.rs` 的关系：
//!   · 版本发现、PNG 解码、图集打包与平台无关，直接沿用那套实现；
//!   · 输出不同 —— 桌面端产出完整的 blockstates / models 索引交给 deepslate
//!     重建几何；手机端没有 JS 运行时、也不做非立方体建模，所以只产出一份
//!     `block-faces.json`：方块名 → 顶/底/侧三张纹理 + 是否整方块。
//!     体积从几十 MB 的模型 JSON 降到几百 KB，Kotlin 直接读文件即可。
//!
//! 缓存：`<data_dir>/schematic-resources/<版本>/`，同一版本的所有实例共用。
//! 提取一次几十秒（解 zip + 解码几千张 PNG），之后只读缓存。

use std::collections::BTreeMap;
use std::fs::File;
use std::io::{BufReader, BufWriter, Cursor, Read};
use std::path::{Path, PathBuf};

use serde::Serialize;
use serde_json::Value;
use zip::ZipArchive;

/// 缓存格式版本：改动提取逻辑 / 图集布局 / 面映射规则时递增，旧缓存自动作废。
const RESOURCE_CACHE_VERSION: &str = "a2-block-names";

/// 提取结果的路径集合（Kotlin 侧直接读这些文件）。
#[derive(Clone, Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct ResourcePaths {
    pub version: String,
    pub root: String,
    pub atlas: String,
    pub layout: String,
    pub faces: String,
    /// 方块中文名（从客户端语言文件取；没有就是空表）
    pub names: String,
}

struct TextureEntry {
    key: String,
    width: u32,
    height: u32,
    data: Vec<u8>,
}

/// 一个方块的三面纹理（归一化后的贴图键，如 `block/stone`）。
#[derive(Clone, Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct FaceEntry {
    pub up: String,
    pub down: String,
    pub side: String,
    /// 是否整方块（可用三个面近似）。楼梯/台阶/植物等为 false，前端回退纯色。
    pub cube: bool,
}

// ---------------------------------------------------------------------------
// 对外入口
// ---------------------------------------------------------------------------

/// 确保 `<data_dir>/schematic-resources/<版本>/` 有可用资源，返回路径。
pub async fn ensure(data_dir: &str) -> Result<ResourcePaths, String> {
    let data = PathBuf::from(data_dir);
    let dir = data.clone();
    let (version, cache) = tokio::task::spawn_blocking(move || extract(&dir))
        .await
        .map_err(|e| format!("资源提取任务失败: {e}"))??;
    Ok(ResourcePaths {
        version,
        root: cache.to_string_lossy().to_string(),
        atlas: cache.join("texture-atlas.png").to_string_lossy().to_string(),
        layout: cache.join("texture-layout.json").to_string_lossy().to_string(),
        faces: cache.join("block-faces.json").to_string_lossy().to_string(),
        names: cache.join("block-names.json").to_string_lossy().to_string(),
    })
}

fn extract(data_dir: &Path) -> Result<(String, PathBuf), String> {
    let versions_dir = data_dir.join("versions");
    let (version, jar_path) = find_latest_version(&versions_dir)?;
    let cache_dir = data_dir.join("schematic-resources").join(&version);

    if is_cache_complete(&cache_dir) {
        return Ok((version, cache_dir));
    }
    if cache_dir.exists() {
        std::fs::remove_dir_all(&cache_dir).map_err(|e| format!("清空旧缓存失败: {e}"))?;
    }
    extract_from_jar(&jar_path, &cache_dir)?;
    Ok((version, cache_dir))
}

// ---------------------------------------------------------------------------
// 版本发现（与桌面端一致：跳过整合包哈希、跳过 1.13 之前的旧资源格式）
// ---------------------------------------------------------------------------

fn parse_version_id(id: &str) -> Vec<u32> {
    id.split('.')
        .filter_map(|s| s.split(|c: char| !c.is_ascii_digit()).next())
        .filter_map(|s| s.parse::<u32>().ok())
        .collect()
}

fn looks_like_mc_version(s: &str) -> bool {
    let core = s.split('-').next().unwrap_or(s);
    core.contains('.') && core.chars().all(|c| c.is_ascii_digit() || c == '.') && core != "."
}

fn jar_version_id(jar_path: &Path) -> Option<String> {
    let file = File::open(jar_path).ok()?;
    let mut archive = ZipArchive::new(BufReader::new(file)).ok()?;
    let mut entry = archive.by_name("version.json").ok()?;
    let mut buf = String::new();
    entry.read_to_string(&mut buf).ok()?;
    let v: Value = serde_json::from_str(&buf).ok()?;
    let id = v.get("id").and_then(|x| x.as_str())?;
    let core = id.split('-').next().unwrap_or(id);
    looks_like_mc_version(core).then(|| core.to_string())
}

fn find_latest_version(versions_dir: &Path) -> Result<(String, PathBuf), String> {
    let entries = std::fs::read_dir(versions_dir)
        .map_err(|e| format!("读取版本目录失败（游戏文件还没下载？）: {e}"))?;
    // 排序键：(是否经典 1.x, 版本号)。新年份版本（26.x）让位给 1.x，
    // 因为材质是按经典版本整理的；只有没装 1.x 时才用年份版本。
    let mut best: Option<((u8, Vec<u32>), String, PathBuf)> = None;
    let mut legacy_only = false;

    for entry in entries.flatten() {
        let dir = entry.path();
        let name = entry.file_name().to_string_lossy().to_string();
        let jar_path = dir.join(format!("{name}.jar"));
        if !jar_path.is_file() {
            continue;
        }

        let mut version = None;
        if let Ok(content) = std::fs::read_to_string(dir.join(format!("{name}.json"))) {
            if let Ok(v) = serde_json::from_str::<Value>(&content) {
                version = v
                    .get("inheritsFrom")
                    .and_then(|x| x.as_str())
                    .or_else(|| v.get("id").and_then(|x| x.as_str()))
                    .filter(|s| looks_like_mc_version(s))
                    .map(|s| s.to_string());
            }
        }
        let Some(version) = version.or_else(|| jar_version_id(&jar_path)) else {
            continue;
        };
        let key = parse_version_id(&version);
        if key.is_empty() {
            continue;
        }
        if key < vec![1, 13] {
            legacy_only = true;
            continue;
        }
        let rank = (u8::from(key.first() == Some(&1)), key);
        if best.as_ref().is_none_or(|(bk, _, _)| rank > *bk) {
            best = Some((rank, version, jar_path));
        }
    }

    match best {
        Some((_, version, jar)) => Ok((version, jar)),
        None if legacy_only => Err(
            "投影预览的材质需要 1.13 及以上的客户端资源，当前只有更旧的版本".into(),
        ),
        None => Err("没找到可用的 MC 版本（需要 1.13+，且游戏文件已下载）".into()),
    }
}

// ---------------------------------------------------------------------------
// 缓存校验
// ---------------------------------------------------------------------------

fn is_cache_complete(cache_dir: &Path) -> bool {
    match std::fs::read_to_string(cache_dir.join("cache-version.txt")) {
        Ok(v) if v.trim() == RESOURCE_CACHE_VERSION => {}
        _ => return false,
    }
    let files: &[(&str, u64)] = &[
        ("texture-atlas.png", 10_000),
        ("texture-layout.json", 1_000),
        ("block-faces.json", 100),
        ("block-names.json", 10),
        ("_debug.json", 10),
    ];
    files.iter().all(|(f, min)| {
        std::fs::metadata(cache_dir.join(f))
            .map(|m| m.len() >= *min)
            .unwrap_or(false)
    })
}

// ---------------------------------------------------------------------------
// 提取
// ---------------------------------------------------------------------------

fn extract_from_jar(jar_path: &Path, cache_dir: &Path) -> Result<(), String> {
    let file = File::open(jar_path).map_err(|e| format!("打开 jar 失败: {e}"))?;
    let mut archive =
        ZipArchive::new(BufReader::new(file)).map_err(|e| format!("读取 jar 失败: {e}"))?;

    let mut model_index: BTreeMap<String, Value> = BTreeMap::new();
    let mut state_index: BTreeMap<String, Value> = BTreeMap::new();
    let mut textures: Vec<TextureEntry> = Vec::new();
    let mut animated: std::collections::BTreeSet<String> = std::collections::BTreeSet::new();
    let mut tex_fail = 0;
    // 中文名优先，没有就退回英文
    let mut lang_zh: Option<Value> = None;
    let mut lang_en: Option<Value> = None;

    for i in 0..archive.len() {
        let mut entry = archive
            .by_index(i)
            .map_err(|e| format!("读取 jar 条目失败: {e}"))?;
        let name = entry.name().to_string();
        if name.ends_with('/') {
            continue;
        }
        let mut buf = Vec::with_capacity(entry.size() as usize);
        entry
            .read_to_end(&mut buf)
            .map_err(|e| format!("读取 jar 内容失败: {e}"))?;

        if name.starts_with("assets/minecraft/models/block/") && name.ends_with(".json") {
            let key = name
                .strip_prefix("assets/minecraft/models/")
                .and_then(|s| s.strip_suffix(".json"))
                .unwrap_or("");
            if let Ok(v) = serde_json::from_slice::<Value>(&buf) {
                model_index.insert(key.to_string(), v);
            }
        } else if name.starts_with("assets/minecraft/blockstates/") && name.ends_with(".json") {
            let key = name
                .strip_prefix("assets/minecraft/blockstates/")
                .and_then(|s| s.strip_suffix(".json"))
                .unwrap_or("");
            if let Ok(v) = serde_json::from_slice::<Value>(&buf) {
                state_index.insert(key.to_string(), v);
            }
        } else if name.starts_with("assets/minecraft/textures/") && name.ends_with(".png") {
            let key = name
                .strip_prefix("assets/minecraft/textures/")
                .and_then(|s| s.strip_suffix(".png"))
                .unwrap_or("");
            match decode_png(&buf) {
                Ok((w, h, data)) => textures.push(TextureEntry {
                    key: key.to_string(),
                    width: w,
                    height: h,
                    data,
                }),
                Err(_) => tex_fail += 1,
            }
        } else if name == "assets/minecraft/lang/zh_cn.json" {
            lang_zh = serde_json::from_slice::<Value>(&buf).ok();
        } else if name == "assets/minecraft/lang/en_us.json" {
            lang_en = serde_json::from_slice::<Value>(&buf).ok();
        } else if name.starts_with("assets/minecraft/textures/") && name.ends_with(".png.mcmeta") {
            let key = name
                .strip_prefix("assets/minecraft/textures/")
                .and_then(|s| s.strip_suffix(".png.mcmeta"))
                .unwrap_or("");
            if let Ok(v) = serde_json::from_slice::<Value>(&buf) {
                if v.get("animation").is_some() {
                    animated.insert(key.to_string());
                }
            }
        }
    }

    // 动画贴图只保留首帧（灯笼/水/岩浆是竖着叠帧的长条，整条铺到面上会成横条色带）
    let mut cropped = 0;
    for tex in textures.iter_mut() {
        if !animated.contains(&tex.key) {
            continue;
        }
        if let Some(new_height) = first_frame_height(tex.width, tex.height, tex.data.len()) {
            tex.data
                .truncate((tex.width as usize) * (new_height as usize) * 4);
            tex.height = new_height;
            cropped += 1;
        }
    }

    // 防呆：1.13 之前是 `blocks/anvil_base` 这种旧命名，键名对不上，
    // 硬用会让所有方块退化到图集左上角一个像素。
    if !model_index.contains_key("block/stone") {
        return Err("该版本的资源是 1.13 之前的旧格式，投影预览需要 1.13 及以上".into());
    }

    let faces = build_block_faces(&state_index, &model_index);
    if faces.is_empty() {
        return Err("没能从客户端资源里解析出任何方块的面纹理".into());
    }

    std::fs::create_dir_all(cache_dir).map_err(|e| format!("创建缓存目录失败: {e}"))?;

    let (atlas_w, atlas_h, atlas_data, layout) = pack_texture_atlas(&textures);
    encode_png(
        cache_dir.join("texture-atlas.png"),
        atlas_w,
        atlas_h,
        &atlas_data,
    )
    .map_err(|e| format!("写入纹理图集失败: {e}"))?;
    std::fs::write(
        cache_dir.join("texture-layout.json"),
        serde_json::to_string(&layout).map_err(|e| e.to_string())?,
    )
    .map_err(|e| format!("写入纹理布局失败: {e}"))?;
    std::fs::write(
        cache_dir.join("block-faces.json"),
        serde_json::to_string(&faces).map_err(|e| e.to_string())?,
    )
    .map_err(|e| format!("写入面纹理索引失败: {e}"))?;

    let names = build_block_names(lang_zh.as_ref().or(lang_en.as_ref()), &state_index);
    std::fs::write(
        cache_dir.join("block-names.json"),
        serde_json::to_string(&names).map_err(|e| e.to_string())?,
    )
    .map_err(|e| format!("写入方块名称索引失败: {e}"))?;

    let debug = serde_json::json!({
        "models": model_index.len(),
        "states": state_index.len(),
        "textures_ok": textures.len(),
        "textures_fail": tex_fail,
        "animated_cropped": cropped,
        "faces": faces.len(),
        "names": names.len(),
        "atlas": [atlas_w, atlas_h],
    });
    std::fs::write(cache_dir.join("_debug.json"), debug.to_string())
        .map_err(|e| format!("写入调试信息失败: {e}"))?;

    std::fs::write(cache_dir.join("cache-version.txt"), RESOURCE_CACHE_VERSION)
        .map_err(|e| format!("写入缓存版本失败: {e}"))?;
    Ok(())
}

// ---------------------------------------------------------------------------
// 方块 → 三面纹理
// ---------------------------------------------------------------------------

/// 从语言文件生成「方块名 → 中文名」。
///
/// 键是 `block.minecraft.<方块名>`（1.13+ 扁平化命名）。只保留 blockstates
/// 里真实存在的方块，避免把语言文件的几千条全塞进去。
fn build_block_names(
    lang: Option<&Value>,
    states: &BTreeMap<String, Value>,
) -> BTreeMap<String, String> {
    let mut out = BTreeMap::new();
    let Some(lang) = lang.and_then(|v| v.as_object()) else {
        return out;
    };
    for name in states.keys() {
        let key = format!("block.minecraft.{name}");
        if let Some(v) = lang.get(&key).and_then(|v| v.as_str()) {
            let text = v.trim();
            if !text.is_empty() {
                out.insert(name.clone(), text.to_string());
            }
        }
    }
    out
}

/// 从 blockstates + models 生成「方块名 → 顶/底/侧纹理」。
///
/// 只取每个方块的**默认变体**（`variants[""]` 或第一个变体）：
/// 手机端不做属性细分，`oak_log` 横放时的年轮面差异这类细节先不追。
fn build_block_faces(
    state_index: &BTreeMap<String, Value>,
    model_index: &BTreeMap<String, Value>,
) -> BTreeMap<String, FaceEntry> {
    let mut out = BTreeMap::new();

    for (name, state) in state_index {
        let Some(model_key) = pick_model(state) else {
            continue;
        };
        let mut textures: BTreeMap<String, String> = BTreeMap::new();
        if !collect_textures(model_index, &model_key, &mut textures, 0) {
            continue;
        }
        let cube = is_full_cube(model_index, &model_key, 0);

        let side = pick_texture(
            &textures,
            &["side", "all", "texture", "north", "particle", "up", "top", "end"],
        );
        let up = pick_texture(
            &textures,
            &["up", "top", "end", "all", "texture", "side", "particle"],
        );
        let down = pick_texture(
            &textures,
            &["down", "bottom", "end", "all", "texture", "side", "particle"],
        );
        let (Some(up), Some(down), Some(side)) = (up, down, side) else {
            continue;
        };
        out.insert(
            name.clone(),
            FaceEntry {
                up,
                down,
                side,
                cube,
            },
        );
    }
    out
}

/// 变体 → 模型名（`block/xxx`）。multipart 取第一个带 model 的部件。
fn pick_model(state: &Value) -> Option<String> {
    if let Some(variants) = state.get("variants").and_then(|v| v.as_object()) {
        let entry = variants.get("").or_else(|| variants.values().next())?;
        return model_name_of(entry);
    }
    if let Some(parts) = state.get("multipart").and_then(|v| v.as_array()) {
        for part in parts {
            if let Some(apply) = part.get("apply") {
                if let Some(m) = model_name_of(apply) {
                    return Some(m);
                }
            }
        }
    }
    None
}

fn model_name_of(v: &Value) -> Option<String> {
    if let Some(s) = v.get("model").and_then(|m| m.as_str()) {
        return Some(normalize_model_name(s));
    }
    // `apply` 可能是数组（一组模型叠在一起），取第一个
    if let Some(arr) = v.as_array() {
        for a in arr {
            if let Some(s) = a.get("model").and_then(|m| m.as_str()) {
                return Some(normalize_model_name(s));
            }
        }
    }
    None
}

fn normalize_model_name(name: &str) -> String {
    name.strip_prefix("minecraft:").unwrap_or(name).to_string()
}

/// 沿 parent 链收集 textures（父在前、子覆盖）。
fn collect_textures(
    models: &BTreeMap<String, Value>,
    key: &str,
    out: &mut BTreeMap<String, String>,
    depth: usize,
) -> bool {
    if depth > 10 {
        return false;
    }
    let Some(model) = models.get(key) else {
        return false;
    };
    if let Some(parent) = model.get("parent").and_then(|v| v.as_str()) {
        let pk = normalize_model_name(parent);
        // `builtin/generated` 这类内置父级不在模型表里，忽略即可
        collect_textures(models, &pk, out, depth + 1);
    }
    if let Some(tex) = model.get("textures").and_then(|v| v.as_object()) {
        for (k, v) in tex {
            if let Some(s) = v.as_str() {
                out.insert(k.clone(), s.to_string());
            }
        }
    }
    true
}

/// 是否整方块：模型链里没有 elements，或只有唯一一个覆盖 0..16 满格、
/// 且没有 rotation 的元素。楼梯/台阶/栅栏/植物都不满足。
fn is_full_cube(models: &BTreeMap<String, Value>, key: &str, depth: usize) -> bool {
    if depth > 10 {
        return false;
    }
    let Some(model) = models.get(key) else {
        return false;
    };
    if let Some(elements) = model.get("elements") {
        return elements_is_full_cube(elements);
    }
    if let Some(parent) = model.get("parent").and_then(|v| v.as_str()) {
        return is_full_cube(models, &normalize_model_name(parent), depth + 1);
    }
    true
}

fn elements_is_full_cube(elements: &Value) -> bool {
    let Some(arr) = elements.as_array() else {
        return false;
    };
    if arr.len() != 1 {
        return false;
    }
    let e = &arr[0];
    if e.get("rotation").is_some() {
        return false;
    }
    let from = e.get("from").and_then(|v| v.as_array());
    let to = e.get("to").and_then(|v| v.as_array());
    let (Some(from), Some(to)) = (from, to) else {
        return false;
    };
    let num = |v: Option<&Value>| v.and_then(|x| x.as_f64()).unwrap_or(f64::NAN);
    (0..3).all(|i| num(from.get(i)) == 0.0 && num(to.get(i)) == 16.0)
}

/// 按优先级挑一张纹理，并解析 `#key` 引用。
fn pick_texture(textures: &BTreeMap<String, String>, keys: &[&str]) -> Option<String> {
    for k in keys {
        if let Some(v) = textures.get(*k) {
            if let Some(tex) = resolve_texture(v, textures) {
                return Some(normalize_texture_name(&tex));
            }
        }
    }
    // 兜底：随便拿一个能解析的
    for v in textures.values() {
        if let Some(tex) = resolve_texture(v, textures) {
            return Some(normalize_texture_name(&tex));
        }
    }
    None
}

fn resolve_texture(
    name: &str,
    textures: &BTreeMap<String, String>,
) -> Option<String> {
    let mut cur = name.to_string();
    for _ in 0..6 {
        if let Some(stripped) = cur.strip_prefix('#') {
            cur = textures.get(stripped)?.clone();
        } else {
            return Some(cur);
        }
    }
    None
}

fn normalize_texture_name(name: &str) -> String {
    name.strip_prefix("minecraft:").unwrap_or(name).to_string()
}

// ---------------------------------------------------------------------------
// PNG / 图集
// ---------------------------------------------------------------------------

fn decode_png(data: &[u8]) -> Result<(u32, u32, Vec<u8>), String> {
    let mut decoder = png::Decoder::new(Cursor::new(data));
    // EXPAND：调色板→RGB、灰度→8bit、tRNS 色键→alpha；STRIP_16：16bit→8bit。
    // 少了这两步，灰度+tRNS 的贴图（睡莲/藤蔓/树叶）透明处会变成不透明黑块。
    decoder.set_transformations(png::Transformations::EXPAND | png::Transformations::STRIP_16);
    let mut reader = decoder.read_info().map_err(|e| e.to_string())?;
    let mut buf = vec![0u8; reader.output_buffer_size()];
    let frame = reader.next_frame(&mut buf).map_err(|e| e.to_string())?;

    let (width, height) = (frame.width, frame.height);
    let expected = (width as usize) * (height as usize);
    let channels = match frame.color_type {
        png::ColorType::Rgba => 4,
        png::ColorType::Rgb => 3,
        png::ColorType::GrayscaleAlpha => 2,
        png::ColorType::Grayscale => 1,
        png::ColorType::Indexed => return Err("索引 PNG 未被展开".into()),
    };
    let src = &buf[..frame.buffer_size()];
    if src.len() < expected * channels {
        return Err("像素数据大小不匹配".into());
    }
    if channels == 4 {
        return Ok((width, height, src.to_vec()));
    }
    let mut rgba = Vec::with_capacity(expected * 4);
    for i in 0..expected {
        let b = i * channels;
        match channels {
            1 => {
                let g = src[b];
                rgba.extend_from_slice(&[g, g, g, 255]);
            }
            2 => rgba.extend_from_slice(&[src[b], src[b], src[b], src[b + 1]]),
            _ => rgba.extend_from_slice(&[src[b], src[b + 1], src[b + 2], 255]),
        }
    }
    Ok((width, height, rgba))
}

fn first_frame_height(width: u32, height: u32, data_len: usize) -> Option<u32> {
    if width == 0 || height <= width || height % width != 0 {
        return None;
    }
    let frame_len = (width as usize) * (width as usize) * 4;
    (data_len >= frame_len).then_some(width)
}

fn encode_png(path: PathBuf, width: u32, height: u32, rgba: &[u8]) -> Result<(), String> {
    let file = File::create(path).map_err(|e| format!("创建 PNG 文件失败: {e}"))?;
    let w = BufWriter::new(file);
    let mut encoder = png::Encoder::new(w, width, height);
    encoder.set_color(png::ColorType::Rgba);
    encoder.set_depth(png::BitDepth::Eight);
    let mut writer = encoder.write_header().map_err(|e| e.to_string())?;
    writer.write_image_data(rgba).map_err(|e| e.to_string())?;
    Ok(())
}

/// shelf 打包：四周留 2px 边缘复制，防 mipmap 越界采到隔壁（透明）贴图。
fn pack_texture_atlas(
    textures: &[TextureEntry],
) -> (u32, u32, Vec<u8>, BTreeMap<String, [u32; 4]>) {
    const MAX_WIDTH: u32 = 4096;
    const PAD: u32 = 2;

    let mut sorted: Vec<&TextureEntry> = textures.iter().collect();
    sorted.sort_by(|a, b| b.height.cmp(&a.height).then(b.width.cmp(&a.width)));

    let mut layout: BTreeMap<String, [u32; 4]> = BTreeMap::new();
    let mut atlas_w: u32 = 0;
    let mut atlas_h: u32 = 0;
    let mut shelf_x: u32 = 0;
    let mut shelf_y: u32 = 0;
    let mut shelf_h: u32 = 0;

    for tex in &sorted {
        let bw = tex.width + PAD * 2;
        let bh = tex.height + PAD * 2;
        if shelf_x + bw > MAX_WIDTH {
            shelf_y += shelf_h;
            shelf_x = 0;
            shelf_h = 0;
        }
        layout.insert(
            tex.key.clone(),
            [shelf_x + PAD, shelf_y + PAD, tex.width, tex.height],
        );
        shelf_x += bw;
        if bh > shelf_h {
            shelf_h = bh;
        }
        if shelf_x > atlas_w {
            atlas_w = shelf_x;
        }
        if shelf_y + shelf_h > atlas_h {
            atlas_h = shelf_y + shelf_h;
        }
    }
    if atlas_w == 0 {
        atlas_w = 1;
    }
    if atlas_h == 0 {
        atlas_h = 1;
    }

    let mut atlas_data = vec![0u8; (atlas_w * atlas_h * 4) as usize];
    for tex in &sorted {
        let &[x, y, w, h] = &layout[&tex.key];
        let expected_len = (w * h * 4) as usize;
        if tex.data.len() < expected_len || w == 0 || h == 0 {
            continue;
        }
        for row in 0..(h + PAD * 2) {
            let sy = row.saturating_sub(PAD).min(h - 1);
            let dst_y = (y - PAD) + row;
            for col in 0..(w + PAD * 2) {
                let sx = col.saturating_sub(PAD).min(w - 1);
                let src = ((sy * tex.width + sx) * 4) as usize;
                let dst = ((dst_y * atlas_w + ((x - PAD) + col)) * 4) as usize;
                if src + 4 > tex.data.len() || dst + 4 > atlas_data.len() {
                    continue;
                }
                atlas_data[dst..dst + 4].copy_from_slice(&tex.data[src..src + 4]);
            }
        }
    }

    (atlas_w, atlas_h, atlas_data, layout)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn model(v: &str) -> Value {
        serde_json::from_str(v).unwrap()
    }

    #[test]
    fn picks_side_top_bottom_through_parent_chain() {
        let mut models = BTreeMap::new();
        models.insert(
            "block/cube_column".to_string(),
            model(r##"{"textures":{"end":"#side","side":"#side"}}"##),
        );
        models.insert(
            "block/oak_log".to_string(),
            model(
                r#"{"parent":"block/cube_column","textures":{"end":"minecraft:block/oak_log_top","side":"minecraft:block/oak_log"}}"#,
            ),
        );
        let mut states = BTreeMap::new();
        states.insert(
            "oak_log".to_string(),
            model(r#"{"variants":{"":{"model":"block/oak_log"}}}"#),
        );
        let faces = build_block_faces(&states, &models);
        let f = faces.get("oak_log").expect("oak_log 应该有面纹理");
        assert_eq!(f.up, "block/oak_log_top");
        assert_eq!(f.side, "block/oak_log");
        assert_eq!(f.down, "block/oak_log_top");
        assert!(f.cube);
    }

    #[test]
    fn stairs_are_not_cube() {
        let mut models = BTreeMap::new();
        models.insert(
            "block/oak_stairs".to_string(),
            model(
                r#"{"textures":{"side":"block/oak_planks"},"elements":[{"from":[0,0,0],"to":[16,8,16]}]}"#,
            ),
        );
        let mut states = BTreeMap::new();
        states.insert(
            "oak_stairs".to_string(),
            model(r#"{"variants":{"facing=north,half=bottom":{"model":"block/oak_stairs"}}}"#),
        );
        let faces = build_block_faces(&states, &models);
        let f = faces.get("oak_stairs").unwrap();
        assert!(!f.cube);
        assert_eq!(f.side, "block/oak_planks");
    }

    #[test]
    fn block_names_come_from_language_file() {
        let lang = model(r#"{"block.minecraft.stone":"石头","item.minecraft.stone":"石头（物品）"}"#);
        let mut states = BTreeMap::new();
        states.insert(
            "stone".to_string(),
            model(r#"{"variants":{"":{"model":"block/stone"}}}"#),
        );
        states.insert(
            "dirt".to_string(),
            model(r#"{"variants":{"":{"model":"block/dirt"}}}"#),
        );
        let names = build_block_names(Some(&lang), &states);
        assert_eq!(names.get("stone").map(|s| s.as_str()), Some("石头"));
        // 语言文件里没有的方块不该出现（靠原始 ID 兜底）
        assert!(!names.contains_key("dirt"));
    }

    #[test]
    fn full_cube_element_is_cube() {
        assert!(elements_is_full_cube(&model(
            r#"[{"from":[0,0,0],"to":[16,16,16]}]"#
        )));
        assert!(!elements_is_full_cube(&model(
            r#"[{"from":[0,0,0],"to":[16,8,16]}]"#
        )));
    }

    #[test]
    fn multipart_takes_first_apply() {
        let mut models = BTreeMap::new();
        models.insert(
            "block/torch".to_string(),
            model(r#"{"textures":{"torch":"block/torch"}}"#),
        );
        let mut states = BTreeMap::new();
        states.insert(
            "torch".to_string(),
            model(
                r#"{"multipart":[{"when":{"attachment":"floor"},"apply":{"model":"block/torch"}}]}"#,
            ),
        );
        let faces = build_block_faces(&states, &models);
        assert!(faces.contains_key("torch"));
    }
}
