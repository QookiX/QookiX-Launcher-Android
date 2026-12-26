package com.zhayi.qookix.compose

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.zhayi.qookix.R
import com.zhayi.qookix.compose.ui.QkFeedback
import com.zhayi.qookix.tauri.TauriBridge
import org.json.JSONObject

/**
 * Android 桌面快捷方式（`ShortcutManagerCompat.requestPinShortcut`）。
 *
 * 复用 Rust 侧已有的 `launch_game(instanceId, world, server)` 与 `supports_quick_play`：
 * 1.20+ 实例支持可选直进世界/服务器，低版本则直接启动该实例。
 */
internal object InstanceShortcutHelper {
    const val EXTRA_INSTANCE_ID = "qookix_shortcut_instance_id"
    const val EXTRA_WORLD = "qookix_shortcut_world"
    const val EXTRA_SERVER = "qookix_shortcut_server"

    /** 与 `src-tauri/src/launch.rs::supports_quick_play` 保持一致。 */
    fun supportsQuickPlay(mcVersion: String): Boolean {
        val parts = mcVersion.trim().split('.')
        val major = parts.getOrNull(0)?.toIntOrNull() ?: return false
        val minor = parts.getOrNull(1)?.takeWhile { it.isDigit() }?.toIntOrNull() ?: 0
        return major > 1 || (major == 1 && minor >= 20)
    }

    fun requestPin(
        context: Context,
        instanceId: String,
        instanceName: String,
        world: String? = null,
        server: String? = null,
    ): Boolean {
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) return false
        val cleanWorld = world?.trim()?.takeIf { it.isNotEmpty() }
        val cleanServer = if (cleanWorld == null) server?.trim()?.takeIf { it.isNotEmpty() } else null
        val launchIntent = Intent(context, ComposeMainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(EXTRA_INSTANCE_ID, instanceId)
            cleanWorld?.let { putExtra(EXTRA_WORLD, it) }
            cleanServer?.let { putExtra(EXTRA_SERVER, it) }
        }
        val shortcutId = buildString {
            append("instance_")
            append(instanceId)
            if (cleanWorld != null) append("_w_").append(cleanWorld.hashCode())
            else if (cleanServer != null) append("_s_").append(cleanServer.hashCode())
        }
        val label = instanceName.ifBlank { instanceId }.take(28)
        val info = ShortcutInfoCompat.Builder(context, shortcutId)
            .setShortLabel(label)
            .setLongLabel(label)
            .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_launcher))
            .setIntent(launchIntent)
            .build()
        return ShortcutManagerCompat.requestPinShortcut(context, info, null)
    }

    /** 处理来自桌面快捷方式的 Intent（消费后移除 extra，直调 TauriBridge.nativeInvoke 避免冷启动未 ready）。 */
    fun handleIntent(intent: Intent?) {
        if (intent == null) return
        val instanceId = intent.getStringExtra(EXTRA_INSTANCE_ID)?.takeIf { it.isNotBlank() } ?: return
        val world = intent.getStringExtra(EXTRA_WORLD)?.takeIf { it.isNotBlank() }
        val server = intent.getStringExtra(EXTRA_SERVER)?.takeIf { it.isNotBlank() }
        intent.removeExtra(EXTRA_INSTANCE_ID)
        intent.removeExtra(EXTRA_WORLD)
        intent.removeExtra(EXTRA_SERVER)
        val payload = JSONObject().put("instanceId", instanceId).apply {
            if (world != null) put("world", world)
            if (server != null) put("server", server)
        }.toString()
        Thread({
            val raw = runCatching { TauriBridge.nativeInvoke("launch_game", payload) }.getOrNull()
            if (raw != null) {
                runCatching {
                    val obj = JSONObject(raw)
                    if (!obj.optBoolean("ok", true)) {
                        val msg = obj.optString("error")
                        if (msg.isNotBlank()) QkFeedback.showError(msg)
                    }
                }
            }
        }, "qookix-shortcut-launch").start()
    }
}
