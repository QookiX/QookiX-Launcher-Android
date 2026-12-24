package com.zhayi.qookix.compose.pages.settings

import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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

internal enum class ExtraPluginKind(val labelRes: Int) {
    Driver(R.string.settings_extra_plugins_kind_driver),
    FFmpeg(R.string.settings_extra_plugins_kind_ffmpeg),
    NativeLib(R.string.settings_extra_plugins_kind_native),
}

internal data class ExtraPluginItem(
    val id: String,
    val kind: ExtraPluginKind,
    val name: String,
    val packageName: String,
    val nativeLibraryDir: String,
    val libraryName: String = "",
    val binaryName: String = "",
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("packageName", packageName)
        put("nativeLibraryDir", nativeLibraryDir)
        put("libraryName", libraryName)
        put("binaryName", binaryName)
    }
}

@Suppress("DEPRECATION")
private fun scanExtraPlugins(ctx: Context): List<ExtraPluginItem> {
    val pm = ctx.packageManager
    val apps = runCatching {
        pm.getInstalledApplications(PackageManager.GET_META_DATA)
    }.getOrDefault(emptyList())

    val out = mutableListOf<ExtraPluginItem>()
    for (app in apps) {
        val meta = app.metaData
        val libDir = app.nativeLibraryDir?.takeIf { it.isNotBlank() } ?: continue
        val label = runCatching { pm.getApplicationLabel(app).toString() }.getOrDefault(app.packageName)

        // 1) GPU 驱动插件（如 Turnip / 自定义 Vulkan ICD）
        // FCL 驱动插件的 meta-data `driver` 通常是展示名（如 "Turnip 25.1.1 r28b sdk29"），
        // 真正的库文件在 `nativeLibraryDir` 里（如 libvulkan_freedreno.so），需兜底探测。
        val isDriver = meta != null && (
            meta.getBoolean("fclDriver", false) ||
                meta.getBoolean("qookixDriver", false) ||
                meta.containsKey("driver")
            )
        if (isDriver) {
            val rawDriver = meta!!.getString("fclDriverLib")
                ?: meta.getString("qookixDriverLib")
                ?: meta.getString("driver")
                ?: ""
            val driverSo = if (rawDriver.endsWith(".so", ignoreCase = true) &&
                java.io.File(libDir, rawDriver).isFile
            ) {
                rawDriver
            } else {
                val soFiles = java.io.File(libDir).listFiles()
                    ?.filter { it.isFile && it.name.endsWith(".so", ignoreCase = true) }
                    .orEmpty()
                soFiles.firstOrNull { it.name.startsWith("libvulkan", ignoreCase = true) }?.name
                    ?: soFiles.firstOrNull {
                        it.name.contains("freedreno", ignoreCase = true) ||
                            it.name.contains("turnip", ignoreCase = true) ||
                            it.name.contains("vulkan", ignoreCase = true)
                    }?.name
                    ?: soFiles.maxByOrNull { it.length() }?.name
                    ?: ""
            }
            val driverName = meta.getString("des")
                ?: meta.getString("driver")?.takeIf { !it.endsWith(".so", ignoreCase = true) }
                ?: label
            out += ExtraPluginItem(
                id = "drv:${app.packageName}",
                kind = ExtraPluginKind.Driver,
                name = driverName,
                packageName = app.packageName,
                nativeLibraryDir = libDir,
                libraryName = driverSo,
            )
        }

        // 2) FFmpeg 插件（兼容 FCL meta-data 与官方 PojavLauncherTeam/FFmpegPlugin 的 libffmpeg.so）
        val isFfmpeg = (
            meta != null && (
                meta.getBoolean("fclFFmpeg", false) ||
                    meta.getBoolean("qookixFFmpeg", false) ||
                    meta.getBoolean("ffmpeg", false)
                )
            ) || java.io.File(libDir, "libffmpeg.so").isFile
        if (isFfmpeg) {
            val binName = meta?.getString("ffmpegBin")
                ?: meta?.getString("fclFFmpegBin")
                ?: "libffmpeg.so"
            out += ExtraPluginItem(
                id = "ffmpeg:${app.packageName}",
                kind = ExtraPluginKind.FFmpeg,
                name = meta?.getString("des") ?: label,
                packageName = app.packageName,
                nativeLibraryDir = libDir,
                binaryName = binName,
            )
        }

        // 3) NativeLib 插件（额外 .so 搜索路径）
        val isNative = meta != null && (
            meta.getBoolean("fclNativeLib", false) ||
                meta.getBoolean("qookixNativeLib", false) ||
                meta.getBoolean("nativeLib", false)
            )
        if (isNative) {
            out += ExtraPluginItem(
                id = "nat:${app.packageName}",
                kind = ExtraPluginKind.NativeLib,
                name = meta!!.getString("des") ?: label,
                packageName = app.packageName,
                nativeLibraryDir = libDir,
            )
        }
    }
    return out.sortedWith(compareBy({ it.kind.ordinal }, { it.name }))
}

