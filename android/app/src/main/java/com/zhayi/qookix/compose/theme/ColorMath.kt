package com.zhayi.qookix.compose.theme

import androidx.compose.ui.graphics.Color
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 颜色换算（hex 解析 + HSL 互转）。
 *
 * ## 为什么单独一个文件
 *
 * 这套换算以前散在三处、各写一遍：
 *   · `AppearancePane.kt` 的 `parseHexColorOrNull` / `hexToHsl` / `hslToHex`
 *   · `InstancesPage.kt` 的私有 `parseHexColor`
 *   · `Theme.kt` 的私有 `parseHexOrNull`
 *
 * 逻辑一模一样（都是 `#RRGGBB` → Color、RGB ↔ HSL），改一处忘一处就会
 * 「主题色能解析、实例图标色不能解析」这种不一致。现在收敛成这一份。
 *
 * ## HSL 的取值约定
 *
 * [Hsl] 的 h / s / l **全部是 0..1**（不是角度、不是百分比）。
 * 滑杆那种「0~360 / 0~100」的展示层在调用处自己换算，别把两套单位混进来。
 *
 * 为什么需要 HSL：MD3 的 surface 阶梯要「保持同一个色相、只改明度」，
 * 这件事在 RGB 里做会把色相带偏，必须在 HSL 里算。
 */

/** 解析 `#RRGGBB` / `#AARRGGBB`（`#` 可省）；失败返回 null。 */
internal fun parseHexColorOrNull(hex: String?): Color? {
    if (hex.isNullOrBlank()) return null
    val h = hex.trim().removePrefix("#")
    val v = h.toLongOrNull(16) ?: return null
    return when (h.length) {
        6 -> Color(0xFF000000L or v)
        8 -> Color(v)
        else -> null
    }
}

/** 色相 / 饱和度 / 明度，三个分量都是 0..1。 */
internal data class Hsl(val h: Float, val s: Float, val l: Float)

internal fun Color.toHsl(): Hsl {
    val r = red
    val g = green
    val b = blue
    val mx = max(r, max(g, b))
    val mn = min(r, min(g, b))
    val l = (mx + mn) / 2f
    val d = mx - mn
    if (d < 1e-4f) return Hsl(0f, 0f, l)
    // 分母用 (1 - |2l - 1|) 而不是分档写 if：两档写反过一次，公式版没有这个坑
    val s = d / (1f - abs(2f * l - 1f))
    val hDeg = when (mx) {
        r -> 60f * (((g - b) / d) % 6f)
        g -> 60f * (((b - r) / d) + 2f)
        else -> 60f * (((r - g) / d) + 4f)
    }
    return Hsl(((hDeg % 360f) + 360f) % 360f / 360f, s, l)
}

internal fun Hsl.toColor(): Color {
    if (s <= 0f) return Color(l, l, l)
    val h = ((h % 1f) + 1f) % 1f
    val c = (1f - abs(2f * l - 1f)) * s
    val x = c * (1f - abs(((h * 6f) % 2f) - 1f))
    val m = l - c / 2f
    val (r1, g1, b1) = when {
        h < 1f / 6f -> Triple(c, x, 0f)
        h < 2f / 6f -> Triple(x, c, 0f)
        h < 3f / 6f -> Triple(0f, c, x)
        h < 4f / 6f -> Triple(0f, x, c)
        h < 5f / 6f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    return Color(min(1f, r1 + m), min(1f, g1 + m), min(1f, b1 + m))
}

/** 转 `#RRGGBB`（不含 alpha）。 */
internal fun Color.toHex(): String {
    fun ch(v: Float) = (min(1f, max(0f, v)) * 255f + 0.5f).toInt()
    // 必须固定 Locale.US：阿拉伯语等 locale 下 %X 会输出本地数字，回头解析就失败
    return String.format(java.util.Locale.US, "#%02X%02X%02X", ch(red), ch(green), ch(blue))
}
