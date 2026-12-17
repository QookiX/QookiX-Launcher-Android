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
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import android.content.Context
import android.os.Build
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.zhayi.qookix.compose.UiPrefs
import com.zhayi.qookix.compose.motion.QookiX
import com.zhayi.qookix.compose.theme.QkRadius
import com.zhayi.qookix.compose.theme.QkSpacing
import com.zhayi.qookix.compose.theme.qkPressable
import com.zhayi.qookix.compose.theme.toHsl
import java.io.File
import kotlin.math.roundToInt

/** 全局背景信息，供卡片做磨砂采样时对齐背景图。 */
data class QkBackdrop(
    val imagePath: String,
    /** 氛围背景容器的尺寸（像素）。 */
    val rootSize: IntSize,
    /** 氛围背景容器在窗口根坐标中的原点（像素）；外层可能有 inset/padding 偏移。 */
    val origin: IntOffset = IntOffset.Zero,
    /** 当前泛光强度（0..1，随开关过渡）；卡片内复刻背景时同步使用。 */
    val glowAlpha: Float = 1f,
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

/** 采样背景图并按卡片在屏幕中的位置对齐绘制，再做模糊，实现真实磨砂透底。 */
@Composable
private fun QkFrostedUnderlay(
    modifier: Modifier,
    shape: Shape,
    strength: Float,
    factor: Float,
) {
    val backdrop = LocalQkBackdrop.current ?: return
    if (backdrop.imagePath.isBlank() || strength <= 0f || factor <= 0f) return
    val scheme = MaterialTheme.colorScheme
    val isDark = scheme.background.luminance() < 0.5f
    val glowAlpha = backdrop.glowAlpha
    val brightness = UiPrefs.backgroundBrightness
    var positionInRoot by remember { mutableStateOf(IntOffset.Zero) }
    Box(
        modifier = modifier
            .clip(shape)
            .onGloballyPositioned { coordinates ->
                val p = coordinates.positionInRoot()
                positionInRoot = IntOffset(p.x.roundToInt(), p.y.roundToInt())
            },
    ) {
        val rootPxW = backdrop.rootSize.width
        val rootPxH = backdrop.rootSize.height
        if (rootPxW > 0 && rootPxH > 0) {
            // 换算到氛围背景自身的坐标系：外层 statusBarsPadding / cutout 可能让背景
            // 容器的原点偏移，不能直接用窗口根坐标，否则模糊副本会铺不满右侧。
            val relX = positionInRoot.x - backdrop.origin.x
            val relY = positionInRoot.y - backdrop.origin.y
            // 复刻真实背景：底色 + 背景图 + 泛光 + scrim + 亮度，整体再模糊
            Box(
                modifier = Modifier
                    .layout { measurable, constraints ->
                        val placeable = measurable.measure(Constraints.fixed(rootPxW, rootPxH))
                        val w = if (constraints.hasBoundedWidth) constraints.maxWidth else rootPxW
                        val h = if (constraints.hasBoundedHeight) constraints.maxHeight else rootPxH
                        layout(w, h) {
                            placeable.place(-relX, -relY)
                        }
                    }
                    .blur((strength * 18f).dp, BlurredEdgeTreatment.Unbounded),
            ) {
                Box(Modifier.matchParentSize().background(scheme.background))
                AsyncImage(
                    model = remember(backdrop.imagePath) { File(backdrop.imagePath) },
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize(),
                    alpha = 0.85f * factor,
                )
                Canvas(Modifier.matchParentSize()) {
                    drawQkAmbientBackdrop(
                        scheme = scheme,
                        isDark = isDark,
                        hasImage = true,
                        glowAlpha = glowAlpha,
                        brightness = brightness,
                    )
                }
            }
        }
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
