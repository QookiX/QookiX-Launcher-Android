package com.zhayi.qookix.compose

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import com.zhayi.qookix.compose.bridge.QookixApi
import com.zhayi.qookix.compose.bridge.RustBridge
import com.zhayi.qookix.compose.bridge.checkForUpdate
import com.zhayi.qookix.compose.bridge.downloadUpdate
import com.zhayi.qookix.compose.bridge.friendlyError
import com.zhayi.qookix.compose.bridge.installUpdate
import com.zhayi.qookix.compose.bridge.optText
import com.zhayi.qookix.compose.theme.QkSpacing
import com.zhayi.qookix.compose.ui.QkButton
import com.zhayi.qookix.compose.ui.QkButtonTone
import com.zhayi.qookix.compose.ui.QkDialog
import com.zhayi.qookix.compose.ui.QkProgressBar
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject

/**
 * 冷启动自动检查更新：开关持久化在 SharedPreferences，24 小时节流，
 * 等桥就绪后延迟 4 秒再发；失败静默（用户没主动要这个结果），只在有新版本时提示一次。
 * 2026-10-29 补：原来「自动检查」开关只改内存、没人读，也没人调 check_for_update。
 */
/** 「去「关于」页」的导航请求：LauncherRoot 负责切页，SettingsRoute 负责切到关于 tab。 */
object UpdateNavRequest {
    val target = MutableStateFlow<String?>(null)
    fun goToAbout() { target.value = "about" }
    fun consume() { target.value = null }
}

private data class AutoUpdatePrompt(
    val version: String,
    val notes: String? = null,
    val downloadedPath: String? = null,
    val downloading: Boolean = false,
    val progress: Float = -1f,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val error: String? = null,
)

@Composable
fun AutoUpdateCheck(bridge: RustBridge, activity: ComposeMainActivity?) {
    val context = LocalContext.current
    val api = remember(bridge) { QookixApi(bridge) }
    var prompt by remember { mutableStateOf<AutoUpdatePrompt?>(null) }

    // 监听下载进度（与 PageHost 相同的 Rust app-update-progress 事件）
    DisposableEffect(bridge, prompt != null) {
        if (prompt == null) return@DisposableEffect onDispose {}
        val sub = bridge.listen("app-update-progress") { payload ->
            runCatching {
                val o = JSONObject(payload)
                val done = o.optLong("downloaded", 0)
                val total = o.optLong("total", 0)
                prompt = prompt?.copy(
                    downloadedBytes = done,
                    totalBytes = total,
                    progress = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else -1f,
                )
            }
        }
        onDispose { bridge.unlisten(sub) }
    }

    LaunchedEffect(Unit) {
        val act = activity ?: return@LaunchedEffect
        if (!act.autoCheckUpdatePref()) return@LaunchedEffect

        // 24 小时节流（`since` 为负说明系统时间被调过，也当成该检查）
        val since = System.currentTimeMillis() - act.lastUpdateCheckAt()
        if (since in 0 until DAY_MS) return@LaunchedEffect

        delay(4_000)
        api.checkForUpdate { r ->
            // 无论成功失败都记账：失败也等下个 24 小时，
            // 否则离线启动会每次都等 4 秒再失败一遍。
            act.markUpdateChecked()
            r.onSuccess { o ->
                if (o.optBoolean("available")) {
                    val v = o.optText("version")
                    if (!v.isNullOrBlank()) {
                        prompt = AutoUpdatePrompt(
                            version = v,
                            notes = o.optText("notes"),
                            downloadedPath = o.optText("downloadedPath") ?: o.optText("downloaded_path"),
                        )
                    }
                }
            }
        }
    }

    fun triggerInstall(path: String) {
        api.installUpdate(path) { r ->
            r.onFailure { e ->
                prompt = prompt?.copy(
                    error = context.getString(
                        R.string.about_update_install_failed,
                        friendlyError(context, e),
                    ),
                )
            }
        }
    }

    fun startDownloadAndInstall(current: AutoUpdatePrompt) {
        prompt = current.copy(
            downloading = true,
            progress = -1f,
            downloadedBytes = 0L,
            totalBytes = 0L,
            error = null,
        )
        api.downloadUpdate(current.version) { r ->
            r.fold(
                onSuccess = { path ->
                    prompt = prompt?.copy(
                        downloading = false,
                        downloadedPath = path,
                        error = null,
                    )
                    triggerInstall(path)
                },
                onFailure = { e ->
                    prompt = prompt?.copy(
                        downloading = false,
                        error = context.getString(R.string.settings_read_failed, friendlyError(context, e)),
                    )
                },
            )
        }
    }

    prompt?.let { p ->
        QkDialog(
            onDismissRequest = { if (!p.downloading) prompt = null },
            icon = { com.zhayi.qookix.compose.ui.QkUpdateIcon() },
            title = { Text(stringResource(R.string.auto_update_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(QkSpacing.sm)) {
                    Text(
                        when {
                            p.downloading -> {
                                val mb = 1024f * 1024f
                                if (p.totalBytes > 0L) {
                                    stringResource(
                                        R.string.about_update_downloading,
                                        p.downloadedBytes / mb,
                                        p.totalBytes / mb,
                                    )
                                } else {
                                    stringResource(R.string.about_update_downloading_unknown)
                                }
                            }
                            p.downloadedPath != null -> stringResource(R.string.about_update_ready, p.version)
                            else -> "新版本 ${p.version} 已发布，点击「立即更新」将直接下载并安装。"
                        },
                    )
                    if (p.downloading) {
                        QkProgressBar(
                            progress = if (p.progress >= 0f) p.progress else null,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (!p.notes.isNullOrBlank() && !p.downloading) {
                        Text(
                            text = p.notes,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .heightIn(max = 180.dp)
                                .verticalScroll(rememberScrollState()),
                        )
                    }
                    p.error?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = {
                when {
                    p.downloading -> {
                        QkButton(
                            text = "下载中…",
                            onClick = {},
                            enabled = false,
                            loading = true,
                        )
                    }
                    p.downloadedPath != null -> {
                        QkButton(
                            text = stringResource(R.string.about_update_install),
                            onClick = { triggerInstall(p.downloadedPath) },
                        )
                    }
                    else -> {
                        QkButton(
                            text = if (p.error != null) stringResource(R.string.common_retry) else "立即更新",
                            onClick = { startDownloadAndInstall(p) },
                        )
                    }
                }
            },
            dismissButton = if (p.downloading) null else {
                {
                    QkButton(
                        text = stringResource(R.string.auto_update_later),
                        onClick = { prompt = null },
                        tone = QkButtonTone.Text,
                    )
                }
            },
        )
    }
}

private const val DAY_MS = 24L * 60 * 60 * 1000
