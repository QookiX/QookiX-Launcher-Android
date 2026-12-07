package com.zhayi.qookix.compose.pages

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zhayi.qookix.R
import com.zhayi.qookix.compose.theme.QkSpacing

/** 自动休眠 / 唤醒失败的顶部提示。 */
@Composable
internal fun ServerRuntimeBanners(state: ServerDetailUiState) {
    state.wakeError?.let { err ->
        com.zhayi.qookix.compose.ui.QkCard(
            modifier = Modifier.fillMaxWidth().padding(horizontal = QkSpacing.md, vertical = QkSpacing.xxs),
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.errorContainer,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(QkSpacing.sm),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.Warning,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(QkSpacing.xs))
                Text(
                    text = stringResource(R.string.server_detail_wake_failed, err),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        }
    }
    if (state.sleeping) {
        com.zhayi.qookix.compose.ui.QkCard(
            modifier = Modifier.fillMaxWidth().padding(horizontal = QkSpacing.md, vertical = QkSpacing.xxs),
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.tertiaryContainer,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(QkSpacing.sm),
        ) {
            Text(
                text = stringResource(R.string.server_detail_sleeping),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
            )
        }
    }
}

/**
 * 服务器详情的**顶栏内容**：`服务器名 / ● 状态  [启动|停止|唤醒]`。
 */
@Composable
fun ServerDetailToolbar(
    name: String,
    running: Boolean,
    jvmUp: Boolean,
    sleeping: Boolean,
    runtimeCurrent: Boolean,
    address: String,
    /** 启动阶段文案（`server://stage` 推来）。空串 = 没有进行中的阶段。 */
    stage: String,
    coreInstalled: Boolean,
    installing: Boolean,
    /** null = 没有进行中的启停；true = 启动/唤醒；false = 停服。 */
    lifecycleAction: Boolean?,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onInstallCore: () -> Unit,
    onCopyAddress: (String) -> Unit,
) {
    val canCopyAddress = runtimeCurrent && running && !sleeping && address.isNotBlank()
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = name.ifBlank { stringResource(R.string.server_detail_untitled) },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    modifier = Modifier.size(8.dp),
                    shape = MaterialTheme.shapes.extraLarge,
                    color = when {
                        running -> MaterialTheme.colorScheme.primary
                        sleeping || jvmUp -> MaterialTheme.colorScheme.tertiary
                        else -> MaterialTheme.colorScheme.outlineVariant
                    },
                ) {}
                Spacer(Modifier.width(6.dp))
                Text(
                    text = when {
                        !runtimeCurrent -> stringResource(R.string.server_detail_state_unknown)
                        sleeping -> stringResource(R.string.server_detail_sleeping)
                        running -> address.ifBlank { stringResource(R.string.server_detail_running) }
                        jvmUp -> stage.ifBlank { stringResource(R.string.server_detail_starting) }
                        else -> stringResource(R.string.server_detail_stopped)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (canCopyAddress) {
            com.zhayi.qookix.compose.ui.QkIconButton(
                icon = Icons.Filled.ContentCopy,
                contentDescription = stringResource(R.string.multiplayer_copy_address),
                onClick = { onCopyAddress(address) },
            )
        }
        Spacer(Modifier.width(QkSpacing.xs))

        when {
            !coreInstalled -> com.zhayi.qookix.compose.ui.QkButton(
                text = if (installing) stringResource(R.string.server_detail_installing)
                else stringResource(R.string.server_detail_install_core),
                onClick = onInstallCore,
                tone = com.zhayi.qookix.compose.ui.QkButtonTone.Filled,
                enabled = !installing,
                loading = installing,
                compact = true,
            )
            lifecycleAction != null -> com.zhayi.qookix.compose.ui.QkButton(
                text = stage.ifBlank {
                    if (lifecycleAction) stringResource(R.string.server_detail_starting)
                    else stringResource(R.string.server_detail_stopping)
                },
                onClick = {},
                tone = com.zhayi.qookix.compose.ui.QkButtonTone.Tonal,
                enabled = false,
                loading = true,
                compact = true,
            )
            sleeping -> com.zhayi.qookix.compose.ui.QkButton(
                text = stringResource(R.string.server_detail_wake),
                onClick = onStart,
                tone = com.zhayi.qookix.compose.ui.QkButtonTone.Filled,
                icon = Icons.Filled.PlayArrow,
                enabled = runtimeCurrent,
                compact = true,
            )
            running -> com.zhayi.qookix.compose.ui.QkButton(
                text = stringResource(R.string.server_detail_stop),
                onClick = onStop,
                tone = com.zhayi.qookix.compose.ui.QkButtonTone.Tonal,
                icon = Icons.Filled.Stop,
                compact = true,
            )
            jvmUp -> com.zhayi.qookix.compose.ui.QkButton(
                text = stage.ifBlank { stringResource(R.string.server_detail_starting) },
                onClick = {},
                tone = com.zhayi.qookix.compose.ui.QkButtonTone.Tonal,
                enabled = false,
                compact = true,
            )
            else -> com.zhayi.qookix.compose.ui.QkButton(
                text = stringResource(R.string.server_detail_start),
                onClick = onStart,
                tone = com.zhayi.qookix.compose.ui.QkButtonTone.Filled,
                icon = Icons.Filled.PlayArrow,
                enabled = runtimeCurrent,
                compact = true,
            )
        }
    }
}
