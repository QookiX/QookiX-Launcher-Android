package com.zhayi.qookix.compose.pages.settings

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.zhayi.qookix.R
import com.zhayi.qookix.compose.bridge.QookixApi
import com.zhayi.qookix.compose.theme.QkSpacing
import com.zhayi.qookix.compose.ui.QkButton
import com.zhayi.qookix.compose.ui.QkButtonTone
import com.zhayi.qookix.compose.ui.QkFeedback
import org.json.JSONObject

data class ExternalRendererPlugin(
    val id: String,
    val protocol: String, // "V1" | "V2"
    val name: String,
    val packageName: String,
    val nativeLibraryDir: String,
    val renderer: String,
    val glLib: String,
    val eglLib: String,
    val minMcVer: String,
    val maxMcVer: String,
    val pojavEnv: Map<String, String>,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("protocol", protocol)
        put("name", name)
        put("packageName", packageName)
        put("nativeLibraryDir", nativeLibraryDir)
        put("renderer", renderer)
        put("glLib", glLib)
        put("eglLib", eglLib)
        put("pojavEnv", JSONObject(pojavEnv))
    }
}

private fun expandNativePath(raw: String, nativeDir: String): String {
    val t = raw.trim()
    if (t.isEmpty()) return ""
    return when {
        t.startsWith("**|") -> "${nativeDir.trimEnd('/')}/${t.removePrefix("**|").trimStart('/')}"
        t.startsWith("/") -> t
        else -> "${nativeDir.trimEnd('/')}/$t"
    }
}

private fun parseEnvString(raw: String): Map<String, String> {
    val out = linkedMapOf<String, String>()
    raw.split(':', ';', '\n').forEach { part ->
        val idx = part.indexOf('=')
        if (idx > 0) {
            val k = part.substring(0, idx).trim()
            val v = part.substring(idx + 1).trim()
            if (k.isNotEmpty()) out[k] = v
        }
    }
    return out
}

private fun parseEnvAny(raw: Any?): Map<String, String> = when (raw) {
    is JSONObject -> buildMap {
        val keys = raw.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            put(k, raw.optString(k))
        }
    }
    is String -> parseEnvString(raw)
    else -> emptyMap()
}

private fun scanExternalRendererPlugins(ctx: Context): List<ExternalRendererPlugin> {
    val pm = ctx.packageManager
    val apps: List<ApplicationInfo> = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(PackageManager.GET_META_DATA.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getInstalledApplications(PackageManager.GET_META_DATA)
        }
    } catch (_: Throwable) {
        emptyList()
    }

    val results = mutableListOf<ExternalRendererPlugin>()
    for (app in apps) {
        val meta = app.metaData ?: continue
        val nativeDir = app.nativeLibraryDir.orEmpty()
        if (nativeDir.isBlank()) continue
        val pkg = app.packageName

        // 1) FCL / ZL2 V2 插件（fclPlugin_V2 指向 @string JSON 资源）
        val v2ResId = meta.getInt("fclPlugin_V2", 0)
        if (v2ResId != 0) {
            runCatching {
                val res = pm.getResourcesForApplication(app)
                val json = JSONObject(res.getString(v2ResId))
                val rName = json.optString("rendererName").ifBlank { json.optString("name").ifBlank { pkg } }
                val rId = json.optString("rendererId").ifBlank { json.optString("renderer").ifBlank { "opengles_ext" } }
                val glRaw = json.optString("rendererGLPath").ifBlank { json.optString("glLib") }
                val eglRaw = json.optString("rendererEGLPath").ifBlank { json.optString("eglLib") }
                results.add(
                    ExternalRendererPlugin(
                        id = "ext:$pkg:$rId",
                        protocol = "V2",
                        name = rName,
                        packageName = pkg,
                        nativeLibraryDir = nativeDir,
                        renderer = rId,
                        glLib = expandNativePath(glRaw, nativeDir),
                        eglLib = expandNativePath(eglRaw, nativeDir),
                        minMcVer = json.optString("minMCVer"),
                        maxMcVer = json.optString("maxMCVer"),
                        pojavEnv = parseEnvAny(json.opt("pojavEnv")),
                    ),
                )
            }
            continue
        }

        // 2) FCL 旧版 V1 插件（fclPlugin = true）
        // 格式常见为「显示名:glLib.so:eglLib.so」（如 MobileGlues:libmobileglues.so:libmobileglues.so），
        // 也兼容直接写单一 .so 文件名的情况。
        if (meta.getBoolean("fclPlugin", false)) {
            val renderer = meta.getString("renderer").orEmpty().trim()
            if (renderer.isEmpty()) continue
            val parts = renderer.split(':').map { it.trim() }
            val (glRaw, eglRaw, defaultName) = when {
                parts.size >= 3 -> Triple(parts[1], parts[2], parts[0])
                parts.size == 2 -> Triple(parts[1], "", parts[0])
                else -> Triple(if (renderer.endsWith(".so")) renderer else "", "", renderer)
            }
            val des = meta.getString("des").orEmpty().trim().ifBlank { defaultName.ifBlank { renderer } }
            val glLib = if (glRaw.isNotBlank()) expandNativePath(glRaw, nativeDir) else ""
            val eglLib = if (eglRaw.isNotBlank()) expandNativePath(eglRaw, nativeDir) else ""
            results.add(
                ExternalRendererPlugin(
                    id = "ext:$pkg:$renderer",
                    protocol = "V1",
                    name = des,
                    packageName = pkg,
                    nativeLibraryDir = nativeDir,
                    renderer = renderer,
                    glLib = glLib,
                    eglLib = eglLib,
                    minMcVer = meta.getString("minMCVer").orEmpty(),
                    maxMcVer = meta.getString("maxMCVer").orEmpty(),
                    pojavEnv = parseEnvString(meta.getString("pojavEnv").orEmpty()),
                ),
            )
        }
    }
    return results.sortedBy { it.name.lowercase() }
}

