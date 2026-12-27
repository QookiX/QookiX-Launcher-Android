package com.zhayi.qookix.compose.pages

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.zhayi.qookix.R
import com.zhayi.qookix.compose.bridge.optText
import com.zhayi.qookix.compose.theme.QkSpacing
import com.zhayi.qookix.compose.ui.QkButton
import com.zhayi.qookix.compose.ui.QkButtonTone
import com.zhayi.qookix.compose.ui.QkDialog
import com.zhayi.qookix.compose.ui.QkFeedback
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

private const val GITHUB_OAUTH_CLIENT_ID = "Ov23liANpccEHSzQmJs1"
private const val GITHUB_DEVICE_CODE_URL = "https://github.com/login/device/code"
private const val GITHUB_OAUTH_TOKEN_URL = "https://github.com/login/oauth/access_token"
private const val GITHUB_DEVICE_VERIFY_FALLBACK = "https://github.com/login/device"

internal data class CloudSyncGitHubCred(
    val login: String,
    val accessToken: String,
)

internal data class GitHubBindDeviceCode(
    val deviceCode: String,
    val userCode: String,
    val verificationUri: String,
    val intervalSec: Int,
    val expiresInSec: Int,
)

/**
 * 只读检查云存档已登录的 GitHub 凭据（`<filesDir>/cloud_sync/state.json`）。
 * 绝不修改或回写该文件，保证与云存档功能零冲突。
 */
internal fun readCloudSyncGitHubCred(context: Context): CloudSyncGitHubCred? {
    val file = File(context.filesDir, "cloud_sync/state.json")
    if (!file.isFile) return null
    return runCatching {
        val obj = JSONObject(file.readText(Charsets.UTF_8))
        val login = obj.optText("account").orEmpty().trim()
        val token = obj.optText("access_token").orEmpty().trim()
        val expiresAt = obj.optLong("expires_at", 0L)
        val now = System.currentTimeMillis() / 1000L
        if (login.isBlank() || token.isBlank()) return@runCatching null
        if (expiresAt > 0L && expiresAt <= now + 30L) return@runCatching null
        CloudSyncGitHubCred(login, token)
    }.getOrNull()
}

/** 扩展错误文案映射：覆盖 GitHub 绑定与布局投稿相关错误码。 */
internal fun qookixLayoutErrorText(context: Context, error: Throwable): String {
    val code = (error as? QookixServiceError)?.code ?: return qookixErrorText(context, error)
    return when (code) {
        "github_not_bound" -> context.getString(R.string.qookix_github_not_bound)
        "github_token_invalid", "github_token_malformed" -> context.getString(R.string.qookix_github_token_invalid)
        "github_bound_to_other" -> context.getString(R.string.qookix_github_bound_to_other)
        "github_unavailable" -> context.getString(R.string.qookix_github_unavailable)
        "github_bind_rate_limited" -> context.getString(R.string.qookix_rate_limited)
        "invalid_source_url", "invalid_source_type" -> context.getString(R.string.layout_market_invalid_source_url)
        else -> qookixErrorText(context, error)
    }
}

