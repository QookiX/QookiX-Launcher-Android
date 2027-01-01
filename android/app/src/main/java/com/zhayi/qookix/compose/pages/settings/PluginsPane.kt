package com.zhayi.qookix.compose.pages.settings

import androidx.compose.foundation.layout.PaddingValues
import com.zhayi.qookix.compose.theme.QkSpacing
import com.zhayi.qookix.compose.ui.QkButton
import com.zhayi.qookix.compose.ui.QkButtonTone
import com.zhayi.qookix.compose.ui.QkCard
import com.zhayi.qookix.compose.ui.QkIconButton

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zhayi.qookix.R
import com.zhayi.qookix.compose.bridge.QookixApi
import com.zhayi.qookix.compose.bridge.probeNodeStonePlugin
import com.zhayi.qookix.compose.ui.QkBannerVisibility
import com.zhayi.qookix.compose.ui.QkProgressBar
import com.zhayi.qookix.compose.ui.SkeletonList

/**
 * 插件设置子页（8 个子页的最后一个）。
 *
 * 对应旧界面 SettingsView.vue 的 plugins tab。
 * 命令：`get_plugins` / `get_plugin_setup_status` /
 *       `refresh_plugin_manifest` / `install_recommended_plugins`
 *
 * ── 插件是什么 ──────────────────────────────────────────────────────────
 * 启动器的插件不是 Minecraft 模组，而是**启动器自身的扩展**
 * （如渲染器适配、翻译服务）。它们以独立文件形式存在，
 * 由 Rust 侧的 plugin.rs（40 KB）加载。
 *
 * ⚠️ 首次使用的引导很重要：插件没初始化时，
 * 渲染器相关功能会「看起来能用但实际不生效」——
 * 所以未就绪时这里要显眼提示，而不是静默。
 */
