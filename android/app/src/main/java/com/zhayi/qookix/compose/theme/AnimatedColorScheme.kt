package com.zhayi.qookix.compose.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import com.zhayi.qookix.compose.motion.QookiX

/**
 * 让主题切换（深浅色 / 主题色 / 动态取色）通过颜色过渡而不是瞬间跳变。
 * 只过渡视觉上最显眼的角色，其余角色直接取目标值；减弱动效时 [QookiX.effectsSpec]
 * 返回 snap，本函数即退化为直接使用目标配色。
 */
@Composable
internal fun animateColorScheme(target: ColorScheme): ColorScheme = target.copy(
    primary = animatedColor(target.primary),
    onPrimary = animatedColor(target.onPrimary),
    primaryContainer = animatedColor(target.primaryContainer),
    onPrimaryContainer = animatedColor(target.onPrimaryContainer),
    secondary = animatedColor(target.secondary),
    onSecondary = animatedColor(target.onSecondary),
    secondaryContainer = animatedColor(target.secondaryContainer),
    onSecondaryContainer = animatedColor(target.onSecondaryContainer),
    tertiary = animatedColor(target.tertiary),
    onTertiary = animatedColor(target.onTertiary),
    background = animatedColor(target.background),
    onBackground = animatedColor(target.onBackground),
    surface = animatedColor(target.surface),
    onSurface = animatedColor(target.onSurface),
    surfaceVariant = animatedColor(target.surfaceVariant),
    onSurfaceVariant = animatedColor(target.onSurfaceVariant),
    surfaceContainerLowest = animatedColor(target.surfaceContainerLowest),
    surfaceContainerLow = animatedColor(target.surfaceContainerLow),
    surfaceContainer = animatedColor(target.surfaceContainer),
    surfaceContainerHigh = animatedColor(target.surfaceContainerHigh),
    surfaceContainerHighest = animatedColor(target.surfaceContainerHighest),
    outline = animatedColor(target.outline),
    outlineVariant = animatedColor(target.outlineVariant),
    inverseSurface = animatedColor(target.inverseSurface),
    inverseOnSurface = animatedColor(target.inverseOnSurface),
)

@Composable
private fun animatedColor(target: Color): Color = animateColorAsState(
    targetValue = target,
    animationSpec = QookiX.effectsSpec(),
    label = "themeColor",
).value
