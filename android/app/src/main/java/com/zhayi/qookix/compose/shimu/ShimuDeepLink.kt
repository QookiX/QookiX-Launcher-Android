package com.zhayi.qookix.compose.shimu

import android.net.Uri
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow

/** 拾木空间 OAuth 回调：站点 302 回 `qookix://oauth/callback?code=..&state=..`。 */
data class ShimuCallback(
    val code: String?,
    val state: String?,
    /** 用户在授权页点了「拒绝」时站点带回的 error 参数。 */
    val error: String?,
)

/**
 * 拾木 OAuth 回调中转，模式与 `LanSyncDeepLink` 一致：
 * Activity 的 onNewIntent / onCreate 解析 URI 写入 [pending]，
 * 投影页观察 [pending] 后调 `shimu_oauth_complete` 换 token，再清空。
 */
object ShimuDeepLink {
    private const val TAG = "ShimuDeepLink"

    val pending = MutableStateFlow<ShimuCallback?>(null)

    fun parse(uri: Uri): ShimuCallback? {
        if (uri.scheme != "qookix" || uri.host != "oauth" || uri.path != "/callback") {
            return null
        }
        val code = uri.getQueryParameter("code")?.trim().takeUnless { it.isNullOrEmpty() }
        val state = uri.getQueryParameter("state")?.trim().takeUnless { it.isNullOrEmpty() }
        val error = uri.getQueryParameter("error")?.trim().takeUnless { it.isNullOrEmpty() }
        if (code == null && error == null) {
            Log.w(TAG, "oauth/callback 既没有 code 也没有 error：$uri")
            return null
        }
        return ShimuCallback(code, state, error)
    }

    fun handle(uri: Uri): Boolean {
        val parsed = parse(uri) ?: return false
        pending.value = null
        pending.value = parsed
        Log.i(TAG, "收到拾木 OAuth 回调")
        return true
    }

    fun consume() {
        pending.value = null
    }
}
