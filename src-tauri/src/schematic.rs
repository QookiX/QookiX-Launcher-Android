//! 投影文件预览：解析 .litematic / .schem（Sponge v2/v3），返回 manifest + 分块方块数据。
//!
//! 本文件的分块解析、限制常量与数据结构体定义参考自
//! Axolotl Launcher (https://github.com/Axolotl-Launcher/Axolotl, GPL-3.0)。
//! 完整版权声明见 THIRD_PARTY_NOTICES.md。
#![allow(non_snake_case)]

use std::collections::{BTreeMap, HashMap};
use std::io::Read;
use std::path::{Component, Path, PathBuf};

use crate::preview_sessions::PreviewSessions;

use base64::Engine as _;
use flate2::read::GzDecoder;
use serde::{Deserialize, Serialize};
use uuid::Uuid;

const CHUNK_SIZE: i32 = 16;
const CHUNK_VOLUME: usize = 16 * 16 * 16;
const MAX_FILE_SIZE: u64 = 256 * 1024 * 1024;
const MAX_DECOMPRESSED_SIZE: u64 = 512 * 1024 * 1024;
const MAX_VOLUME: u64 = 128_000_000;
const MAX_PALETTE_ENTRIES: usize = 1_048_576;

// ---------------------------------------------------------------------------
// 前端 ↔ 后端数据类型
// ---------------------------------------------------------------------------

#[derive(Clone, Debug, Deserialize)]
#[serde(tag = "kind", rename_all = "snake_case", rename_all_fields = "camelCase")]
pub enum SchematicSource {
    External { path: String },
    Instance { instance_id: String, relative_path: String },
}

#[derive(Clone, Debug, Deserialize, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct PreviewBlockState {
    pub name: String,
    pub properties: BTreeMap<String, String>,
}

impl PreviewBlockState {
    fn air() -> Self {
        Self {
            name: "minecraft:air".to_string(),
            properties: BTreeMap::new(),
        }
    }

    fn key(&self) -> String {
        if self.properties.is_empty() {
            return self.name.clone();
        }
        let props = self
            .properties
            .iter()
            .map(|(k, v)| format!("{k}={v}"))
            .collect::<Vec<_>>()
            .join(",");
        format!("{}[{props}]", self.name)
    }

    fn is_air(&self) -> bool {
        matches!(
            self.name.as_str(),
            "minecraft:air"
                | "minecraft:cave_air"
                | "minecraft:void_air"
                | "minecraft:light"
                | "minecraft:barrier"
                | "minecraft:structure_void"
        )
    }
}

#[derive(Clone, Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct PreviewChunkDescriptor {
    pub position: [i32; 3],
    pub non_air_blocks: u32,
}

#[derive(Clone, Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct PreviewRegion {
    pub id: String,
    pub name: String,
    pub origin: [i32; 3],
    pub size: [u32; 3],
    pub min: [i32; 3],
    pub max: [i32; 3],
    pub block_count: u64,
    /// 逐区块清单只给桌面端按需拉 chunk 用；安卓端一次性取降采样体素，
    /// 几千个区块描述纯属把 payload 撑大。
    #[serde(skip_serializing)]
    pub chunks: Vec<PreviewChunkDescriptor>,
}

#[derive(Clone, Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct PreviewMaterial {
    pub name: String,
    pub count: u64,
    /// 预览色（0xRRGGBB）。与体素渲染用的是同一套 `block_color`，
    /// 材料清单里的色块才能和左边画面一一对上。
    pub color: u32,
}

#[derive(Clone, Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct PreviewManifest {
    pub session_id: String,
    pub file_name: String,
    pub source_path: String,
    pub source_instance_id: Option<String>,
    pub format: String,
    pub format_version: i32,
    pub data_version: Option<i32>,
    pub name: Option<String>,
    pub description: Option<String>,
    pub author: Option<String>,
    pub created_at: Option<i64>,
    pub modified_at: Option<i64>,
    pub min: [i32; 3],
    pub max: [i32; 3],
    pub size: [u32; 3],
    pub block_count: u64,
    pub entity_count: u64,
    pub block_entity_count: u64,
    /// 手机端不需要原始调色板（几千条带 properties 的方块状态）：颜色在后端
    /// 算好、用量走 `materials`。跳过序列化省掉一轮 JNI 大字符串。
    #[serde(skip_serializing)]
    pub palette: Vec<PreviewBlockState>,
    pub materials: Vec<PreviewMaterial>,
    pub regions: Vec<PreviewRegion>,
    pub warnings: Vec<String>,
}

#[derive(Clone, Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct InstanceSchematicFile {
    pub relative_path: String,
    pub file_name: String,
    pub format: String,
    pub size: u64,
    pub modified_at: Option<u64>,
}

// ---------------------------------------------------------------------------
// 会话管理
// ---------------------------------------------------------------------------

#[derive(Clone)]
struct PreviewChunk {
    blocks: Box<[u32]>,
    non_air_blocks: u32,
}

#[derive(Clone)]
struct SessionRegion {
    manifest: PreviewRegion,
    chunks: HashMap<[i32; 3], PreviewChunk>,
}

#[derive(Clone)]
struct PreviewSession {
    manifest: PreviewManifest,
    regions: Vec<SessionRegion>,
}

static SESSIONS: PreviewSessions<PreviewSession> =
    PreviewSessions::new(2, "投影预览会话已过期");

// ---------------------------------------------------------------------------
// NBT 反序列化结构
// ---------------------------------------------------------------------------

#[derive(Deserialize)]
struct LitematicFile {
    #[serde(default)]
    Version: i32,
    #[serde(default)]
    MinecraftDataVersion: Option<i32>,
    #[serde(default)]
    Metadata: Option<LitematicMeta>,
    Regions: BTreeMap<String, LitematicRegion>,
}

#[derive(Deserialize, Default)]
struct LitematicMeta {
    #[serde(default)]
    Name: Option<String>,
    #[serde(default)]
    Description: Option<String>,
    #[serde(default)]
    Author: Option<String>,
    #[serde(default)]
    TimeCreated: Option<i64>,
    #[serde(default)]
    TimeModified: Option<i64>,
}

#[derive(Deserialize)]
struct LitematicRegion {
    Position: IVec3,
    Size: IVec3,
    BlockStatePalette: Vec<BlockStateTag>,
    BlockStates: fastnbt::LongArray,
}

#[derive(Deserialize)]
struct IVec3 {
    x: i32,
    y: i32,
    z: i32,
}

