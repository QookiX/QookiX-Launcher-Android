package com.zhayi.qookix.compose.pages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import com.zhayi.qookix.R
import com.zhayi.qookix.compose.theme.QkSpacing
import com.zhayi.qookix.compose.ui.QkButton
import com.zhayi.qookix.compose.ui.QkButtonTone
import com.zhayi.qookix.compose.ui.QkCard

/**
 * 内容快速安装页（内容中心卡片直接点「安装」进入的纯安装子页）：
 * - 复用启动器原生外壳（保留左侧导航栏、顶栏 `LauncherTopBar`、动态壁纸背景与 `QkFeedback` 提示条）；
 * - 顶栏左箭头与系统返回统一收口回到内容列表，不遮挡侧边栏与顶栏；
 * - 横屏双磨砂卡片左右分栏（左选目标/筛选/依赖，右选版本），竖屏单卡片可滚。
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
    onRegisterToolbar: ((@Composable () -> Unit)?) -> Unit = {},
    onBackHandlerChanged: ((() -> Boolean)?) -> Unit = {},
    onDismiss: () -> Unit,
) {
    SideEffect {
        onBackHandlerChanged {
            if (!state.installing) onDismiss()
            true
        }
        onRegisterToolbar {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs),
            ) {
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
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                InstallButton(state = state, onInstall = onInstall)
            }
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = QkSpacing.lg, vertical = QkSpacing.sm),
    ) {
        val wide = maxWidth >= 560.dp
        if (wide) {
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(QkSpacing.md),
            ) {
                QkCard(
                    modifier = Modifier.weight(0.42f).fillMaxHeight(),
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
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
                }
                QkCard(
                    modifier = Modifier.weight(0.58f).fillMaxHeight(),
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                    ) {
                        InstallVersionList(state = state, onSelectVersion = onSelectVersion)
                    }
                }
            }
        } else {
            QkCard(
                modifier = Modifier.fillMaxSize(),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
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

/** 安装按钮（快速安装页顶栏 / 详情页顶栏共用）。 */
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
