package com.zhayi.qookix.compose.pages

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.zhayi.qookix.R
import com.zhayi.qookix.compose.bridge.QookixApi
import com.zhayi.qookix.compose.bridge.RustBridge
import com.zhayi.qookix.compose.bridge.cloudSyncDelete
import com.zhayi.qookix.compose.bridge.cloudSyncDisconnect
import com.zhayi.qookix.compose.bridge.cloudSyncInitRepo
import com.zhayi.qookix.compose.bridge.cloudSyncListAll
import com.zhayi.qookix.compose.bridge.cloudSyncPollAuth
import com.zhayi.qookix.compose.bridge.cloudSyncRestore
import com.zhayi.qookix.compose.bridge.cloudSyncSetAutoSync
import com.zhayi.qookix.compose.bridge.cloudSyncSetKeepPerWorld
import com.zhayi.qookix.compose.bridge.cloudSyncSetToken
import com.zhayi.qookix.compose.bridge.cloudSyncStartAuth
import com.zhayi.qookix.compose.bridge.cloudSyncStatus
import com.zhayi.qookix.compose.bridge.cloudSyncUpload
import com.zhayi.qookix.compose.bridge.cloudSyncWorldInfo
import com.zhayi.qookix.compose.pages.settings.ConfirmDialog
import com.zhayi.qookix.compose.theme.QkSpacing
import com.zhayi.qookix.compose.ui.QkBusy
import com.zhayi.qookix.compose.ui.QkButton
import com.zhayi.qookix.compose.ui.QkButtonTone
import com.zhayi.qookix.compose.ui.QkCard
import com.zhayi.qookix.compose.ui.QkDialog
import com.zhayi.qookix.compose.ui.QkEmpty
import com.zhayi.qookix.compose.ui.QkFeedback
import com.zhayi.qookix.compose.ui.QkProgressBar
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class CloudSyncPhase { Loading, Connect, Authing, Ready }

private data class CloudSnapshotUi(
    val releaseId: Long,
    val tag: String,
    val worldId: String,
    val worldName: String,
    val instanceName: String,
    val gameVersion: String,
    val createdAtUnix: Long,
    val assetSize: Long,
    val partCount: Int,
)