#[derive(Deserialize)]
struct BlockStateTag {
    Name: String,
    #[serde(default)]
    Properties: Option<BTreeMap<String, String>>,
}

/// Sponge 文件：v3 把数据嵌套在 `Schematic` 复合标签里，v2 直接放在根。
/// 用扁平结构统一处理 —— `Schematic` 为 Some 时走 v3 路径，否则走 v2。
#[derive(Deserialize)]
struct SpongeFile {
    #[serde(default)]
    Schematic: Option<SpongeBody>,
    #[serde(default)]
    Version: Option<i32>,
    #[serde(default)]
    Width: Option<i16>,
    #[serde(default)]
    Height: Option<i16>,
    #[serde(default)]
    Length: Option<i16>,
    #[serde(default)]
    Offset: Option<fastnbt::IntArray>,
    #[serde(default)]
    Blocks: Option<SpongeBlocks>,
    #[serde(default)]
    Palette: Option<BTreeMap<String, i32>>,
    #[serde(default)]
    BlockData: Option<fastnbt::ByteArray>,
    #[serde(default)]
    Data: Option<fastnbt::ByteArray>,
    #[serde(default)]
    Metadata: Option<SpongeMeta>,
    #[serde(default)]
    DataVersion: Option<i32>,
}

#[derive(Deserialize, Default)]
struct SpongeBody {
    #[serde(default)]
    Version: Option<i32>,
    #[serde(default)]
    Width: Option<i16>,
    #[serde(default)]
    Height: Option<i16>,
    #[serde(default)]
    Length: Option<i16>,
    #[serde(default)]
    Offset: Option<fastnbt::IntArray>,
    #[serde(default)]
    Blocks: Option<SpongeBlocks>,
    #[serde(default)]
    Palette: Option<BTreeMap<String, i32>>,
    #[serde(default)]
    BlockData: Option<fastnbt::ByteArray>,
    #[serde(default)]
    Data: Option<fastnbt::ByteArray>,
    #[serde(default)]
    Metadata: Option<SpongeMeta>,
    #[serde(default)]
    DataVersion: Option<i32>,
}

#[derive(Deserialize, Default)]
struct SpongeBlocks {
    #[serde(default)]
    Palette: Option<BTreeMap<String, i32>>,
    #[serde(default)]
    BlockData: Option<fastnbt::ByteArray>,
    #[serde(default)]
    Data: Option<fastnbt::ByteArray>,
}

#[derive(Deserialize, Default)]
struct SpongeMeta {
    #[serde(default)]
    Name: Option<String>,
}

// ---------------------------------------------------------------------------
// 解析入口
// ---------------------------------------------------------------------------

fn read_and_decompress(path: &Path) -> Result<Vec<u8>, String> {
    let metadata = std::fs::metadata(path).map_err(|e| format!("读取文件信息失败: {e}"))?;
    if metadata.len() > MAX_FILE_SIZE {
        return Err("投影文件超过 256 MiB 限制".into());
    }
    let bytes = std::fs::read(path).map_err(|e| format!("读取文件失败: {e}"))?;
    if bytes.starts_with(&[0x1f, 0x8b]) {
        let mut decoder = GzDecoder::new(&bytes[..]).take(MAX_DECOMPRESSED_SIZE + 1);
        let mut out = Vec::new();
        decoder
            .read_to_end(&mut out)
            .map_err(|e| format!("解压投影文件失败: {e}"))?;
        if out.len() as u64 > MAX_DECOMPRESSED_SIZE {
            return Err("解压后的投影文件超过 512 MiB 限制".into());
        }
        Ok(out)
    } else if bytes.starts_with(&[0x28, 0xb5, 0x2d, 0xfd]) {
        Err("Zstd 压缩的投影文件暂不支持，请用 gzip 重新保存".into())
    } else {
        Ok(bytes)
    }
}

fn parse_schematic(
    path: &Path,
    source_instance_id: Option<String>,
) -> Result<PreviewSession, String> {
    let bytes = read_and_decompress(path)?;
    let file_name = path
        .file_name()
        .and_then(|v| v.to_str())
        .unwrap_or("schematic")
        .to_string();
    let source_path = path.to_string_lossy().to_string();

    // 先尝试 litematic（有 Regions 字段），失败再尝试 sponge
    let litematic_result = fastnbt::from_bytes::<LitematicFile>(&bytes);
    if let Ok(file) = litematic_result {
        return parse_litematic(file, source_path, file_name, source_instance_id);
    }
    let litematic_err = litematic_result.err().map(|e| e.to_string()).unwrap_or_default();

    let sponge_result = fastnbt::from_bytes::<SpongeFile>(&bytes);
    if let Ok(file) = sponge_result {
        return parse_sponge(file, source_path, file_name, source_instance_id)
            .map_err(|e| format!("Litematic 解析失败: {litematic_err}；Sponge 解析失败: {e}"));
    }
    let sponge_err = sponge_result.err().map(|e| e.to_string()).unwrap_or_default();
    // 旧版 MCEdit / WorldEdit 的 .schematic / .schem：方块是数字 ID（Blocks 字节数组，
    // 没有调色板），与 litematic / Sponge 完全不是一套，直接给一句能照做的提示。
    if looks_like_legacy_schematic(&bytes) {
        return Err(
            "这是旧版 MCEdit / WorldEdit 投影（方块用数字 ID 存储），暂不支持预览。\
             请在 WorldEdit 里用 //schem save 另存为 .schem，或用 Litematica 另存为 .litematic 后再打开。"
                .to_string(),
        );
    }
    Err(format!(
        "无法解析投影文件（既不是 .litematic，也不是 Sponge .schem）。文件根字段: {}。Litematic 错误: {litematic_err}; Sponge 错误: {sponge_err}",
        describe_root_keys(&bytes)
    ))
}

/// 旧版 `Blocks` 是字节数组（数字方块 ID）+ 有尺寸字段 → MCEdit/WorldEdit 老格式
fn looks_like_legacy_schematic(bytes: &[u8]) -> bool {
    match fastnbt::from_bytes::<fastnbt::Value>(bytes) {
        Ok(fastnbt::Value::Compound(map)) => {
            matches!(map.get("Blocks"), Some(fastnbt::Value::ByteArray(_)))
                && map.contains_key("Width")
                && map.contains_key("Length")
        }
        _ => false,
    }
}

