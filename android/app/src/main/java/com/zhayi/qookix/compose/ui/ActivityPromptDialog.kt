package com.zhayi.qookix.compose.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource

/**
 * 供 `ComposeMainActivity` 等宿主直接触发的通用 Compose 确认弹窗状态。
 *
 * 用于替代遗留的原生 `AlertDialog.Builder`（如启动时的通知权限说明、切换实例确认），
 * 让应用内所有弹窗视觉、圆角与弹簧动效保持一致。
 */
data class ActivityPrompt(
    val titleRes: Int,
    val messageRes: Int,
    val confirmRes: Int,
    val cancelRes: Int = android.R.string.cancel,
    val onConfirm: () -> Unit,
)

@Composable
fun ActivityPromptHost(
    prompt: ActivityPrompt?,
    onDismiss: () -> Unit,
) {
    if (prompt == null) return
    QkDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(prompt.titleRes)) },
        text = { Text(stringResource(prompt.messageRes)) },
        confirmButton = {
            QkButton(
                text = stringResource(prompt.confirmRes),
                onClick = {
                    onDismiss()
                    prompt.onConfirm()
                },
                tone = QkButtonTone.Filled,
            )
        },
        dismissButton = {
            QkButton(
                text = stringResource(prompt.cancelRes),
                onClick = onDismiss,
                tone = QkButtonTone.Text,
            )
        },
    )
}
