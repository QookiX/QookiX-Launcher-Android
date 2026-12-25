package com.zhayi.qookix.compose.pages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.zhayi.qookix.R
import com.zhayi.qookix.compose.theme.QkSpacing
import com.zhayi.qookix.compose.ui.QkButton
import com.zhayi.qookix.compose.ui.QkButtonTone
import com.zhayi.qookix.compose.ui.QkCard

/**
 * 内容安装对话框（内容中心卡片上的「安装」）。
 *
 * ── 这是「装模组」的唯一路径 ──────────────────────────────────────────────
 * 之前完全没有它：内容中心的卡片只能「用浏览器打开项目页」，
 * 而 `install_content` 这条命令连 API 层都没有。
 * 用户从内容中心**装不了任何模组**。
 *
 * ── 与「下载游戏」的区别 ──────────────────────────────────────────────────
 * | | install_content（本对话框）| install_game |
 * |---|---|---|
 * | 作用 | 装模组/资源包/光影/整合包 | 下载游戏本体（jar + 库 + 素材）|
 * | 目标 | 实例（插件则是服务器）| 实例 |
 *
 * 主体区块（目标 / 筛选 / 版本 / 依赖）都在 `InstallPanel.kt` 里，
 * 详情页左栏的常驻面板用的是同一批 composable。
 */
@Composable
fun InstallDialog(
    state: InstallUiState,
    onSelectVersion: (String) -> Unit,
    onSelectInstance: (String?) -> Unit,
    onSelectServer: (String?) -> Unit,
    onTypeFilterChange: (String) -> Unit,
    onGameFilterChange: (String) -> Unit,
    onOpenDependency: (DependencyUi) -> Unit,
    onTranslate: () -> Unit,
    onInstall: () -> Unit,
    /** 没有可用目标实例时，引导用户去新建一个（可选；null 表示宿主没提供，不显示按钮）。 */
    onCreateTargetInstance: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val wide = configuration.screenWidthDp >= 600
    Dialog(
        // 安装中禁止返回/关闭，避免后台下载失去进度入口。
        onDismissRequest = { if (!state.installing) onDismiss() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnBackPress = !state.installing,
            dismissOnClickOutside = false,
        ),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = QkSpacing.sm, vertical = QkSpacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                ) {
                    IconButton(
                        onClick = { if (!state.installing) onDismiss() },
                        enabled = !state.installing,
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.install_cancel),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = state.project.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (state.project.author.isNotBlank()) {
                            Text(
                                text = state.project.author,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    InstallButton(state = state, onInstall = onInstall)
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                if (wide) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(0.42f)
                                .fillMaxHeight()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = QkSpacing.lg, vertical = QkSpacing.md),
                        ) {
                            InstallTargets(
                                state = state,
                                onSelectInstance = onSelectInstance,
                                onSelectServer = onSelectServer,
                                onCreateTargetInstance = onCreateTargetInstance,
                            )
                            InstallFilters(
                                state = state,
                                onTypeFilterChange = onTypeFilterChange,
                                onGameFilterChange = onGameFilterChange,
                            )
                            InstallExtras(state = state, onOpenDependency = onOpenDependency)
                        }
                        VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        Column(
                            modifier = Modifier
                                .weight(0.58f)
                                .fillMaxHeight()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = QkSpacing.lg, vertical = QkSpacing.md),
                        ) {
                            InstallVersionList(state = state, onSelectVersion = onSelectVersion)
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = QkSpacing.lg, vertical = QkSpacing.md),
                    ) {
                        InstallTargets(
                            state = state,
                            onSelectInstance = onSelectInstance,
                            onSelectServer = onSelectServer,
                            onCreateTargetInstance = onCreateTargetInstance,
                        )
                        InstallFilters(
                            state = state,
                            onTypeFilterChange = onTypeFilterChange,
                            onGameFilterChange = onGameFilterChange,
                        )
                        InstallVersionList(state = state, onSelectVersion = onSelectVersion)
                        InstallExtras(state = state, onOpenDependency = onOpenDependency)
                    }
                }
            }
        }
    }
}

/** 安装按钮（对话框的 confirmButton；详情页顶栏用的是 [ContentInstallHandle]）。 */
@Composable
fun InstallButton(state: InstallUiState, onInstall: () -> Unit, modifier: Modifier = Modifier) {
    QkButton(
        text = if (state.installing) stringResource(R.string.install_installing)
        else stringResource(R.string.install_install),
        onClick = onInstall,
        modifier = modifier,
        tone = QkButtonTone.Filled,
        enabled = state.canInstall && !state.installing,
        loading = state.installing,
        compact = true,
    )
}

/** 一条可选版本。 */
@Composable
internal fun VersionRowItem(
    v: ContentVersionUi,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    QkCard(
        onClick = onClick,
        shape = MaterialTheme.shapes.small,
        color = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        contentPadding = PaddingValues(horizontal = QkSpacing.sm, vertical = QkSpacing.xs),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = v.versionNumber,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = v.typeLabel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = v.gameVersions,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun InstallLoadingRow(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun InstallSectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurface,
    )
    Spacer(Modifier.height(QkSpacing.xs))
}
