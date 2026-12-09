package com.zhayi.qookix.compose.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zhayi.qookix.R

/**
 * MD3 圆角阶梯。
 *
 * 这是观感差异的第二个来源（第一个是 surface-container 明度差）。
 * QookiX 现有 CSS 用的是 10~12px 的小圆角 + 1px 描边，
 * MD3 则用**更大的圆角**配**无描边**，靠形状区分层级。
 *
 * 取值来自 `QkRadius`（见 Tokens.kt）：
 *   extraSmall  4dp   ← 小徽标
 *   small      12dp   ← 小控件
 *   medium     16dp   ← 列表项 / 常规容器
 *   large      20dp   ← 大卡片
 *   extraLarge 32dp   ← 底部弹层 / 大容器（Expressive 大圆角）
 */
val QookiXShapes = Shapes(
    // 全部取自 `QkRadius`（见 Tokens.kt）—— 以后调圆角只改那一处，
    // 不再需要翻遍所有页面找 `RoundedCornerShape(16.dp)`。
    extraSmall = RoundedCornerShape(QkRadius.badge),
    small = RoundedCornerShape(QkRadius.small),
    medium = RoundedCornerShape(QkRadius.medium),
    large = RoundedCornerShape(QkRadius.large),
    extraLarge = RoundedCornerShape(QkRadius.sheet),
)

/**
 * 展示字体：得意黑（Smiley Sans）。
 *
 * ── 为什么要换 ──────────────────────────────────────────────────────
 * 正文继续用系统字体是对的（中文正文换字体只会变难读），但**标题**用系统
 * 默认字体会让整个界面像系统设置页 —— 这是「一眼看上去廉价」的主要来源之一。
 * 同一套布局只换标题字体，观感差别就能到三成。
 *
 * 得意黑是斜切角的展示型黑体，字面紧凑、有速度感，正好配启动器的海报逻辑；
 * 只用在 display / headline 这几档（大标题），正文一律不动。
 *
 * ── 为什么三个字重都指向同一个文件 ──────────────────────────────────
 * 这个字体只发布了一个字重。如果只声明 Normal，写 `FontWeight.Bold` 的地方
 * 会走系统字体的**合成加粗**（笔画糊、边缘毛），反而不如不声明。
 * 三档都指向同一文件后，任何字重请求都命中真实字形，不会有假粗体。
 *
 * 许可：SIL Open Font License 1.1，见 THIRD_PARTY_NOTICES.md。
 */
private val DisplayFamily = FontFamily(
    Font(R.font.smileysans_oblique, FontWeight.Normal),
    Font(R.font.smileysans_oblique, FontWeight.SemiBold),
    Font(R.font.smileysans_oblique, FontWeight.Bold),
)

/**
 * 排版。
 *
 * 正文沿用系统默认字体（Android 上是 Roboto / 厂商替换字体，中文落到
 * Noto Sans CJK），标题走 [DisplayFamily]。
 *
 * ── 字号的取舍 ──────────────────────────────────────────────────────
 * MD3 baseline 的 display/headline 都是 Regular、且与正文的字号差不够大，
 * 读起来"平"。这里把大标题收紧到 Bold 并略微放大，正文保持不变 ——
 * **对比越大越有性格**，而正文动字号会连带改掉所有页面的行高与换行。
 */
private val Default = Typography()

val QookiXTypography = Typography(
    // ── 大标题：Expressive 的层级反差全靠这几档 ──────────────────────
    displayLarge = Default.displayLarge.copy(
        fontFamily = DisplayFamily,
        fontWeight = FontWeight.Bold,
    ),
    displayMedium = Default.displayMedium.copy(
        fontFamily = DisplayFamily,
        fontWeight = FontWeight.Bold,
    ),
    displaySmall = Default.displaySmall.copy(
        fontFamily = DisplayFamily,
        fontWeight = FontWeight.Bold,
    ),

    headlineLarge = Default.headlineLarge.copy(
        fontFamily = DisplayFamily,
        fontWeight = FontWeight.Bold,
    ),
    headlineMedium = Default.headlineMedium.copy(
        fontFamily = DisplayFamily,
        fontWeight = FontWeight.Bold,
    ),
    // 首页主卡的实例名用这一档：卡片封面有图，名字必须压得住图
    headlineSmall = Default.headlineSmall.copy(
        fontFamily = DisplayFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 32.sp,
    ),

    // 顶栏标题：24sp SemiBold（原 22sp Medium —— 小一号、也软一号）
    titleLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = 0.sp,
    ),
    titleMedium = Default.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    titleSmall = Default.titleSmall.copy(fontWeight = FontWeight.Medium),

    bodyLarge = Default.bodyLarge,
    bodyMedium = Default.bodyMedium,
    bodySmall = Default.bodySmall,

    labelLarge = Default.labelLarge.copy(fontWeight = FontWeight.SemiBold),
    // 底部导航栏文字：MD3 规定 labelMedium + Medium 字重
    labelMedium = Default.labelMedium.copy(fontWeight = FontWeight.Medium),
    labelSmall = Default.labelSmall,
)