@Composable
fun PluginsPane(
    state: PluginsUiState,
    onRefresh: () -> Unit,
    onInstallRecommended: () -> Unit,
    onTogglePlugin: (PluginUi, Boolean) -> Unit = { _, _ -> },
    onUninstallPlugin: (PluginUi) -> Unit = {},
    onSaveManifestUrl: (String) -> Unit = {},
    api: QookixApi? = null,
    currentRenderer: String = "",
    onRendererSelected: (String) -> Unit = {},
) {
    var pendingUninstall by remember { mutableStateOf<PluginUi?>(null) }

    SettingsPane(title = stringResource(R.string.plugins_title)) {
        // ── 顶部提示卡：未初始化 / 还缺推荐插件 ──────────────────────────
        //
        // 横屏优先：卡片里是「文字 + 按钮同一行」，进度条也塞进卡片，
        // 不再用「卡片 / 独立按钮 / 独立进度」三层，纵向省下 ~90dp。
        //
        // 「安装推荐插件」以前只在 `!state.ready` 时显示，而 ready 的算法是
        // `!needed || dismissed` —— 用户点过一次「稍后」之后 dismissed 恒为 true，
        // 之后哪怕把渲染器/驱动插件卸了、needed 又变回 true，按钮也**再也不会出现**，
        // 只能进游戏撞黑屏。现在按「还缺几个」独立显示，与略过与否无关。
        if (!state.ready || state.missingRecommended > 0) {
            val isError = !state.ready
            QkCard(
                modifier = Modifier.fillMaxWidth(),
                color = if (isError) {
                    MaterialTheme.colorScheme.errorContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainer
                },
                contentPadding = PaddingValues(QkSpacing.md),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isError) {
                        Icon(
                            Icons.Filled.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        Spacer(Modifier.width(QkSpacing.md))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (state.missingRecommended > 0) {
                                stringResource(
                                    R.string.plugins_missing_recommended,
                                    state.missingRecommended,
                                )
                            } else {
                                stringResource(R.string.plugins_not_initialized)
                            },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (isError) {
                                MaterialTheme.colorScheme.onErrorContainer
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                        )
                        Spacer(Modifier.height(QkSpacing.xxs))
                        Text(
                            text = if (state.missingRecommended > 0) {
                                stringResource(R.string.plugins_missing_recommended_desc)
                            } else {
                                stringResource(R.string.plugins_not_initialized_desc)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isError) {
                                MaterialTheme.colorScheme.onErrorContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                    Spacer(Modifier.width(QkSpacing.sm))
                    QkButton(
                        text = if (state.busy) {
                            stringResource(R.string.plugins_installing)
                        } else {
                            stringResource(R.string.plugins_install_recommended)
                        },
                        onClick = onInstallRecommended,
                        tone = QkButtonTone.Tonal,
                        enabled = !state.busy,
                        compact = true,
                    )
                }
                // 安装进度（审计 H-6）：显示正在装哪个、进度多少
                QkBannerVisibility(
                    visible = state.busy && (state.installMessage.isNotBlank() || state.installProgress > 0f),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Spacer(Modifier.height(QkSpacing.sm))
                        QkProgressBar(
                            progress = state.installProgress.coerceIn(0f, 1f),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(QkSpacing.xs))
                        Text(
                            text = state.installMessage.ifBlank {
                                stringResource(R.string.plugins_installing_progress)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Spacer(Modifier.height(QkSpacing.lg))
        }

        // ── 已装插件列表 ──────────────────────────────────────────────
        SettingsGroup(stringResource(R.string.plugins_installed_count, state.plugins.size)) {
            when {
                state.loading && state.plugins.isEmpty() -> {
                    Column(modifier = Modifier.padding(QkSpacing.md)) {
                        SkeletonList(rows = 2, rowHeight = 56.dp)
                    }
                }

                state.plugins.isEmpty() -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(QkSpacing.md),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.plugins_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        QkButton(
                            text = stringResource(R.string.plugins_refresh),
                            onClick = onRefresh,
                            tone = QkButtonTone.Text,
                            icon = Icons.Filled.Refresh,
                            compact = true,
                        )
                    }
                }

                else -> state.plugins.forEachIndexed { i, p ->
                    PluginRow(
                        p,
                        showDivider = i != state.plugins.lastIndex,
                        onToggle = { enabled -> onTogglePlugin(p, enabled) },
                        // ⚠️ 先弹确认再卸（2026-10-26 审查 P1-11）：卸载是破坏性的
                        // （要重新下载几百 MB），原来点一下就执行，全仓 ConfirmDialog
                        // 一次都没用在这里。
                        onUninstall = { pendingUninstall = p },
                    )
                }
            }
        }

        // ── 手动刷新 ──────────────────────────────────────────────────
        if (state.plugins.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(QkSpacing.sm)) {
                QkButton(
                    text = stringResource(R.string.plugins_check_updates),
                    onClick = onRefresh,
                    tone = QkButtonTone.Tonal,
                    icon = Icons.Filled.Refresh,
                    enabled = !state.busy,
                )
            }
        }

        // ── 第三方 APK 插件（渲染器 / 驱动 / FFmpeg / Native 库）───────
        if (api != null) {
            Spacer(Modifier.height(QkSpacing.md))
            ExternalPluginsCard(
                api = api,
                currentRenderer = currentRenderer,
                onRendererSelected = onRendererSelected,
            )
            Spacer(Modifier.height(QkSpacing.sm))
            ExternalExtraPluginsCard(api = api)
            Spacer(Modifier.height(QkSpacing.sm))
            NodeStoneProbeCard(api = api)
        }

        // ── 插件清单源（2026-10-21 补：后端 get/set_plugin_manifest_url 一直没 UI）───
        Spacer(Modifier.height(QkSpacing.md))
        var manifestUrl by remember(state.manifestUrl) { mutableStateOf(state.manifestUrl) }
        SettingsGroup(stringResource(R.string.plugins_manifest_url)) {
            Column(modifier = Modifier.padding(QkSpacing.md)) {
                OutlinedTextField(
                    value = manifestUrl,
                    onValueChange = { manifestUrl = it },
                    label = { Text(stringResource(R.string.plugins_manifest_url_hint)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                Spacer(Modifier.height(QkSpacing.xs))
                QkButton(
                    text = stringResource(R.string.plugins_save_manifest_url),
                    onClick = { onSaveManifestUrl(manifestUrl.trim()) },
                    tone = QkButtonTone.Text,
                    enabled = manifestUrl.trim() != state.manifestUrl,
                    compact = true,
                )
            }
        }

        // ── 错误提示 ──────────────────────────────────────────────────
        if (state.error != null) {
            Spacer(Modifier.height(QkSpacing.sm))
            Text(
                text = state.error,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

        // ── 说明 ──────────────────────────────────────────────────────
        Spacer(Modifier.height(QkSpacing.lg))
        Text(
            text = stringResource(R.string.plugins_about),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.outline,
        )
    }

    pendingUninstall?.let { p ->
        ConfirmDialog(
            title = stringResource(R.string.plugins_uninstall),
            message = stringResource(R.string.plugins_uninstall_confirm, p.name),
            confirmText = stringResource(R.string.plugins_uninstall),
            danger = true,
            onDismiss = { pendingUninstall = null },
            onConfirm = {
                pendingUninstall = null
                onUninstallPlugin(p)
            },
        )
    }
}

@Composable
private fun PluginRow(
    p: PluginUi,
    showDivider: Boolean,
    onToggle: (Boolean) -> Unit = {},
    onUninstall: () -> Unit = {},
) {
    SettingsRow(
        title = p.name,
        subtitle = buildString {
            if (p.version.isNotBlank()) append("v").append(p.version)
            if (p.description.isNotBlank()) {
                if (isNotEmpty()) append(" · ")
                append(p.description)
            }
        },
        showDivider = showDivider,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // 启停开关（2026-10-21 补：set_plugin_enabled 一直没 UI）
            Switch(
                checked = p.enabled,
                onCheckedChange = onToggle,
            )
            Spacer(Modifier.width(4.dp))
            // 卸载按钮（2026-10-21 补：uninstall_plugin 一直没 UI）
            QkIconButton(
                icon = Icons.Filled.DeleteOutline,
                contentDescription = stringResource(R.string.plugins_uninstall),
                onClick = onUninstall,
                tint = MaterialTheme.colorScheme.error,
            )
        }
    }
}

/** 插件条目（UI 模型）。 */
data class PluginUi(
    val id: String,
    val name: String,
    val version: String = "",
    val description: String = "",
    val enabled: Boolean = true,
)

/** 插件页状态。 */
data class PluginsUiState(
    val ready: Boolean = true,
    val loading: Boolean = false,
    val busy: Boolean = false,
    val plugins: List<PluginUi> = emptyList(),
    val manifestUrl: String = "",
    val error: String? = null,
    /**
     * 还缺几个「推荐插件」（渲染器 / 驱动 / 组件包）。
     *
     * 来自 `get_plugin_setup_status` 的 `needed` + `missing.length()`。
     * 与 [ready] 分开记：`ready` 现在只表示「清单能不能拉到」，
     * 装上之后再卸掉也要能重新给用户一个补齐入口。
     */
    val missingRecommended: Int = 0,
    /**
     * 正在安装的插件名与进度（2026-10-17 补，审计 H-6）。
     *
     * `plugin://progress` 的 payload = { id, phase, done, total, message }。
     * 原来 Compose 完全不监听 —— 装插件时只有转圈，
     * 不知道在下什么、下了多少。Vue 侧 FirstRunSetup/SettingsView 都是正常的。
     */
    val installMessage: String = "",
    val installProgress: Float = 0f,
)

@Composable
private fun NodeStoneProbeCard(api: QookixApi) {
    var checking by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf("点击检测插件加载状态（dlopen + ABI 0）") }
    var isOk by remember { mutableStateOf<Boolean?>(null) }

    SettingsGroup("NodeStone 多源下载引擎（可选）") {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = QkSpacing.md, vertical = QkSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(QkSpacing.xs),
        ) {
            Text(
                text = statusText,
                style = MaterialTheme.typography.bodySmall,
                color = when (isOk) {
                    true -> MaterialTheme.colorScheme.primary
                    false -> MaterialTheme.colorScheme.error
                    null -> MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            QkButton(
                text = if (checking) "检测中…" else "检测加载",
                loading = checking,
                enabled = !checking,
                tone = QkButtonTone.Tonal,
                compact = true,
                onClick = {
                    checking = true
                    api.probeNodeStonePlugin { res ->
                        checking = false
                        res.onSuccess { obj ->
                            val installed = obj.optBoolean("installed", false)
                            val loaded = obj.optBoolean("loaded", false)
                            val sdk = obj.optString("sdk_version").ifBlank { "?" }
                            val lt = obj.optString("libtorrent_version").ifBlank { "?" }
                            val abi = if (obj.isNull("abi_version")) "?" else obj.optInt("abi_version").toString()
                            val err = obj.optString("error")
                            when {
                                !installed -> {
                                    isOk = false
                                    statusText = "未安装 qookix-downloader-nodestone 插件"
                                }
                                loaded -> {
                                    isOk = true
                                    statusText = "已加载 · SDK $sdk · libtorrent $lt · ABI $abi"
                                }
                                else -> {
                                    isOk = false
                                    statusText = "加载失败：$err"
                                }
                            }
                        }.onFailure { e ->
                            isOk = false
                            statusText = "检测失败：${e.message ?: "未知错误"}"
                        }
                    }
                },
            )
        }
    }
}


