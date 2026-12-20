package com.zhayi.qookix.compose.pages.settings

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.zhayi.qookix.compose.bridge.QookixApi
import com.zhayi.qookix.compose.ui.QkButton
import com.zhayi.qookix.compose.ui.QkButtonTone
import com.zhayi.qookix.compose.ui.QkFeedback
import org.json.JSONObject

private data class DetectedMcVersionUi(
    val name: String,
    val versionDir: String,
    val mcVersion: String,
    val loader: String,
    val loaderVersion: String,
    val hasMods: Boolean,
    val hasSaves: Boolean,
)

/** 在「设置 → 存储」里扫描当前游戏目录下的 `.minecraft/versions/`（兼容 FCL/PCL/HMCL），支持一键导入。 */
@Composable
internal fun MinecraftImportSection(api: QookixApi?, scanRoot: String) {
    var scanning by remember { mutableStateOf(false) }
    var scanned by remember(scanRoot) { mutableStateOf(false) }
    var importingDir by remember { mutableStateOf<String?>(null) }
    var versions by remember(scanRoot) { mutableStateOf<List<DetectedMcVersionUi>>(emptyList()) }

    SettingsGroup("导入已有游戏版本") {
        SettingsRow(
            title = "扫描 .minecraft / FCL 版本",
            subtitle = scanRoot.ifBlank { "先在上方选择包含 .minecraft/versions 的游戏目录" },
            showDivider = versions.isNotEmpty(),
        ) {
            QkButton(
                text = if (scanning) "扫描中…" else "扫描",
                enabled = !scanning && api != null && scanRoot.isNotBlank(),
                onClick = {
                    val a = api ?: return@QkButton
                    scanning = true
                    a.callArr("scan_mc_versions", JSONObject().put("root", scanRoot)) { r ->
                        scanning = false
                        scanned = true
                        r.fold(
                            onSuccess = { arr ->
                                versions = (0 until arr.length()).mapNotNull { i ->
                                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                                    DetectedMcVersionUi(
                                        name = o.optString("name"),
                                        versionDir = o.optString("versionDir"),
                                        mcVersion = o.optString("mcVersion"),
                                        loader = o.optString("loader"),
                                        loaderVersion = o.optString("loaderVersion"),
                                        hasMods = o.optBoolean("hasMods"),
                                        hasSaves = o.optBoolean("hasSaves"),
                                    )
                                }
                                if (versions.isEmpty()) QkFeedback.show("当前目录下未发现 .minecraft/versions 游戏版本")
                            },
                            onFailure = { e -> QkFeedback.showError("扫描失败：${e.message.orEmpty()}") },
                        )
                    }
                },
                tone = QkButtonTone.Text,
                compact = true,
            )
        }
        if (scanned && versions.isEmpty()) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = "未在当前目录发现可导入的游戏版本",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        versions.forEachIndexed { idx, v ->
            val tags = buildList {
                if (v.loader.isNotBlank() && v.loader != "vanilla") add(v.loader)
                if (v.hasMods) add("含模组")
                if (v.hasSaves) add("含存档")
            }.joinToString(" · ")
            SettingsRow(
                title = v.name,
                subtitle = if (tags.isBlank()) v.mcVersion else "${v.mcVersion} · $tags",
                showDivider = idx != versions.lastIndex,
            ) {
                QkButton(
                    text = if (importingDir == v.versionDir) "导入中…" else "导入",
                    enabled = importingDir == null && api != null,
                    onClick = {
                        val a = api ?: return@QkButton
                        importingDir = v.versionDir
                        a.callObj("import_mc_version", JSONObject().put("versionDir", v.versionDir)) { r ->
                            importingDir = null
                            r.fold(
                                onSuccess = {
                                    QkFeedback.show("已导入 ${v.name}")
                                    versions = versions.filterNot { it.versionDir == v.versionDir }
                                },
                                onFailure = { e -> QkFeedback.showError("导入失败：${e.message.orEmpty()}") },
                            )
                        }
                    },
                    tone = QkButtonTone.Text,
                    compact = true,
                )
            }
        }
    }
}
