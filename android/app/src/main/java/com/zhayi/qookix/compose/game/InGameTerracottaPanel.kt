package com.zhayi.qookix.compose.game

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.zhayi.qookix.R
import com.zhayi.qookix.compose.theme.QkSpacing
import com.zhayi.qookix.compose.ui.QkButton
import com.zhayi.qookix.compose.ui.QkButtonTone
import com.zhayi.qookix.currentPlayerName
import com.zhayi.qookix.isVpnActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

private const val TUNNEL_PORT_FILE = "tunnel_port"

/**
 * Compose MD3 版游戏内联机（陶瓦）面板（替代 `TerracottaPanel.kt`）。
 * 面板打开期间每 2 秒轮询一次 `:tunnel` HTTP 状态，关闭或销毁时协程自动取消（无泄漏）。
 */
@Composable
fun InGameTerracottaPanel(
    filesDir: File,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var statusText by remember { mutableStateOf(context.getString(R.string.tc_status_idle)) }
    var roomCode by remember { mutableStateOf("") }
    var joinInput by remember { mutableStateOf("") }
    var guestAddress by remember { mutableStateOf("") }
    var hosting by remember { mutableStateOf(false) }
    var guesting by remember { mutableStateOf(false) }
    var vpnActive by remember { mutableStateOf(isVpnActive(context)) }

    fun applyResponse(body: String?) {
        vpnActive = isVpnActive(context)
        if (body.isNullOrBlank()) {
            statusText = context.getString(R.string.tc_unavailable)
            return
        }
        val json = runCatching { JSONObject(body) }.getOrNull()
        val state = json?.optString("state").orEmpty()
        val room = json?.optString("room").orEmpty()
        val url = json?.optString("url").orEmpty()
        val code = room.ifBlank { if (state.startsWith("guest")) joinInput.trim() else "" }
        hosting = state.startsWith("host")
        guesting = state.startsWith("guest")
        roomCode = code
        guestAddress = url
        statusText = when {
            state.startsWith("host-ok") -> context.getString(R.string.tc_status_hosting)
            state.startsWith("host") -> context.getString(R.string.tc_status_scanning)
            state.startsWith("guest") -> context.getString(R.string.tc_status_guesting)
            else -> context.getString(R.string.tc_status_idle)
        }
    }

    suspend fun request(path: String): String? = withContext(Dispatchers.IO) {
        val port = runCatching { File(filesDir, TUNNEL_PORT_FILE).readText().trim().toInt() }.getOrNull()
            ?: return@withContext null
        runCatching {
            val conn = (URL("http://127.0.0.1:$port$path").openConnection() as HttpURLConnection).apply {
                connectTimeout = 2000
                readTimeout = 4000
                requestMethod = "GET"
            }
            try {
                conn.inputStream.bufferedReader().use { it.readText() }
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    LaunchedEffect(filesDir) {
        while (true) {
            applyResponse(request("/state"))
            delay(2000L)
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.tc_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = QkSpacing.md, vertical = QkSpacing.sm),
        )
        HorizontalDivider(
            modifier = Modifier.padding(horizontal = QkSpacing.sm),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = QkSpacing.md, vertical = QkSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(QkSpacing.xs),
        ) {
            Text(
                text = statusText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = if (roomCode.isBlank()) stringResource(R.string.tc_code_none) else roomCode,
                style = MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.Monospace),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
            QkButton(
                text = stringResource(if (guestAddress.isNotBlank()) R.string.tc_copy_address else R.string.tc_copy),
                onClick = {
                    val value = guestAddress.ifBlank { roomCode }
                    if (value.isNotBlank()) {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("terracotta", value))
                        Toast.makeText(context, R.string.tc_copied, Toast.LENGTH_SHORT).show()
                    }
                },
                tone = QkButtonTone.Outlined,
                compact = true,
            )
            if (guestAddress.isNotBlank()) {
                SelectionContainer {
                    Text(
                        text = stringResource(R.string.tc_address_hint, guestAddress),
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(QkSpacing.xxs))
            QkButton(
                text = stringResource(
                    when {
                        hosting -> R.string.tc_stop
                        guesting -> R.string.tc_leave
                        else -> R.string.tc_start
                    },
                ),
                onClick = {
                    scope.launch {
                        val path = if (hosting || guesting) "/waiting"
                        else "/autohost?player=" + Uri.encode(currentPlayerName(context))
                        applyResponse(request(path))
                    }
                },
                tone = QkButtonTone.Filled,
                compact = true,
                modifier = Modifier.fillMaxWidth(),
            )
            HorizontalDivider(
                modifier = Modifier.padding(vertical = QkSpacing.xs),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
            )
            OutlinedTextField(
                value = joinInput,
                onValueChange = { joinInput = it },
                label = { Text(stringResource(R.string.tc_join_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            QkButton(
                text = stringResource(R.string.tc_join),
                onClick = {
                    val room = joinInput.trim()
                    if (room.isEmpty()) {
                        Toast.makeText(context, R.string.tc_room_required, Toast.LENGTH_SHORT).show()
                        return@QkButton
                    }
                    statusText = context.getString(R.string.tc_joining)
                    scope.launch {
                        val path = "/guest?room=" + Uri.encode(room) +
                            "&player=" + Uri.encode(currentPlayerName(context))
                        val body = request(path)
                        val ok = body != null && runCatching { JSONObject(body).optBoolean("ok") }.getOrDefault(false)
                        Toast.makeText(
                            context,
                            if (ok) R.string.tc_joined else R.string.tc_join_failed,
                            Toast.LENGTH_SHORT,
                        ).show()
                        applyResponse(request("/state"))
                    }
                },
                tone = QkButtonTone.Tonal,
                compact = true,
            )
            Text(
                text = stringResource(if (vpnActive) R.string.tc_vpn_hint else R.string.tc_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        HorizontalDivider(
            modifier = Modifier.padding(horizontal = QkSpacing.sm),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
        )
        Box(modifier = Modifier.padding(horizontal = QkSpacing.md, vertical = QkSpacing.sm)) {
            QkButton(
                text = stringResource(R.string.perf_close),
                onClick = onClose,
                tone = QkButtonTone.Outlined,
                compact = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
