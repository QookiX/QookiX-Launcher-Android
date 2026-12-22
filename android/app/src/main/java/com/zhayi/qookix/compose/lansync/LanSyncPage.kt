package com.zhayi.qookix.compose.lansync

import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zhayi.qookix.R
import com.zhayi.qookix.compose.bridge.QookixApi
import com.zhayi.qookix.compose.bridge.RustBridge
import com.zhayi.qookix.compose.bridge.lanConnect
import com.zhayi.qookix.compose.bridge.lanDownloadInstance
import com.zhayi.qookix.compose.bridge.lanListInstances
import com.zhayi.qookix.compose.theme.QkSpacing
import com.zhayi.qookix.compose.ui.QkProgressBar
import com.zhayi.qookix.compose.ui.QkFeedback
import org.json.JSONObject

// ── UI 数据模型 ───────────────────────────────────────────────────────────

/** PC 设备信息（连接成功后显示）。 */
private data class LanDeviceInfo(val device: String, val version: String)

/** 实例列表条目。 */
private data class LanInstanceUi(
    val id: String,
    val name: String,
    val mcVersion: String,
    val loader: String,
    val sizeBytes: Long,
    val hasSaves: Boolean,
    val hasMods: Boolean,
)

/** 下载进度（来自 `lan://progress` 事件）。 */
private data class DownloadProgress(
    val phase: String,       // download / extract / done / error
    val instanceName: String,
    val bytesDone: Long,
    val bytesTotal: Long,
    val message: String?,
    /** 瞬时速度（字节/秒），由 Rust 侧平滑后推过来；0 = 还没有采样。 */
    val speedBps: Long = 0,
)

// ── 入口 ───────────────────────────────────────────────────────────────────