/// 解析失败时把 NBT 根字段列出来，方便一眼判断文件到底是什么格式
/// （例如旧版 WorldEdit 的 `Blocks`/`Data`、结构方块的 `size`/`palette`）。
fn describe_root_keys(bytes: &[u8]) -> String {
    match fastnbt::from_bytes::<fastnbt::Value>(bytes) {
        Ok(fastnbt::Value::Compound(map)) => {
            let keys: Vec<String> = map.keys().take(12).cloned().collect();
            if keys.is_empty() {
                "（空）".to_string()
            } else {
                keys.join(", ")
            }
        }
        Ok(_) => "根标签不是 Compound".to_string(),
        Err(_) => "读取 NBT 失败（可能不是 NBT 文件，或压缩格式不受支持）".to_string(),
    }
}

// ---------------------------------------------------------------------------
// Litematic 解析
// ---------------------------------------------------------------------------

fn parse_litematic(
    file: LitematicFile,
    source_path: String,
    file_name: String,
    source_instance_id: Option<String>,
) -> Result<PreviewSession, String> {
    let format_version = file.Version;
    if !(4..=7).contains(&format_version) {
        return Err(format!("不支持的 Litematic 格式版本 {format_version}"));
    }
    let data_version = file.MinecraftDataVersion;
    let meta = file.Metadata.unwrap_or_default();
    let mut builder = SessionBuilder::new();

    for (index, (region_name, region)) in file.Regions.into_iter().enumerate() {
        let position = [region.Position.x, region.Position.y, region.Position.z];
        let signed_size = [region.Size.x, region.Size.y, region.Size.z];
        let size = signed_size.map(i32::unsigned_abs);
        validate_volume(size)?;
        let (min, _max) = signed_region_bounds(position, signed_size)?;

        let local_palette: Vec<PreviewBlockState> = region
            .BlockStatePalette
            .into_iter()
            .map(|tag| PreviewBlockState {
                name: tag.Name,
                properties: tag.Properties.unwrap_or_default(),
            })
            .collect();
        validate_palette_size(local_palette.len())?;

        let local_to_global: Vec<u32> = local_palette
            .iter()
            .map(|state| {
                if state.is_air() {
                    0
                } else {
                    builder.palette_index(state.clone())
                }
            })
            .collect();

        let packed = &region.BlockStates;
        let volume = volume(size) as usize;
        let bits = if local_palette.len() <= 1 {
            2
        } else {
            ((usize::BITS - (local_palette.len() - 1).leading_zeros()) as usize).max(2)
        };
        let required_longs = (volume * bits).div_ceil(64);
        if packed.len() < required_longs {
            return Err(format!("区域 {region_name} 的方块数据不完整"));
        }

        let mut session_region = builder.new_region(
            format!("region-{index}"),
            region_name.clone(),
            position,
            size,
            min,
        )?;

        for block_index in 0..volume {
            let palette_index = unpack_litematic_value(packed, block_index, bits) as usize;
            let global_index = *local_to_global.get(palette_index).ok_or_else(|| {
                format!("区域 {region_name} 引用了不存在的调色板条目 {palette_index}")
            })?;
            if !builder.palette[global_index as usize].is_air() {
                let x = block_index % size[0] as usize;
                let z = (block_index / size[0] as usize) % size[2] as usize;
                let y = block_index / (size[0] as usize * size[2] as usize);
                session_region.put_block(
                    [min[0] + x as i32, min[1] + y as i32, min[2] + z as i32],
                    global_index,
                );
                builder.record_material(global_index);
            }
        }
        builder.finish_region(session_region);
    }

    builder.finish(ManifestMetadata {
        source_path,
        source_instance_id,
        file_name,
        format: "litematic".to_string(),
        format_version,
        data_version,
        name: meta.Name,
        description: meta.Description,
        author: meta.Author,
        created_at: meta.TimeCreated,
        modified_at: meta.TimeModified,
        entity_count: 0,
        block_entity_count: 0,
    })
}

// ---------------------------------------------------------------------------
// Sponge 解析
// ---------------------------------------------------------------------------

fn parse_sponge(
    file: SpongeFile,
    source_path: String,
    file_name: String,
    source_instance_id: Option<String>,
) -> Result<PreviewSession, String> {
    let body = file.Schematic.unwrap_or_else(|| SpongeBody {
        Version: file.Version,
        Width: file.Width,
        Height: file.Height,
        Length: file.Length,
        Offset: file.Offset,
        Blocks: file.Blocks,
        Palette: file.Palette,
        BlockData: file.BlockData,
        Data: file.Data,
        Metadata: file.Metadata,
        DataVersion: file.DataVersion,
    });

    // Version 只是格式标记：一部分导出工具（以及部分老 .schem）压根不写这个字段。
    // 只要尺寸 / 调色板 / 方块数据齐全，v1~v3 的块数据都是同一种 varint 语义，
    // 所以缺 Version 时按 v2 处理，交给后面的结构校验兜底。
    let format_version = body.Version.unwrap_or(2);
    if !matches!(format_version, 1 | 2 | 3) {
        return Err(format!("不支持的 Sponge 投影版本 {format_version}"));
    }

    let dimensions = [
        body.Width.ok_or("Sponge 投影缺少 Width")? as i32,
        body.Height.ok_or("Sponge 投影缺少 Height")? as i32,
        body.Length.ok_or("Sponge 投影缺少 Length")? as i32,
    ];
    if dimensions.iter().any(|v| *v <= 0) {
        return Err("Sponge 投影尺寸必须为正".into());
    }
    let size = dimensions.map(|v| v as u32);
    validate_volume(size)?;

    let offset = body
        .Offset
        .as_ref()
        .filter(|v| v.len() >= 3)
        .map(|v| [v[0], v[1], v[2]])
        .unwrap_or([0, 0, 0]);

    let blocks = body.Blocks.unwrap_or_default();
    let palette_compound = blocks
        .Palette
        .or(body.Palette)
        .ok_or_else(|| "Sponge 投影缺少 Palette".to_string())?;
    let block_data = blocks
        .BlockData
        .or(blocks.Data)
        .or(body.BlockData)
        .or(body.Data)
        .ok_or_else(|| "Sponge 投影缺少 BlockData".to_string())?;

    let max_palette_index = palette_compound.values().copied().max().unwrap_or(0);
    validate_palette_size(max_palette_index.saturating_add(1) as usize)?;

    let mut local_palette = vec![PreviewBlockState::air(); max_palette_index as usize + 1];
    for (state, index) in &palette_compound {
        if *index >= 0 {
            local_palette[*index as usize] = parse_state_string(state);
        }
    }

    let mut builder = SessionBuilder::new();
    let local_to_global: Vec<u32> = local_palette
        .iter()
        .map(|state| {
            if state.is_air() {
                0
            } else {
                builder.palette_index(state.clone())
            }
        })
        .collect();

    let mut region = builder.new_region(
        "region-0".to_string(),
        "Main".to_string(),
        offset,
        size,
        offset,
    )?;

    let total = volume(size) as usize;
    let mut bytes: &[u8] = &block_data.iter().map(|&v| v as u8).collect::<Vec<_>>();
    for index in 0..total {
        let palette_index = read_varint(&mut bytes)? as usize;
        let global_index = *local_to_global.get(palette_index).ok_or_else(|| {
            format!("Sponge 投影引用了不存在的调色板条目 {palette_index}")
        })?;
        if !builder.palette[global_index as usize].is_air() {
            let x = index % size[0] as usize;
            let z = (index / size[0] as usize) % size[2] as usize;
            let y = index / (size[0] as usize * size[2] as usize);
            region.put_block(
                [
                    offset[0] + x as i32,
                    offset[1] + y as i32,
                    offset[2] + z as i32,
                ],
                global_index,
            );
            builder.record_material(global_index);
        }
    }
    builder.finish_region(region);

    let meta = body.Metadata.unwrap_or_default();
    builder.finish(ManifestMetadata {
        source_path,
        source_instance_id,
        file_name,
        format: format!("schem_v{format_version}"),
        format_version,
        data_version: body.DataVersion,
        name: meta.Name,
        description: None,
        author: None,
        created_at: None,
        modified_at: None,
        entity_count: 0,
        block_entity_count: 0,
    })
}

