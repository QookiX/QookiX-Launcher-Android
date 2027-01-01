package com.zhayi.qookix.compose.pages.settings

import com.zhayi.qookix.compose.theme.QkSpacing
import com.zhayi.qookix.compose.ui.QkButton
import com.zhayi.qookix.compose.ui.QkButtonTone
import com.zhayi.qookix.compose.ui.QkCard
import androidx.compose.foundation.layout.PaddingValues

import com.zhayi.qookix.compose.bridge.*

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.FilledTonalButton
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import com.zhayi.qookix.compose.pages.settings.Renderer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.zhayi.qookix.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
/**
 * 「下载」设置子页。
 *
 * 覆盖字段：download_threads / download_chunk_threads / auto_update / update_source
 */
@Composable
fun DownloadPane(
    state: SettingsUiState,
    onChange: (SettingsPatch) -> Unit,
    // 检查更新（由外层接线 —— 需要 QookixApi，这里拿不到）。
    // 传 null 表示宿主没提供，按钮变禁用态而不是「点了没反应」。
    onCheckUpdate: (() -> Unit)? = null,
    updateResult: String? = null,
    onDismissUpdateResult: (() -> Unit)? = null,
    // 镜像测速（可选，没传就不显示入口）
    onTestMirrors: (() -> Unit)? = null,
    mirrorTesting: Boolean = false,
    builtinGithubMirrors: List<String> = emptyList(),
    // null = 用本地化文案兜底（默认参数里不能调 stringResource）
    mirrorHint: String? = null,
    /** 结果弹层的标题（更新检查与镜像测速共用同一个弹层）。 */
    updateResultTitle: String? = null,
    // 网络代理（可选；没传就不显示该区）
    proxyMode: String = "system",
    proxyAddress: String = "",
    proxyDetecting: Boolean = false,
    proxyTesting: Boolean = false,
    proxyResult: String? = null,
    proxyError: String? = null,
    onProxyModeChange: ((String) -> Unit)? = null,
    onProxyAddressChange: ((String) -> Unit)? = null,
    onProxyDetect: (() -> Unit)? = null,
    onProxyTest: (() -> Unit)? = null,
    api: QookixApi? = null,
) {
    // 默认值依赖字符串资源，不能写成 `= stringResource(...)` 的参数默认值
    //（默认参数里的 composable 调用有编译器限制），所以用 null/空串 + 兜底。
    SettingsPane(title = stringResource(R.string.settings_download_title)) {
        SettingsGroup(stringResource(R.string.settings_download_concurrency_group)) {
            SettingsRow(
                title = stringResource(R.string.settings_download_parallel_files),
                subtitle = stringResource(R.string.settings_download_parallel_files_desc),
            ) {
                Text(
                    text = "${state.downloadThreads}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Column(modifier = Modifier.padding(horizontal = QkSpacing.md, vertical = 4.dp)) {
                Slider(
                    value = state.downloadThreads.toFloat(),
                    onValueChange = { onChange(SettingsPatch.DownloadThreads(it.toInt())) },
                    // 上限 16 → 32：和 Rust 的 FILE_CONCURRENCY_MAX 对齐。
                    // 原来 UI 只能拖到 16，而下器支持 32 —— 手机上下几百个小文件的
                    // 整合包时，16 路仍会被单连接延迟拖住（用户反馈比 ZL2 慢）。
                    valueRange = 1f..32f,
                    steps = 30,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            SettingsRow(
                title = stringResource(R.string.settings_download_chunk_threads),
                subtitle = stringResource(R.string.settings_download_chunk_threads_desc),
            ) {
                Text(
                    text = "${state.downloadChunkThreads}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Column(modifier = Modifier.padding(horizontal = QkSpacing.md, vertical = 4.dp)) {
                Slider(
                    value = state.downloadChunkThreads.toFloat(),
                    onValueChange = { onChange(SettingsPatch.DownloadChunkThreads(it.toInt())) },
                    valueRange = 1f..16f,
                    steps = 14,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            SettingsRow(
                title = stringResource(R.string.settings_download_network_hint),
                subtitle = stringResource(R.string.settings_download_network_hint_desc),
                showDivider = false,
            ) {}
        }

        SettingsGroup(stringResource(R.string.settings_download_update_group)) {
            SettingsRow(
                title = stringResource(R.string.settings_download_auto_update),
                subtitle = stringResource(R.string.settings_download_auto_update_desc),
            ) {
                Switch(
                    checked = state.autoUpdate,
                    onCheckedChange = { onChange(SettingsPatch.AutoUpdate(it)) },
                )
            }

            SettingsRow(
                title = stringResource(R.string.settings_download_update_source),
                subtitle = stringResource(R.string.settings_download_update_source_desc),
            column = true,
            ) {
                // 加横向滚动：窄屏下 chip 会溢出，后面的选项点不到（详见 GeneralPane 的说明）
                 FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                 ) {
                    UpdateSource.entries.forEach { u ->
                        FilterChip(
                            selected = state.updateSource == u.id,
                            onClick = { onChange(SettingsPatch.UpdateSource(u.id)) },
                            label = { Text(stringResource(u.labelRes)) },
                        )
                    }
                }
            }

            SettingsRow(
                title = stringResource(R.string.settings_download_check_now),
                subtitle = stringResource(R.string.settings_download_check_now_desc),
                showDivider = false,
            ) {
                QkButton(
                    text = stringResource(R.string.settings_download_check),
                    onClick = { onCheckUpdate?.invoke() },
                    tone = QkButtonTone.Text,
                    enabled = onCheckUpdate != null,
                    compact = true,
                )
            }
        }

        GithubMirrorSection(state.githubMirrors, builtinGithubMirrors) { onChange(SettingsPatch.GithubMirrors(it)) }

        // ── 下载源测速 ────────────────────────────────────────────────
        //
        // 为什么需要：国内直连经常很慢，换镜像能快十倍。但不同镜像在不同网络下表现不同 ——
        // 与其让用户盲目试，不如直接测出耗时。
        // ── 网络代理 ──────────────────────────────────────────────────
        //
        // 放在「下载」页：代理影响全部网络请求，而下载是最常受影响的场景。
        if (onProxyModeChange != null) {
            ProxySection(
                mode = proxyMode,
                address = proxyAddress,
                detecting = proxyDetecting,
                testing = proxyTesting,
                result = proxyResult,
                error = proxyError,
                onModeChange = onProxyModeChange,
                onAddressChange = onProxyAddressChange ?: {},
                onDetect = onProxyDetect ?: {},
                onTest = onProxyTest ?: {},
            )
        }

        SettingsGroup(stringResource(R.string.settings_download_mirror_group)) {
            SettingsRow(
                title = stringResource(R.string.settings_download_mirror_test),
                subtitle = mirrorHint
                    ?: stringResource(R.string.settings_download_mirror_hint),
                showDivider = api != null,
            ) {
                QkButton(
                    text = if (mirrorTesting) {
                        stringResource(R.string.settings_download_testing)
                    } else {
                        stringResource(R.string.settings_download_start_test)
                    },
                    onClick = { onTestMirrors?.invoke() },
                    tone = QkButtonTone.Text,
                    enabled = onTestMirrors != null && !mirrorTesting,
                    compact = true,
                )
            }
            if (api != null) {
                DownloadSpeedBenchmarkRow(api = api)
            }
        }

        if (api != null) {
            NodeStoneDownloadSection(api = api, state = state, onChange = onChange)
        }
    }

    // 结果弹层（更新检查与镜像测速共用，靠标题区分）
    updateResult?.let { msg ->
        InfoDialog(
            title = updateResultTitle
                ?: stringResource(R.string.settings_download_update_result_title),
            body = msg,
            onDismiss = { onDismissUpdateResult?.invoke() },
        )
    }
}

/** 下载源（Rust: `mirror::GithubSource`）：auto = 镜像→官方回落，github = 只走官方，mirror = 只走镜像。 */
enum class UpdateSource(val id: String, @StringRes val labelRes: Int) {
    Auto("auto", R.string.settings_download_source_auto),
    Github("github", R.string.settings_download_source_github),
    Mirror("mirror", R.string.settings_download_source_mirror),
}

@Composable
private fun DownloadSpeedBenchmarkRow(api: QookixApi) {
    var running by remember { mutableStateOf(false) }
    var summary by remember { mutableStateOf<List<String>>(emptyList()) }
    var errorText by remember { mutableStateOf<String?>(null) }

    SettingsRow(
        title = "下载速度测试",
        subtitle = "实测官方直连、BMCLAPI 与 NodeStone 的真实吞吐（MB/s）",
        showDivider = false,
    ) {
        QkButton(
            text = if (running) "测速中…" else "开始测速",
            onClick = {
                if (running) return@QkButton
                running = true
                errorText = null
                summary = emptyList()
                api.benchmarkDownloadSpeed { res ->
                    running = false
                    res.fold(
                        onSuccess = { obj ->
                            val arr = obj.optJSONArray("results")
                            val lines = mutableListOf<String>()
                            if (arr != null) {
                                for (i in 0 until arr.length()) {
                                    val it = arr.optJSONObject(i) ?: continue
                                    val label = it.optString("label")
                                    val ok = it.optBoolean("ok", false)
                                    val skipped = it.optBoolean("skipped", false)
                                    if (ok) {
                                        val speed = it.optDouble("mb_per_sec", 0.0)
                                        val sec = it.optLong("ms", 0L) / 1000.0
                                        val mb = it.optLong("bytes", 0L) / (1024.0 * 1024.0)
                                        lines.add(String.format("%s：%.2f MB/s（%.1f MB / %.1fs）", label, speed, mb, sec))
                                    } else if (skipped) {
                                        lines.add("$label：未安装")
                                    } else {
                                        val err = it.optString("error").ifBlank { "失败" }
                                        lines.add("$label：$err")
                                    }
                                }
                            }
                            summary = lines
                        },
                        onFailure = { e ->
                            errorText = "测速失败：${e.message}"
                        },
                    )
                }
            },
            tone = QkButtonTone.Text,
            enabled = !running,
            compact = true,
        )
    }
    if (errorText != null || summary.isNotEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = QkSpacing.md, end = QkSpacing.md, bottom = QkSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            errorText?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            summary.forEach { line ->
                Text(
                    text = line,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }
    }
}

@Composable
private fun NodeStoneDownloadSection(
    api: QookixApi,
    state: SettingsUiState,
    onChange: (SettingsPatch) -> Unit,
) {
    var installed by remember { mutableStateOf(false) }
    var loaded by remember { mutableStateOf(false) }
    var statusSubtitle by remember { mutableStateOf("正在检测插件状态…") }
    var confirmUpload by remember { mutableStateOf(false) }

    LaunchedEffect(api) {
        api.probeNodeStonePlugin { res ->
            res.fold(
                onSuccess = { obj ->
                    installed = obj.optBoolean("installed", false)
                    loaded = obj.optBoolean("loaded", false)
                    val ver = obj.optString("sdk_version").takeIf { it.isNotBlank() && it != "null" }
                    val err = obj.optString("error").takeIf { it.isNotBlank() && it != "null" }
                    statusSubtitle = when {
                        !installed -> "未安装可选插件，请在「插件」页安装后启用"
                        loaded -> "已就绪${ver?.let { " · $it" } ?: ""} · 失败自动回退 HTTP"
                        else -> "加载失败：${err ?: "未知错误"}"
                    }
                },
                onFailure = { e ->
                    installed = false
                    loaded = false
                    statusSubtitle = "检测失败：${e.message}"
                },
            )
        }
    }

    SettingsGroup("NodeStone 多源下载引擎") {
        SettingsRow(
            title = "优先使用多源下载",
            subtitle = statusSubtitle,
            showDivider = installed && state.nodestoneEnabled,
        ) {
            Switch(
                checked = installed && loaded && state.nodestoneEnabled,
                enabled = installed && loaded,
                onCheckedChange = { onChange(SettingsPatch.NodestoneEnabled(it)) },
            )
        }
        if (installed && state.nodestoneEnabled) {
            SettingsRow(
                title = "下载时允许上传 / 做种",
                subtitle = "默认关闭。家宽开启持续上传可能被误判为 PCDN，存在限速、限流或封禁风险",
                showDivider = false,
            ) {
                Switch(
                    checked = state.nodestoneAllowUpload,
                    onCheckedChange = { enable ->
                        if (enable) {
                            confirmUpload = true
                        } else {
                            onChange(SettingsPatch.NodestoneAllowUpload(false))
                        }
                    },
                )
            }
        }
    }

    if (confirmUpload) {
        ConfirmDialog(
            title = "确认开启上传 / 做种？",
            message = "开启后下载期间会向外分享数据。家庭宽带（家宽）持续上传可能被运营商误判为 PCDN，导致限速、限流或封禁宽带。",
            confirmText = "我了解风险，开启",
            danger = true,
            icon = {
                Icon(
                    imageVector = Icons.Rounded.Warning,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
            },
            onDismiss = { confirmUpload = false },
            onConfirm = {
                confirmUpload = false
                onChange(SettingsPatch.NodestoneAllowUpload(true))
            },
        )
    }
}

/**
 * 「游戏」设置子页。
 *
 * 覆盖字段：max_memory_mb / min_memory_mb / memory_mode / jvm_args / game_args / java_path
 */
@Composable
fun GamePane(
    state: SettingsUiState,
    onChange: (SettingsPatch) -> Unit,
    /** 弹一次「设备内存探测」并把建议值填进来。 */
    onDetectMemory: (() -> Unit)? = null,
    /** 探测结果（外层拉好后传入）。 */
    memoryInfo: MemoryInfoUi? = null,
    onDismissMemoryInfo: (() -> Unit)? = null,
    /** 当前渲染器键（opengles2 / mobileglues / vulkan_zink）。 */
    renderer: String = "opengles2", onRendererChange: ((String) -> Unit)? = null, api: com.zhayi.qookix.compose.bridge.QookixApi? = null,
) {
    var editTarget by remember { mutableStateOf<EditTarget?>(null) }

    SettingsPane(title = stringResource(R.string.settings_game_title)) {
        // ── 渲染器 ────────────────────────────────────────────────────
        //
        // ⚠️ 这一项直接决定「游戏能不能启动」。
        //
        // 实测（2026-10-13）：实例建好、文件下完，点启动却崩在
        //   UnsatisfiedLinkError: Failed to locate library: libmobileglues.so
        // 因为 Rust 的「按版本自动」规则对 MC 26.3 判定用 MobileGlues，
        // 而那个库不在 APK 里（已改为插件分发，APK 只随包 GL4ES 兜底）。
        //
        // 旧 Vue 界面有渲染器设置，我先前漏做 → 用户无从切换 → 启动必失败。
        if (onRendererChange != null) {
            SettingsGroup(stringResource(R.string.settings_game_renderer_group)) {
                SettingsRow(
                    title = stringResource(R.string.settings_game_current_renderer),
                    subtitle = Renderer.entries.firstOrNull { it.id == renderer }
                        ?.let { stringResource(it.hintRes) }
                        ?: stringResource(R.string.settings_game_renderer_wrong_hint),
                ) {
                    Text(
                        text = Renderer.entries.firstOrNull { it.id == renderer }
                            ?.let { stringResource(it.labelRes) } ?: renderer,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Row(
                    modifier = Modifier
                        .padding(horizontal = QkSpacing.md, vertical = 4.dp)
                        // ⚠️ 必须能横向滚动（2026-10-16 修，用户报的 bug：
                        // 「渲染器只看到 GL4ES 和 MobileGlues，Vulkan 不见了」）。
                        //
                        // 三个 chip（GL4ES / MobileGlues / Vulkan (Zink)）在
                        // 竖屏下总宽超过可用宽度，没有 horizontalScroll 时
                        // 最后一个会被挤出屏幕 —— 而且**不报错、不换行**，
                        // 表现就是"选项凭空少了一个"，很难归因。
                        //
                        // 这是本项目第 9 次踩同一类坑（详见各 Pane 的同类注释）。
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                ) {
                    Renderer.entries.forEach { r ->
                        FilterChip(
                            selected = renderer == r.id,
                            onClick = { onRendererChange(r.id) },
                            label = { Text(stringResource(r.labelRes)) },
                        )
                    }
                }
            }
        }
        MobileGluesConfigCard(api = api)
        JavaRuntimesCard(api = api)
        SettingsGroup(stringResource(R.string.settings_game_memory_group)) {
            // ── 设备内存探测 ──────────────────────────────────────────────
            //
            // 这个功能解决的是**最高频的困惑**：「我该给游戏分多少内存？」
            // 旧界面只能让用户自己猜，猜小了卡顿、猜大了被系统回收。
            //
            // Rust 侧 `auto_detect_memory` 读 /proc/meminfo 算出
            // 推荐上下限（它比前端更清楚设备实际可用内存）。
            if (onDetectMemory != null) {
                SettingsRow(
                    title = stringResource(R.string.settings_game_memory_suggestion),
                    // 原来这里是 MemoryInfoUi.summary（非 Composable 的 getter，
                    // 拿不到资源），改成在 Composable 里拼。
                    subtitle = memoryInfo?.let {
                        stringResource(
                            R.string.settings_game_memory_summary,
                            it.totalMb,
                            it.availableMb,
                            it.maxMb,
                        )
                    } ?: stringResource(R.string.settings_game_memory_detect_desc),
                ) {
                    QkButton(
                        text = stringResource(R.string.settings_game_detect),
                        onClick = onDetectMemory,
                        tone = QkButtonTone.Text,
                        compact = true,
                    )
                }

                // 探测结果卡片：把「总量/可用/建议」摆出来，
                // 让用户理解为什么是这个数，而不是盲点一个按钮
                memoryInfo?.let { info ->
                    QkCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = QkSpacing.md, vertical = QkSpacing.xs),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentPadding = PaddingValues(QkSpacing.md),
                    ) {
                        Text(
                            text = stringResource(R.string.settings_game_device_memory),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        Spacer(Modifier.height(QkSpacing.xs))
                        MemoryLine(
                            stringResource(R.string.settings_game_total_memory),
                            "${info.totalMb} MB",
                        )
                        MemoryLine(
                            stringResource(R.string.settings_game_used_memory),
                            "${info.usedMb} MB",
                        )
                        MemoryLine(
                            stringResource(R.string.settings_game_available_memory),
                            "${info.availableMb} MB",
                        )
                        Spacer(Modifier.height(QkSpacing.xs))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(QkSpacing.sm),
                        ) {
                            QkButton(
                                text = stringResource(
                                    R.string.settings_game_apply_suggestion,
                                    info.maxMb,
                                ),
                                onClick = {
                                    onChange(SettingsPatch.MaxMemory(info.maxMb))
                                    onChange(SettingsPatch.MinMemory(info.minMb))
                                    onDismissMemoryInfo?.invoke()
                                },
                                tone = QkButtonTone.Tonal,
                                compact = true,
                            )
                        }
                    }
                }
            }

            SettingsRow(
                title = stringResource(R.string.settings_game_alloc_mode),
                subtitle = stringResource(R.string.settings_game_alloc_mode_desc),
                column = true,
            ) {
                // 加横向滚动：窄屏下 chip 会溢出，后面的选项点不到（详见 GeneralPane 的说明）
                 FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                 ) {
                    MemoryMode.entries.forEach { m ->
                        FilterChip(
                            selected = state.memoryMode == m.id,
                            onClick = { onChange(SettingsPatch.MemoryMode(m.id)) },
                            label = { Text(stringResource(m.labelRes)) },
                        )
                    }
                }
            }

            SettingsRow(
                title = stringResource(R.string.settings_game_max_memory),
                subtitle = stringResource(R.string.settings_game_max_memory_desc),
            ) {
                Text(
                    text = "${state.maxMemoryMb} MB",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Column(modifier = Modifier.padding(horizontal = QkSpacing.md, vertical = 4.dp)) {
                Slider(
                    value = state.maxMemoryMb.toFloat(),
                    onValueChange = { onChange(SettingsPatch.MaxMemory(it.toInt())) },
                    valueRange = 512f..8192f,
                    steps = 14,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            SettingsRow(
                title = stringResource(R.string.settings_game_min_memory),
                subtitle = stringResource(R.string.settings_game_min_memory_desc),
                showDivider = false,
            ) {
                Text(
                    text = "${state.minMemoryMb} MB",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        SettingsGroup(stringResource(R.string.settings_game_launch_args_group)) {
            SettingsRow(
                title = stringResource(R.string.settings_game_jvm_args),
                subtitle = state.jvmArgs.ifBlank {
                    stringResource(R.string.settings_game_use_default)
                },
            ) {
                QkButton(
                    text = stringResource(R.string.settings_game_edit),
                    onClick = { editTarget = EditTarget.JvmArgs },
                    tone = QkButtonTone.Text,
                    compact = true,
                )
            }

            SettingsRow(
                title = stringResource(R.string.settings_game_game_args),
                subtitle = state.gameArgs.ifBlank {
                    stringResource(R.string.settings_game_use_default)
                },
            ) {
                QkButton(
                    text = stringResource(R.string.settings_game_edit),
                    onClick = { editTarget = EditTarget.GameArgs },
                    tone = QkButtonTone.Text,
                    compact = true,
                )
            }

            SettingsRow(
                title = stringResource(R.string.settings_game_java_path),
                subtitle = state.javaPath.ifBlank {
                    stringResource(R.string.settings_game_use_builtin_runtime)
                },
                showDivider = false,
            ) {
                QkButton(
                    text = stringResource(R.string.settings_game_select),
                    onClick = { editTarget = EditTarget.JavaPath },
                    tone = QkButtonTone.Text,
                    compact = true,
                )
            }
        }
    }

    // ── 参数编辑对话框 ────────────────────────────────────────────────────
    //
    // 这三个字段都是「文本 patch」—— setSettings 的 patch 语义天然支持，
    // 所以不需要新命令，直接走 SettingsPatch。
    when (editTarget) {
        EditTarget.JvmArgs -> TextInputDialog(
            title = stringResource(R.string.settings_game_jvm_args),
            initial = state.jvmArgs,
            label = stringResource(R.string.settings_game_jvm_args),
            multiline = true,
            helperText = stringResource(R.string.settings_game_jvm_help),
            onDismiss = { editTarget = null },
            onConfirm = { v ->
                editTarget = null
                onChange(SettingsPatch.JvmArgs(v))
            },
        )

        EditTarget.GameArgs -> TextInputDialog(
            title = stringResource(R.string.settings_game_game_args),
            initial = state.gameArgs,
            label = stringResource(R.string.settings_game_game_args),
            multiline = true,
            helperText = stringResource(R.string.settings_game_game_help),
            onDismiss = { editTarget = null },
            onConfirm = { v ->
                editTarget = null
                onChange(SettingsPatch.GameArgs(v))
            },
        )

        EditTarget.JavaPath -> TextInputDialog(
            title = stringResource(R.string.settings_game_java_path),
            initial = state.javaPath,
            label = stringResource(R.string.settings_game_java_path_label),
            helperText = stringResource(R.string.settings_game_java_help),
            onDismiss = { editTarget = null },
            onConfirm = { v ->
                editTarget = null
                onChange(SettingsPatch.JavaPath(v))
            },
        )

        null -> Unit
    }
}

/** 「游戏」子页里可以就地编辑的字段。 */
private enum class EditTarget { JvmArgs, GameArgs, JavaPath }

/** 内存信息的一行（「总内存  6144 MB」）。 */
@Composable
private fun MemoryLine(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            color = MaterialTheme.colorScheme.onSecondaryContainer,
        )
    }
}

/** 设备内存探测结果（对应 `auto_detect_memory` 的返回）。 */
data class MemoryInfoUi(
    val totalMb: Int,
    val usedMb: Int,
    val availableMb: Int,
    /** 建议的 JVM 上限。 */
    val maxMb: Int,
    /** 建议的 JVM 预分配。 */
    val minMb: Int,
)
/** 内存分配模式。 */
enum class MemoryMode(val id: String, @StringRes val labelRes: Int) {
    Auto("auto", R.string.settings_game_memory_mode_auto),
    Custom("custom", R.string.settings_game_memory_mode_custom),
}

/**
 * 可选游戏目录（对应 `get_game_dir_options` 的一条）。
 *
 * @param kind `internal` / `external`
 * @param freeBytes 剩余空间（字节）
 * @param removable 是否可插拔（SD 卡）
 */
data class GameDirOptionUi(
    val kind: String,
    val label: String,
    val path: String,
    val freeBytes: Long,
    val totalBytes: Long,
    val removable: Boolean,
)

/** 字节数转人类可读（GB / MB）。 */
private fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val gb = bytes / (1024.0 * 1024.0 * 1024.0)
    if (gb >= 1.0) return String.format(java.util.Locale.US, "%.1f GB", gb)
    val mb = bytes / (1024.0 * 1024.0)
    if (mb >= 1.0) return String.format(java.util.Locale.US, "%.0f MB", mb)
    return "$bytes B"
}

/** 「存储」设置子页。 */
@Composable
fun StoragePane(
    state: SettingsUiState,
    onChange: (SettingsPatch) -> Unit,
    bridge: com.zhayi.qookix.compose.bridge.RustBridge? = null,
    /** 外部改了设置后通知宿主重拉（切换游戏目录用）。 */
    onReloadSettings: () -> Unit = {},
) {
    val api = remember(bridge) {
        bridge?.let { com.zhayi.qookix.compose.bridge.QookixApi(it) }
    }
    // 回调（非 Composable）里要用字符串资源，先取 Context。
    val context = LocalContext.current

    // 弹层状态
    var showStats by remember { mutableStateOf(false) }
    // 存解析后的统计（不是格式化文本）：弹窗按结构画，不再打印原始 JSON
    var statsData by remember { mutableStateOf<StorageStatsUi?>(null) }
    var statsLoading by remember { mutableStateOf(false) }
    var statsError by remember { mutableStateOf<String?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf<String?>(null) }

    // 选择游戏目录（B4）：SAF 选择器是**异步**的 —— `pick_game_dir` 只是
    // 发起请求，用户选完后结果写进 `<files>/game-dir-pick.json`，前端必须
    // 轮询 `take_picked_game_dir` 取回，再 `set_game_dir` 落地。
    // 以前只发 `pick_game_dir` 就当完事 → 选完目录界面毫无反应。
    var pickSeq by remember { mutableStateOf(0) }
    var dirMessage by remember { mutableStateOf<String?>(null) }

    // 游戏目录状态与可选目录。
    //
    // `get_game_dir_state` 返回实际生效的数据根、实例目录根，以及
    // Android 11+「所有文件访问」有没有授权 —— 这些光看 settings 里的
    // dataDir 是看不出来的（比如用户授权被系统撤销了）。
    //
    // `get_game_dir_options` 列出可选目录（内部存储 + 各卷的应用专属外部目录）
    // 及其剩余空间 —— 让用户知道装 SD 卡还够不够。
    var gameDirRoot by remember { mutableStateOf("") }
    var gameDirInstances by remember { mutableStateOf("") }
    var allFilesAccess by remember { mutableStateOf(false) }
    var gameDirOptions by remember { mutableStateOf<List<GameDirOptionUi>>(emptyList()) }
    /** 用户自定义的游戏根（空 = 用默认的应用私有目录）。 */
    var customRoot by remember { mutableStateOf("") }
    /**
     * 目录状态重载计数。
     *
     * ⚠️ 2026-10-28（issue #2「游戏目录选择形同虚设」）：
     * 选完目录后只调了 `onReloadSettings()`（刷设置页），但「游戏目录」这一行
     * 显示的是 `custom_root` / `gameDirRoot`，属于 `get_game_dir_state` 的数据，
     * 没人重新拉 —— 界面上还是旧值，用户以为没生效。
     * 另外从系统「所有文件访问」设置页返回时也要重拉，否则授权了仍显示未授权。
     */
    var dirReloadKey by remember { mutableStateOf(0) }

    // 从系统设置页返回（授权「所有文件访问」/ 改完目录）后刷新一次
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) dirReloadKey++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(api, pickSeq, dirReloadKey) {
        val a = api ?: return@LaunchedEffect
        a.getGameDirState { r ->
            r.onSuccess { o ->
                // ⚠️ 2026-10-29（真机实测挖到）：Rust 的 `GameDirState` 是
                // #[serde(rename_all = "camelCase")]，JSON 里是 customRoot /
                // instancesDir / allFilesAccess。这里原来读的全是 snake_case，
                // **三个字段一个都读不到** —— 于是：
                //   · 「游戏目录」副标题恒为「默认」（切完也不变）
                //   · 「实例目录」空着
                //   · 「所有文件访问」恒为未授权（用户说的「授权了硬说我没授权」就是这个）
                // 两种写法都认，避免以后哪边再改一次命名又静默失效。
                gameDirRoot = o.optString("root")
                gameDirInstances = o.optText("instancesDir")
                    ?: o.optText("instances_dir")
                    ?: ""
                allFilesAccess = o.optBoolean(
                    "allFilesAccess",
                    o.optBoolean("all_files_access", false),
                )
                customRoot = o.optText("customRoot")
                    ?: o.optText("custom_root")
                    ?: ""
            }
        }
        a.getGameDirOptions { r ->
            r.onSuccess { arr ->
                gameDirOptions = (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    GameDirOptionUi(
                        kind = o.optString("kind"),
                        label = o.optString("label"),
                        path = o.optString("path"),
                        freeBytes = o.optLong("free"),
                        totalBytes = o.optLong("total"),
                        removable = o.optBoolean("removable", false),
                    )
                }
            }
        }
    }

    LaunchedEffect(pickSeq) {
        if (pickSeq == 0 || api == null) return@LaunchedEffect
        // ⚠️ 2026-10-29（真机实测踩到）：原来是 2 分钟窗口。
        // 系统目录选择器里翻目录、找对文件夹、点「使用此文件夹」再确认，
        // 稍慢一点就超过 2 分钟 —— 轮询已经结束，选完的结果没人取，
        // 回到设置页还是「默认（应用私有目录）」，看起来就是「选了没用」。
        // 现在放宽到 10 分钟，并把间隔调到 1 秒（少一半 IPC）。
        val deadline = System.currentTimeMillis() + 10 * 60_000L
        var handled = false
        while (!handled && System.currentTimeMillis() < deadline) {
            delay(1000)
            val pickedResult = suspendCancellableCoroutine<Result<String?>> { cont ->
                api.takePickedGameDir { r -> if (cont.isActive) cont.resume(r.map { v -> v?.takeIf { it.isNotBlank() && it != "null" } }) }
            }
            val pickErr = pickedResult.exceptionOrNull()
            if (pickErr != null) { handled = true; dirMessage = context.getString(R.string.settings_game_dir_change_failed, friendlyError(context, pickErr)); continue }
            val picked = pickedResult.getOrNull()
            if (picked != null) {
                handled = true
                api.setGameDir(picked, true) { sr ->
                    sr.fold(
                        onSuccess = {
                            dirMessage = context.getString(R.string.settings_game_dir_changed)
                            onReloadSettings()
                            // 「游戏目录」那一行读的是 get_game_dir_state，必须重拉
                            dirReloadKey++
                        },
                        onFailure = { e ->
                            dirMessage = buildString {
                                append(
                                    context.getString(
                                        R.string.settings_game_dir_change_failed,
                                        friendlyError(context, e),
                                    )
                                )
                                // 没有「所有文件访问」时切外部目录必然失败，
                                // 光说「读写失败」用户不知道该干嘛
                                if (!allFilesAccess) {
                                    append("\n")
                                    append(context.getString(R.string.settings_game_dir_need_all_files))
                                }
                            }
                        },
                    )
                }
            }
        }
    }

    SettingsPane(title = stringResource(R.string.settings_storage_title)) {
        SettingsGroup(stringResource(R.string.settings_storage_location_group)) {
            SettingsRow(
                title = stringResource(R.string.settings_storage_game_dir),
                // 显示**真正自定义的根**：`state.dataDir` 是「应用私有目录」，
                // set_game_dir 写的是 `game_root`，两者不是同一个字段 ——
                // 拿 dataDir 当副标题，选完目录这行永远不变（issue #2 的「形同虚设」）。
                subtitle = customRoot.ifBlank {
                    stringResource(R.string.settings_storage_default_dir)
                },
                showDivider = false,
            ) {
                QkButton(
                    text = stringResource(R.string.settings_game_select),
                    onClick = {
                        // 发起系统目录选择器；结果由上面的轮询取回并落地
                        dirMessage = null
                        api?.pickGameDir { }
                        pickSeq++
                    },
                    tone = QkButtonTone.Text,
                    compact = true,
                )
            }
        }

        // ⚠️ 2026-10-25（真机事故）：默认目录在**应用私有空间**（/data/data/…），
        // 卸载 App 或"清除数据"会把实例、模组、**存档**一起删掉 ✗。
        // 那次一次 `adb uninstall` 就清空了 157 个模组和全部存档。
        // 所以在用默认目录时明确警示，并引导换到外部存储。
        //
        // ⚠️ 2026-11-30：原来判的是 `state.dataDir.isBlank()` ——
        // 而 Rust `get_settings` 的 `data_dir` 恒为**应用私有目录**（永不为空），
        // 这段警示从来没显示过（真正该消失的提示反而成了死代码）。
        // 改判「真正自定义的游戏根」：`get_game_dir_state` 回来了且 customRoot 为空
        // 才是真的在用私有目录；状态没回来时先不闪。
        val usingPrivateDir = gameDirRoot.isNotBlank() && customRoot.isBlank()
        if (usingPrivateDir) {
            Text(
                text = stringResource(R.string.settings_storage_default_dir_warning),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = QkSpacing.md, vertical = 6.dp),
            )
        }

        // 选择结果提示（成功/失败）
        dirMessage?.let { msg ->
            Text(
                text = msg,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = QkSpacing.md, vertical = 4.dp),
            )
        }

        if (gameDirRoot.isNotBlank()) { MinecraftImportSection(api, customRoot.ifBlank { gameDirRoot }, allFilesAccess) }
        // 实际生效的数据根 + 「所有文件访问」授权状态
        if (gameDirRoot.isNotBlank()) {
            SettingsGroup(stringResource(R.string.settings_storage_effective_group)) {
                SettingsRow(
                    title = stringResource(R.string.settings_storage_effective_root),
                    subtitle = gameDirRoot,
                ) {
                }
                SettingsRow(
                    title = stringResource(R.string.settings_storage_instances_dir),
                    subtitle = gameDirInstances.ifBlank { gameDirRoot },
                ) {
                }
                SettingsRow(
                    title = stringResource(R.string.settings_storage_all_files_access),
                    subtitle = stringResource(
                        if (allFilesAccess) {
                            R.string.settings_storage_all_files_access_granted
                        } else {
                            R.string.settings_storage_all_files_access_missing
                        }
                    ),
                    showDivider = false,
                ) {
                    // 未授权时给个直达入口 —— 原来这行什么按钮都没有，
                    // 用户只能自己去系统设置里翻（issue #2：授权了还显示未授权，
                    // 实际是授权后没有刷新，见 dirReloadKey 的 ON_RESUME 监听）
                    if (!allFilesAccess) {
                        QkButton(
                            text = stringResource(R.string.settings_storage_all_files_go),
                            onClick = { api?.requestAllFilesAccess { } },
                            tone = QkButtonTone.Text,
                            compact = true,
                        )
                    }
                }
            }
        }

        // 可选目录（内部存储 / SD 卡等）+ 剩余空间
        if (gameDirOptions.isNotEmpty()) {
            SettingsGroup(stringResource(R.string.settings_storage_options_group)) {
                gameDirOptions.forEachIndexed { idx, opt ->
                    SettingsRow(
                        title = opt.label.ifBlank { opt.path },
                        subtitle = buildString {
                            append(opt.path)
                            if (opt.freeBytes > 0L) {
                                append("\n")
                                append(
                                    context.getString(
                                        R.string.settings_storage_free_space,
                                        formatBytes(opt.freeBytes),
                                        formatBytes(opt.totalBytes),
                                    )
                                )
                            }
                            if (opt.removable) {
                                append("\n")
                                append(context.getString(R.string.settings_storage_removable))
                            }
                        },
                        showDivider = idx != gameDirOptions.lastIndex,
                    ) {
                        if (opt.path.isNotBlank() && opt.path != gameDirRoot) {
                            QkButton(
                                text = stringResource(R.string.settings_game_use),
                                onClick = {
                                    api?.setGameDir(opt.path, true) { r ->
                                        r.fold(
                                            onSuccess = {
                                                dirMessage = context.getString(R.string.settings_game_dir_changed)
                                                onReloadSettings()
                                                dirReloadKey++
                                            },
                                            onFailure = { e ->
                                                dirMessage = buildString {
                                                    append(
                                                        context.getString(
                                                            R.string.settings_game_dir_change_failed,
                                                            friendlyError(context, e),
                                                        )
                                                    )
                                                    if (!allFilesAccess) {
                                                        append("\n")
                                                        append(context.getString(R.string.settings_game_dir_need_all_files))
                                                    }
                                                }
                                            },
                                        )
                                    }
                                },
                                tone = QkButtonTone.Text,
                                compact = true,
                            )
                        }
                    }
                }
            }
        }

        SettingsGroup(stringResource(R.string.settings_storage_cleanup_group)) {
            SettingsRow(
                title = stringResource(R.string.settings_storage_shared_files),
                subtitle = stringResource(R.string.settings_storage_shared_files_desc),
            ) {
                QkButton(
                    text = stringResource(R.string.settings_storage_view),
                    onClick = {
                        showStats = true
                        statsLoading = true
                        statsError = null
                        statsData = null
                        // ⚠️ 走 refresh_storage_stats 强制重扫，别读可能过期的缓存
                        // （2026-10-13 实测：缓存生成于实例创建之前，instance_count=0）。
                        // 桥没就绪时不能只把 loading 置 true 后用 ?. 跳过 —— 弹窗会永久转圈。
                        val a = api
                        if (a == null) {
                            statsLoading = false
                            statsError = context.getString(R.string.bridge_not_ready)
                        } else a.refreshStorageStats { r ->
                            statsLoading = false
                            r.fold(
                                onSuccess = { statsData = parseStorageStats(it) },
                                onFailure = {
                                    statsError = context.getString(
                                        R.string.settings_storage_read_failed,
                                        friendlyError(context, it),
                                    )
                                },
                            )
                        }
                    },
                    tone = QkButtonTone.Text,
                    compact = true,
                )
            }

            SettingsRow(
                title = stringResource(R.string.settings_storage_cache),
                subtitle = stringResource(R.string.settings_storage_cache_desc),
                showDivider = false,
            ) {
                QkButton(
                    text = stringResource(R.string.settings_storage_clear),
                    onClick = { confirmClear = true },
                    tone = QkButtonTone.Text,
                    compact = true,
                )
            }
        }

        SettingsGroup(stringResource(R.string.settings_storage_stats_group)) {
            SettingsRow(
                title = stringResource(R.string.settings_storage_usage),
                subtitle = state.storageSummary.ifBlank {
                    stringResource(R.string.settings_storage_tap_for_details)
                },
                showDivider = false,
            ) {
                QkButton(
                    text = stringResource(R.string.settings_storage_details),
                    onClick = {
                        showStats = true
                        statsLoading = true
                        statsError = null
                        statsData = null
                        val a = api
                        if (a == null) {
                            statsLoading = false
                            statsError = context.getString(R.string.bridge_not_ready)
                        } else a.refreshStorageStats { r ->
                            statsLoading = false
                            r.fold(
                                onSuccess = { statsData = parseStorageStats(it) },
                                onFailure = {
                                    statsError = context.getString(
                                        R.string.settings_storage_read_failed,
                                        friendlyError(context, it),
                                    )
                                },
                            )
                        }
                    },
                    tone = QkButtonTone.Text,
                    compact = true,
                )
            }
        }
    }

    if (showStats) {
        StorageStatsDialog(
            stats = statsData,
            loading = statsLoading,
            error = statsError,
            onDismiss = { showStats = false },
        )
    }

    if (confirmClear) {
        ConfirmDialog(
            title = stringResource(R.string.settings_storage_clear_cache_title),
            message = stringResource(R.string.settings_storage_clear_cache_message),
            confirmText = stringResource(R.string.settings_storage_clear),
            danger = true,
            onDismiss = { confirmClear = false },
            onConfirm = {
                confirmClear = false
                api?.clearCache { r ->
                    r.fold(
                        onSuccess = {
                            toast = context.getString(R.string.settings_storage_cache_cleared)
                        },
                        onFailure = { e ->
                            toast = context.getString(
                                R.string.settings_storage_clear_failed,
                                e.message,
                            )
                        },
                    )
                }
            },
        )
    }

    // 操作结果提示（用一个轻量的对话框，避免引入 SnackbarHost 的接线）
    toast?.let { msg ->
        InfoDialog(
            title = stringResource(R.string.settings_storage_done),
            body = msg,
            onDismiss = { toast = null },
        )
    }
}

// 存储统计的展示挪到了 `StorageStatsDialog.kt`。
// 原来这里有个 `formatStorageStats`：把返回的 JSON 逐 key 拼成
// 「key: value」文本塞进通用 InfoDialog —— 嵌套的 categories/instances
// 数组直接 toString() 打印，用户看到的是一屏原始 JSON（真机截图反馈）。
// 现在按数据结构画（总数 / 分类占比条 / 实例与服务器明细）。
