/**
 * 局域网同步路由（由 [com.zhayi.qookix.compose.PageHost] 的 `when(dest)` 调用）。
 *
 * 流程：扫码/手动输入 → 连接 PC → 选实例 → 同步下载 → 完成。
 * 配对参数来源：deep link（`LanSyncDeepLink.pending`）或页内扫码。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LanSyncRoute(
    bridge: RustBridge,
    bridgeReady: Boolean,
    onBack: () -> Unit,
) {
    val api = remember(bridge) { QookixApi(bridge) }

    // Deep link 参数（onNewIntent 写入，这里消费）
    val deepLinkPending by LanSyncDeepLink.pending.collectAsStateWithLifecycle()

    // ── 状态 ──────────────────────────────────────────────────────────
    var params by remember { mutableStateOf<LanSyncParams?>(null) }
    var deviceInfo by remember { mutableStateOf<LanDeviceInfo?>(null) }
    var connecting by remember { mutableStateOf(false) }
    var connectError by remember { mutableStateOf<String?>(null) }

    var instances = remember { mutableStateListOf<LanInstanceUi>() }
    var instancesLoading by remember { mutableStateOf(false) }
    var instancesError by remember { mutableStateOf<String?>(null) }
    var selectedIds by remember { mutableStateOf(setOf<String>()) }

    var downloading by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableStateOf<DownloadProgress?>(null) }
    var downloadError by remember { mutableStateOf<String?>(null) }
    /** 上次失败停在队列的第几个（UI-08：重试从这里续跑） */
    var downloadResumeAt by remember { mutableStateOf(0) }
    var downloadDoneCount by remember { mutableStateOf(0) }
    var downloadTotalCount by remember { mutableStateOf(0) }

    var showManualInput by remember { mutableStateOf(false) }
    // ⚠️ 重试必须靠计数，不能靠「把 params 置空再设回去」：
    // LaunchedEffect 的 key 用 equals 比较，同一个 data class 实例（值相等）
    // 不会重启协程 —— 原来连接失败点「重试」根本没有任何反应。
    var connectRetry by remember { mutableStateOf(0) }
    var listRetry by remember { mutableStateOf(0) }

    val context = androidx.compose.ui.platform.LocalContext.current

    // ── 消费 deep link ────────────────────────────────────────────────
    // ⚠️ 无条件接管：连着 A 时扫 B 的配对码也要消费，否则断开后 key 不变、effect 不重跑。
    LaunchedEffect(deepLinkPending) {
        val p = deepLinkPending ?: return@LaunchedEffect
        params = p; LanSyncDeepLink.pending.value = null
        deviceInfo = null; connectError = null
        instances.clear(); selectedIds = emptySet()
        connectRetry += 1
    }

    // ── 自动连接 ──────────────────────────────────────────────────────
    LaunchedEffect(params, connectRetry) {
        val p = params
        if (p != null && deviceInfo == null && !connecting && connectError == null) {
            connecting = true
            api.lanConnect(p.host, p.port, p.token) { r ->
                connecting = false
                r.onSuccess { info ->
                    deviceInfo = LanDeviceInfo(
                        info.optString("device").ifBlank { "PC" },
                        info.optString("version"),
                    )
                }
                r.onFailure { e ->
                    connectError = e.message ?: context.getString(R.string.lan_sync_connect_failed)
                }
            }
        }
    }

    // ── 连接成功后加载实例列表 ────────────────────────────────────────
    LaunchedEffect(deviceInfo, listRetry) {
        val p = params
        if (deviceInfo != null && p != null && instances.isEmpty() && !instancesLoading) {
            instancesLoading = true
            instancesError = null
            api.lanListInstances(p.host, p.port, p.token) { r ->
                instancesLoading = false
                r.onSuccess { arr ->
                    instances.clear()
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        instances.add(
                            LanInstanceUi(
                                id = obj.optString("id"),
                                name = obj.optString("name"),
                                mcVersion = obj.optString("mc_version")
                                    .ifBlank { obj.optString("mcVersion") },
                                loader = obj.optString("loader"),
                                sizeBytes = obj.optLong("size_bytes"),
                                hasSaves = obj.optBoolean("has_saves"),
                                hasMods = obj.optBoolean("has_mods"),
                            )
                        )
                    }
                }
                r.onFailure { e ->
                    instancesError = e.message ?: context.getString(R.string.lan_sync_connect_failed)
                }
            }
        }
    }

    // ── 订阅下载进度 ──────────────────────────────────────────────────
    DisposableEffect(bridge) {
        val sub = bridge.listen("lan://progress") { payload ->
            try {
                val json = JSONObject(payload)
                // 上传也走 lan://progress（带 direction=upload），别把上传失败当下载失败
                if (json.optString("direction") == "upload") return@listen
                val phase = json.optString("phase")
                downloadProgress = DownloadProgress(
                    phase = phase,
                    instanceName = json.optString("instanceName"),
                    bytesDone = json.optLong("bytesDone"),
                    bytesTotal = json.optLong("bytesTotal"),
                    message = if (json.has("message")) json.getString("message") else null,
                    speedBps = json.optLong("speedBps"),
                )
                if (phase == "error") {
                    downloading = false
                    downloadError = downloadProgress?.message
                        ?: context.getString(R.string.lan_sync_connect_failed)
                }
            } catch (_: Exception) { /* 忽略畸形事件 */ }
        }
        onDispose { bridge.unlisten(sub) }
    }

    // ── 下载队列（顺序执行）──────────────────────────────────────────
    fun startDownload() {
        val p = params ?: return
        val queue = instances.filter { it.id in selectedIds }
        if (queue.isEmpty()) return
        // UI-08：从失败处续跑。selectedIds 在失败路径上是保留的，重建出的队列一致，
        // 所以只要记住断点即可，不必把已下完的几个再下一遍。
        val start = downloadResumeAt.coerceAtMost(queue.size)
        downloading = true
        downloadError = null
        downloadDoneCount = start
        downloadTotalCount = queue.size
        downloadProgress = null

        fun downloadNext(index: Int) {
            if (index >= queue.size) {
                downloading = false
                downloadResumeAt = 0
                // 队列跑完要有明确反馈：否则界面只是静静回到实例列表，
                // 用户不知道到底同步成功没有
                QkFeedback.show(context.getString(R.string.lan_sync_all_done, queue.size))
                selectedIds = emptySet()
                return
            }
            val inst = queue[index]
            api.lanDownloadInstance(p.host, p.port, p.token, inst.id, inst.name) { r ->
                r.onSuccess {
                    downloadDoneCount = index + 1
                    downloadNext(index + 1)
                }
                r.onFailure { e ->
                    downloading = false
                    downloadResumeAt = index
                    downloadError = e.message
                        ?: context.getString(R.string.lan_sync_connect_failed)
                }
            }
        }
        downloadNext(start)
    }

    // ── UI ────────────────────────────────────────────────────────────
    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (!bridgeReady) {
            Box(Modifier.fillMaxSize(), Alignment.Center) {
                com.zhayi.qookix.compose.ui.QkLanLoadingIcon()
            }
            return@Column
        }

        when {
            // 下载中
            downloading -> {
                DownloadProgressSection(
                    progress = downloadProgress,
                    doneCount = downloadDoneCount,
                    totalCount = downloadTotalCount,
                )
            }
            // 下载出错
            downloadError != null -> {
                ErrorSection(
                    message = downloadError!!,
                    onRetry = { downloadError = null; startDownload() },
                    onBack = onBack,
                )
            }
            // 连接中
            connecting -> {
                Box(Modifier.fillMaxWidth().padding(32.dp), Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        com.zhayi.qookix.compose.ui.QkLanLoadingIcon()
                        Spacer(Modifier.height(12.dp))
                        Text(stringResource(R.string.lan_sync_connecting))
                    }
                }
            }
            // 连接出错
            connectError != null -> {
                ErrorSection(
                    message = connectError!!,
                    onRetry = {
                        connectError = null
                        deviceInfo = null
                        connectRetry += 1
                    },
                    onBack = { params = null; connectError = null },
                )
            }
            // 已连接 → 电脑上的实例（往下拉）+ 把本机实例发上去
            deviceInfo != null -> {
                val p = params
                // 横屏分栏：上下堆叠在 480dp 里会把实例列表压成 0 高，只剩标题（真机复现）
                val wide = LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }
                val list: @Composable (Modifier) -> Unit = { m ->
                    Box(modifier = m) {
                        InstanceListSection(
                            deviceInfo = deviceInfo!!,
                            instances = instances,
                            selectedIds = selectedIds,
                            onToggle = { id -> selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id },
                            instancesLoading = instancesLoading,
                            instancesError = instancesError,
                            onRetry = { instancesError = null; listRetry += 1 },
                            onDownload = { startDownload() },
                            onDisconnect = { params = null; deviceInfo = null; instances.clear(); selectedIds = emptySet(); connectError = null },
                        )
                    }
                }
                val send: @Composable (Modifier) -> Unit = { m ->
                    if (p != null) Box(modifier = m) { LanSyncUploadSection(api = api, bridge = bridge, params = p) }
                }
                if (wide) {
                    Row(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(QkSpacing.sm)) {
                        list(Modifier.weight(1f)); send(Modifier.weight(1f))
                    }
                } else {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(QkSpacing.sm)) {
                        list(Modifier.weight(1f)); send(Modifier.fillMaxWidth())
                    }
                }
            }
            // 未连接 → 扫码（「手动输入」是弹窗，见本页末尾的 Dialog）
            else -> ScannerSection(
                onScanned = { text ->
                    val uri = Uri.parse(text)
                    // ⚠️ 2026-10-28（「扫码没反应」）：原来只写 pending、靠 params == null 才消费，
                    // 之前连过一次就永远不消费。现在扫码直接接管：清旧会话、立刻连。
                    val parsed = LanSyncDeepLink.parse(uri)
                    if (parsed != null) {
                        LanSyncDeepLink.pending.value = null
                        deviceInfo = null
                        connectError = null
                        instances.clear()
                        selectedIds = emptySet()
                        params = parsed
                        connectRetry += 1
                    } else {
                        connectError = context.getString(R.string.lan_sync_bad_qr)
                    }
                },
                onSwitchToManual = { showManualInput = true },
            )
        }
        // ⚠️ 2026-11-08（横屏：键盘一弹三个输入框全被挤没）：手动输入改成弹窗，
        // 并且自己吃 IME inset —— 页内滚动区只剩约 176dp，弹窗才有足够高度。
        if (showManualInput) {
            Dialog(
                onDismissRequest = { showManualInput = false },
                properties = DialogProperties(decorFitsSystemWindows = false),
            ) {
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface) {
                    Column(
                        modifier = Modifier.fillMaxWidth().imePadding().padding(QkSpacing.lg)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        ManualInputSection(
                            onConnect = { h, p, t -> params = LanSyncParams(h, p, t); showManualInput = false },
                            onSwitchToScanner = { showManualInput = false },
                        )
                    }
                }
            }
        }
    }
}