// ---------------------------------------------------------------------------
// 会话构建器
// ---------------------------------------------------------------------------

struct SessionBuilder {
    palette: Vec<PreviewBlockState>,
    palette_lookup: HashMap<String, u32>,
    material_counts: HashMap<u32, u64>,
    regions: Vec<SessionRegion>,
}

struct ManifestMetadata {
    source_path: String,
    source_instance_id: Option<String>,
    file_name: String,
    format: String,
    format_version: i32,
    data_version: Option<i32>,
    name: Option<String>,
    description: Option<String>,
    author: Option<String>,
    created_at: Option<i64>,
    modified_at: Option<i64>,
    entity_count: u64,
    block_entity_count: u64,
}

impl SessionBuilder {
    fn new() -> Self {
        let air = PreviewBlockState::air();
        Self {
            palette: vec![air.clone()],
            palette_lookup: HashMap::from([(air.key(), 0)]),
            material_counts: HashMap::new(),
            regions: Vec::new(),
        }
    }

    fn palette_index(&mut self, state: PreviewBlockState) -> u32 {
        let key = state.key();
        if let Some(&index) = self.palette_lookup.get(&key) {
            return index;
        }
        let index = self.palette.len() as u32;
        self.palette.push(state);
        self.palette_lookup.insert(key, index);
        index
    }

    fn record_material(&mut self, palette_index: u32) {
        *self.material_counts.entry(palette_index).or_default() += 1;
    }

    fn new_region(
        &self,
        id: String,
        name: String,
        origin: [i32; 3],
        size: [u32; 3],
        min: [i32; 3],
    ) -> Result<SessionRegion, String> {
        let max = checked_region_max(min, size)?;
        Ok(SessionRegion {
            manifest: PreviewRegion {
                id,
                name,
                origin,
                size,
                min,
                max,
                block_count: 0,
                chunks: Vec::new(),
            },
            chunks: HashMap::new(),
        })
    }

    fn finish_region(&mut self, mut region: SessionRegion) {
        region.manifest.block_count = region
            .chunks
            .values()
            .map(|c| c.non_air_blocks as u64)
            .sum();
        let mut chunks = region
            .chunks
            .iter()
            .map(|(pos, c)| PreviewChunkDescriptor {
                position: *pos,
                non_air_blocks: c.non_air_blocks,
            })
            .collect::<Vec<_>>();
        chunks.sort_by_key(|c| (c.position[1], c.position[2], c.position[0]));
        region.manifest.chunks = chunks;
        self.regions.push(region);
    }

    fn finish(self, metadata: ManifestMetadata) -> Result<PreviewSession, String> {
        if self.regions.is_empty() {
            return Err("投影文件不包含任何区域".into());
        }
        let min = [
            self.regions.iter().map(|r| r.manifest.min[0]).min().unwrap_or(0),
            self.regions.iter().map(|r| r.manifest.min[1]).min().unwrap_or(0),
            self.regions.iter().map(|r| r.manifest.min[2]).min().unwrap_or(0),
        ];
        let max = [
            self.regions.iter().map(|r| r.manifest.max[0]).max().unwrap_or(0),
            self.regions.iter().map(|r| r.manifest.max[1]).max().unwrap_or(0),
            self.regions.iter().map(|r| r.manifest.max[2]).max().unwrap_or(0),
        ];
        let mut size = [0u32; 3];
        for axis in 0..3 {
            size[axis] = (max[axis] as i64 - min[axis] as i64 + 1)
                .try_into()
                .map_err(|_| "投影坐标跨度超出支持范围".to_string())?;
        }
        let block_count = self
            .regions
            .iter()
            .map(|r| r.manifest.block_count)
            .sum();
        let mut materials_by_name = HashMap::<String, u64>::new();
        for (index, count) in &self.material_counts {
            if let Some(state) = self.palette.get(*index as usize) {
                *materials_by_name.entry(state.name.clone()).or_default() += count;
            }
        }
        let mut materials = materials_by_name
            .into_iter()
            .map(|(name, count)| PreviewMaterial {
                color: block_color(&name),
                name,
                count,
            })
            .collect::<Vec<_>>();
        materials.sort_by(|a, b| b.count.cmp(&a.count).then_with(|| a.name.cmp(&b.name)));

        let session_id = Uuid::new_v4().to_string();
        let manifest = PreviewManifest {
            session_id,
            file_name: metadata.file_name,
            source_path: metadata.source_path,
            source_instance_id: metadata.source_instance_id,
            format: metadata.format,
            format_version: metadata.format_version,
            data_version: metadata.data_version,
            name: metadata.name,
            description: metadata.description,
            author: metadata.author,
            created_at: metadata.created_at,
            modified_at: metadata.modified_at,
            min,
            max,
            size,
            block_count,
            entity_count: metadata.entity_count,
            block_entity_count: metadata.block_entity_count,
            palette: self.palette,
            materials,
            regions: self.regions.iter().map(|r| r.manifest.clone()).collect(),
            warnings: Vec::new(),
        };
        Ok(PreviewSession {
            manifest,
            regions: self.regions,
        })
    }
}

