package com.zhayi.qookix.compose.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalContext
import android.content.Context
import android.os.Build
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.zhayi.qookix.compose.UiPrefs
import com.zhayi.qookix.compose.motion.QookiX
import com.zhayi.qookix.compose.theme.QkRadius
import com.zhayi.qookix.compose.theme.QkSpacing
import com.zhayi.qookix.compose.theme.qkPressable
import com.zhayi.qookix.compose.theme.toHsl

/** 可变坐标容器：在 `onGloballyPositioned` 里原地更新并在 Draw 阶段同步读取，不触发重组与下一帧布局。 */
class QkOffsetHolder(var x: Float = 0f, var y: Float = 0f)

/** 全局背景信息，供卡片做磨砂采样时同步对齐同一张预模糊图层。 */
class QkBackdrop(
    val imagePath: String,
    /** 氛围背景容器的尺寸（像素）。 */
    var rootSize: IntSize,
    /** 氛围背景容器在窗口根坐标中的原点（像素）；外层可能有 inset/padding 偏移。 */
    val origin: IntOffset = IntOffset.Zero,
    /** 同帧同步坐标引用（避免 `mutableStateOf` 带来的 1 帧滞后）。 */
    val originHolder: QkOffsetHolder = QkOffsetHolder(origin.x.toFloat(), origin.y.toFloat()),
    /** 当前泛光强度（0..1，随开关过渡）；卡片内复刻背景时同步使用。 */
    var glowAlpha: Float = 1f,
    /** 由 [QkAmbientBackground] 统一录制并模糊一次的共享背景图层。 */
    var blurredLayer: GraphicsLayer? = null,
    /** 背景根容器的实时坐标（配合 `DrawModifierNode` 同步换算卡片相对位置）。 */
    var rootCoordinates: LayoutCoordinates? = null,
)

/** 由 QkAmbientBackground 提供；不在氛围背景内（例如独立 Dialog）时为 null。 */
val LocalQkBackdrop = compositionLocalOf<QkBackdrop?> { null }

/**
 * 标准卡片。
 *
 * 支持“磨砂卡片”效果（外观 → 卡片效果）：
 *   - 开启且设置了背景图时，卡片内绘制一张与屏幕对齐、经过与真实背景相同
 *     「底图 + 泛光 + scrim + 亮度」处理的模糊副本，再压暗色磨砂底色；
 *   - 没有背景图时透出氛围背景，叠加随主题变化的磨砂底色与斜向高光；
 *   - 强度越高越模糊、磨砂底色越实；关闭后恢复接近实色的普通卡片。
 *
 * @param onClick 传了就带**按压回弹**（`qkPressable`）并可点击；不传就是纯展示容器。
 * @param contentPadding 默认 `QkSpacing.md`（16dp），需要更紧凑时传 `QkSpacing.sm`。
 */
@Composable
fun QkCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    color: Color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.88f),
    shape: Shape = RoundedCornerShape(QkRadius.card),
    border: BorderStroke? = BorderStroke(
        width = 1.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.32f),
    ),
    contentPadding: PaddingValues = PaddingValues(QkSpacing.md),
    animateSize: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val clickMod = if (onClick != null) Modifier.qkPressable { onClick() } else Modifier
    Surface(
        modifier = modifier.clip(shape).then(clickMod),
        shape = shape,
        color = Color.Transparent,
        border = border,
    ) {
        Box {
            QkFrostedCardLayers(shape, color)
            val sizeMod = if (animateSize) Modifier.animateContentSize(animationSpec = QookiX.layoutSpec()) else Modifier
            Column(sizeMod.padding(contentPadding), content = content)
        }
    }
}

/**
 * 卡片容器表面色：内容层现在总是自己绘制“普通底 / 磨砂底”的过渡，
 * Surface 本身保持透明，便于开关磨砂时平滑淡入淡出。
 */
@Composable
fun qkFrostedSurfaceColor(@Suppress("UNUSED_PARAMETER") color: Color): Color = Color.Transparent

/**
 * 自绘卡片使用的磨砂 Surface 容器：与 [QkCard] 共享同一套底色/磨砂过渡与描边，
 * content 为 BoxScope，适合原有直接用 Surface 搭建的自定义布局。
 */
@Composable
fun QkFrostedSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(QkRadius.card),
    color: Color = MaterialTheme.colorScheme.surfaceContainer,
    border: BorderStroke? = BorderStroke(
        width = 1.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.32f),
    ),
    content: @Composable BoxScope.() -> Unit,
) {
    Surface(
        modifier = modifier.clip(shape),
        shape = shape,
        color = qkFrostedSurfaceColor(color),
        border = border,
    ) {
        Box {
            QkFrostedCardLayers(shape, color)
            content()
        }
    }
}

/**
 * 非 QkCard 的自绘卡片可在内容 Box 最底层调用，复用同一套
 * 普通底色 ↔ 磨砂背景/暗色底/高光的过渡层。
 * [baseColor] 传卡片原本的表面色，用于判断是否是中性卡并保持语义彩色卡不变色。
 */