// ── 扫码区 ───────────────────────────────────────────────────────────────

@Composable
private fun ScannerSection(
    onScanned: (String) -> Unit,
    onSwitchToManual: () -> Unit,
) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(QkSpacing.sm)) {
        // ⚠️ 2026-10-28：删掉重复的 headlineSmall「局域网同步」标题（共用顶栏已有）。
        Text(
            stringResource(R.string.lan_sync_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(com.zhayi.qookix.compose.theme.QkRadius.medium)),
        ) {
            // 无关二维码不能把 scanned 置死，否则得退出重进才能再扫
            LanSyncScanner(onScanned = onScanned, accept = { LanSyncDeepLink.parse(Uri.parse(it)) != null })
        }
        com.zhayi.qookix.compose.ui.QkButton(
            text = stringResource(R.string.lan_sync_manual_input),
            onClick = onSwitchToManual,
            tone = com.zhayi.qookix.compose.ui.QkButtonTone.Outlined,
            icon = Icons.Default.KeyboardArrowDown,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

// ── 手动输入区 ───────────────────────────────────────────────────────────

@Composable
private fun ManualInputSection(
    onConnect: (host: String, port: Int, token: String) -> Unit,
    onSwitchToScanner: () -> Unit,
) {
    var host by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("8765") }
    var token by remember { mutableStateOf("") }

    Text(
        stringResource(R.string.lan_sync_manual_input),
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold,
    )
    OutlinedTextField(
        value = host,
        onValueChange = { host = it },
        label = { Text(stringResource(R.string.lan_sync_host)) },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
    )
    OutlinedTextField(
        value = port,
        onValueChange = { port = it.filter { c -> c.isDigit() } },
        label = { Text(stringResource(R.string.lan_sync_port)) },
        // 只过滤数字不够：99999 / 0 都是"格式对但没意义"的值
        isError = port.isNotBlank() && (port.toIntOrNull() ?: 0) !in 1..65535,
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
    )
    OutlinedTextField(
        value = token,
        onValueChange = { token = it },
        label = { Text(stringResource(R.string.lan_sync_token)) },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
    )
    com.zhayi.qookix.compose.ui.QkButton(
        text = stringResource(R.string.lan_sync_connect),
        onClick = { port.toIntOrNull()?.let { onConnect(host.trim(), it, token.trim()) } },
        tone = com.zhayi.qookix.compose.ui.QkButtonTone.Filled,
        enabled = host.isNotBlank() && token.isNotBlank() && (port.toIntOrNull() ?: 0) in 1..65535,
        modifier = Modifier.fillMaxWidth(),
    )
    com.zhayi.qookix.compose.ui.QkButton(
        text = stringResource(R.string.lan_sync_scan),
        onClick = onSwitchToScanner,
        tone = com.zhayi.qookix.compose.ui.QkButtonTone.Text,
        modifier = Modifier.fillMaxWidth(),
        compact = true,
    )
}

// ── 实例列表区 ───────────────────────────────────────────────────────────

@Composable
private fun InstanceListSection(
    deviceInfo: LanDeviceInfo,
    instances: List<LanInstanceUi>,
    selectedIds: Set<String>,
    onToggle: (String) -> Unit,
    instancesLoading: Boolean,
    instancesError: String?,
    onRetry: () -> Unit,
    onDownload: () -> Unit,
    onDisconnect: () -> Unit,
) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.lan_sync_connected, deviceInfo.device),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                if (deviceInfo.version.isNotBlank()) {
                    Text(
                        "QookiX ${deviceInfo.version}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            com.zhayi.qookix.compose.ui.QkButton(
                text = stringResource(R.string.lan_sync_reconnect),
                onClick = onDisconnect,
                tone = com.zhayi.qookix.compose.ui.QkButtonTone.Text,
                icon = Icons.Default.Refresh,
                compact = true,
            )
        }

        Text(
            stringResource(R.string.lan_sync_select),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        when {
            instancesLoading -> {
                Box(Modifier.fillMaxWidth().padding(QkSpacing.xl), Alignment.Center) {
                    com.zhayi.qookix.compose.ui.QkBusy()
                }
            }
            instancesError != null -> {
                ErrorSection(message = instancesError, onRetry = onRetry, onBack = onDisconnect)
            }
            instances.isEmpty() -> {
                com.zhayi.qookix.compose.ui.QkEmpty(text = stringResource(R.string.lan_sync_no_instances))
            }
            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    verticalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                ) {
                    items(instances) { inst ->
                        InstanceCard(
                            instance = inst,
                            selected = inst.id in selectedIds,
                            onToggle = { onToggle(inst.id) },
                        )
                    }
                }
                com.zhayi.qookix.compose.ui.QkButton(
                    text = stringResource(R.string.lan_sync_download),
                    onClick = onDownload,
                    tone = com.zhayi.qookix.compose.ui.QkButtonTone.Filled,
                    icon = Icons.Default.Download,
                    enabled = selectedIds.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InstanceCard(
    instance: LanInstanceUi,
    selected: Boolean,
    onToggle: () -> Unit,
) {
    com.zhayi.qookix.compose.ui.QkCard(
        onClick = onToggle,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = if (selected)
            MaterialTheme.colorScheme.primaryContainer
        else
            MaterialTheme.colorScheme.surfaceVariant,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(QkSpacing.sm),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = selected, onCheckedChange = { onToggle() })
            Spacer(Modifier.width(QkSpacing.xs))
            Column(Modifier.weight(1f)) {
                Text(instance.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(
                    "${instance.mcVersion} · ${instance.loader}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val badges = mutableListOf<String>()
                if (instance.hasSaves) badges += stringResource(R.string.lan_sync_has_saves)
                if (instance.hasMods) badges += stringResource(R.string.lan_sync_has_mods)
                if (instance.sizeBytes > 0) badges += formatBytes(instance.sizeBytes)
                if (badges.isNotEmpty()) {
                    Text(
                        badges.joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

// ── 下载进度区 ───────────────────────────────────────────────────────────

@Composable
private fun DownloadProgressSection(
    progress: DownloadProgress?,
    doneCount: Int,
    totalCount: Int,
) {
    Text(
        if (totalCount > 1) {
            stringResource(R.string.lan_sync_progress_count, doneCount + 1, totalCount)
        } else {
            stringResource(R.string.lan_sync_downloading, progress?.instanceName ?: "")
        },
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
    )

    val phase = progress?.phase
    when (phase) {
        "download" -> {
            val total = progress.bytesTotal
            val done = progress.bytesDone
            val speed = progress.speedBps

            if (total > 0) {
                val ratio = (done.toFloat() / total).coerceIn(0f, 1f)
                QkProgressBar(progress = ratio)
                // 一行：已传 / 总量  ←→  百分比
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        "${formatBytes(done)} / ${formatBytes(total)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "${(ratio * 100).toInt()}%",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            } else {
                // PC 端没给 Content-Length（chunked 传输）—— 算不出百分比，
                // 但至少要让用户看到"在动、有多少、多快"，别只给一个无限转的条。
                QkProgressBar(progress = null)
                Text(
                    "已传输 ${formatBytes(done)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // 速度 + 剩余时间（total 未知时只显示速度）
            if (speed > 0) {
                val eta = if (total > done && total > 0) {
                    val secs = (total - done) / speed
                    " · 剩余 ${formatEta(secs)}"
                } else {
                    ""
                }
                Text(
                    "${formatBytes(speed)}/s$eta",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        "extract" -> {
            QkProgressBar(progress = null)
            Text(
                stringResource(R.string.lan_sync_extracting),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        "done" -> {
            Text(
                stringResource(R.string.lan_sync_done),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        else -> {
            QkProgressBar(progress = null)
        }
    }
}

// ── 错误区 ───────────────────────────────────────────────────────────────

@Composable
private fun ErrorSection(
    message: String,
    onRetry: () -> Unit,
    onBack: () -> Unit,
) {
    Text(
        stringResource(R.string.lan_sync_error_title),
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.error,
    )
    Text(
        message,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs)) {
        com.zhayi.qookix.compose.ui.QkButton(
            text = stringResource(R.string.common_retry),
            onClick = onRetry,
            tone = com.zhayi.qookix.compose.ui.QkButtonTone.Filled,
            modifier = Modifier.weight(1f),
        )
        com.zhayi.qookix.compose.ui.QkButton(
            text = stringResource(R.string.lan_sync_disconnect),
            onClick = onBack,
            tone = com.zhayi.qookix.compose.ui.QkButtonTone.Outlined,
            modifier = Modifier.weight(1f),
        )
    }
}