impl SessionRegion {
    fn put_block(&mut self, position: [i32; 3], palette_index: u32) {
        let chunk_position = position.map(|v| v.div_euclid(CHUNK_SIZE));
        let local = position.map(|v| v.rem_euclid(CHUNK_SIZE) as usize);
        let index = local[1] * 256 + local[2] * 16 + local[0];
        let chunk = self
            .chunks
            .entry(chunk_position)
            .or_insert_with(|| PreviewChunk {
                blocks: vec![0; CHUNK_VOLUME].into_boxed_slice(),
                non_air_blocks: 0,
            });
        if chunk.blocks[index] == 0 {
            chunk.non_air_blocks += 1;
        }
        chunk.blocks[index] = palette_index;
    }

    fn block_at(&self, position: [i32; 3]) -> u32 {
        let chunk_position = position.map(|v| v.div_euclid(CHUNK_SIZE));
        let local = position.map(|v| v.rem_euclid(CHUNK_SIZE) as usize);
        let index = local[1] * 256 + local[2] * 16 + local[0];
        self.chunks
            .get(&chunk_position)
            .map(|c| c.blocks[index])
            .unwrap_or(0)
    }
}

// ---------------------------------------------------------------------------
// 辅助函数
// ---------------------------------------------------------------------------

fn volume(size: [u32; 3]) -> u64 {
    (size[0] as u64).saturating_mul(size[1] as u64).saturating_mul(size[2] as u64)
}

fn validate_volume(size: [u32; 3]) -> Result<(), String> {
    if volume(size) > MAX_VOLUME {
        return Err(format!(
            "投影体积 {} 超过 {} 块上限",
            volume(size),
            MAX_VOLUME
        ));
    }
    Ok(())
}

fn validate_palette_size(len: usize) -> Result<(), String> {
    if len > MAX_PALETTE_ENTRIES {
        return Err(format!(
            "调色板条目数 {len} 超过 {MAX_PALETTE_ENTRIES} 上限"
        ));
    }
    Ok(())
}

fn signed_region_bounds(
    position: [i32; 3],
    signed_size: [i32; 3],
) -> Result<([i32; 3], [i32; 3]), String> {
    let mut min = [0i32; 3];
    let mut max = [0i32; 3];
    for axis in 0..3 {
        let end = position[axis]
            .checked_add(signed_size[axis])
            .and_then(|v| v.checked_sub(1))
            .ok_or("区域坐标溢出")?;
        min[axis] = position[axis].min(end);
        max[axis] = position[axis].max(end);
    }
    Ok((min, max))
}

fn checked_region_max(min: [i32; 3], size: [u32; 3]) -> Result<[i32; 3], String> {
    let mut max = [0i32; 3];
    for axis in 0..3 {
        let end = (min[axis] as i64)
            .checked_add(size[axis] as i64)
            .and_then(|v| v.checked_sub(1))
            .ok_or("区域坐标溢出")?;
        max[axis] = i32::try_from(end).map_err(|_| "区域坐标溢出".to_string())?;
    }
    Ok(max)
}

fn parse_state_string(state: &str) -> PreviewBlockState {
    let (name, properties) = if let Some(open) = state.find('[') {
        let name = state[..open].to_string();
        let props_str = &state[open + 1..state.len().saturating_sub(1)];
        let mut props = BTreeMap::new();
        for pair in props_str.split(',') {
            if let Some(eq) = pair.find('=') {
                props.insert(pair[..eq].to_string(), pair[eq + 1..].to_string());
            }
        }
        (name, props)
    } else {
        (state.to_string(), BTreeMap::new())
    };
    PreviewBlockState { name, properties }
}

fn unpack_litematic_value(packed: &[i64], index: usize, bits: usize) -> u32 {
    let bit_index = index * bits;
    let long_index = bit_index / 64;
    let bit_offset = bit_index % 64;
    let mask = (1u64 << bits) - 1;
    let long = packed[long_index] as u64;
    let mut value = (long >> bit_offset) & mask;
    if bit_offset + bits > 64 {
        let next_long = packed.get(long_index + 1).copied().unwrap_or(0) as u64;
        value |= (next_long << (64 - bit_offset)) & mask;
    }
    value as u32
}

fn read_varint(bytes: &mut &[u8]) -> Result<u32, String> {
    let mut result = 0u32;
    let mut shift = 0u32;
    loop {
        let &byte = bytes
            .first()
            .ok_or("Sponge BlockData 意外结束")?;
        *bytes = &bytes[1..];
        result |= ((byte as u32) & 0x7f) << shift;
        if (byte & 0x80) == 0 {
            return Ok(result);
        }
        shift += 7;
        if shift >= 32 {
            return Err("Sponge varint 过大".into());
        }
    }
}

// ---------------------------------------------------------------------------
// 安卓命令层
//
// 相对桌面版的三处改动：
//   · 没有 `tauri::State` —— 数据目录、实例根都从 `settings` 直接取；
//   · 没有 `Response` 二进制回传 —— 本层只吐 JSON，体素数据走 base64；
//   · 不导出 palette 与逐区域 chunk 清单 —— 手机端只按「固定视角」取一次
//     降采样体素，把几百万条原始索引搬过 JNI 没有意义。
// ---------------------------------------------------------------------------

fn instances_root() -> Result<PathBuf, String> {
    crate::settings::instances_root_sync()
        .map(PathBuf::from)
        .ok_or_else(|| "实例目录还没准备好".to_string())
}

/// 解析请求里给的来源，返回 (真实路径, 所属实例)。
///
/// 实例来源允许**实例目录内任意相对路径**（不只是 `schematics/`）：
/// 玩家也常把投影放在 `config/`、`saves/` 或整合包根目录，入口是文件页，
/// 只要不逃出实例目录就该能打开。
fn resolve_source(source: &SchematicSource) -> Result<(PathBuf, Option<String>), String> {
    match source {
        SchematicSource::External { path } => {
            use std::path::Component;
            let p = PathBuf::from(path);
            if !p.is_absolute()
                || p.components()
                    .any(|c| matches!(c, Component::ParentDir | Component::CurDir))
            {
                return Err("投影文件必须使用绝对路径".into());
            }
            let ext = p
                .extension()
                .and_then(|e| e.to_str())
                .unwrap_or("")
                .to_ascii_lowercase();
            if !matches!(ext.as_str(), "nbt" | "schem" | "litematic") {
                return Err("不支持的投影文件类型".into());
            }
            let canonical = p.canonicalize().map_err(|_| "投影文件不存在".to_string())?;
            if !canonical.is_file() {
                return Err("投影文件不存在".into());
            }
            Ok((canonical, None))
        }
        SchematicSource::Instance {
            instance_id,
            relative_path,
        } => {
            if Path::new(relative_path)
                .components()
                .any(|c| !matches!(c, Component::Normal(_)))
            {
                return Err("非法实例投影路径".into());
            }
            crate::fsutil::validate_id(instance_id, "实例")?;
            let root = instances_root()?.join(instance_id);
            let candidate = root.join(relative_path);
            let canonical = std::fs::canonicalize(&candidate)
                .map_err(|_| "实例投影文件不存在".to_string())?;
            let canonical_root =
                std::fs::canonicalize(&root).map_err(|_| "实例目录不存在".to_string())?;
            if !canonical.starts_with(&canonical_root) || !canonical.is_file() {
                return Err("非法实例投影路径".into());
            }
            Ok((canonical, Some(instance_id.clone())))
        }
    }
}

