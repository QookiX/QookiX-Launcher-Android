package com.zhayi.qookix.compose.pages

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zhayi.qookix.compose.bridge.QookixApi
import com.zhayi.qookix.compose.bridge.RustBridge
import com.zhayi.qookix.compose.bridge.closeSchematic
import com.zhayi.qookix.compose.bridge.openInstanceSchematic
import com.zhayi.qookix.compose.bridge.schematicVoxels
import com.zhayi.qookix.compose.theme.QkSpacing
import com.zhayi.qookix.compose.ui.QkButton
import com.zhayi.qookix.compose.ui.QkButtonTone
import com.zhayi.qookix.compose.ui.QkEmpty
import com.zhayi.qookix.compose.ui.QkFeedback
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import kotlin.math.min

/**
 * 投影预览 —— 固定视角 + 方块用量。
 *
 * ## 为什么不做自由 3D
 *
 * 桌面端用 three.js 转着看是合理的：鼠标 + 大屏。手机上「转」这件事本身
 * 就费劲（触摸拖拽 + 屏幕小），而玩家打开投影的真实动机是**这是不是我
 * 要的那个**、**材料够不够**。所以这里只给三个固定视角：
 *
 *   · 等轴测（默认）：看整体轮廓
 *   · 俯视：看平面布局，配合层切片就是逐层剖面
 *   · 正视：看立面/立面高度
 *
 * 渲染是一次性画进 Bitmap（软件 Canvas，不用 WebGL）：
 *   · 24k 个降采样体素 × 3 个面，后台线程画一次约几十~几百 ms；
 *   · 缩放/平移只改 `graphicsLayer`，不触发重绘；
 *   · 比「WebView + three.js」省掉一整套 JSBridge 与进程间传图。
 *
 * ## 数据从哪来
 *
 * `schematic_open` 给 manifest（尺寸/材料用量/区域数），
 * `schematic_voxels` 给**降采样后**的体素（base64，每体素 4 字节），
 * 体素已按等轴测的画家顺序（x+y+z 升序）排好，前端直接按序画。
 */
internal fun isSchematicFile(name: String): Boolean {
    val ext = name.substringAfterLast('.', "").lowercase()
    return ext == "litematic" || ext == "schem" || ext == "schematic"
}

/** 固定视角。 */
internal enum class SchematicView(val label: String) {
    Iso("等轴测"),
    Top("俯视"),
    Front("正视"),
}

private data class MaterialUi(
    val name: String,
    val count: Long,
    val color: Int,
)

private data class SchematicManifestUi(
    val sessionId: String,
    val fileName: String,
    val format: String,
    val size: IntArray,
    val blockCount: Long,
    val regionCount: Int,
    val materials: List<MaterialUi>,
    val name: String?,
    val author: String?,
)

/** 降采样后的体素（按 x+y+z 升序，直接画）。 */
private class VoxelSet(
    val step: Int,
    val size: IntArray,
    val grid: IntArray,
    val colors: IntArray,
    val xs: IntArray,
    val ys: IntArray,
    val zs: IntArray,
    val colorIndex: ByteArray,
    val count: Int,
)

private data class SchematicPreviewUiState(
    val loading: Boolean = false,
    val error: String? = null,
    val manifest: SchematicManifestUi? = null,
    val voxels: VoxelSet? = null,
)

@Composable
internal fun SchematicPreviewRoute(
    bridge: RustBridge,
    bridgeReady: Boolean,
    instanceId: String,
    relativePath: String,
    onCopyText: (String) -> Unit,
) {
    val api = remember(bridge) { QookixApi(bridge) }
    var state by remember(instanceId, relativePath) { mutableStateOf(SchematicPreviewUiState(loading = true)) }
    var session by remember(instanceId, relativePath) { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableStateOf(0) }

    LaunchedEffect(bridgeReady, instanceId, relativePath, reloadKey) {
        if (!bridgeReady) return@LaunchedEffect
        state = SchematicPreviewUiState(loading = true)
        api.openInstanceSchematic(instanceId, relativePath) { r ->
            r.fold(
                onSuccess = { o ->
                    val manifest = parseManifest(o) ?: run {
                        state = state.copy(loading = false, error = "投影信息解析失败")
                        return@fold
                    }
                    session?.let { api.closeSchematic(it) }
                    session = manifest.sessionId
                    state = state.copy(loading = true, manifest = manifest)
                    api.schematicVoxels(manifest.sessionId, maxAxis = 64) { vr ->
                        vr.fold(
                            onSuccess = { vo ->
                                state = state.copy(
                                    loading = false,
                                    voxels = parseVoxels(vo),
                                    error = if (vo.optString("data").isBlank()) "投影里没有方块" else null,
                                )
                            },
                            onFailure = { e ->
                                state = state.copy(loading = false, error = e.message ?: "读取体素失败")
                            },
                        )
                    }
                },
                onFailure = { e ->
                    state = state.copy(
                        loading = false,
                        error = e.message ?: "打开投影失败",
                    )
                },
            )
        }
    }

    // 退出页面就释放 Rust 侧的整份投影（会话池最多 2 份，不关会挤掉下一次打开）
    DisposableEffect(Unit) {
        onDispose { session?.let { api.closeSchematic(it) } }
    }

    SchematicPreviewPage(
        state = state,
        fileName = relativePath.substringAfterLast('/'),
        onRetry = { reloadKey++ },
        onCopyText = onCopyText,
    )
}

