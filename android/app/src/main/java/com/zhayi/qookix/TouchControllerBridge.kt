package com.zhayi.qookix

import android.util.Log
import java.io.File

/**
 * TouchController 模组检测与代理桥接准备层。
 *
 * 采用「无硬依赖反射接入」设计：
 * - 不强制捆绑第三方 AAR，不破坏现有构建；
 * - 当 `mods/` 中检测到已启用的 TouchController 模组时标记启用，
 *   并在后续引入官方 `proxy-client-android`（LGPL-3.0）依赖后自动激活触控直连。
 */
object TouchControllerBridge {
    private const val TAG = "TouchControllerBridge"
    private const val PROXY_CLASS = "top.fifthlight.touchcontroller.proxy.client.LauncherProxyClient"

    /** 判断指定游戏目录的 `mods/` 中是否包含已启用的 TouchController 模组。 */
    fun hasTouchControllerMod(gameDir: File): Boolean {
        val modsDir = File(gameDir, "mods")
        if (!modsDir.isDirectory) return false
        return modsDir.listFiles()?.any { file ->
            file.isFile &&
                file.name.endsWith(".jar", ignoreCase = true) &&
                !file.name.endsWith(".disabled", ignoreCase = true) &&
                file.name.contains("touchcontroller", ignoreCase = true)
        } == true
    }

    /** 当前 APK 是否已集成 TouchController 官方 proxy-client-android 库。 */
    fun isProxyAvailable(): Boolean = runCatching {
        Class.forName(PROXY_CLASS)
        true
    }.getOrDefault(false)

    /** 与 Rust `launch.rs` 约定一致的本地 socket 名称。 */
    fun socketName(instanceId: String): String =
        "qookix_tc_${instanceId.filter { it.isLetterOrDigit() || it == '_' || it == '-' }}"

    /** 游戏启动时打印一行诊断状态，方便用户确认模组与代理是否就绪。 */
    fun logStatus(gameDir: File, instanceId: String) {
        val hasMod = hasTouchControllerMod(gameDir)
        if (!hasMod) return
        val proxyReady = isProxyAvailable()
        Log.i(
            TAG,
            "检测到 TouchController 模组 (socket=${socketName(instanceId)}, proxyReady=$proxyReady)",
        )
    }
}