/// 打开投影文件并创建预览会话，返回 manifest（尺寸/材料统计/区域清单）。
pub async fn open(source: SchematicSource) -> Result<PreviewManifest, String> {
    let (path, source_instance_id) = resolve_source(&source)?;
    let session = tokio::task::spawn_blocking(move || parse_schematic(&path, source_instance_id))
        .await
        .map_err(|e| e.to_string())??;
    let manifest = session.manifest.clone();
    SESSIONS.insert(manifest.session_id.clone(), session)?;
    Ok(manifest)
}

/// 关闭预览会话，释放内存。
pub fn close(session_id: String) -> Result<(), String> {
    SESSIONS.close(&session_id)
}

// ---------------------------------------------------------------------------
// 固定视角体素导出
// ---------------------------------------------------------------------------

/// 一次最多返回多少个体素。
///
/// 24k 个 × 5 字节 = 120KB，base64 后 160KB —— 走 JNI 字符串正好不卡
/// （`Skin3dHost` 里有过 200KB 级 base64 触发 binder 流量保护把进程杀掉的
/// 记录）。超出就把采样步长翻倍重算，宁可糊一点，不能传不回来。
const MAX_VOXELS: usize = 24_000;

/// 采样步长上限。再大就只剩几个混色点，不如不画。
const MAX_STEP: u32 = 64;

#[derive(Clone, Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct VoxelPayload {
    /// 采样步长：1 表示逐格，4 表示每 4×4×4 取一格。
    pub step: u32,
    /// 原始包围盒尺寸。
    pub size: [u32; 3],
    /// 采样网格尺寸（每轴体素数），层切片的上界就是 `grid[1]`。
    pub grid: [u32; 3],
    /// 体素实际用到的方块名（去 `minecraft:` 前缀），下标对应 `data` 里的 u16。
    /// 只含用到的那些 —— 原始调色板可能有上万条，全传没有意义。
    pub palette: Vec<String>,
    /// 与 `palette` 一一对应的回退色（0xRRGGBB）：没有材质资源时画纯色。
    pub palette_colors: Vec<u32>,
    /// base64：每个体素 5 字节 `[x, y, z, paletteIdx(u16 LE)]`
    /// （坐标是采样网格坐标）。
    pub data: String,
    /// 实际体素数。
    pub count: u32,
}

/// 导出固定视角渲染用的体素。
///
/// 只遍历**非空方块**（不是整个包围盒）：1.28 亿体积的空扫描在手机上要几十秒，
/// 而真实方块数通常只有几十万。每桶（step³）取先遇到的那个非空方块 ——
/// 对「看轮廓 + 数用量」来说足够，也不会把结构糊成一团纯色。
pub fn voxels(session_id: String, max_axis: u32) -> Result<VoxelPayload, String> {
    let session = SESSIONS.get(&session_id)?;
    let max_axis = max_axis.clamp(8, 128);

    let min = session.manifest.min;
    let size = session.manifest.size;
    let longest = size[0].max(size[1]).max(size[2]).max(1);
    let mut step = ((longest as f64) / (max_axis as f64)).ceil().max(1.0) as u32;

    loop {
        let grid = [
            (size[0] + step - 1) / step,
            (size[1] + step - 1) / step,
            (size[2] + step - 1) / step,
        ];

        let mut buckets: HashMap<[u32; 3], u32> = HashMap::new();
        for region in &session.regions {
            for (chunk_pos, chunk) in &region.chunks {
                for (i, index) in chunk.blocks.iter().enumerate() {
                    // 0 恒为空气（见 SessionBuilder::new 的调色板初始化）
                    if *index == 0 {
                        continue;
                    }
                    // 局部索引 = y*256 + z*16 + x（见 SessionRegion::put_block）
                    let local = [
                        (i & 15) as i32,
                        ((i >> 8) & 15) as i32,
                        ((i >> 4) & 15) as i32,
                    ];
                    let world = [
                        chunk_pos[0] * CHUNK_SIZE + local[0],
                        chunk_pos[1] * CHUNK_SIZE + local[1],
                        chunk_pos[2] * CHUNK_SIZE + local[2],
                    ];
                    let bucket = [
                        (world[0] - min[0]) as u32 / step,
                        (world[1] - min[1]) as u32 / step,
                        (world[2] - min[2]) as u32 / step,
                    ];
                    buckets.entry(bucket).or_insert(*index);
                }
            }
        }

        if buckets.len() <= MAX_VOXELS || step >= MAX_STEP {
            return encode_voxels(step, size, grid, buckets, &session.manifest.palette);
        }
        step *= 2;
    }
}