/**
 * 「设置 → 插件」里的外置渲染器插件扫描卡片（兼容 FCL / ZL2 V1 & V2）。
 * 进页面自动扫描，也可手动点击重新扫描。
 */
@Composable
internal fun ExternalPluginsCard(
    api: QookixApi?,
    currentRenderer: String,
    onRendererSelected: (String) -> Unit,
) {
    val ctx = LocalContext.current
    var scanned by remember { mutableStateOf(false) }
    var plugins by remember { mutableStateOf<List<ExternalRendererPlugin>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }

    fun scan(showToast: Boolean) {
        val found = scanExternalRendererPlugins(ctx)
        plugins = found
        scanned = true
        if (showToast) {
            if (found.isEmpty()) {
                QkFeedback.show(ctx.getString(R.string.settings_ext_renderer_none_toast))
            } else {
                QkFeedback.show(ctx.getString(R.string.settings_ext_renderer_found_toast, found.size))
            }
        }
    }

    LaunchedEffect(Unit) { scan(showToast = false) }

    SettingsGroup(stringResource(R.string.settings_ext_renderer_group)) {
        SettingsRow(
            title = if (scanned) {
                stringResource(R.string.settings_ext_renderer_scan_count, plugins.size)
            } else {
                stringResource(R.string.settings_ext_renderer_scan_title)
            },
            subtitle = stringResource(R.string.settings_ext_renderer_scan_hint),
            showDivider = plugins.isNotEmpty() || (scanned && plugins.isEmpty()) || currentRenderer.startsWith("ext:"),
        ) {
            QkButton(
                text = stringResource(R.string.settings_extra_plugins_rescan),
                enabled = !busy,
                tone = QkButtonTone.Text,
                compact = true,
                onClick = { scan(showToast = true) },
            )
        }
        if (scanned && plugins.isEmpty()) {
            Text(
                text = stringResource(R.string.settings_ext_renderer_empty),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = QkSpacing.md, vertical = QkSpacing.xs),
            )
        }
        plugins.forEachIndexed { idx, p ->
            val inUse = currentRenderer == p.id
            val range = buildString {
                if (p.minMcVer.isNotBlank() || p.maxMcVer.isNotBlank()) {
                    append(" · MC ${p.minMcVer.ifBlank { "*" }}~${p.maxMcVer.ifBlank { "*" }}")
                }
            }
            SettingsRow(
                title = "${p.name} [${p.protocol}]",
                subtitle = "${p.packageName}$range",
                showDivider = idx < plugins.lastIndex,
            ) {
                QkButton(
                    text = stringResource(
                        if (inUse) R.string.settings_ext_renderer_in_use else R.string.settings_ext_renderer_switch,
                    ),
                    enabled = !inUse && !busy && api != null,
                    tone = QkButtonTone.Text,
                    compact = true,
                    onClick = {
                        val a = api ?: return@QkButton
                        busy = true
                        a.callObj("set_external_renderer", JSONObject().put("plugin", p.toJson())) { r ->
                            busy = false
                            r.fold(
                                onSuccess = {
                                    onRendererSelected(p.id)
                                    QkFeedback.show(ctx.getString(R.string.settings_ext_renderer_switched, p.name))
                                },
                                onFailure = { e ->
                                    QkFeedback.showError(
                                        ctx.getString(R.string.settings_ext_renderer_switch_failed, e.message.orEmpty()),
                                    )
                                },
                            )
                        }
                    },
                )
            }
        }
        if (currentRenderer.startsWith("ext:")) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = QkSpacing.md, vertical = QkSpacing.xs)) {
                Text(
                    text = stringResource(R.string.settings_ext_renderer_active_hint, currentRenderer),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}
