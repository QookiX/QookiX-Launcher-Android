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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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
        if (meta.getBoolean("fclPlugin", false)) {
            val renderer = meta.getString("renderer").orEmpty().trim()
            if (renderer.isEmpty()) continue
            val des = meta.getString("des").orEmpty().trim().ifBlank { renderer }
            val glLib = if (renderer.endsWith(".so")) expandNativePath(renderer, nativeDir) else ""
            results.add(
                ExternalRendererPlugin(
                    id = "ext:$pkg:$renderer",
                    protocol = "V1",
                    name = des,
                    packageName = pkg,
                    nativeLibraryDir = nativeDir,
                    renderer = renderer,
                    glLib = glLib,
                    eglLib = "",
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
 * 「设置 → 游戏」里的外置渲染器插件扫描卡片（兼容 FCL / ZL2 V1 & V2）。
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

    SettingsGroup("外置渲染器插件") {
        SettingsRow(
            title = "扫描已安装的外置插件",
            subtitle = if (scanned) "共发现 ${plugins.size} 个渲染器插件" else "识别手机上已安装的第三方渲染器插件",
            showDivider = plugins.isNotEmpty() || scanned,
        ) {
            QkButton(
                text = "扫描",
                enabled = !busy,
                tone = QkButtonTone.Text,
                compact = true,
                onClick = {
                    val found = scanExternalRendererPlugins(ctx)
                    plugins = found
                    scanned = true
                    if (found.isEmpty()) {
                        QkFeedback.show("未发现已安装的外置渲染器插件")
                    } else {
                        QkFeedback.show("扫描到 ${found.size} 个外置渲染器插件")
                    }
                },
            )
        }
        if (scanned && plugins.isEmpty()) {
            Text(
                text = "未检测到已安装的第三方渲染器插件",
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
                    text = if (inUse) "使用中" else "切换",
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
                                    QkFeedback.show("已切换至外置渲染器：${p.name}")
                                },
                                onFailure = { e -> QkFeedback.showError("切换失败：${e.message.orEmpty()}") },
                            )
                        }
                    },
                )
            }
        }
        if (currentRenderer.startsWith("ext:")) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = QkSpacing.md, vertical = QkSpacing.xs)) {
                Text(
                    text = "当前正在使用外置渲染器：$currentRenderer（点击上方内置渲染器可切回）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}
