package com.zhayi.qookix.compose.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import coil3.compose.AsyncImage
import com.zhayi.qookix.compose.UiPrefs
import com.zhayi.qookix.compose.motion.QookiX
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 启动器全局氛围背景。
 *
 * 整屏铺底（不只是内容区），让顶栏、侧栏和卡片都浮在同一层背景上：
 *   1. 主题底色；
 *   2. 主色/第三色的低透明度径向柔光，无背景图时也避免整屏纯灰发闷；
 *   3. 用户设置背景图时全屏铺图 + 渐变 scrim，保证文字可读；
 *   4. 背景亮度滑杆（50%~150%）统一压暗/提亮以上结果。
 *
 * 所有颜色都从当前 ColorScheme 派生，深浅色和动态取色会自然跟随。
 */
@Composable
fun QkAmbientBackground(
    modifier: Modifier = Modifier,
    backgroundImage: String = "",
    content: @Composable BoxScope.() -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val isDark = scheme.background.luminance() < 0.5f
    val hasImage = backgroundImage.isNotBlank()
    val imageModel = remember(backgroundImage) { if (hasImage) File(backgroundImage) else null }
    val glowAlpha by animateFloatAsState(
        targetValue = if (UiPrefs.ambientGlow) 1f else 0f,
        animationSpec = QookiX.effectsSpec(),
        label = "ambientGlow",
    )
    val brightness = UiPrefs.backgroundBrightness
    var ambientOrigin by remember { mutableStateOf(IntOffset.Zero) }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(scheme.background)
            .onGloballyPositioned { coordinates ->
                val p = coordinates.positionInRoot()
                ambientOrigin = IntOffset(p.x.roundToInt(), p.y.roundToInt())
            },
    ) {
        val rootSize = IntSize(constraints.maxWidth, constraints.maxHeight)
        val boxScope: BoxScope = this
        Crossfade(
            targetState = imageModel,
            modifier = Modifier.matchParentSize(),
            animationSpec = QookiX.effectsSpec(),
            label = "ambientImage",
        ) { model ->
            if (model != null) {
                AsyncImage(
                    model = model,
                    contentDescription = null,
                    modifier = Modifier.matchParentSize(),
                    contentScale = ContentScale.Crop,
                    alpha = 0.85f,
                )
            }
        }

        Canvas(modifier = Modifier.matchParentSize()) {
            drawQkAmbientBackdrop(
                scheme = scheme,
                isDark = isDark,
                hasImage = hasImage,
                glowAlpha = glowAlpha,
                brightness = brightness,
            )
        }

        CompositionLocalProvider(
            LocalQkBackdrop provides QkBackdrop(backgroundImage, rootSize, ambientOrigin, glowAlpha),
        ) {
            boxScope.content()
        }
    }
}

/**
 * 氛围背景的叠加绘制（泛光 + 图片 scrim + 亮度）。背景与卡片磨砂副本共用，
 * 保证卡片内模糊出来的底图与周围背景亮度完全一致。
 */
internal fun DrawScope.drawQkAmbientBackdrop(
    scheme: ColorScheme,
    isDark: Boolean,
    hasImage: Boolean,
    glowAlpha: Float,
    brightness: Int,
) {
    val w = size.width
    val h = size.height
    val span = max(w, h)

    if (glowAlpha > 0.001f) {
        // 主色柔光：左上角，像壁纸受光面，给画面一个视觉重心
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(
                    scheme.primary.copy(alpha = (if (isDark) 0.20f else 0.12f) * glowAlpha),
                    Color.Transparent,
                ),
                center = Offset(w * 0.14f, h * 0.04f),
                radius = span * 0.62f,
            ),
        )
        // 第三色柔光：右下角，和主色形成冷暖对比
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(
                    scheme.tertiary.copy(alpha = (if (isDark) 0.14f else 0.09f) * glowAlpha),
                    Color.Transparent,
                ),
                center = Offset(w * 0.90f, h * 0.94f),
                radius = span * 0.56f,
            ),
        )
        // 顶部到中部的极淡高光带，增加玻璃质感的纵向层次
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    scheme.surfaceBright.copy(alpha = (if (isDark) 0.05f else 0.22f) * glowAlpha),
                    Color.Transparent,
                ),
                startY = 0f,
                endY = h * 0.55f,
            ),
        )
    }

    if (hasImage) {
        // 全屏背景图上的可读性遮罩：顶部保留画面，底部压到页面内容可读
        drawRect(
            brush = Brush.verticalGradient(
                0.00f to scheme.background.copy(alpha = 0.22f),
                0.42f to scheme.background.copy(alpha = 0.46f),
                1.00f to scheme.background.copy(alpha = 0.80f),
            ),
        )
    }

    val delta = (brightness.coerceIn(50, 150) - 100) / 100f
    if (delta < 0f) {
        drawRect(Color.Black.copy(alpha = (-delta * 0.65f).coerceIn(0f, 0.65f)))
    } else if (delta > 0f) {
        drawRect(
            Color.White.copy(
                alpha = (delta * (if (isDark) 0.35f else 0.25f)).coerceIn(0f, 0.5f),
            ),
        )
    }
}