@Composable
private fun SchematicPreviewPage(
    state: SchematicPreviewUiState,
    fileName: String,
    onRetry: () -> Unit,
    onCopyText: (String) -> Unit,
) {
    var view by remember { mutableStateOf(SchematicView.Iso) }
    var layer by remember { mutableStateOf<Int?>(null) }
    var zoom by remember { mutableStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    val manifest = state.manifest
    // 竖屏搜索时键盘会把上下布局压到没地方看结果 —— 键盘一出来就把预览区收掉，
    // 把高度全让给清单（横屏是左右两栏，不受影响）。
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        // 横屏/平板走左右两栏；竖屏把清单放到图下面 ——
        // 竖屏两栏各只剩 ~180dp，标题和数字会被挤成竖排（实测）。
        val wide = maxWidth >= 700.dp
        Column(modifier = Modifier.fillMaxSize()) {
            // ── 信息条：文件名 + 尺寸/用量 + 重新解析 ────────────────
            // 返回交给顶栏（NavDestination 自带），这里不再放第二个返回箭头
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = QkSpacing.sm, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = manifest?.fileName ?: fileName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = subtitleOf(manifest, state.voxels),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (state.loading) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(QkSpacing.xs))
                }
                QkButton(
                    text = "重新解析",
                    onClick = onRetry,
                    tone = QkButtonTone.Text,
                    enabled = !state.loading,
                    compact = true,
                )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            when {
                state.error != null && manifest == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    QkEmpty(
                        text = state.error,
                        hint = "投影文件可能损坏，或者不是 .litematic / .schem 格式",
                        actionText = "重试",
                        onAction = onRetry,
                    )
                }
                manifest == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                wide -> Row(modifier = Modifier.fillMaxSize()) {
                    PreviewPane(
                        voxels = state.voxels,
                        view = view,
                        layer = layer,
                        zoom = zoom,
                        pan = pan,
                        onViewChange = {
                            view = it
                            zoom = 1f
                            pan = Offset.Zero
                        },
                        onLayerChange = { layer = it },
                        onTransform = { z, p ->
                            zoom = (zoom * z).coerceIn(1f, 6f)
                            pan = if (zoom <= 1.01f) Offset.Zero else pan + p
                        },
                        onResetZoom = {
                            zoom = 1f
                            pan = Offset.Zero
                        },
                        modifier = Modifier.weight(1.25f).fillMaxHeight(),
                    )
                    VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    MaterialPanel(
                        manifest = manifest,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        onCopyText = onCopyText,
                    )
                }
                else -> Column(modifier = Modifier.fillMaxSize()) {
                    if (!imeVisible) PreviewPane(
                        voxels = state.voxels,
                        view = view,
                        layer = layer,
                        zoom = zoom,
                        pan = pan,
                        onViewChange = {
                            view = it
                            zoom = 1f
                            pan = Offset.Zero
                        },
                        onLayerChange = { layer = it },
                        onTransform = { z, p ->
                            zoom = (zoom * z).coerceIn(1f, 6f)
                            pan = if (zoom <= 1.01f) Offset.Zero else pan + p
                        },
                        onResetZoom = {
                            zoom = 1f
                            pan = Offset.Zero
                        },
                        modifier = Modifier.weight(1.15f).fillMaxWidth(),
                    )
                    if (!imeVisible) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    MaterialPanel(
                        manifest = manifest,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        onCopyText = onCopyText,
                    )
                }
            }
        }
    }
}

