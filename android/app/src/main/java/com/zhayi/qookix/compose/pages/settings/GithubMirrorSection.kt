package com.zhayi.qookix.compose.pages.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zhayi.qookix.R
import com.zhayi.qookix.compose.bridge.QookixApi
import com.zhayi.qookix.compose.bridge.listGithubMirrors
import com.zhayi.qookix.compose.theme.QkSpacing
import com.zhayi.qookix.compose.ui.QkButton
import com.zhayi.qookix.compose.ui.QkButtonTone

/** 自定义 GitHub 镜像数量上限（与 Rust `mirror::GITHUB_MIRRORS_MAX_CUSTOM` 对齐）。 */
private const val GITHUB_MIRROR_MAX_CUSTOM = 12

/**
 * 规范化用户输入的 GitHub 前缀镜像根地址：
 * 省略协议时补 https://，统一以 / 结尾；拒绝空白、非法主机和 github.com 本身。
 * 返回 null 表示输入不合法。
 */
internal fun normalizeGithubMirrorInput(raw: String): String? {
    val s = raw.trim()
    if (s.isEmpty() || s.length > 200 || s.any { it.isWhitespace() || it.isISOControl() }) return null
    val withScheme = when {
        s.startsWith("https://") || s.startsWith("http://") -> s
        !s.contains("://") && s.contains('.') -> "https://$s"
        else -> return null
    }
    val rest = withScheme.substringAfter("://")
    val host = rest.substringBefore('/').substringBefore(':')
    if (host.isEmpty() || !host.contains('.') || host.startsWith('.') || host.endsWith('.')) return null
    val lower = host.lowercase()
    if (lower == "github.com" || lower.endsWith(".github.com")) return null
    return withScheme.trimEnd('/') + "/"
}

/** 读取 Rust 内置 GitHub 镜像列表（只读展示用）。 */
@Composable
internal fun rememberBuiltinGithubMirrors(api: QookixApi, ready: Boolean): List<String> {
    var mirrors by remember { mutableStateOf(listOf<String>()) }
    LaunchedEffect(ready) {
        if (!ready) return@LaunchedEffect
        api.listGithubMirrors { r ->
            r.onSuccess { o ->
                val arr = o.optJSONArray("builtin")
                if (arr != null) {
                    mirrors = (0 until arr.length()).mapNotNull { i ->
                        arr.optString(i).trim().takeIf { it.isNotEmpty() }
                    }
                }
            }
        }
    }
    return mirrors
}

@Composable
internal fun GithubMirrorSection(
    customMirrors: List<String>,
    builtinMirrors: List<String>,
    onChange: (List<String>) -> Unit,
) {
    var input by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val invalidMsg = stringResource(R.string.settings_github_mirror_invalid)
    val duplicateMsg = stringResource(R.string.settings_github_mirror_duplicate)
    val limitMsg = stringResource(R.string.settings_github_mirror_limit)

    SettingsGroup(stringResource(R.string.settings_github_mirror_group)) {
        SettingsRow(
            title = stringResource(R.string.settings_github_mirror_title),
            subtitle = stringResource(R.string.settings_github_mirror_desc),
            column = true,
        ) {
            if (builtinMirrors.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.settings_github_mirror_builtin),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(QkSpacing.xs))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                ) {
                    builtinMirrors.forEach { url ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        ) {
                            Text(
                                text = url.removePrefix("https://").removePrefix("http://").trimEnd('/'),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }
            if (customMirrors.isNotEmpty()) {
                Spacer(Modifier.height(QkSpacing.sm))
                Text(
                    text = stringResource(R.string.settings_github_mirror_custom),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                customMirrors.forEachIndexed { index, url ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = url,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = {
                                onChange(customMirrors.filterIndexed { i, _ -> i != index })
                                error = null
                            },
                        ) {
                            Text(stringResource(R.string.settings_github_mirror_remove))
                        }
                    }
                }
            }
            Spacer(Modifier.height(QkSpacing.xs))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = {
                        input = it
                        error = null
                    },
                    singleLine = true,
                    isError = error != null,
                    placeholder = { Text(stringResource(R.string.settings_github_mirror_placeholder)) },
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(QkSpacing.xs))
                QkButton(
                    text = stringResource(R.string.settings_github_mirror_add),
                    onClick = {
                        val normalized = normalizeGithubMirrorInput(input)
                        error = when {
                            normalized == null -> invalidMsg
                            customMirrors.any { it.equals(normalized, ignoreCase = true) } -> duplicateMsg
                            customMirrors.size >= GITHUB_MIRROR_MAX_CUSTOM -> limitMsg
                            else -> {
                                onChange(customMirrors + normalized)
                                input = ""
                                null
                            }
                        }
                    },
                    tone = QkButtonTone.Filled,
                    compact = true,
                )
            }
            error?.let {
                Spacer(Modifier.height(QkSpacing.xs))
                Text(
                    text = it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (customMirrors.isNotEmpty()) {
                TextButton(
                    onClick = {
                        onChange(emptyList())
                        error = null
                    },
                ) {
                    Text(stringResource(R.string.settings_github_mirror_clear))
                }
            }
        }
    }
}