internal fun openExternalHttpUrl(context: Context, rawUrl: String) {
    val clean = rawUrl.trim()
    if (!clean.startsWith("https://", ignoreCase = true) && !clean.startsWith("http://", ignoreCase = true)) {
        return
    }
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(clean)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/** 把一次性 GitHub access_token 发给后端校验身份并绑定到当前 QookiX 账号（后端不保存 token）。 */
internal suspend fun QookixAccount.bindGitHub(githubAccessToken: String) = withSession {
    val data = authorized("/me/github/bind", JSONObject().put("github_access_token", githubAccessToken.trim()))
    val user = data.optJSONObject("user") ?: authorized("/me").optJSONObject("user")
        ?: throw QookixServiceError("invalid_response")
    applyUser(user)
}

/** 解绑当前 QookiX 账号关联的 GitHub 账号。 */
internal suspend fun QookixAccount.unbindGitHub() = withSession {
    val data = authorized("/me/github/unbind", JSONObject().put("confirm", true))
    val user = data.optJSONObject("user") ?: authorized("/me").optJSONObject("user")
        ?: throw QookixServiceError("invalid_response")
    applyUser(user)
}

private fun postGitHubForm(url: String, params: Map<String, String>): JSONObject {
    val form = params.entries.joinToString("&") { (k, v) ->
        "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
    }
    val conn = (URL(url).openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"
        connectTimeout = 12_000
        readTimeout = 15_000
        doOutput = true
        setRequestProperty("Accept", "application/json")
        setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        setRequestProperty("User-Agent", "QookiX-Launcher-Android")
    }
    return try {
        conn.outputStream.use { it.write(form.toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        JSONObject(text)
    } catch (e: IOException) {
        throw QookixServiceError("github_unavailable")
    } finally {
        conn.disconnect()
    }
}

/** 发起独立的只读 GitHub Device Flow（仅申请 `read:user`，不触碰云存档）。 */
internal suspend fun startGitHubBindDeviceFlow(): GitHubBindDeviceCode = withContext(Dispatchers.IO) {
    val obj = postGitHubForm(
        GITHUB_DEVICE_CODE_URL,
        mapOf("client_id" to GITHUB_OAUTH_CLIENT_ID, "scope" to "read:user"),
    )
    val deviceCode = obj.optText("device_code").orEmpty()
    val userCode = obj.optText("user_code").orEmpty()
    if (deviceCode.isBlank() || userCode.isBlank()) {
        throw QookixServiceError("github_unavailable")
    }
    GitHubBindDeviceCode(
        deviceCode = deviceCode,
        userCode = userCode,
        verificationUri = obj.optText("verification_uri").orEmpty().ifBlank { GITHUB_DEVICE_VERIFY_FALLBACK },
        intervalSec = obj.optInt("interval", 5).coerceAtLeast(5),
        expiresInSec = obj.optInt("expires_in", 900).coerceAtLeast(60),
    )
}

/** 轮询 GitHub Device Flow 直到用户完成授权或超时/取消。 */
internal suspend fun pollGitHubBindToken(dc: GitHubBindDeviceCode): String {
    var intervalMs = dc.intervalSec * 1000L
    val deadline = System.currentTimeMillis() + dc.expiresInSec * 1000L
    while (System.currentTimeMillis() < deadline) {
        delay(intervalMs)
        val obj = withContext(Dispatchers.IO) {
            postGitHubForm(
                GITHUB_OAUTH_TOKEN_URL,
                mapOf(
                    "client_id" to GITHUB_OAUTH_CLIENT_ID,
                    "device_code" to dc.deviceCode,
                    "grant_type" to "urn:ietf:params:oauth:grant-type:device_code",
                ),
            )
        }
        val token = obj.optText("access_token").orEmpty()
        if (token.isNotBlank()) return token
        when (obj.optText("error").orEmpty()) {
            "authorization_pending" -> continue
            "slow_down" -> {
                intervalMs += 5_000L
                continue
            }
            "expired_token", "access_denied" -> throw QookixServiceError("github_token_invalid")
            else -> throw QookixServiceError("github_unavailable")
        }
    }
    throw QookixServiceError("github_token_invalid")
}

@Composable
internal fun QookixGitHubBindRow(
    account: QookixAccount,
    profile: QookixUser,
    actions: QookixActions,
) {
    var bindDialogOpen by remember { mutableStateOf(false) }
    var confirmUnbind by remember { mutableStateOf(false) }
    val bound = profile.githubLogin.isNotBlank() && profile.githubId > 0L

    QookixSettingRow(
        R.string.qookix_github_binding,
        if (bound) stringResource(R.string.qookix_github_bound, profile.githubLogin)
        else stringResource(R.string.qookix_github_unbound),
    ) {
        if (bound) {
            QkButton(
                text = stringResource(R.string.qookix_github_unbind),
                onClick = { confirmUnbind = true },
                tone = QkButtonTone.Text,
                enabled = !actions.busy,
                compact = true,
            )
        } else {
            QkButton(
                text = stringResource(R.string.qookix_github_bind),
                onClick = { bindDialogOpen = true },
                tone = QkButtonTone.Text,
                enabled = !actions.busy,
                compact = true,
            )
        }
    }

    if (confirmUnbind) {
        QookixConfirm(R.string.qookix_github_unbind, R.string.qookix_github_unbind_confirm, { confirmUnbind = false }) {
            confirmUnbind = false
            actions.run(R.string.qookix_github_unbound_ok) { account.unbindGitHub() }
        }
    }
    if (bindDialogOpen) {
        QookixGitHubBindDialog(
            account = account,
            onBound = { bindDialogOpen = false },
            onDismiss = { bindDialogOpen = false },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QookixGitHubBindDialog(
    account: QookixAccount,
    onBound: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cloudCred = remember(context) { readCloudSyncGitHubCred(context) }

    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var deviceCode by remember { mutableStateOf<GitHubBindDeviceCode?>(null) }

    fun startDeviceFlow() {
        scope.launch {
            busy = true
            error = null
            runCatching { startGitHubBindDeviceFlow() }
                .onSuccess { deviceCode = it }
                .onFailure { error = qookixLayoutErrorText(context, it) }
            busy = false
        }
    }

    fun bindWithToken(token: String) {
        scope.launch {
            busy = true
            error = null
            runCatching { account.bindGitHub(token) }
                .onSuccess {
                    QkFeedback.show(context.getString(R.string.qookix_github_bound_ok))
                    onBound()
                }
                .onFailure { error = qookixLayoutErrorText(context, it) }
            busy = false
        }
    }

    // 如果用户没登过云存档，直接自动拉起 Device Flow，少点一次按钮
    LaunchedEffect(cloudCred) {
        if (cloudCred == null && deviceCode == null) {
            startDeviceFlow()
        }
    }

    // 有了 deviceCode 后在对话框生命周期内自动轮询，关弹窗自动取消
    LaunchedEffect(deviceCode) {
        val dc = deviceCode ?: return@LaunchedEffect
        try {
            val token = pollGitHubBindToken(dc)
            busy = true
            account.bindGitHub(token)
            QkFeedback.show(context.getString(R.string.qookix_github_bound_ok))
            onBound()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (err: Exception) {
            deviceCode = null
            error = qookixLayoutErrorText(context, err)
        } finally {
            busy = false
        }
    }

    QkDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.padding(horizontal = QkSpacing.lg),
        properties = DialogProperties(usePlatformDefaultWidth = false),
        title = { Text(stringResource(R.string.qookix_github_dialog_title)) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(QkSpacing.sm),
            ) {
                Text(
                    text = stringResource(R.string.qookix_github_dialog_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (busy || deviceCode != null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }

                val dc = deviceCode
                if (dc != null) {
                    Text(
                        text = stringResource(R.string.qookix_github_device_hint),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = QkSpacing.md, vertical = QkSpacing.sm),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                            itemVerticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = dc.userCode,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = stringResource(R.string.qookix_github_device_polling),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs)) {
                                QkButton(
                                    text = stringResource(R.string.qookix_github_device_copy),
                                    onClick = {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        cm?.setPrimaryClip(ClipData.newPlainText("GitHub code", dc.userCode))
                                        QkFeedback.show(context.getString(R.string.qookix_github_device_copied, dc.userCode))
                                    },
                                    tone = QkButtonTone.Tonal,
                                    compact = true,
                                )
                                QkButton(
                                    text = stringResource(R.string.qookix_github_device_open),
                                    onClick = { openExternalHttpUrl(context, dc.verificationUri) },
                                    tone = QkButtonTone.Filled,
                                    compact = true,
                                )
                            }
                        }
                    }
                } else {
                    if (cloudCred != null) {
                        QkButton(
                            text = stringResource(R.string.qookix_github_reuse_btn, cloudCred.login),
                            onClick = { bindWithToken(cloudCred.accessToken) },
                            tone = QkButtonTone.Filled,
                            enabled = !busy,
                            compact = true,
                        )
                    }
                    QkButton(
                        text = stringResource(R.string.qookix_github_other_btn),
                        onClick = ::startDeviceFlow,
                        tone = if (cloudCred != null) QkButtonTone.Outlined else QkButtonTone.Filled,
                        enabled = !busy,
                        compact = true,
                    )
                }
            }
        },
        confirmButton = {
            QkButton(
                text = stringResource(R.string.dialog_cancel),
                onClick = onDismiss,
                tone = QkButtonTone.Text,
                compact = true,
            )
        },
    )
}
