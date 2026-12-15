package com.zhayi.qookix.compose.bridge

import org.json.JSONArray
import org.json.JSONObject

/**
 * 拾木空间投影资源（www.mcimg.com）命令桥。
 *
 * Rust 侧实现在 `src-tauri/src/shimu.rs`，路由在 `commands/dispatch_shimu.rs`。
 * 游客可读列表 / 分类 / 详情；下载与购买才需要 OAuth 登录。
 * 命令名保持与桌面端 `api.ts` 一致，便于对照两端行为。
 */

fun QookixApi.shimuConfig(onResult: (Result<JSONObject>) -> Unit) =
    callObj("shimu_config", JSONObject(), onResult)

fun QookixApi.shimuSetCredentials(
    clientId: String,
    clientSecret: String?,
    onResult: (Result<JSONObject>) -> Unit,
) {
    val p = JSONObject().put("clientId", clientId)
    if (!clientSecret.isNullOrEmpty()) p.put("clientSecret", clientSecret)
    callObj("shimu_set_credentials", p, onResult)
}

fun QookixApi.shimuOauthStart(onResult: (Result<JSONObject>) -> Unit) =
    callObj("shimu_oauth_start", JSONObject(), onResult)

fun QookixApi.shimuOauthComplete(
    code: String,
    state: String,
    onResult: (Result<JSONObject>) -> Unit,
) = callObj(
    "shimu_oauth_complete",
    JSONObject().put("code", code).put("state", state),
    onResult,
)

fun QookixApi.shimuStatus(onResult: (Result<JSONObject>) -> Unit) =
    callObj("shimu_status", JSONObject(), onResult)

fun QookixApi.shimuUserInfo(onResult: (Result<JSONObject>) -> Unit) =
    callObj("shimu_user_info", JSONObject(), onResult)

fun QookixApi.shimuLogout(onResult: (Result<JSONObject>) -> Unit) =
    callObj("shimu_logout", JSONObject(), onResult)

/** query 用 camelCase 字段（ShimuPostQuery 的 serde rename_all = camelCase）。 */
fun QookixApi.shimuListPosts(
    query: JSONObject,
    onResult: (Result<JSONObject>) -> Unit,
) = callObj("shimu_list_posts", JSONObject().put("query", query), onResult)

fun QookixApi.shimuCategories(onResult: (Result<JSONArray>) -> Unit) =
    callArr("shimu_categories", JSONObject(), onResult)

fun QookixApi.shimuPostDetail(
    postId: Long,
    onResult: (Result<JSONObject>) -> Unit,
) = callObj("shimu_post_detail", JSONObject().put("postId", postId), onResult)

fun QookixApi.shimuHotPosts(
    limit: Int = 10,
    onResult: (Result<JSONObject>) -> Unit,
) = callObj("shimu_hot_posts", JSONObject().put("limit", limit), onResult)

fun QookixApi.shimuFeaturedPosts(onResult: (Result<JSONObject>) -> Unit) =
    callObj("shimu_featured_posts", JSONObject(), onResult)

fun QookixApi.shimuMyCollects(
    pageNum: Int = 1,
    pageSize: Int = 20,
    onResult: (Result<JSONObject>) -> Unit,
) = callObj(
    "shimu_my_collects",
    JSONObject().put("pageNum", pageNum).put("pageSize", pageSize),
    onResult,
)

fun QookixApi.shimuCheckEntitlement(
    bizType: String,
    bizId: Long,
    onResult: (Result<JSONObject>) -> Unit,
) = callObj(
    "shimu_check_entitlement",
    JSONObject().put("bizType", bizType).put("bizId", bizId),
    onResult,
)

fun QookixApi.shimuPurchaseDownload(
    fileId: Long,
    onResult: (Result<JSONObject>) -> Unit,
) = callObj("shimu_purchase_download", JSONObject().put("fileId", fileId), onResult)

fun QookixApi.shimuMyOrders(
    bizType: String? = null,
    pageNum: Int = 1,
    pageSize: Int = 20,
    onResult: (Result<JSONObject>) -> Unit,
) {
    val p = JSONObject().put("pageNum", pageNum).put("pageSize", pageSize)
    if (!bizType.isNullOrEmpty()) p.put("bizType", bizType)
    callObj("shimu_my_orders", p, onResult)
}

fun QookixApi.shimuDownloadFile(
    url: String,
    fileName: String? = null,
    fileId: Long? = null,
    onResult: (Result<JSONObject>) -> Unit,
) {
    val p = JSONObject().put("url", url)
    if (!fileName.isNullOrEmpty()) p.put("fileName", fileName)
    if (fileId != null && fileId > 0) p.put("fileId", fileId)
    callObj("shimu_download_file", p, onResult)
}

fun QookixApi.copyFileToInstanceSchematics(
    sourcePath: String,
    instanceId: String,
    filename: String? = null,
    onResult: (Result<String>) -> Unit,
) {
    val p = JSONObject()
        .put("sourcePath", sourcePath)
        .put("instanceId", instanceId)
    if (!filename.isNullOrEmpty()) p.put("filename", filename)
    call("copy_file_to_instance_schematics", p, onResult)
}
