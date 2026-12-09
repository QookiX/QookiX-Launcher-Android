package com.zhayi.qookix.compose.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zhayi.qookix.compose.theme.Hsl
import com.zhayi.qookix.compose.theme.parseHexColorOrNull
import com.zhayi.qookix.compose.theme.toColor
import com.zhayi.qookix.compose.theme.toHsl
import java.io.File
import kotlin.math.ceil

/**
 * 实例封面。
 *
 * ── 为什么需要这个组件 ────────────────────────────────────────────────
 * 2026-12-09 对照 ZL2 后确认的最大观感差距：**整个启动器没有一张主视觉图**。
 * 首页最大的那块区域原本是「96dp 图标块 + 名字 + 副标题 + 按钮」，
 * 图标还是用实例名首字母顶上去的 —— 等于用文字当封面。
 *
 * 这个组件把「有图用图、没图生成图」统一成一条路径：
 *   · 实例设了图标 → 直接铺满（Crop），和真实封面一样的用法；
 *   · 没设图标 → 用实例自己的颜色（`InstanceUi.colorHex`）生成一张
 *     渐变 + 体素纹理 + 水印字母的底图。
 *
 * 生成图不是权宜之计：它保证**即使一张美术资源都没有**，界面也不会出现
 * 「一块灰 + 一个字母」的空洞感；用户换上真封面时再无缝替换。
 *
 * ── 为什么底部自带 scrim ─────────────────────────────────────────────
 * 文字压在图上的可读性只能靠 scrim 保证。每个调用方各写一份渐变迟早不一致，
 * 所以直接内置，`scrim = false` 可以关掉。
 */
@Composable
fun QkCover(
    /** 封面/图标的本地路径；为空或文件不存在则走生成图。 */
    imagePath: String?,
    /** 实例名，只用于生成图的水印字母。 */
    name: String,
    modifier: Modifier = Modifier,
    /** 实例配色（`InstanceUi.colorHex`），生成图的色相来源。 */
    colorHex: String? = null,
    /** 水印字母占封面高度的比例。 */
    glyphScale: Float = 0.34f,
    scrim: Boolean = true,
    content: @Composable BoxScope.() -> Unit = {},
) {
    val file = remember(imagePath) {
        imagePath?.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.isFile }
    }
    Box(modifier = modifier.clipToBounds()) {
        if (file != null) {
            QkImage(
                model = file,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                cornerRadius = 0.dp,
            )
        } else {
            GeneratedCover(name, colorHex, glyphScale, Modifier.fillMaxSize())
        }
        if (scrim) {
            Box(Modifier.fillMaxSize().background(QkCoverScrim))
        }
        content()
    }
}

/**
 * 封面底部压暗渐变。
 *
 * 不是从顶就开始压 —— 那样整张图都会发灰、失去「亮」的部分。
 * 前 34% 基本透明（图照常亮），62% 之后迅速加深，保证底部白字对比度 ≥ 4.5:1。
 */
internal val QkCoverScrim: Brush = Brush.verticalGradient(
    0.00f to Color.Transparent,
    0.34f to Color.Black.copy(alpha = 0.10f),
    0.62f to Color.Black.copy(alpha = 0.55f),
    0.82f to Color.Black.copy(alpha = 0.78f),
    1.00f to Color.Black.copy(alpha = 0.90f),
)

/**
 * 生成式封面：斜向渐变 + 体素方块纹理 + 左上柔光 + 水印字母。
 *
 * 体素纹理用**确定性伪随机**（同一个格子永远同一个值），所以重组时不会闪。
 * 方块之间留 28% 的缝、透明度最多 7% —— 目标是「近看有像素颗粒、远看只是层次」，
 * 一旦超过这个量就会变成吵闹的棋盘格。
 */
@Composable
private fun GeneratedCover(
    name: String,
    colorHex: String?,
    glyphScale: Float,
    modifier: Modifier = Modifier,
) {
    val primary = MaterialTheme.colorScheme.primary
    val seed = remember(colorHex, primary) { parseHexColorOrNull(colorHex) ?: primary }
    val top = remember(seed) {
        val hsl = seed.toHsl()
        Hsl(hsl.h, hsl.s.coerceAtLeast(0.30f) * 0.72f, 0.26f).toColor()
    }
    val bottom = remember(seed) {
        val hsl = seed.toHsl()
        Hsl(hsl.h, hsl.s.coerceAtLeast(0.30f) * 0.85f, 0.085f).toColor()
    }

    BoxWithConstraints(modifier) {
        val glyphSize = (maxHeight * glyphScale).coerceIn(20.dp, 180.dp)
        Canvas(Modifier.fillMaxSize()) {
            drawRect(
                Brush.linearGradient(
                    colors = listOf(top, bottom),
                    start = Offset.Zero,
                    end = Offset(size.width, size.height),
                ),
            )
            val cell = size.minDimension / 7f
            if (cell > 1f) {
                val cols = ceil(size.width / cell).toInt()
                val rows = ceil(size.height / cell).toInt()
                for (x in 0 until cols) {
                    for (y in 0 until rows) {
                        val n = voxelNoise(x, y)
                        if (n < 0.45f) continue
                        val a = (n - 0.45f) / 0.55f
                        drawRect(
                            color = Color.White.copy(alpha = 0.015f + a * 0.055f),
                            topLeft = Offset(x * cell + cell * 0.14f, y * cell + cell * 0.14f),
                            size = Size(cell * 0.72f, cell * 0.72f),
                        )
                    }
                }
            }
            drawRect(
                Brush.radialGradient(
                    colors = listOf(Color.White.copy(alpha = 0.10f), Color.Transparent),
                    center = Offset(size.width * 0.16f, size.height * 0.06f),
                    radius = size.maxDimension * 0.9f,
                ),
            )
        }
        // 水印字母放右上：主卡的文字与按钮都在底部，这里空着
        Text(
            text = iconGlyph(name),
            modifier = Modifier.align(Alignment.TopEnd).padding(12.dp),
            color = Color.White.copy(alpha = 0.16f),
            style = MaterialTheme.typography.displayLarge.copy(fontSize = glyphSize.value.sp),
            textAlign = TextAlign.End,
        )
    }
}

/** 确定性伪随机的 0..1（同一个格子永远同一个值，重组不闪）。 */
private fun voxelNoise(x: Int, y: Int): Float {
    var h = x * 374761393 + y * 668265263
    h = (h xor (h shr 13)) * 1274126177
    h = h xor (h shr 16)
    return (h and 0x7FFFFFFF) / 0x7FFFFFFF.toFloat()
}

/**
 * 由实例名生成图标短标记。
 *
 * 实例名常是版本号（「26.3」「1.20.1」）或带前缀的名字（「Fabric 1.20.1」）。
 * 规则：
 *   - 有字母 → 取首个字母（大写）
 *   - 纯数字/版本号 → 取主版本号（「26.3」→「26」），最多 2 字符
 * 目的是让标记一眼可辨，而不是孤零零一个 "2"。
 */
internal fun iconGlyph(name: String): String {
    val trimmed = name.trim()
    if (trimmed.isEmpty()) return "?"

    // 有字母：取首个字母
    val letter = trimmed.firstOrNull { it.isLetter() }
    if (letter != null) return letter.uppercase()

    // 纯数字：取「.」前的主版本号，最多 2 字符
    val major = trimmed.substringBefore('.')
    return major.take(2).ifEmpty { "?" }
}
