package com.zhayi.qookix.compose.pages

import com.zhayi.qookix.tauri.TauriBridge
import org.json.JSONObject
import kotlin.concurrent.thread

/**
 * 把 QookiX 登录态 access_token 同步给 Rust 侧 `curseforge.rs`：
 * - 登录成功后强制拉一次服务端 CurseForge API Key 并本地缓存；
 * - 退出账号时传 null，只清内存 token、保留本地已缓存的 CF Key；
 * - 启动恢复会话时若本地尚无缓存 Key 才拉一次，避免每次启动都耗配额。
 */
internal object QookixCfKeySync {
    fun sync(accessToken: String?, forceFetch: Boolean) {
        val payload = JSONObject()
            .put("token", accessToken.orEmpty())
            .put("force", forceFetch)
            .toString()
        thread(isDaemon = true, name = "qookix-cf-key-sync") {
            runCatching { TauriBridge.nativeInvoke("sync_qookix_cf_token", payload) }
        }
    }
}