private fun subtitleOf(manifest: SchematicManifestUi?, voxels: VoxelSet?): String {
    if (manifest == null) return "正在解析…"
    val size = "${manifest.size[0]}×${manifest.size[1]}×${manifest.size[2]}"
    val step = voxels?.step ?: 1
    val sampled = if (step > 1) " · 采样 1/$step（体素 ${voxels?.count ?: 0} 个）" else ""
    val regions = if (manifest.regionCount > 1) " · ${manifest.regionCount} 个区域" else ""
    return "$size · ${formatCount(manifest.blockCount)} 块$regions$sampled"
}

// ───────────────────────────────────────────────────────────────────────────
// 画面
// ───────────────────────────────────────────────────────────────────────────

/**
 * 预览区：三个固定视角 + 画面 + 层切片。
 *
 * 抽成独立 composable 是因为竖屏/横屏两套布局要共用它 ——
 * 「竖屏上下排、横屏左右分」只在外面换个方向，内部一行代码都不用改。
 */
@Composable
private fun PreviewPane(
    voxels: VoxelSet?,
    view: SchematicView,
    layer: Int?,
    zoom: Float,
    pan: Offset,
    onViewChange: (SchematicView) -> Unit,
    onLayerChange: (Int?) -> Unit,
    onTransform: (Float, Offset) -> Unit,
    onResetZoom: () -> Unit,
    modifier: Modifier,
) {
    Column(
        modifier = modifier.padding(QkSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(QkSpacing.xs),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SchematicView.entries.forEach { v ->
                FilterChip(
                    selected = view == v,
                    onClick = { onViewChange(v) },
                    label = { Text(v.label, style = MaterialTheme.typography.labelMedium) },
                )
                Spacer(Modifier.width(QkSpacing.xxs))
            }
            Spacer(Modifier.weight(1f))
            if (zoom > 1.01f) {
                QkButton(
                    text = "重置",
                    onClick = onResetZoom,
                    tone = QkButtonTone.Text,
                    compact = true,
                )
            }
        }
        VoxelCanvas(
            voxels = voxels,
            view = view,
            layer = layer,
            zoom = zoom,
            pan = pan,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            onTransform = onTransform,
        )
        LayerSlider(
            gridY = voxels?.grid?.get(1) ?: 1,
            layer = layer,
            onChange = onLayerChange,
        )
    }
}

@Composable
private fun VoxelCanvas(
    voxels: VoxelSet?,
    view: SchematicView,
    layer: Int?,
    zoom: Float,
    pan: Offset,
    modifier: Modifier,
    onTransform: (zoom: Float, pan: Offset) -> Unit,
) {
    BoxWithConstraints(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        val density = LocalDensity.current
        val wPx = with(density) { maxWidth.roundToPx() }
        val hPx = with(density) { maxHeight.roundToPx() }

        val image by produceState<ImageBitmap?>(null, voxels, view, layer, wPx, hPx) {
            value = if (voxels == null || wPx <= 0 || hPx <= 0) {
                null
            } else {
                withContext(Dispatchers.Default) {
                    renderVoxels(voxels, view, layer, wPx, hPx).asImageBitmap()
                }
            }
        }

        image?.let { bmp ->
            Image(
                bitmap = bmp,
                contentDescription = "投影${view.label}预览",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = zoom
                        scaleY = zoom
                        translationX = pan.x
                        translationY = pan.y
                    },
            )
        }

        if (voxels == null) {
            Text(
                text = "正在生成预览…",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.Center),
            )
        }

        // 双指缩放 / 拖动：只改图形层，不重画 Bitmap
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(voxels) {
                    detectTransformGestures { _, p, z, _ -> onTransform(z, p) }
                },
        )
    }
}

