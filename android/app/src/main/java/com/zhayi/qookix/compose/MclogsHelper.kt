package com.zhayi.qookix.compose

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import com.zhayi.qookix.R
import com.zhayi.qookix.compose.bridge.QookixApi
import com.zhayi.qookix.compose.bridge.uploadMclogs
import com.zhayi.qookix.compose.ui.QkFeedback

/** 脱敏上传日志/崩溃报告到 mclo.gs，自动复制链接并弹出提示。 */
internal fun uploadMclogsWithFeedback(
    context: Context,
    api: QookixApi,
    content: String,
    cb: (Result<String>) -> Unit,
) {
    api.uploadMclogs(content) { r ->
        r.fold(
            onSuccess = { obj ->
                val url = obj.optString("url")
                if (url.isNotBlank()) {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("mclo.gs", url))
                    QkFeedback.show(context.getString(R.string.mclogs_uploaded_copied, url))
                    cb(Result.success(url))
                } else {
                    val err = IllegalStateException("empty url")
                    QkFeedback.show(context.getString(R.string.mclogs_upload_failed, err.message ?: ""))
                    cb(Result.failure(err))
                }
            },
            onFailure = { e ->
                QkFeedback.show(context.getString(R.string.mclogs_upload_failed, e.message ?: ""))
                cb(Result.failure(e))
            },
        )
    }
}
