package com.zhayi.qookix.compose.pages.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.zhayi.qookix.R
import com.zhayi.qookix.compose.bridge.QookixApi
import com.zhayi.qookix.compose.theme.QkSpacing
import com.zhayi.qookix.compose.ui.QkButton
import com.zhayi.qookix.compose.ui.QkButtonTone
import com.zhayi.qookix.compose.ui.QkCard
import com.zhayi.qookix.compose.ui.QkFeedback
import org.json.JSONArray
import org.json.JSONObject

private data class JavaRuntimeItem(
    val name: String,
    val javaVersion: Int,
    val arch: String,
    val path: String,
)

/**
 * 多版本 Java 运行时管理（Java 8 / 17 / 21 / 25 下载、查看、删除与手动导入本地 .tar.xz）。
 */
@Composable
internal fun JavaRuntimesCard(api: QookixApi?) {
    val ctx = LocalContext.current
    var runtimes by remember { mutableStateOf<List<JavaRuntimeItem>>(emptyList()) }
    var supported by remember { mutableStateOf(listOf(8, 17, 21, 25)) }
    var busyVersion by remember { mutableStateOf<Int?>(null) }
    var importPath by remember { mutableStateOf("") }
    var importVersion by remember { mutableIntStateOf(21) }
    var importing by remember { mutableStateOf(false) }

    fun refresh() {
        api?.callObj("list_java_runtimes") { r ->
            r.onSuccess { obj ->
                val supArr = obj.optJSONArray("supported") ?: JSONArray()
                if (supArr.length() > 0) {
                    supported = (0 until supArr.length()).map { supArr.optInt(it) }
                }
                val listArr = obj.optJSONArray("runtimes") ?: JSONArray()
                runtimes = (0 until listArr.length()).mapNotNull { i ->
                    val o = listArr.optJSONObject(i) ?: return@mapNotNull null
                    JavaRuntimeItem(
                        name = o.optString("name"),
                        javaVersion = o.optInt("java_version", o.optInt("javaVersion", 0)),
                        arch = o.optString("arch"),
                        path = o.optString("path"),
                    )
                }.sortedBy { it.javaVersion }
            }
        }
    }

    LaunchedEffect(api) { refresh() }

    QkCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(QkSpacing.xs)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.settings_jre_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                QkButton(
                    text = stringResource(R.string.settings_jre_refresh),
                    onClick = { refresh() },
                    tone = QkButtonTone.Text,
                    compact = true,
                )
            }

            if (runtimes.isEmpty()) {
                Text(
                    text = stringResource(R.string.settings_jre_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.outline,
                )
            } else {
                runtimes.forEach { rt ->
                    SettingsRow(
                        title = rt.name,
                        subtitle = "Java ${rt.javaVersion} · ${rt.arch}",
                        showDivider = false,
                    ) {
                        QkButton(
                            text = stringResource(R.string.settings_jre_delete),
                            tone = QkButtonTone.Text,
                            compact = true,
                            onClick = {
                                api?.callObj("delete_java_runtime", JSONObject().put("name", rt.name)) { r ->
                                    r.onSuccess {
                                        QkFeedback.show(ctx.getString(R.string.settings_jre_deleted, rt.name))
                                        refresh()
                                    }.onFailure { e ->
                                        QkFeedback.showError(
                                            ctx.getString(R.string.settings_jre_delete_failed, e.message.orEmpty()),
                                        )
                                    }
                                }
                            },
                        )
                    }
                }
            }

            // 快捷下载缺失版本
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                supported.forEach { ver ->
                    val installed = runtimes.any { it.javaVersion == ver }
                    FilterChip(
                        selected = installed,
                        enabled = !installed && busyVersion == null && api != null,
                        onClick = {
                            busyVersion = ver
                            api?.callObj("install_java_runtime", JSONObject().put("version", ver)) { r ->
                                busyVersion = null
                                r.onSuccess {
                                    QkFeedback.show(ctx.getString(R.string.settings_jre_installed, ver))
                                    refresh()
                                }.onFailure { e ->
                                    QkFeedback.showError(
                                        ctx.getString(R.string.settings_jre_install_failed, ver, e.message.orEmpty()),
                                    )
                                }
                            }
                        },
                        label = {
                            Text(
                                text = when {
                                    busyVersion == ver -> stringResource(R.string.settings_jre_downloading, ver)
                                    installed -> "Java $ver ✓"
                                    else -> stringResource(R.string.settings_jre_download, ver)
                                },
                                style = MaterialTheme.typography.labelSmall,
                            )
                        },
                    )
                }
            }

            // 手动导入本地 .tar.xz JRE 包
            Text(
                text = stringResource(R.string.settings_jre_import_label),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = importPath,
                onValueChange = { importPath = it },
                placeholder = { Text("/sdcard/Download/jre17-android-arm64.tar.xz") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    supported.forEach { ver ->
                        FilterChip(
                            selected = importVersion == ver,
                            onClick = { importVersion = ver },
                            label = { Text("$ver", style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                }
                QkButton(
                    text = stringResource(
                        if (importing) R.string.settings_jre_importing else R.string.settings_jre_import_action,
                    ),
                    enabled = !importing && importPath.isNotBlank() && api != null,
                    tone = QkButtonTone.Text,
                    compact = true,
                    onClick = {
                        importing = true
                        val payload = JSONObject()
                            .put("version", importVersion)
                            .put("path", importPath.trim())
                        api?.callObj("import_java_runtime", payload) { r ->
                            importing = false
                            r.onSuccess {
                                QkFeedback.show(ctx.getString(R.string.settings_jre_installed, importVersion))
                                importPath = ""
                                refresh()
                            }.onFailure { e ->
                                QkFeedback.showError(
                                    ctx.getString(R.string.settings_jre_import_failed, e.message.orEmpty()),
                                )
                            }
                        }
                    },
                )
            }
        }
    }
}
