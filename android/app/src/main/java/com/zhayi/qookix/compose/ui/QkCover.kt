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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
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
    /**
     * 生成图的配色种子（传实例 id）。
     *
     * 没有 [colorHex] 时用它决定强调色 —— 同一批实例必须**各不相同**。
     * 早先这里直接回落 `primary`，结果四个实例的封面全是一个颜色，
     * 网格看起来像「四张加载失败的占位图」。
     */
    seedKey: String? = null,
    /** 水印字母占封面高度的比例。 */
    glyphScale: Float = 0.34f,
    scrim: Boolean = true,
    content: @Composable BoxScope.() -> Unit = {},
) {
    val file = remember(imagePath) {
        imagePath?.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.isFile }
    }
    // 只有「生成图 + 浅色主题」这一种组合是浅底。真实图片不可预判明暗，
    // 一律按深底处理（白字 + 黑 scrim）—— 那是任何封面图都成立的组合。
    val onLight = file == null && isLightTheme()
    CompositionLocalProvider(LocalQkCoverOnLight provides onLight) {
        Box(modifier = modifier.clipToBounds()) {
            if (file != null) {
                QkImage(
                    model = file,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    cornerRadius = 0.dp,
                )
            } else {
                GeneratedCover(name, colorHex, seedKey, glyphScale, Modifier.fillMaxSize())
            }
            if (scrim) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(if (onLight) QkCoverScrimLight else QkCoverScrim),
                )
            }
            content()
        }
    }
}

/**
 * 当前封面是否浅底 —— 供压在封面上的文字/按钮选颜色。
 *
 * 深色主题下是真的（生成图是深色渐变）；真实图片永远是 false。
 */
val LocalQkCoverOnLight = staticCompositionLocalOf { false }

@Composable
fun qkCoverOnLight(): Boolean = LocalQkCoverOnLight.current

/** 主题是不是浅色。用 background 的亮度判断，而不是 `isSystemInDarkTheme()`
 *  —— 用户可以在设置里强制深浅，和系统无关。 */
@Composable
private fun isLightTheme(): Boolean =
    MaterialTheme.colorScheme.background.luminance() > 0.5f

/**
 * 封面底部压暗渐变。
 *
 * 不是从顶就开始压 —— 那样整张图都会发灰、失去「亮」的部分。
 * 前 34% 基本透明（图照常亮），62% 之后迅速加深，保证底部白字对比度 ≥ 4.5:1。
 */
internal val QkCoverScrim: Brush = Brush.verticalGradient(
    0.00f to Color.Transparent,
    0.34f to Color.Black.copy(alpha = 0.08f),
    0.62f to Color.Black.copy(alpha = 0.48f),
    0.82f to Color.Black.copy(alpha = 0.74f),
    1.00f to Color.Black.copy(alpha = 0.90f),
)

/**
 * 浅底封面的 scrim：把底部**推向白色**，配深色文字。
 *
 * 浅色主题下封面是浅色渐变，再压黑会变成一块脏灰；这里反向压白，
 * 底部趋近于卡片底色，深色正文才压得住。
 */
internal val QkCoverScrimLight: Brush = Brush.verticalGradient(
    0.00f to Color.Transparent,
    0.50f to Color.White.copy(alpha = 0.10f),
    0.78f to Color.White.copy(alpha = 0.52f),
    1.00f to Color.White.copy(alpha = 0.82f),
)

/**
 * 生成封面可选的强调色。
 *
 * ── 为什么不是「主题色」─────────────────────────────────────────────
 * 第一版拿 `primary` 当封面色，结果一台机器上四个实例的封面**一模一样**
 * （全是土金色），网格看上去像四张没加载出来的占位图。封面需要「每个实例
 * 认得出」，所以改成按实例 id 从固定色板里挑一个。
 *
 * 彩度全部压得很低（作为一层柔光叠在近黑底上），不会和主题色抢戏。
 */