@Composable
private fun LayerSlider(
    gridY: Int,
    layer: Int?,
    onChange: (Int?) -> Unit,
) {
    val maxY = gridY.coerceAtLeast(1)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "层切片",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(QkSpacing.xs))
        Slider(
            value = (layer ?: maxY).toFloat(),
            onValueChange = { v ->
                val y = v.toInt()
                onChange(if (y >= maxY) null else y)
            },
            valueRange = 0f..maxY.toFloat(),
            steps = (maxY - 1).coerceAtLeast(0),
            modifier = Modifier.weight(1f),
        )
        Text(
            // 竖屏一行只有这么宽，写「第 3 / 12 层」会被挤成两行
            text = layer?.let { "${it + 1}/$maxY" } ?: "全部",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

// ───────────────────────────────────────────────────────────────────────────
// 材料清单
// ───────────────────────────────────────────────────────────────────────────

@Composable
private fun MaterialPanel(
    manifest: SchematicManifestUi,
    modifier: Modifier,
    onCopyText: (String) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var byCount by remember { mutableStateOf(true) }

    val filtered = remember(manifest.materials, query, byCount) {
        manifest.materials
            .filter { query.isBlank() || it.name.contains(query, ignoreCase = true) }
            .let { list -> if (byCount) list.sortedByDescending { it.count } else list.sortedBy { it.name } }
    }

    Column(modifier = modifier.padding(QkSpacing.sm), verticalArrangement = Arrangement.spacedBy(QkSpacing.xs)) {
        // 标题与按钮**分两行**：竖屏单列只有 ~180dp 宽，标题 + 两个按钮挤一行
        // 会被压成竖排（实测过），所以按钮单独一行、文案也缩短。
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "方块用量",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
                maxLines = 1,
            )
            QkButton(
                text = if (byCount) "按数量" else "按名称",
                onClick = { byCount = !byCount },
                tone = QkButtonTone.Text,
                compact = true,
            )
            QkButton(
                text = "复制",
                onClick = {
                    onCopyText(buildMaterialText(manifest, filtered))
                    QkFeedback.show("已复制 ${filtered.size} 项")
                },
                tone = QkButtonTone.Tonal,
                compact = true,
            )
        }
        Text(
            text = "${manifest.materials.size} 种 · 共 ${formatCount(manifest.blockCount)} 块",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            placeholder = { Text("搜索方块，如 stone / 羊毛", style = MaterialTheme.typography.bodySmall) },
            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            modifier = Modifier.fillMaxWidth(),
        )
        when {
            filtered.isEmpty() -> Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                QkEmpty(text = if (query.isBlank()) "没有方块" else "没有匹配的方块", hint = "换个关键词试试")
            }
            else -> LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(filtered, key = { it.name }) { m ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(14.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(rgb(m.color)),
                        )
                        Spacer(Modifier.width(QkSpacing.xs))
                        Text(
                            text = m.name.removePrefix("minecraft:"),
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = formatCount(m.count),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }
    }
}

private fun buildMaterialText(manifest: SchematicManifestUi, list: List<MaterialUi>): String = buildString {
    append("方块用量（共 ${manifest.blockCount} 块，${manifest.materials.size} 种）\n")
    list.forEach {
        append(it.name).append(" ×").append(it.count).append('\n')
    }
}

private fun formatCount(n: Long): String = when {
    n >= 10_000 -> String.format(java.util.Locale.US, "%.1f万", n / 10_000.0)
    else -> String.format(java.util.Locale.US, "%,d", n)
}

private fun rgb(color: Int): Color = Color(
    red = ((color shr 16) and 0xFF) / 255f,
    green = ((color shr 8) and 0xFF) / 255f,
    blue = (color and 0xFF) / 255f,
)

// ───────────────────────────────────────────────────────────────────────────
// JSON → 模型
// ───────────────────────────────────────────────────────────────────────────

private fun parseInt3(o: JSONObject, key: String): IntArray {
    val a = o.optJSONArray(key) ?: return intArrayOf(1, 1, 1)
    return IntArray(3) { i -> a.optInt(i, 1) }
}

private fun parseManifest(o: JSONObject): SchematicManifestUi? {
    val sid = o.optString("sessionId")
    if (sid.isBlank()) return null
    val materialArr = o.optJSONArray("materials")
    val materials = buildList {
        if (materialArr != null) {
            for (i in 0 until materialArr.length()) {
                val m = materialArr.optJSONObject(i) ?: continue
                val name = m.optString("name")
                if (name.isBlank()) continue
                add(
                    MaterialUi(
                        name = name,
                        count = m.optLong("count", 0L),
                        color = m.optInt("color", 0x8A8A8A),
                    ),
                )
            }
        }
    }
    val regions = o.optJSONArray("regions")?.length() ?: 0
    return SchematicManifestUi(
        sessionId = sid,
        fileName = o.optString("fileName").ifBlank { "schematic" },
        format = o.optString("format"),
        size = parseInt3(o, "size"),
        blockCount = o.optLong("blockCount", 0L),
        regionCount = regions,
        materials = materials,
        name = o.optString("name").ifBlank { null },
        author = o.optString("author").ifBlank { null },
    )
}

