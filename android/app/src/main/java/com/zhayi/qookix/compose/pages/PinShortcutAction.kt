package com.zhayi.qookix.compose.pages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.zhayi.qookix.R
import com.zhayi.qookix.compose.InstanceShortcutHelper
import com.zhayi.qookix.compose.theme.QkSpacing
import com.zhayi.qookix.compose.ui.QkButton
import com.zhayi.qookix.compose.ui.QkButtonTone
import com.zhayi.qookix.compose.ui.QkDialog
import com.zhayi.qookix.compose.ui.QkFeedback

/** 「固定到桌面」按钮及可选 QuickPlay 世界/服务器弹窗。 */
@Composable
internal fun PinShortcutAction(
    instanceId: String,
    displayName: String,
    subtitle: String,
) {
    var open by remember { mutableStateOf(false) }
    val context = LocalContext.current
    QkButton(
        text = stringResource(R.string.shortcut_pin),
        onClick = { open = true },
        tone = QkButtonTone.Text,
        compact = true,
    )
    if (!open) return
    val cleanName = displayName
        .substringBefore("（").substringBefore("(")
        .trim()
        .ifBlank { displayName }
    val mcVer = subtitle.split(" · ").lastOrNull().orEmpty()
    val canQuickPlay = InstanceShortcutHelper.supportsQuickPlay(mcVer)
    var worldName by remember { mutableStateOf("") }
    var serverAddr by remember { mutableStateOf("") }
    QkDialog(
        onDismissRequest = { open = false },
        title = { Text(stringResource(R.string.shortcut_pin_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(QkSpacing.xs)) {
                Text(
                    text = stringResource(
                        if (canQuickPlay) R.string.shortcut_pin_quickplay_note
                        else R.string.shortcut_pin_no_quickplay,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (canQuickPlay) {
                    OutlinedTextField(
                        value = worldName,
                        onValueChange = { worldName = it.take(80) },
                        label = { Text(stringResource(R.string.shortcut_pin_world_hint)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = serverAddr,
                        onValueChange = { serverAddr = it.take(120) },
                        label = { Text(stringResource(R.string.shortcut_pin_server_hint)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            QkButton(
                text = stringResource(R.string.dialog_confirm),
                onClick = {
                    val ok = InstanceShortcutHelper.requestPin(
                        context,
                        instanceId,
                        cleanName,
                        world = if (canQuickPlay) worldName else null,
                        server = if (canQuickPlay) serverAddr else null,
                    )
                    QkFeedback.show(
                        context.getString(
                            if (ok) R.string.shortcut_pin_requested
                            else R.string.shortcut_pin_unsupported,
                        ),
                    )
                    open = false
                },
                tone = QkButtonTone.Text,
                compact = true,
            )
        },
        dismissButton = {
            QkButton(
                text = stringResource(R.string.dialog_cancel),
                onClick = { open = false },
                tone = QkButtonTone.Text,
                compact = true,
            )
        },
    )
}

/** 日志页「上传 mclo.gs」紧凑按钮。 */
@Composable
internal fun MclogsUploadButton(
    onUpload: ((Result<String>) -> Unit) -> Unit,
) {
    var uploading by remember { mutableStateOf(false) }
    QkButton(
        text = stringResource(if (uploading) R.string.mclogs_uploading else R.string.mclogs_upload),
        onClick = {
            uploading = true
            onUpload { uploading = false }
        },
        tone = QkButtonTone.Text,
        enabled = !uploading,
        loading = uploading,
        compact = true,
    )
}

internal class MclogsUiState {
    var rawText by mutableStateOf("")
    var uploading by mutableStateOf(false)
    var url by mutableStateOf<String?>(null)
    var error by mutableStateOf<String?>(null)

    fun reset() {
        rawText = ""
        url = null
        error = null
    }

    fun trigger(uploader: ((String, (Result<String>) -> Unit) -> Unit)) {
        uploading = true
        error = null
        uploader(rawText) { res ->
            uploading = false
            res.onSuccess { url = it }.onFailure { error = it.message ?: "" }
        }
    }
}

@Composable
internal fun rememberMclogsUiState(): MclogsUiState = remember { MclogsUiState() }