/** 扫描并管理外置 Driver（Turnip 等）、FFmpeg 和 NativeLib 插件。 */
@Composable
internal fun ExternalExtraPluginsCard(api: QookixApi?) {
    val ctx = LocalContext.current
    var plugins by remember { mutableStateOf<List<ExtraPluginItem>>(emptyList()) }
    var activeDriverId by remember { mutableStateOf<String?>(null) }
    var activeFfmpegId by remember { mutableStateOf<String?>(null) }
    var activeNativeIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    fun refresh() {
        plugins = scanExtraPlugins(ctx)
        api?.callObj("get_external_plugins") { r ->
            r.onSuccess { obj ->
                activeDriverId = obj.optJSONObject("driver")?.optString("id")?.takeIf { it.isNotBlank() }
                activeFfmpegId = obj.optJSONObject("ffmpeg")?.optString("id")?.takeIf { it.isNotBlank() }
                val arr = obj.optJSONArray("nativeLibs") ?: JSONArray()
                activeNativeIds = (0 until arr.length())
                    .mapNotNull { arr.optJSONObject(it)?.optString("id")?.takeIf(String::isNotBlank) }
                    .toSet()
            }
        }
    }

    LaunchedEffect(api) { refresh() }

    SettingsGroup(stringResource(R.string.settings_extra_plugins_title)) {
        SettingsRow(
            title = if (plugins.isEmpty()) {
                stringResource(R.string.settings_extra_plugins_empty)
            } else {
                stringResource(R.string.settings_extra_plugins_scan_count, plugins.size)
            },
            subtitle = stringResource(R.string.settings_extra_plugins_scan_hint),
            showDivider = plugins.isNotEmpty(),
        ) {
            QkButton(
                text = stringResource(R.string.settings_extra_plugins_rescan),
                onClick = { refresh() },
                tone = QkButtonTone.Text,
                compact = true,
            )
        }
        plugins.forEachIndexed { idx, item ->
            val kindLabel = stringResource(item.kind.labelRes)
            val hasDivider = idx < plugins.lastIndex
            when (item.kind) {
                ExtraPluginKind.Driver -> {
                    val selected = activeDriverId == item.id
                    SettingsRow(
                        title = item.name,
                        subtitle = "$kindLabel · ${item.packageName}",
                        showDivider = hasDivider,
                    ) {
                        QkButton(
                            text = stringResource(
                                if (selected) R.string.settings_extra_plugins_disable else R.string.settings_extra_plugins_enable,
                            ),
                            tone = QkButtonTone.Text,
                            compact = true,
                            onClick = {
                                val payload = JSONObject().apply {
                                    put("plugin", if (selected) JSONObject.NULL else item.toJson())
                                }
                                api?.callObj("set_external_driver_plugin", payload) { r ->
                                    r.onSuccess {
                                        activeDriverId = if (selected) null else item.id
                                        QkFeedback.show(
                                            ctx.getString(
                                                if (selected) R.string.settings_extra_plugins_disabled_toast else R.string.settings_extra_plugins_enabled_toast,
                                                item.name,
                                            ),
                                        )
                                    }.onFailure { e ->
                                        QkFeedback.showError(
                                            ctx.getString(R.string.settings_extra_plugins_set_failed, e.message.orEmpty()),
                                        )
                                    }
                                }
                            },
                        )
                    }
                }

                ExtraPluginKind.FFmpeg -> {
                    val selected = activeFfmpegId == item.id
                    SettingsRow(
                        title = item.name,
                        subtitle = "$kindLabel · ${item.packageName}",
                        showDivider = hasDivider,
                    ) {
                        QkButton(
                            text = stringResource(
                                if (selected) R.string.settings_extra_plugins_disable else R.string.settings_extra_plugins_enable,
                            ),
                            tone = QkButtonTone.Text,
                            compact = true,
                            onClick = {
                                val payload = JSONObject().apply {
                                    put("plugin", if (selected) JSONObject.NULL else item.toJson())
                                }
                                api?.callObj("set_external_ffmpeg_plugin", payload) { r ->
                                    r.onSuccess {
                                        activeFfmpegId = if (selected) null else item.id
                                        QkFeedback.show(
                                            ctx.getString(
                                                if (selected) R.string.settings_extra_plugins_disabled_toast else R.string.settings_extra_plugins_enabled_toast,
                                                item.name,
                                            ),
                                        )
                                    }.onFailure { e ->
                                        QkFeedback.showError(
                                            ctx.getString(R.string.settings_extra_plugins_set_failed, e.message.orEmpty()),
                                        )
                                    }
                                }
                            },
                        )
                    }
                }

                ExtraPluginKind.NativeLib -> {
                    val checked = item.id in activeNativeIds
                    SettingsRow(
                        title = item.name,
                        subtitle = "$kindLabel · ${item.packageName}",
                        showDivider = hasDivider,
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = { next ->
                                val nextIds = if (next) activeNativeIds + item.id else activeNativeIds - item.id
                                val arr = JSONArray()
                                plugins
                                    .filter { it.kind == ExtraPluginKind.NativeLib && it.id in nextIds }
                                    .forEach { arr.put(it.toJson()) }
                                api?.callObj("set_external_native_plugins", JSONObject().put("plugins", arr)) { r ->
                                    r.onSuccess {
                                        activeNativeIds = nextIds
                                        QkFeedback.show(
                                            ctx.getString(
                                                if (next) R.string.settings_extra_plugins_enabled_toast else R.string.settings_extra_plugins_disabled_toast,
                                                item.name,
                                            ),
                                        )
                                    }.onFailure { e ->
                                        QkFeedback.showError(
                                            ctx.getString(R.string.settings_extra_plugins_set_failed, e.message.orEmpty()),
                                        )
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}