private val CoverAccents = listOf(
    Color(0xFF5B8DEF), // 蓝
    Color(0xFF35C4C9), // 青
    Color(0xFF4FC27B), // 绿
    Color(0xFF9B7BF0), // 紫
    Color(0xFFF08A5D), // 橙
    Color(0xFFE8699B), // 玫红
)

/**
 * 由种子串决定强调色下标（同 id 永远同一色）。
 *
 * ⚠️ 用 FNV-1a 而不是 `h * 31 + code`：实例 id 是 UUID，前面的字符经常相近，
 * 31 乘法在模 6 下会把它们挤到同几个槽位 —— 实测四个实例里三个撞成紫色。
 * FNV 逐字节扩散，只有尾部不同的 UUID 也能散开。
 */
private fun accentIndex(key: String): Int {
    var h = -2128831035 // FNV-1a offset basis（0x811C9DC5）
    for (c in key) {
        h = h xor c.code
        h *= 16777619
    }
    val n = CoverAccents.size
    return ((h % n) + n) % n
}

/**
 * 生成式封面：强调色深色渐变 + 体素点阵 + 水印字母 + 底部色条。
 *
 * ── 为什么是「深色渐变的强调色」而不是「黑底 + 一层彩色柔光」────────
 * 试过柔光那版：一个半径 1.15 倍最大边的径向渐变铺满整张卡，颜色完全吃掉了
 * 底色，四个实例看起来像四块同色的雾。封面需要的是**每张卡有自己的主色**，
 * 而不是同一张底图外加一点偏色。
 *
 * 现在的做法：拿强调色的**色相**，只把明度压到 0.21 → 0.055 做斜向渐变。
 * 落在深色区间，所以是「深蓝 / 墨绿 / 暗紫」，不是刺眼的彩色卡片；
 * 但色相彼此不同，网格里一眼能分辨。
 *
 * 点阵用**确定性伪随机**（同一格永远同一值），重组时不会闪。
 */
@Composable
private fun GeneratedCover(
    name: String,
    colorHex: String?,
    seedKey: String?,
    glyphScale: Float,
    modifier: Modifier = Modifier,
) {
    val accent = remember(colorHex, seedKey, name) {
        parseHexColorOrNull(colorHex) ?: CoverAccents[accentIndex(seedKey ?: name)]
    }
    val light = qkCoverOnLight()
    val top = remember(accent, light) {
        val hsl = accent.toHsl()
        if (light) {
            Hsl(hsl.h, (hsl.s * 0.52f).coerceIn(0.14f, 0.46f), 0.900f).toColor()
        } else {
            Hsl(hsl.h, (hsl.s * 0.62f).coerceIn(0.18f, 0.60f), 0.210f).toColor()
        }
    }
    val bottom = remember(accent, light) {
        val hsl = accent.toHsl()
        if (light) {
            Hsl(hsl.h, (hsl.s * 0.70f).coerceIn(0.16f, 0.56f), 0.760f).toColor()
        } else {
            Hsl(hsl.h, (hsl.s * 0.72f).coerceIn(0.20f, 0.66f), 0.055f).toColor()
        }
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
                            // 深底用白点、浅底用黑点 —— 同一个 alpha 在浅底上会看不见
                            color = (if (light) Color.Black else Color.White)
                                .copy(alpha = 0.010f + a * 0.038f),
                            topLeft = Offset(x * cell + cell * 0.14f, y * cell + cell * 0.14f),
                            size = Size(cell * 0.72f, cell * 0.72f),
                        )
                    }
                }
            }
            // 底部收口条：给卡面一个明确的下边界
            val barH = 3.dp.toPx()
            drawRect(
                color = accent.copy(alpha = 0.85f),
                topLeft = Offset(0f, size.height - barH),
                size = Size(size.width, barH),
            )
        }
        // 水印字母放右上：主卡的文字与按钮都在底部，这里空着
        Text(
            text = iconGlyph(name),
            modifier = Modifier.align(Alignment.TopEnd).padding(12.dp),
            color = if (light) Color.Black.copy(alpha = 0.11f) else Color.White.copy(alpha = 0.13f),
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