fn encode_voxels(
    step: u32,
    size: [u32; 3],
    grid: [u32; 3],
    buckets: HashMap<[u32; 3], u32>,
    palette: &[PreviewBlockState],
) -> Result<VoxelPayload, String> {
    // 网格坐标塞进 1 字节，所以上限 255；`max_axis` 限了 128，正常不会越界。
    let mut items: Vec<([u32; 3], u32)> = buckets
        .into_iter()
        .filter(|(p, _)| p[0] < 255 && p[1] < 255 && p[2] < 255)
        .collect();
    // 固定顺序：等轴测是画家算法，必须「远 → 近」。观察者在 (+x, +y, +z)
    // 方向，所以 x+y+z 越大越靠近镜头 —— 升序输出，前端直接按序画即可。
    // 同深度再按坐标定序，保证同一份文件每次画面完全一致。
    items.sort_by_key(|(p, _)| (p[0] + p[1] + p[2], p[1], p[2], p[0]));

    // 只导出**实际用到**的调色板条目，并把索引压到 0..n。
    // 原始 palette 是「方块状态」级去重（含朝向等属性），可能上千条；
    // 前端只按方块名查材质，属性差异先不追。
    let mut used: Vec<u32> = items
        .iter()
        .map(|(_, p)| *p)
        .collect::<std::collections::BTreeSet<_>>()
        .into_iter()
        .collect();
    if used.len() > u16::MAX as usize {
        return Err("投影里用到的方块种类过多，无法生成索引".into());
    }
    let lookup: HashMap<u32, u16> = used
        .iter()
        .enumerate()
        .map(|(i, p)| (*p, i as u16))
        .collect();

    let names: Vec<String> = used
        .iter()
        .map(|p| {
            palette
                .get(*p as usize)
                .map(|s| s.name.trim_start_matches("minecraft:").to_string())
                .unwrap_or_else(|| "unknown".to_string())
        })
        .collect();
    let colors: Vec<u32> = used
        .iter()
        .map(|p| {
            palette
                .get(*p as usize)
                .map(|s| block_color(&s.name))
                .unwrap_or(0x8A8A8A)
        })
        .collect();

    let mut bytes: Vec<u8> = Vec::with_capacity(items.len() * 5);
    for (pos, palette_index) in &items {
        let index = lookup.get(palette_index).copied().unwrap_or(0);
        bytes.push(pos[0] as u8);
        bytes.push(pos[1] as u8);
        bytes.push(pos[2] as u8);
        bytes.push((index & 0xFF) as u8);
        bytes.push((index >> 8) as u8);
    }
    // `used` 在闭包外已排序，保证同一份文件每次给的 palette 顺序一致
    used.clear();

    Ok(VoxelPayload {
        step,
        size,
        grid,
        palette: names,
        palette_colors: colors,
        data: base64::engine::general_purpose::STANDARD.encode(&bytes),
        count: items.len() as u32,
    })
}

/// 方块名 → 预览色（0xRRGGBB）。
///
/// 不用真实贴图：桌面端那套要从客户端 jar 抽模型 + 拼图集（722 行，
/// 首次几十秒），手机上只为「看轮廓 + 数用量」付这个代价不值得。
fn block_color(name: &str) -> u32 {
    let raw = name.strip_prefix("minecraft:").unwrap_or(name);

    // 台阶/楼梯/墙/栅栏这些是主材质的变体，颜色应当跟主材质一致。
    // 剥后缀只用于「规则匹配」；染色判定要看原名（`white_carpet` 去掉后缀
    // 就只剩 `white`，颜色词会被当成材质名而漏判）。
    let mut base = raw;
    for suffix in [
        "_slab", "_stairs", "_wall", "_fence_gate", "_fence", "_trapdoor", "_door", "_pane",
    ] {
        if let Some(stripped) = raw.strip_suffix(suffix) {
            base = stripped;
            break;
        }
    }

    // 染色方块：先按颜色词定色，否则 `blue_wool` 会被后面的通用规则抢走
    const DYES: &[(&str, u32)] = &[
        ("light_blue", 0x3AAFD9),
        ("light_gray", 0x8E8E86),
        ("white", 0xE9ECEC),
        ("orange", 0xF07613),
        ("magenta", 0xBD44B3),
        ("yellow", 0xF8C627),
        ("lime", 0x70B919),
        ("pink", 0xED8DAC),
        ("gray", 0x3E4447),
        ("cyan", 0x158991),
        ("purple", 0x792AAC),
        ("blue", 0x35399D),
        ("brown", 0x724728),
        ("green", 0x546D1B),
        ("red", 0xA12722),
        ("black", 0x141519),
    ];

    const RULES: &[(&str, u32)] = &[
        ("grass_block", 0x6A9A3F),
        ("podzol", 0x6B4A25),
        ("mycelium", 0x7C6C76),
        ("coarse_dirt", 0x6E4E33),
        ("farmland", 0x5C4126),
        ("dirt_path", 0x8A7047),
        ("dirt", 0x7B5A3B),
        ("red_sand", 0xD08A4A),
        ("sand", 0xE3D8AE),
        ("gravel", 0x8A8378),
        ("clay", 0xA0A6B4),
        ("terracotta", 0x9A5A3C),
        ("stone_brick", 0x8A8A8A),
        ("smooth_stone", 0x9C9C9C),
        ("mossy_cobblestone", 0x6C7C5C),
        ("cobblestone", 0x7C7C7C),
        ("stone", 0x8A8A8A),
        ("deepslate", 0x4E5157),
        ("blackstone", 0x2E2A2D),
        ("basalt", 0x54565B),
        ("obsidian", 0x2A2237),
        ("netherrack", 0x6E3B3B),
        ("soul_sand", 0x5A4038),
        ("soul_soil", 0x4E3A2E),
        ("glowstone", 0xE0C070),
        ("sandstone", 0xD9C899),
        ("nether_brick", 0x3A2024),
        ("brick", 0x9C5B47),
        ("granite", 0x9B6B5A),
        ("diorite", 0xBFBFBF),
        ("andesite", 0x8A8A85),
        ("tuff", 0x6C6C60),
        ("calcite", 0xD9D9D0),
        ("prismarine", 0x5F9E92),
        ("sea_lantern", 0xC8D8D0),
        ("ice", 0x9CC8E8),
        ("snow", 0xF2F6F8),
        ("water", 0x3F6FD1),
        ("lava", 0xE2601C),
        ("magma", 0x8E3A1C),
        ("glass", 0xBBD8E8),
        ("spruce_log", 0x4A3721),
        ("birch_log", 0xD7CDB4),
        ("jungle_log", 0x5A4526),
        ("acacia_log", 0x6B4A32),
        ("dark_oak_log", 0x3E2B17),
        ("cherry_log", 0x8A5A50),
        ("oak_log", 0x6B4F2A),
        ("_log", 0x5B4226),
        ("spruce_planks", 0x7A5A38),
        ("birch_planks", 0xD7C89A),
        ("jungle_planks", 0xA87A50),
        ("acacia_planks", 0xB5652F),
        ("dark_oak_planks", 0x4A3018),
        ("oak_planks", 0xB08C57),
        ("_planks", 0xA57C4C),
        ("leaves", 0x4E8A35),
        ("iron_block", 0xD8D8D8),
        ("gold_block", 0xF0C844),
        ("diamond_block", 0x5FD8C4),
        ("emerald_block", 0x40C460),
        ("netherite_block", 0x44393C),
        ("copper", 0xC06A44),
        ("redstone", 0xB03030),
        ("rail", 0x9A9A9A),
        ("torch", 0xE8C060),
        ("cactus", 0x3F7A34),
        ("pumpkin", 0xD98A2B),
        ("melon", 0x6B9A35),
        ("bookshelf", 0x8A6A42),
        ("chest", 0x8A6231),
        ("furnace", 0x8A8A8A),
        ("crafting_table", 0xA87C4A),
        ("bed", 0xB03A3A),
        ("carpet", 0xCCCCCC),
        ("banner", 0xCCCCCC),
        ("concrete", 0x8C8C8C),
        ("wool", 0xDDDDDD),
    ];

    let dyed = [
        "wool",
        "concrete",
        "terracotta",
        "carpet",
        "stained_glass",
        "bed",
        "banner",
        "shulker_box",
    ]
    .iter()
    .any(|kind| raw.contains(kind));
    if dyed {
        for (word, color) in DYES {
            if raw.starts_with(word) || raw.contains(&format!("_{word}")) {
                return *color;
            }
        }
    }

    for (key, color) in RULES {
        if base.contains(key) {
            return *color;
        }
    }

    // 木材变体：`oak_slab` 剥出来是 `oak`，规则表里只有 `oak_planks`
    if base != raw {
        let planks = format!("{base}_planks");
        for (key, color) in RULES {
            if planks.contains(key) {
                return *color;
            }
        }
    }

    // 兜底：按名字哈希出一个柔和的色（同名字永远同色，方便前后对照）
    let mut hash: u32 = 2166136261;
    for b in raw.bytes() {
        hash ^= b as u32;
        hash = hash.wrapping_mul(16777619);
    }
    let hue = (hash % 360) as f32 / 360.0;
    let (r, g, b) = hsv_to_rgb(hue, 0.28, 0.72);
    ((r as u32) << 16) | ((g as u32) << 8) | b as u32
}