@Composable
fun BoxScope.QkFrostedCardLayers(shape: Shape, baseColor: Color) {
    val frost by animateFloatAsState(
        targetValue = if (UiPrefs.cardFrosted) 1f else 0f,
        animationSpec = QookiX.effectsSpec(),
        label = "cardFrost",
    )
    val strength = UiPrefs.cardFrostedStrength.coerceIn(0, 100) / 100f
    val context = LocalContext.current
    // Android 12 以下不支持 Compose 的 RenderEffect 模糊；低内存设备也主动降级，
    // 避免多张全屏背景副本的 GPU 模糊把低端机拖慢。
    val blurSupported = remember(context) {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && am?.isLowRamDevice != true
    }
    if (frost < 0.999f) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .clip(shape)
                .background(baseColor.copy(alpha = 0.96f * (1f - frost))),
        )
    }
    if (frost > 0.001f) {
        if (blurSupported) QkFrostedUnderlay(Modifier.matchParentSize(), shape, strength, frost)
        // 压在模糊底图上的磨砂底色：深色主题用背景色压暗，避免卡片比周围背景更亮
        val tint = qkFrostedTintColor(baseColor, strength, opaqueFallback = !blurSupported)
        Box(
            modifier = Modifier
                .matchParentSize()
                .clip(shape)
                .background(tint.copy(alpha = tint.alpha * frost)),
        )
        QkFrostedSheen(Modifier.matchParentSize(), strength * frost)
    }
}

@Composable
private fun qkFrostedTintColor(baseColor: Color, strength: Float, opaqueFallback: Boolean = false): Color {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.background.luminance() < 0.5f
    // 中性表面（默认 surfaceContainer 等）走主题化压暗；语义彩色卡保留自己的色相
    val neutral = baseColor.toHsl().s < 0.20f
    val tintBase = if (neutral) {
        if (dark) scheme.background else scheme.surfaceContainerLowest
    } else {
        baseColor
    }
    val alpha = if (opaqueFallback) {
        if (neutral) 0.92f else 0.95f
    } else if (neutral) {
        if (dark) 0.48f + 0.26f * strength else 0.58f + 0.22f * strength
    } else {
        0.78f + 0.14f * strength
    }
    return tintBase.copy(alpha = alpha.coerceIn(0f, 1f))
}

/**
 * 采样 [QkAmbientBackground] 共享的预模糊背景层。
 *
 * 使用 `Modifier.Node` 同时实现 [GlobalPositionAwareModifierNode] 与 [DrawModifierNode]：
 * - 每次卡片位置变化（滚动、动画、重排）都会立即触发 `invalidateDraw()`，
 *   不再把旧的模糊切片锁死在卡片 RenderNode 里跟着卡片一起滑；
 * - 绘制时直接用 `rootCoordinates.localPositionOf(cardCoords)` 取当帧真实坐标，
 *   与壁纸保持 0 帧延迟严格对齐；
 * - 全局仍共用同一张模糊层，滚动时 0 次重复模糊、0 次重组。
 */
@Composable
private fun QkFrostedUnderlay(
    modifier: Modifier,
    shape: Shape,
    strength: Float,
    factor: Float,
) {
    val backdrop = LocalQkBackdrop.current ?: return
    val layer = backdrop.blurredLayer ?: return
    if (backdrop.imagePath.isBlank() || strength <= 0f || factor <= 0f) return
    Box(
        modifier = modifier
            .graphicsLayer { alpha = factor.coerceIn(0f, 1f) }
            .clip(shape)
            .then(QkFrostedElement(backdrop, layer)),
    )
}

private data class QkFrostedElement(
    val backdrop: QkBackdrop,
    val layer: GraphicsLayer,
) : ModifierNodeElement<QkFrostedNode>() {
    override fun create() = QkFrostedNode(backdrop, layer)
    override fun update(node: QkFrostedNode) {
        node.backdrop = backdrop
        node.layer = layer
        node.invalidateDraw()
    }
    override fun InspectorInfo.inspectableProperties() {
        name = "qkFrostedUnderlay"
    }
}

private class QkFrostedNode(
    var backdrop: QkBackdrop,
    var layer: GraphicsLayer,
) : Modifier.Node(), DrawModifierNode, GlobalPositionAwareModifierNode {
    private var cardCoords: LayoutCoordinates? = null

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        cardCoords = coordinates
        // 位置变化时立刻标记重绘，否则 RenderNode 会复用旧纹理跟着卡片滑
        invalidateDraw()
    }

    override fun ContentDrawScope.draw() {
        val rootSize = backdrop.rootSize
        val cCoords = cardCoords
        val rCoords = backdrop.rootCoordinates
        if (rootSize.width > 0 && rootSize.height > 0 && cCoords != null && cCoords.isAttached) {
            if (rCoords != null && rCoords.isAttached &&
                rCoords.findRootCoordinates() === cCoords.findRootCoordinates()
            ) {
                val rel = rCoords.localPositionOf(cCoords, Offset.Zero)
                translate(left = -rel.x, top = -rel.y) {
                    drawLayer(layer)
                }
            }
        }
        drawContent()
    }
}

/** 磨砂表面的斜向高光 + 底部柔和阴影（深色主题高光很淡，避免卡片发亮）。 */
@Composable
private fun QkFrostedSheen(
    modifier: Modifier,
    strength: Float,
) {
    val light = MaterialTheme.colorScheme.background.luminance() > 0.5f
    val highlight = Color.White.copy(alpha = (if (light) 0.30f else 0.045f) * strength)
    val shade = Color.Black.copy(alpha = 0.06f * strength)
    Box(
        modifier = modifier.drawBehind {
            drawRect(
                brush = Brush.linearGradient(
                    colors = listOf(highlight, Color.Transparent, shade),
                    start = Offset(0f, 0f),
                    end = Offset(size.width, size.height),
                ),
            )
        },
    )
}