private fun parseVoxels(o: JSONObject): VoxelSet? {
    val raw = o.optString("data")
    if (raw.isBlank()) return null
    val bytes = runCatching { Base64.decode(raw, Base64.DEFAULT) }.getOrNull() ?: return null
    val count = bytes.size / 4
    val xs = IntArray(count)
    val ys = IntArray(count)
    val zs = IntArray(count)
    val ci = ByteArray(count)
    for (i in 0 until count) {
        val at = i * 4
        xs[i] = bytes[at].toInt() and 0xFF
        ys[i] = bytes[at + 1].toInt() and 0xFF
        zs[i] = bytes[at + 2].toInt() and 0xFF
        ci[i] = bytes[at + 3]
    }
    val colorsArr = o.optJSONArray("colors")
    val colors = IntArray(colorsArr?.length() ?: 0) { i -> colorsArr!!.optInt(i, 0x8A8A8A) }
    return VoxelSet(
        step = o.optInt("step", 1),
        size = parseInt3(o, "size"),
        grid = parseInt3(o, "grid"),
        colors = colors,
        xs = xs,
        ys = ys,
        zs = zs,
        colorIndex = ci,
        count = count,
    )
}

// ───────────────────────────────────────────────────────────────────────────
// Bitmap 渲染
// ───────────────────────────────────────────────────────────────────────────

