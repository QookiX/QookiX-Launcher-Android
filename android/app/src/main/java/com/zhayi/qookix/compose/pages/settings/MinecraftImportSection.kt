package com.zhayi.qookix.compose.pages.settings

import android.os.Environment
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.zhayi.qookix.R
import com.zhayi.qookix.compose.bridge.QookixApi
import com.zhayi.qookix.compose.bridge.requestAllFilesAccess
import com.zhayi.qookix.compose.ui.QkButton
import com.zhayi.qookix.compose.ui.QkButtonTone
import com.zhayi.qookix.compose.ui.QkFeedback
import org.json.JSONObject
import java.io.File

private data class DetectedMcVersionUi(
    val source: String,
    val name: String,
    val versionDir: String,
    val mcVersion: String,
    val loader: String,
    val loaderVersion: String,
    val hasMods: Boolean,
    val hasSaves: Boolean,
)

private data class ScanCandidate(val label: String, val root: String)

private fun buildScanCandidates(scanRoot: String, currentLabel: String): List<ScanCandidate> {
    val ext = runCatching { Environment.getExternalStorageDirectory().absolutePath }
        .getOrDefault("/storage/emulated/0")
    val out = mutableListOf<ScanCandidate>()
    val seen = mutableSetOf<String>()
    fun add(label: String, path: String) {
        val trimmed = path.trim()
        if (trimmed.isEmpty()) return
        val key = runCatching { File(trimmed).canonicalPath }.getOrDefault(trimmed)
        if (seen.add(key)) {
            out += ScanCandidate(label, trimmed)
        }
    }
    add("FCL", "$ext/FCL")
    add("ZL2", "$ext/ZalithLauncher")
    add("Pojav", "$ext/games/PojavLauncher")
    add(currentLabel, scanRoot)
    return out
}

/**
 * 在「设置 → 存储」里自动扫描常见外部 `.minecraft/versions/` 目录
 * （FCL / ZL2 / Pojav / 当前游戏目录），支持原位共用与一键导入（不复制存档和模组）。
 */
