package com.zhayi.qookix.compose.pages.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import com.zhayi.qookix.compose.theme.qkPressable
import com.zhayi.qookix.compose.theme.parseHexColorOrNull

/** 动态取色/默认入口：显示一圈主题色渐变，选中 `themeColor == ""`。 */
@Composable
internal fun ThemeDynamicSwatch(
    selected: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .qkPressable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(
                    Brush.sweepGradient(
                        listOf(scheme.primary, scheme.tertiary, scheme.secondary, scheme.primary),
                    ),
                )
                .then(
                    if (selected) Modifier.border(2.dp, scheme.onSurface, CircleShape)
                    else Modifier,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .size(12.dp)
                    .background(scheme.surface, CircleShape),
            )
        }
    }
}

/** 一个圆形预设色块；外圈 44dp 触控热区，选中时加一圈描边。 */
@Composable
internal fun ThemeColorSwatch(
    hex: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val color = parseHexColorOrNull(hex) ?: MaterialTheme.colorScheme.surfaceContainerHighest
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .qkPressable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = CircleShape,
            color = color,
            modifier = Modifier
                .size(32.dp)
                .then(
                    if (selected) {
                        Modifier.border(
                            width = 2.dp,
                            color = MaterialTheme.colorScheme.onSurface,
                            shape = CircleShape,
                        )
                    } else {
                        Modifier
                    },
                ),
        ) {}
    }
}
