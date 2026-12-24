package com.zhayi.qookix.compose.pages

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GridView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import com.zhayi.qookix.R
import com.zhayi.qookix.compose.theme.QkSpacing
import com.zhayi.qookix.compose.ui.QkButton
import com.zhayi.qookix.compose.ui.QkButtonTone
import com.zhayi.qookix.compose.ui.QkEmpty

/**
 * 实例列表「没有内容」时的两种含义，必须分开说：
 *
 * - **读失败**（[error] 非空）：权限没开、`instance.json` 全坏、目录不在 ——
 *   这时说「还没有任何实例」等于告诉用户「你的数据没了」。
 *   0.2.0 上真实发生过：升级后实例列表空空如也，实际文件都在外部存储里。
 * - **真的是空的**：新用户，引导他去创建。
 *
 * 抽成独立文件也是为了让 `InstancesPage` 不再变大（它已在体量棘轮名单里）。
 */
@Composable
fun InstancesEmptyState(
    error: String?,
    onRetry: (() -> Unit)?,
    modifier: Modifier = Modifier,
    onCreate: (() -> Unit)? = null,
    onImportExternal: (() -> Unit)? = null,
) {
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (error != null) {
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = QkSpacing.xl),
                )
                Spacer(Modifier.height(QkSpacing.sm))
                QkButton(
                    text = stringResource(R.string.first_run_retry),
                    onClick = { onRetry?.invoke() },
                    tone = QkButtonTone.Text,
                    compact = true,
                )
            } else {
                QkEmpty(
                    text = stringResource(R.string.instances_empty),
                    hint = stringResource(R.string.instances_empty_hint),
                    icon = Icons.Filled.GridView,
                    actionText = if (onCreate != null) stringResource(R.string.instances_new) else null,
                    onAction = onCreate,
                )
                if (onImportExternal != null) {
                    Spacer(Modifier.height(QkSpacing.xs))
                    QkButton(
                        text = stringResource(R.string.settings_mc_import_group),
                        onClick = onImportExternal,
                        tone = QkButtonTone.Text,
                        compact = true,
                    )
                }
            }
        }
    }
}