@Composable
internal fun MinecraftImportSection(
    api: QookixApi?,
    scanRoot: String,
    allFilesAccess: Boolean = false,
) {
    val ctx = LocalContext.current
    var scanning by remember { mutableStateOf(false) }
    var scanned by remember(scanRoot, allFilesAccess) { mutableStateOf(false) }
    var importingDir by remember { mutableStateOf<String?>(null) }
    var batchImporting by remember { mutableStateOf(false) }
    var versions by remember(scanRoot, allFilesAccess) { mutableStateOf<List<DetectedMcVersionUi>>(emptyList()) }

    fun startScan() {
        val a = api ?: return
        val candidates = buildScanCandidates(scanRoot, ctx.getString(R.string.settings_mc_import_source_current))
        scanning = true
        val collected = mutableListOf<DetectedMcVersionUi>()
        val seenDirs = mutableSetOf<String>()
        var firstError: String? = null

        fun next(index: Int) {
            if (index >= candidates.size) {
                scanning = false
                scanned = true
                versions = collected.sortedWith(compareBy({ it.source }, { it.name }))
                if (versions.isEmpty()) {
                    val msg = if (firstError != null && !allFilesAccess) {
                        ctx.getString(R.string.settings_mc_import_empty_perm_toast)
                    } else {
                        ctx.getString(R.string.settings_mc_import_empty_toast)
                    }
                    QkFeedback.show(msg)
                }
                return
            }
            val candidate = candidates[index]
            a.callArr("scan_mc_versions", JSONObject().put("root", candidate.root)) { r ->
                r.fold(
                    onSuccess = { arr ->
                        for (i in 0 until arr.length()) {
                            val o = arr.optJSONObject(i) ?: continue
                            val versionDir = o.optString("versionDir")
                            if (versionDir.isBlank() || !seenDirs.add(versionDir)) continue
                            collected += DetectedMcVersionUi(
                                source = candidate.label,
                                name = o.optString("name"),
                                versionDir = versionDir,
                                mcVersion = o.optString("mcVersion"),
                                loader = o.optString("loader"),
                                loaderVersion = o.optString("loaderVersion"),
                                hasMods = o.optBoolean("hasMods"),
                                hasSaves = o.optBoolean("hasSaves"),
                            )
                        }
                    },
                    onFailure = { e ->
                        if (firstError == null) firstError = e.message
                    },
                )
                next(index + 1)
            }
        }
        next(0)
    }

    fun importAll() {
        val a = api ?: return
        val queue = versions.toList()
        if (queue.isEmpty() || batchImporting || importingDir != null) return
        batchImporting = true
        var okCount = 0
        var failCount = 0

        fun step(index: Int) {
            if (index >= queue.size) {
                batchImporting = false
                importingDir = null
                if (failCount == 0) {
                    QkFeedback.show(ctx.getString(R.string.settings_mc_import_done_batch, okCount))
                } else {
                    QkFeedback.showError(ctx.getString(R.string.settings_mc_import_done_partial, okCount, failCount))
                }
                return
            }
            val v = queue[index]
            importingDir = v.versionDir
            a.callObj("import_mc_version", JSONObject().put("versionDir", v.versionDir)) { r ->
                r.fold(
                    onSuccess = {
                        okCount++
                        versions = versions.filterNot { it.versionDir == v.versionDir }
                    },
                    onFailure = { failCount++ },
                )
                step(index + 1)
            }
        }
        step(0)
    }

    SettingsGroup(stringResource(R.string.settings_mc_import_group)) {
        if (!allFilesAccess) {
            SettingsRow(
                title = stringResource(R.string.settings_mc_import_perm_title),
                subtitle = stringResource(R.string.settings_mc_import_perm_desc),
                showDivider = true,
            ) {
                QkButton(
                    text = stringResource(R.string.settings_mc_import_perm_action),
                    enabled = api != null,
                    onClick = { api?.requestAllFilesAccess { } },
                    tone = QkButtonTone.Text,
                    compact = true,
                )
            }
        }
        SettingsRow(
            title = stringResource(R.string.settings_mc_import_scan_title),
            subtitle = stringResource(R.string.settings_mc_import_scan_desc),
            showDivider = versions.isNotEmpty(),
        ) {
            QkButton(
                text = stringResource(
                    if (scanning) R.string.settings_mc_import_scanning else R.string.settings_mc_import_scan_action,
                ),
                enabled = !scanning && !batchImporting && api != null,
                onClick = { startScan() },
                tone = QkButtonTone.Text,
                compact = true,
            )
        }
        if (scanned && versions.isEmpty()) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = stringResource(R.string.settings_mc_import_empty),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (versions.size > 1) {
            SettingsRow(
                title = stringResource(R.string.settings_mc_import_batch_title, versions.size),
                subtitle = stringResource(R.string.settings_mc_import_batch_desc),
                showDivider = true,
            ) {
                QkButton(
                    text = stringResource(
                        if (batchImporting) R.string.settings_mc_import_importing else R.string.settings_mc_import_batch_action,
                    ),
                    enabled = !batchImporting && importingDir == null && api != null,
                    onClick = { importAll() },
                    tone = QkButtonTone.Text,
                    compact = true,
                )
            }
        }
        val modsTag = stringResource(R.string.settings_mc_import_tag_mods)
        val savesTag = stringResource(R.string.settings_mc_import_tag_saves)
        versions.forEachIndexed { idx, v ->
            val tags = buildList {
                add(v.source)
                add(v.mcVersion)
                if (v.loader.isNotBlank() && v.loader != "vanilla") add(v.loader)
                if (v.hasMods) add(modsTag)
                if (v.hasSaves) add(savesTag)
            }.joinToString(" · ")
            SettingsRow(
                title = v.name,
                subtitle = tags,
                showDivider = idx != versions.lastIndex,
            ) {
                QkButton(
                    text = stringResource(
                        if (importingDir == v.versionDir) R.string.settings_mc_import_importing else R.string.settings_mc_import_action,
                    ),
                    enabled = importingDir == null && !batchImporting && api != null,
                    onClick = {
                        val a = api ?: return@QkButton
                        importingDir = v.versionDir
                        a.callObj("import_mc_version", JSONObject().put("versionDir", v.versionDir)) { r ->
                            importingDir = null
                            r.fold(
                                onSuccess = {
                                    QkFeedback.show(ctx.getString(R.string.settings_mc_import_done_single, v.name))
                                    versions = versions.filterNot { it.versionDir == v.versionDir }
                                },
                                onFailure = { e ->
                                    QkFeedback.showError(
                                        ctx.getString(R.string.settings_mc_import_failed, e.message.orEmpty()),
                                    )
                                },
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
