package com.zhayi.qookix.compose.game

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.zhayi.qookix.R
import com.zhayi.qookix.compose.theme.QkSpacing
import com.zhayi.qookix.compose.ui.QkButton
import com.zhayi.qookix.compose.ui.QkButtonTone
import com.zhayi.qookix.compose.ui.QkCard

/**
 * 游戏内 Compose 快捷菜单（遵循 [DESIGN_SYSTEM.md]）。
 *
 * 用于逐步替换 `GameActivity` 中原有的 Pojav XML `ListView` 侧边抽屉，
 * 同时保持底层 GL/SDL 画布与高频触控分发继续走原生 View/Surface。
 */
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
    QkCard(
        modifier = modifier
            .widthIn(min = 240.dp, max = 300.dp)
            .padding(QkSpacing.md),
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentPadding = PaddingValues(QkSpacing.md),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(QkSpacing.xs)) {
            Text(
                text = stringResource(R.string.ingame_menu_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(bottom = QkSpacing.xxs),
            )
            QkButton(
                text = stringResource(R.string.ingame_menu_resume),
                onClick = onResume,
                tone = QkButtonTone.Filled,
                modifier = Modifier.fillMaxWidth(),
            )
            QkButton(
                text = stringResource(R.string.ingame_menu_quick_settings),
                onClick = onQuickSettings,
                tone = QkButtonTone.Tonal,
                modifier = Modifier.fillMaxWidth(),
            )
            QkButton(
                text = stringResource(R.string.ingame_menu_perf),
                onClick = onPerfSettings,
                tone = QkButtonTone.Tonal,
                modifier = Modifier.fillMaxWidth(),
            )
            QkButton(
                text = stringResource(R.string.ingame_menu_controls),
                onClick = onEditControls,
                tone = QkButtonTone.Outlined,
                modifier = Modifier.fillMaxWidth(),
            )
            QkButton(
                text = stringResource(R.string.ingame_menu_logs),
                onClick = onToggleLogs,
                tone = QkButtonTone.Text,
                modifier = Modifier.fillMaxWidth(),
            )
            QkButton(
                text = stringResource(R.string.ingame_menu_exit),
                onClick = onForceQuit,
                tone = QkButtonTone.Danger,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
