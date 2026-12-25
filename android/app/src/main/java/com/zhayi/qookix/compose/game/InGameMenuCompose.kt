package com.zhayi.qookix.compose.game

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zhayi.qookix.R
import com.zhayi.qookix.compose.theme.QkRadius
import com.zhayi.qookix.compose.theme.QkSpacing
import com.zhayi.qookix.control.MenuEntry

/**
 * 游戏内 Compose MD3 侧边菜单列表（主菜单 / 性能二级菜单 / 控制布局编辑器菜单共用）。
 */
@Composable
fun InGameMenuListContent(
    title: String,
    subtitle: String,
    entries: List<MenuEntry>,
    onEntryClick: (Int) -> Unit,
    modifier: Modifier = Modifier,
    headerContent: (@Composable () -> Unit)? = null,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(horizontal = QkSpacing.md, vertical = QkSpacing.sm)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        HorizontalDivider(
            modifier = Modifier.padding(horizontal = QkSpacing.sm),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
        )
        headerContent?.invoke()
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = QkSpacing.xs, vertical = QkSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            entries.forEachIndexed { index, entry ->
                if (entry.isHeader) {
                    Text(
                        text = entry.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = QkSpacing.sm, vertical = QkSpacing.xs),
                    )
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(QkRadius.small))
                            .clickable { onEntryClick(index) }
                            .padding(horizontal = QkSpacing.sm, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (entry.iconRes != 0) {
                            Icon(
                                painter = painterResource(entry.iconRes),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.width(QkSpacing.sm))
                        }
                        Text(
                            text = entry.label,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/** 游戏内菜单快捷入口（保留给其他调用方引用）。 */
@Composable
fun InGameQuickMenu(
    onResume: () -> Unit,
    onQuickSettings: () -> Unit,
    onPerfSettings: () -> Unit,
    onEditControls: () -> Unit,
    onToggleLogs: () -> Unit,
    onForceQuit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val entries = listOf(
        MenuEntry(stringResource(R.string.ingame_menu_resume), R.drawable.ic_qk_close),
        MenuEntry(stringResource(R.string.ingame_menu_quick_settings), R.drawable.ic_qk_sliders),
        MenuEntry(stringResource(R.string.ingame_menu_perf), R.drawable.ic_qk_speed),
        MenuEntry(stringResource(R.string.ingame_menu_controls), R.drawable.ic_qk_sliders),
        MenuEntry(stringResource(R.string.ingame_menu_logs), R.drawable.ic_qk_sliders),
        MenuEntry(stringResource(R.string.ingame_menu_exit), R.drawable.ic_qk_close),
    )
    InGameMenuListContent(
        title = stringResource(R.string.ingame_menu_title),
        subtitle = stringResource(R.string.qk_menu_subtitle_hint),
        entries = entries,
        onEntryClick = { idx ->
            when (idx) {
                0 -> onResume()
                1 -> onQuickSettings()
                2 -> onPerfSettings()
                3 -> onEditControls()
                4 -> onToggleLogs()
                5 -> onForceQuit()
            }
        },
        modifier = modifier,
    )
}