private fun parseSnapshots(arr: JSONArray?): List<CloudSnapshotUi> = buildList {
    if (arr == null) return@buildList
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        add(
            CloudSnapshotUi(
                releaseId = o.optLong("releaseId", 0L),
                tag = o.optString("tag"),
                worldId = o.optString("worldId"),
                worldName = o.optString("worldName").ifBlank { "未知世界" },
                instanceName = o.optString("instanceName"),
                gameVersion = o.optString("gameVersion"),
                createdAtUnix = o.optLong("createdAtUnix", 0L),
                assetSize = o.optLong("assetSize", 0L),
                partCount = o.optInt("partCount", 1),
            )
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CloudSyncDialog(
    api: QookixApi,
    bridge: RustBridge,
    instanceId: String,
    instanceName: String,
    world: String,
    gameVersion: String,
    onOpenUrl: (String) -> Unit,
    onCopyText: (String) -> Unit,
    onRestored: () -> Unit,
    onDismiss: () -> Unit,
) {
    val browseMode = world.isBlank()
    var phase by remember { mutableStateOf(CloudSyncPhase.Loading) }
    var account by remember { mutableStateOf("") }
    var repoName by remember { mutableStateOf("") }
    var keepPerWorld by remember { mutableIntStateOf(5) }
    var autoSync by remember { mutableStateOf(false) }
    var snapshots by remember { mutableStateOf<List<CloudSnapshotUi>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }

    // 授权状态
    var deviceCode by remember { mutableStateOf("") }
    var userCode by remember { mutableStateOf("") }
    var verificationUri by remember { mutableStateOf("https://github.com/login/device") }
    var pollIntervalSec by remember { mutableIntStateOf(5) }
    var authExpiresLeft by remember { mutableIntStateOf(0) }
    var startingAuth by remember { mutableStateOf(false) }
    var showAuthWebView by remember { mutableStateOf(false) }

    // 细粒度令牌连接（只授权单个仓库）
    var showTokenInput by remember { mutableStateOf(false) }
    var patToken by remember { mutableStateOf("") }
    var connectingPat by remember { mutableStateOf(false) }
    val contentScroll = rememberScrollState()

    // 展开令牌输入后自动滚到底：横屏弹窗限高，输入框默认在可视区外。
    LaunchedEffect(showTokenInput) {
        if (showTokenInput) {
            delay(120)
            contentScroll.animateScrollTo(contentScroll.maxValue)
        }
    }

    // 上传/恢复任务进度
    var busyLabel by remember { mutableStateOf<String?>(null) }
    var progressFraction by remember { mutableStateOf<Float?>(null) }

    // 二次确认状态
    var confirmDisconnect by remember { mutableStateOf(false) }
    var pendingRestore by remember { mutableStateOf<CloudSnapshotUi?>(null) }
    var restoreTargetName by remember(world) { mutableStateOf(world) }
    var pendingDelete by remember { mutableStateOf<CloudSnapshotUi?>(null) }

    DisposableEffect(bridge) {
        val sub = bridge.listen("cloud_sync://progress") { payload ->
            runCatching {
                val o = JSONObject(payload)
                val msg = o.optString("msg")
                if (msg.isNotBlank()) busyLabel = msg
                val sent = o.optLong("sent", 0L)
                val total = o.optLong("total", 0L)
                progressFraction = if (total > 0L) (sent.toFloat() / total).coerceIn(0f, 1f) else null
            }
        }
        onDispose { bridge.unlisten(sub) }
    }

    fun loadCloudData() {
        phase = CloudSyncPhase.Loading
        error = null
        if (browseMode) {
            api.cloudSyncListAll { r ->
                phase = CloudSyncPhase.Ready
                r.fold(
                    onSuccess = { o -> snapshots = parseSnapshots(o.optJSONArray("snapshots")) },
                    onFailure = { e -> error = e.message ?: "读取云端快照失败" },
                )
            }
        } else {
            api.cloudSyncWorldInfo(instanceId, world) { r ->
                phase = CloudSyncPhase.Ready
                r.fold(
                    onSuccess = { o ->
                        autoSync = o.optBoolean("autoSync", false)
                        snapshots = parseSnapshots(o.optJSONArray("snapshots"))
                    },
                    onFailure = { e -> error = e.message ?: "读取世界云同步信息失败" },
                )
            }
        }
    }

    fun ensureRepoAndLoad() {
        phase = CloudSyncPhase.Loading
        error = null
        api.cloudSyncInitRepo { r ->
            r.fold(
                onSuccess = { o ->
                    repoName = o.optString("repoName", "Qookix-Saves")
                    loadCloudData()
                },
                onFailure = { e ->
                    phase = CloudSyncPhase.Connect
                    error = e.message ?: "初始化 GitHub 私有仓库失败"
                },
            )
        }
    }

    fun refreshStatus() {
        phase = CloudSyncPhase.Loading
        error = null
        api.cloudSyncStatus { r ->
            r.fold(
                onSuccess = { o ->
                    val connected = o.optBoolean("connected", false)
                    account = o.optString("account")
                    repoName = o.optString("repoName")
                    keepPerWorld = o.optInt("keepPerWorld", 5)
                    if (!connected) {
                        phase = CloudSyncPhase.Connect
                    } else if (repoName.isBlank()) {
                        ensureRepoAndLoad()
                    } else {
                        loadCloudData()
                    }
                },
                onFailure = { e ->
                    phase = CloudSyncPhase.Connect
                    error = e.message ?: "读取云同步状态失败"
                },
            )
        }
    }

    LaunchedEffect(instanceId, world) {
        refreshStatus()
    }

    // Device Flow 自动轮询
    LaunchedEffect(phase, deviceCode) {
        if (phase != CloudSyncPhase.Authing || deviceCode.isBlank()) return@LaunchedEffect
        var waitSec = pollIntervalSec.coerceAtLeast(5)
        while (phase == CloudSyncPhase.Authing && authExpiresLeft > 0) {
            delay(waitSec * 1000L)
            authExpiresLeft = (authExpiresLeft - waitSec).coerceAtLeast(0)
            var done = false
            var shouldSlowDown = false
            var pollErr: String? = null
            var finished = false
            api.cloudSyncPollAuth(deviceCode) { r ->
                r.fold(
                    onSuccess = { o ->
                        when (o.optString("status")) {
                            "ok" -> {
                                account = o.optString("account")
                                done = true
                            }
                            else -> shouldSlowDown = o.optBoolean("slowDown", false)
                        }
                    },
                    onFailure = { e -> pollErr = e.message ?: "授权失败" },
                )
                finished = true
            }
            while (!finished) {
                delay(100)
            }
            if (done) {
                showAuthWebView = false
                QkFeedback.show("已连接 GitHub：$account")
                ensureRepoAndLoad()
                break
            }
            if (pollErr != null) {
                showAuthWebView = false
                error = pollErr
                phase = CloudSyncPhase.Connect
                break
            }
            if (shouldSlowDown) waitSec += 5
        }
        if (phase == CloudSyncPhase.Authing && authExpiresLeft <= 0) {
            showAuthWebView = false
            error = "授权码已过期，请重新获取"
            phase = CloudSyncPhase.Connect
        }
    }

    if (showAuthWebView && phase == CloudSyncPhase.Authing && userCode.isNotBlank()) {
        GitHubDeviceAuthWebViewDialog(
            url = verificationUri,
            userCode = userCode,
            onCopyAndOpenExternal = {
                showAuthWebView = false
                onCopyText(userCode)
                onOpenUrl(verificationUri)
                QkFeedback.show("已复制授权码：$userCode")
            },
            onDismiss = { showAuthWebView = false },
        )
    }

    if (confirmDisconnect) {
        ConfirmDialog(
            title = "断开 GitHub 连接",
            message = "只清除本地授权令牌，云端私有仓库 $repoName 中的存档不会被删除。",
            confirmText = "断开",
            danger = true,
            icon = { com.zhayi.qookix.compose.ui.QkDisconnectIcon() },
            onDismiss = { confirmDisconnect = false },
            onConfirm = {
                confirmDisconnect = false
                api.cloudSyncDisconnect {
                    account = ""
                    repoName = ""
                    snapshots = emptyList()
                    phase = CloudSyncPhase.Connect
                    QkFeedback.show("已断开 GitHub 云同步")
                }
            },
        )
    }

    pendingRestore?.let { snap ->
        ConfirmDialog(
            title = "恢复云端存档",
            message = "将从云端恢复「${snap.worldName}」。如果本地已有同名世界目录，恢复前会自动备份为带时间戳的备份目录。",
            confirmText = "开始恢复",
            danger = false,
            onDismiss = { pendingRestore = null },
            onConfirm = {
                val targetWorld = (if (browseMode) restoreTargetName else world).trim()
                if (targetWorld.isBlank()) {
                    QkFeedback.showError("请输入恢复后的世界目录名")
                    return@ConfirmDialog
                }
                pendingRestore = null
                busyLabel = "正在准备下载云存档…"
                progressFraction = null
                api.cloudSyncRestore(instanceId, targetWorld, snap.releaseId, snap.worldId) { r ->
                    busyLabel = null
                    progressFraction = null
                    r.fold(
                        onSuccess = { o ->
                            val backup = o.optString("backup")
                            QkFeedback.show(
                                if (backup.isNotBlank()) "已恢复（旧世界已备份至 $backup）"
                                else "已恢复世界「$targetWorld」"
                            )
                            onRestored()
                            loadCloudData()
                        },
                        onFailure = { e -> QkFeedback.showError(e.message ?: "恢复失败") },
                    )
                }
            },
        )
    }

    pendingDelete?.let { snap ->
        ConfirmDialog(
            title = "删除云端快照",
            message = "确定删除该云端快照（${fmtBytes(snap.assetSize)}）？删除后无法恢复。",
            confirmText = "删除", danger = true, icon = { com.zhayi.qookix.compose.ui.QkDeleteCloudIcon() },
            onDismiss = { pendingDelete = null },
            onConfirm = {
                pendingDelete = null
                busyLabel = "正在删除云端快照…"
                api.cloudSyncDelete(snap.releaseId, snap.tag) { r ->
                    busyLabel = null
                    r.fold(
                        onSuccess = {
                            QkFeedback.show("已删除快照")
                            loadCloudData()
                        },
                        onFailure = { e -> QkFeedback.showError(e.message ?: "删除失败") },
                    )
                }
            },
        )
    }

    QkDialog(
        onDismissRequest = { if (busyLabel == null) onDismiss() },
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(QkSpacing.xxs)) {
                Text(if (browseMode) "从云端恢复存档" else "云同步 · $world")
                if (account.isNotBlank() && repoName.isNotBlank()) {
                    Text(
                        text = "$account / $repoName (私有仓库)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(contentScroll),
                verticalArrangement = Arrangement.spacedBy(QkSpacing.sm),
            ) {
                error?.let { err ->
                    QkCard(
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.errorContainer,
                        contentPadding = PaddingValues(QkSpacing.sm),
                    ) {
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }

                busyLabel?.let { label ->
                    QkCard(
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentPadding = PaddingValues(QkSpacing.sm),
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        Spacer(Modifier.height(QkSpacing.xs))
                        QkProgressBar(progress = progressFraction, modifier = Modifier.fillMaxWidth())
                    }
                }

                when (phase) {
                    CloudSyncPhase.Loading -> QkBusy(
                        label = "正在连接 GitHub 云同步…",
                        modifier = Modifier.fillMaxWidth().padding(vertical = QkSpacing.lg),
                    )

                    CloudSyncPhase.Connect -> {
                        Text(
                            text = "存档将压缩后上传到你自己 GitHub 账号下的私有仓库（Qookix-Saves），与桌面端互通。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        // 权限范围必须写清楚：OAuth App 的 repo scope 覆盖所有私有仓库，
                        // 用户有权在授权前就知道这一点，或改用只授权单个仓库的细粒度令牌。
                        QkCard(
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            contentPadding = PaddingValues(QkSpacing.sm),
                        ) {
                            Text(
                                text = "一键授权会获得你 GitHub 账号下「所有私有仓库」的读写权限（OAuth 的 repo scope），不只是存档仓库。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (startingAuth) {
                            QkBusy(
                                label = "正在向 GitHub 申请授权码…",
                                modifier = Modifier.fillMaxWidth().padding(vertical = QkSpacing.sm),
                            )
                        }
                        QkButton(
                            text = if (startingAuth) "正在请求 GitHub…" else "连接 GitHub 账号（一键）",
                            enabled = !startingAuth && !connectingPat,
                            onClick = {
                                error = null
                                startingAuth = true
                                api.cloudSyncStartAuth { r ->
                                    startingAuth = false
                                    r.fold(
                                        onSuccess = { o ->
                                            deviceCode = o.optString("deviceCode")
                                            userCode = o.optString("userCode")
                                            verificationUri = o.optString("verificationUri", "https://github.com/login/device")
                                            pollIntervalSec = o.optInt("interval", 5)
                                            authExpiresLeft = o.optInt("expiresIn", 900)
                                            phase = CloudSyncPhase.Authing
                                        },
                                        onFailure = { e -> error = e.message ?: "启动授权失败" },
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )

                        QkButton(
                            text = if (showTokenInput) "收起细粒度令牌" else "改用细粒度令牌（只授权一个仓库）",
                            onClick = { showTokenInput = !showTokenInput },
                            tone = QkButtonTone.Text,
                            enabled = !startingAuth && !connectingPat,
                            compact = true,
                        )
                        if (showTokenInput) {
                            Text(
                                text = "在 GitHub → Settings → Developer settings → Personal access tokens → " +
                                    "Fine-grained tokens 新建令牌：Repository access 只选云存档仓库，" +
                                    "Permissions 只给 Contents: Read and write，然后粘贴到这里。\n" +
                                    "建议先在 GitHub 上手动创建一个名为 Qookix-Saves 的私有仓库——" +
                                    "细粒度令牌默认没有建仓权限。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedTextField(
                                value = patToken,
                                onValueChange = { patToken = it },
                                singleLine = true,
                                label = { Text("Personal access token") },
                                placeholder = { Text("github_pat_… 或 ghp_…") },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            if (connectingPat) {
                                QkBusy(
                                    label = "正在校验令牌…",
                                    modifier = Modifier.fillMaxWidth().padding(vertical = QkSpacing.sm),
                                )
                            }
                            QkButton(
                                text = "用令牌连接",
                                enabled = !connectingPat && patToken.isNotBlank(),
                                onClick = {
                                    error = null
                                    connectingPat = true
                                    api.cloudSyncSetToken(patToken.trim()) { r ->
                                        connectingPat = false
                                        r.fold(
                                            onSuccess = { o ->
                                                patToken = ""
                                                showTokenInput = false
                                                account = o.optString("account")
                                                QkFeedback.show("已连接 GitHub：$account")
                                                ensureRepoAndLoad()
                                            },
                                            onFailure = { e -> error = e.message ?: "令牌校验失败" },
                                        )
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }

                    CloudSyncPhase.Authing -> {
                        Text(
                            text = "推荐使用内置授权页自动填入 8 位授权码，无需手动逐格输入；也可切换系统浏览器。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        QkCard(
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            contentPadding = PaddingValues(QkSpacing.md),
                        ) {
                            Text(
                                text = userCode,
                                style = MaterialTheme.typography.headlineMedium.copy(
                                    fontFamily = FontFamily.Monospace,
                                    letterSpacing = 4.sp,
                                ),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.height(QkSpacing.xs))
                            Text(
                                text = "正在等待网页端确认…",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        QkButton(
                            text = "在应用内打开并自动填码",
                            onClick = {
                                onCopyText(userCode)
                                showAuthWebView = true
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(QkSpacing.sm)) {
                            QkButton(
                                text = "复制并打开浏览器",
                                onClick = {
                                    onCopyText(userCode)
                                    onOpenUrl(verificationUri)
                                    QkFeedback.show("已复制授权码：$userCode")
                                },
                                tone = QkButtonTone.Outlined,
                                modifier = Modifier.weight(1f),
                            )
                            QkButton(
                                text = "取消",
                                onClick = {
                                    showAuthWebView = false
                                    deviceCode = ""
                                    phase = CloudSyncPhase.Connect
                                },
                                tone = QkButtonTone.Outlined,
                            )
                        }
                    }

                    CloudSyncPhase.Ready -> {
                        if (!browseMode) {
                            QkCard(
                                modifier = Modifier.fillMaxWidth(),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                contentPadding = PaddingValues(QkSpacing.sm),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "标记为自动同步世界",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                        )
                                        Text(
                                            text = "用于与桌面端同步该世界的自动备份标记",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Switch(
                                        checked = autoSync,
                                        enabled = busyLabel == null,
                                        onCheckedChange = { checked ->
                                            autoSync = checked
                                            api.cloudSyncSetAutoSync(instanceId, world, checked)
                                        },
                                    )
                                }
                                HorizontalDivider(modifier = Modifier.padding(vertical = QkSpacing.xs))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = "每世界保留快照数",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs)) {
                                        listOf(3, 5, 10).forEach { count ->
                                            FilterChip(
                                                selected = keepPerWorld == count,
                                                onClick = {
                                                    keepPerWorld = count
                                                    api.cloudSyncSetKeepPerWorld(count)
                                                },
                                                label = { Text("$count") },
                                            )
                                        }
                                    }
                                }
                            }
                            QkButton(
                                text = "立即上传当前存档快照",
                                onClick = {
                                    busyLabel = "正在准备打包世界存档…"
                                    progressFraction = null
                                    api.cloudSyncUpload(
                                        instanceId = instanceId,
                                        instanceName = instanceName,
                                        world = world,
                                        worldName = world,
                                        gameVersion = gameVersion,
                                    ) { r ->
                                        busyLabel = null
                                        progressFraction = null
                                        r.fold(
                                            onSuccess = {
                                                QkFeedback.show("云存档上传完成")
                                                loadCloudData()
                                            },
                                            onFailure = { e -> QkFeedback.showError(e.message ?: "上传失败") },
                                        )
                                    }
                                },
                                enabled = busyLabel == null,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            OutlinedTextField(
                                value = restoreTargetName,
                                onValueChange = { restoreTargetName = it },
                                label = { Text("恢复到此世界目录名") },
                                placeholder = { Text("不填则默认使用云端世界名") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        if (snapshots.isEmpty()) {
                            QkEmpty(
                                text = "暂无云端快照",
                                hint = if (browseMode) "在任意端上传世界后即可在此查看和恢复" else "点击上方按钮上传第一份快照",
                            )
                        } else {
                            val fmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }
                            snapshots.forEach { snap ->
                                QkCard(
                                    modifier = Modifier.fillMaxWidth(),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    contentPadding = PaddingValues(QkSpacing.sm),
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(QkSpacing.xxs)) {
                                        Text(
                                            text = if (browseMode) "${snap.worldName} · ${snap.instanceName.ifBlank { "未知实例" }}" else snap.worldName,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        val timeText = if (snap.createdAtUnix > 0L) fmt.format(Date(snap.createdAtUnix * 1000L)) else "时间未知"
                                        val ver = snap.gameVersion.ifBlank { "未知版本" }
                                        Text(
                                            text = "$timeText · MC $ver · ${fmtBytes(snap.assetSize)}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs)) {
                                            QkButton(
                                                text = "恢复",
                                                onClick = {
                                                    if (browseMode && restoreTargetName.isBlank()) {
                                                        restoreTargetName = snap.worldName
                                                    }
                                                    pendingRestore = snap
                                                },
                                                tone = QkButtonTone.Tonal,
                                                enabled = busyLabel == null,
                                                compact = true,
                                            )
                                            QkButton(
                                                text = "删除",
                                                onClick = { pendingDelete = snap },
                                                tone = QkButtonTone.Danger,
                                                enabled = busyLabel == null,
                                                compact = true,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(QkSpacing.xs),
            ) {
                if (phase == CloudSyncPhase.Ready) {
                    QkButton(
                        text = "刷新",
                        onClick = { loadCloudData() },
                        tone = QkButtonTone.Text,
                        enabled = busyLabel == null,
                        compact = true,
                    )
                    QkButton(
                        text = "断开连接",
                        onClick = { confirmDisconnect = true },
                        tone = QkButtonTone.Text,
                        enabled = busyLabel == null,
                        compact = true,
                    )
                }
                QkButton(
                    text = stringResource(R.string.instance_detail_close),
                    onClick = onDismiss,
                    tone = QkButtonTone.Text,
                    enabled = busyLabel == null,
                    compact = true,
                )
            }
        },
    )
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun GitHubDeviceAuthWebViewDialog(
    url: String,
    userCode: String,
    onCopyAndOpenExternal: () -> Unit,
    onDismiss: () -> Unit,
) {
    var pageProgress by remember { mutableIntStateOf(0) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.destroy()
            webViewRef = null
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .imePadding(),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = QkSpacing.md, vertical = QkSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "GitHub 设备授权",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "授权码：$userCode（页面加载后自动填入）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs)) {
                        QkButton(
                            text = "填码",
                            onClick = {
                                webViewRef?.let { injectGitHubDeviceCode(it, userCode) }
                            },
                            tone = QkButtonTone.Tonal,
                            compact = true,
                        )
                        QkButton(
                            text = "浏览器",
                            onClick = onCopyAndOpenExternal,
                            tone = QkButtonTone.Outlined,
                            compact = true,
                        )
                        QkButton(
                            text = "关闭",
                            onClick = onDismiss,
                            tone = QkButtonTone.Text,
                            compact = true,
                        )
                    }
                }
                if (pageProgress in 1..99) {
                    QkProgressBar(
                        progress = pageProgress / 100f,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    HorizontalDivider()
                }
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            WebView(ctx).apply {
                                val wv = this
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.useWideViewPort = true
                                settings.loadWithOverviewMode = true
                                CookieManager.getInstance().apply {
                                    setAcceptCookie(true)
                                    setAcceptThirdPartyCookies(wv, true)
                                }
                                webChromeClient = object : WebChromeClient() {
                                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                        pageProgress = newProgress
                                    }
                                }
                                webViewClient = object : WebViewClient() {
                                    override fun onPageFinished(view: WebView?, finishedUrl: String?) {
                                        super.onPageFinished(view, finishedUrl)
                                        if (view != null && finishedUrl?.contains("github.com") == true) {
                                            view.postDelayed({ injectGitHubDeviceCode(view, userCode) }, 350)
                                        }
                                    }
                                }
                                webViewRef = this
                                loadUrl(url)
                            }
                        },
                    )
                }
            }
        }
    }
}

private fun injectGitHubDeviceCode(webView: WebView, rawCode: String) {
    val clean = rawCode.filter { it.isLetterOrDigit() }.uppercase()
    if (clean.length != 8) return
    val formatted = "${clean.substring(0, 4)}-${clean.substring(4, 8)}"
    val js = """
        (function() {
          var clean = '$clean';
          var formatted = '$formatted';
          var setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set;
          var boxes = Array.from(document.querySelectorAll('input[id^="user-code-"], input[name="user_code[]"], input[maxlength="1"]'))
            .filter(function(el) { return el.offsetParent !== null && !el.disabled; });
          if (boxes.length === 8) {
            for (var i = 0; i < 8; i++) {
              var el = boxes[i];
              el.focus();
              if (setter) setter.call(el, clean[i]); else el.value = clean[i];
              el.dispatchEvent(new Event('input', { bubbles: true }));
              el.dispatchEvent(new Event('change', { bubbles: true }));
            }
            return 'filled-8';
          }
          var single = document.querySelector('input#user_code, input[name="user_code"]');
          if (single) {
            single.focus();
            if (setter) setter.call(single, formatted); else single.value = formatted;
            single.dispatchEvent(new Event('input', { bubbles: true }));
            single.dispatchEvent(new Event('change', { bubbles: true }));
            return 'filled-1';
          }
          return 'not-found';
        })();
    """.trimIndent()
    webView.evaluateJavascript(js, null)
}