fn hsv_to_rgb(h: f32, s: f32, v: f32) -> (u8, u8, u8) {
    let i = (h * 6.0).floor();
    let f = h * 6.0 - i;
    let p = v * (1.0 - s);
    let q = v * (1.0 - f * s);
    let t = v * (1.0 - (1.0 - f) * s);
    let (r, g, b) = match (i as i32) % 6 {
        0 => (v, t, p),
        1 => (q, v, p),
        2 => (p, v, t),
        3 => (p, q, v),
        4 => (t, p, v),
        _ => (v, p, q),
    };
    (
        (r * 255.0).round() as u8,
        (g * 255.0).round() as u8,
        (b * 255.0).round() as u8,
    )
}

#[cfg(test)]
mod tests {
    use super::*;

    fn meta() -> ManifestMetadata {
        ManifestMetadata {
            source_path: "x".into(),
            source_instance_id: None,
            file_name: "x".into(),
            format: "litematic".into(),
            format_version: 6,
            data_version: None,
            name: None,
            description: None,
            author: None,
            created_at: None,
            modified_at: None,
            entity_count: 0,
            block_entity_count: 0,
        }
    }

    /// 部分导出工具（和一些老 .schem）不写 Version，字段齐全时按 v2 语义兜底解析
    #[test]
    fn sponge_without_version_falls_back_to_v2() {
        let file = SpongeFile {
            Schematic: None,
            Version: None,
            Width: Some(2),
            Height: Some(1),
            Length: Some(1),
            Offset: None,
            Blocks: None,
            Palette: Some(BTreeMap::from([("minecraft:stone".to_string(), 0)])),
            BlockData: Some(fastnbt::ByteArray::new(vec![0i8, 0i8])),
            Data: None,
            Metadata: None,
            DataVersion: None,
        };
        let session = parse_sponge(file, "a.schem".into(), "a.schem".into(), None)
            .expect("缺 Version 但结构完整时应能解析");
        assert_eq!(session.manifest.format, "schem_v2");
        assert_eq!(session.manifest.format_version, 2);
    }

    /// 版本号存在但不受支持时仍要明确拒绝，不能静默按 v2 糊过去
    #[test]
    fn sponge_rejects_unknown_version() {
        let file = SpongeFile {
            Schematic: None,
            Version: Some(9),
            Width: Some(1),
            Height: Some(1),
            Length: Some(1),
            Offset: None,
            Blocks: None,
            Palette: Some(BTreeMap::from([("minecraft:stone".to_string(), 0)])),
            BlockData: Some(fastnbt::ByteArray::new(vec![0i8])),
            Data: None,
            Metadata: None,
            DataVersion: None,
        };
        let err = parse_sponge(file, "a.schem".into(), "a.schem".into(), None)
            .err()
            .expect("未知版本应当报错");
        assert!(err.contains("不支持的 Sponge 投影版本 9"), "{err}");
    }

    fn session_with_two_blocks() -> PreviewSession {
        let mut builder = SessionBuilder::new();
        let stone = builder.palette_index(PreviewBlockState {
            name: "minecraft:stone".into(),
            properties: Default::default(),
        });
        let mut region = builder
            .new_region("r".into(), "R".into(), [0, 0, 0], [16, 16, 16], [0, 0, 0])
            .unwrap();
        region.put_block([0, 0, 0], stone);
        region.put_block([15, 15, 15], stone);
        builder.finish_region(region);
        builder.finish(meta()).unwrap()
    }

    #[test]
    fn voxels_only_include_non_air_blocks() {
        let session = session_with_two_blocks();
        let id = session.manifest.session_id.clone();
        SESSIONS.insert(id.clone(), session).unwrap();
        let payload = voxels(id, 64).unwrap();
        assert_eq!(payload.count, 2);
        assert_eq!(payload.step, 1, "16³ 在 64 网格内不需要降采样");
        assert_eq!(payload.palette.len(), 1, "体素里只用到 stone 一种方块");
        assert_eq!(payload.palette[0], "stone");
        // 2 个体素 × 5 字节 = 10 字节 → base64 补到 16 个字符
        assert_eq!(payload.data.len(), 16);
    }


    #[test]
    fn block_color_is_stable_and_material_aware() {
        assert_eq!(block_color("minecraft:stone"), block_color("stone"));
        assert_eq!(block_color("minecraft:oak_planks"), block_color("oak_planks"));
        // 台阶跟主材质同色
        assert_eq!(block_color("oak_planks"), block_color("oak_slab"));
        // 染色变体要能区分开
        assert_ne!(block_color("red_wool"), block_color("blue_wool"));
        assert_ne!(block_color("light_blue_wool"), block_color("blue_wool"));
    }
}