private fun renderVoxels(
    voxels: VoxelSet,
    view: SchematicView,
    layer: Int?,
    width: Int,
    height: Int,
): Bitmap {
    val bmp = Bitmap.createBitmap(width.coerceAtLeast(1), height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    if (voxels.count == 0) return bmp
    when (view) {
        SchematicView.Iso -> drawIso(canvas, voxels, layer, width, height)
        SchematicView.Top -> drawFlat(canvas, voxels, layer, width, height, topDown = true)
        SchematicView.Front -> drawFlat(canvas, voxels, layer, width, height, topDown = false)
    }
    return bmp
}

private fun shade(color: Int, k: Float): Int {
    val r = (((color shr 16) and 0xFF) * k).toInt().coerceIn(0, 255)
    val g = (((color shr 8) and 0xFF) * k).toInt().coerceIn(0, 255)
    val b = ((color and 0xFF) * k).toInt().coerceIn(0, 255)
    return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
}

private fun voxelColor(voxels: VoxelSet, index: Int): Int {
    val ci = voxels.colorIndex[index].toInt() and 0xFF
    val rgb = if (ci in voxels.colors.indices) voxels.colors[ci] else 0x8A8A8A
    // ⚠️ 必须补 alpha：后端给的是 0xRRGGBB，直接塞给 Paint 就是 alpha=0，
    // 平面视角整屏空白（等轴测因为走 shade() 重新拼了 0xFF 才没暴露）。
    return (0xFF shl 24) or rgb
}

/**
 * 等轴测：2:1 菱形投影。
 *
 * 屏幕坐标：`px = (x - z) * halfW`，`py = (x + z) * halfH - y * blockH`
 * （blockH = 2 * halfH，一个方块高 = 半个块宽 —— 就是经典 MC 等轴测比例）。
 *
 * 体素已由后端按 `x+y+z` 升序排好，这里直接按序画就是正确的遮挡关系：
 * 观察者在 (+x, +y, +z) 方向，键越大越靠近镜头。
 */
private fun drawIso(canvas: Canvas, voxels: VoxelSet, layer: Int?, w: Int, h: Int) {
    val gx = voxels.grid[0].coerceAtLeast(1)
    val gy = voxels.grid[1].coerceAtLeast(1)
    val gz = voxels.grid[2].coerceAtLeast(1)

    // 理论包围：宽 (gx+gz)*halfW，高 (gx+gz)*halfH + gy*blockH
    val cellW = min(
        2f * w / (gx + gz),
        h / ((gx + gz) / 4f + gy / 2f + 0.5f),
    ) * 0.94f
    if (cellW <= 0.5f) return
    val halfW = cellW / 2f
    val halfH = cellW / 4f
    val blockH = cellW / 2f

    val minPx = -gz * halfW
    val maxPx = gx * halfW
    val minPy = -gy * blockH
    val maxPy = (gx + gz) * halfH
    val ox = (w - (maxPx - minPx)) / 2f - minPx
    val oy = (h - (maxPy - minPy)) / 2f - minPy

    fun px(x: Int, z: Int) = ox + (x - z) * halfW
    fun py(x: Int, y: Float, z: Int) = oy + (x + z) * halfH - y * blockH

    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    val path = Path()
    for (i in 0 until voxels.count) {
        val y = voxels.ys[i]
        if (layer != null && y != layer) continue
        val x = voxels.xs[i]
        val z = voxels.zs[i]
        val c = voxelColor(voxels, i)

        // 顶面（y+1 平面）
        path.reset()
        path.moveTo(px(x, z), py(x, y + 1f, z))
        path.lineTo(px(x + 1, z), py(x + 1, y + 1f, z))
        path.lineTo(px(x + 1, z + 1), py(x + 1, y + 1f, z + 1))
        path.lineTo(px(x, z + 1), py(x, y + 1f, z + 1))
        path.close()
        paint.color = shade(c, 1.0f)
        canvas.drawPath(path, paint)

        // 右面（x+1 平面）
        path.reset()
        path.moveTo(px(x + 1, z), py(x + 1, y.toFloat(), z))
        path.lineTo(px(x + 1, z), py(x + 1, y + 1f, z))
        path.lineTo(px(x + 1, z + 1), py(x + 1, y + 1f, z + 1))
        path.lineTo(px(x + 1, z + 1), py(x + 1, y.toFloat(), z + 1))
        path.close()
        paint.color = shade(c, 0.78f)
        canvas.drawPath(path, paint)

        // 左面（z+1 平面）
        path.reset()
        path.moveTo(px(x, z + 1), py(x, y.toFloat(), z + 1))
        path.lineTo(px(x, z + 1), py(x, y + 1f, z + 1))
        path.lineTo(px(x + 1, z + 1), py(x + 1, y + 1f, z + 1))
        path.lineTo(px(x + 1, z + 1), py(x + 1, y.toFloat(), z + 1))
        path.close()
        paint.color = shade(c, 0.62f)
        canvas.drawPath(path, paint)
    }
}

/**
 * 平面视角：俯视（每列取最高）或正视（每列取最南）。
 *
 * @param topDown true = 从上往下看（屏幕 y 用 z），false = 从南往北看（屏幕 y 用 y）
 */
private fun drawFlat(
    canvas: Canvas,
    voxels: VoxelSet,
    layer: Int?,
    w: Int,
    h: Int,
    topDown: Boolean,
) {
    val gx = voxels.grid[0].coerceAtLeast(1)
    val gy = voxels.grid[1].coerceAtLeast(1)
    val gz = voxels.grid[2].coerceAtLeast(1)
    val rows = if (topDown) gz else gy
    val cols = gx
    val cell = min(w.toFloat() / cols, h.toFloat() / rows) * 0.94f
    if (cell <= 0.5f) return
    val ox = (w - cols * cell) / 2f
    val oy = (h - rows * cell) / 2f

    // 每列挑一个代表方块：俯视挑 y 最大，正视挑 z 最大
    val pick = IntArray(cols * rows) { -1 }
    for (i in 0 until voxels.count) {
        val y = voxels.ys[i]
        if (layer != null && y != layer) continue
        val x = voxels.xs[i]
        val z = voxels.zs[i]
        if (x >= cols) continue
        val row = if (topDown) z else y
        if (row >= rows) continue
        val k = x * rows + row
        val cur = pick[k]
        if (cur < 0) {
            pick[k] = i
        } else {
            val better = if (topDown) y > voxels.ys[cur] else z > voxels.zs[cur]
            if (better) pick[k] = i
        }
    }

    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    for (k in pick.indices) {
        val i = pick[k]
        if (i < 0) continue
        val x = voxels.xs[i]
        val row = if (topDown) voxels.zs[i] else voxels.ys[i]
        // 俯视：z 越大越靠南，画在下方；正视：y 越大越高，画在上方 —— 两种都把
        // 网格坐标翻成屏幕坐标，所以是同一个表达式。
        val top = (rows - 1 - row) * cell
        val left = x * cell
        paint.color = voxelColor(voxels, i)
        canvas.drawRect(ox + left, oy + top, ox + left + cell + 0.3f, oy + top + cell + 0.3f, paint)
    }
}
