package com.zhayi.qookix.compose.bridge

import org.json.JSONObject

/** 获取 GitHub 云同步连接状态（connected / account / repoName / keepPerWorld）。 */
fun QookixApi.cloudSyncStatus(onResult: (Result<JSONObject>) -> Unit) =
    callObj("cloud_sync_status", null, onResult)

/** 发起 GitHub Device Flow 授权，返回 deviceCode / userCode / verificationUri / interval / expiresIn。 */
fun QookixApi.cloudSyncStartAuth(onResult: (Result<JSONObject>) -> Unit) =
    callObj("cloud_sync_start_auth", null, onResult)

/** 轮询 GitHub Device Flow 授权结果。 */
fun QookixApi.cloudSyncPollAuth(deviceCode: String, onResult: (Result<JSONObject>) -> Unit) =
    callObj("cloud_sync_poll_auth", JSONObject().put("deviceCode", deviceCode), onResult)

/** 用细粒度个人访问令牌连接（只授权单个仓库时使用）。 */
fun QookixApi.cloudSyncSetToken(token: String, onResult: (Result<JSONObject>) -> Unit) =
    callObj("cloud_sync_set_token", JSONObject().put("token", token), onResult)

/** 断开 GitHub 云同步授权（不删除云端仓库数据）。 */
fun QookixApi.cloudSyncDisconnect(onResult: (Result<String>) -> Unit = {}) =
    call("cloud_sync_disconnect", null, onResult)

/** 初始化/校验私有仓库 `Qookix-Saves` 与 `qookix.json` 标识文件。 */
fun QookixApi.cloudSyncInitRepo(onResult: (Result<JSONObject>) -> Unit) =
    callObj("cloud_sync_init_repo", null, onResult)

/** 查询指定世界的云同步信息与快照列表。 */
fun QookixApi.cloudSyncWorldInfo(
    instanceId: String,
    world: String,
    onResult: (Result<JSONObject>) -> Unit,
) = callObj(
    "cloud_sync_world_info",
    JSONObject().put("instanceId", instanceId).put("world", world),
    onResult,
)

/** 上传指定世界的云存档快照（进度通过 `cloud_sync://progress` 事件推送）。 */
fun QookixApi.cloudSyncUpload(
    instanceId: String,
    instanceName: String,
    world: String,
    worldName: String,
    gameVersion: String,
    onResult: (Result<JSONObject>) -> Unit,
) = callObj(
    "cloud_sync_upload",
    JSONObject()
        .put("instanceId", instanceId)
        .put("instanceName", instanceName)
        .put("world", world)
        .put("worldName", worldName)
        .put("gameVersion", gameVersion),
    onResult,
)

/** 列出云端仓库中的全部世界快照（跨实例/跨桌面端浏览模式）。 */
fun QookixApi.cloudSyncListAll(onResult: (Result<JSONObject>) -> Unit) =
    callObj("cloud_sync_list_all", null, onResult)

/** 从云端快照恢复世界（自动备份本地同名世界）。 */
fun QookixApi.cloudSyncRestore(
    instanceId: String,
    world: String,
    releaseId: Long,
    worldId: String? = null,
    onResult: (Result<JSONObject>) -> Unit,
) = callObj(
    "cloud_sync_restore",
    JSONObject()
        .put("instanceId", instanceId)
        .put("world", world)
        .put("releaseId", releaseId)
        .apply { if (!worldId.isNullOrBlank()) put("worldId", worldId) },
    onResult,
)

/** 删除云端指定的快照 Release。 */
fun QookixApi.cloudSyncDelete(
    releaseId: Long,
    tag: String? = null,
    onResult: (Result<String>) -> Unit = {},
) = call(
    "cloud_sync_delete",
    JSONObject()
        .put("releaseId", releaseId)
        .apply { if (!tag.isNullOrBlank()) put("tag", tag) },
    onResult,
)

/** 开关指定世界的自动同步标记。 */
fun QookixApi.cloudSyncSetAutoSync(
    instanceId: String,
    world: String,
    enabled: Boolean,
    onResult: (Result<String>) -> Unit = {},
) = call(
    "cloud_sync_set_auto_sync",
    JSONObject().put("instanceId", instanceId).put("world", world).put("enabled", enabled),
    onResult,
)

/** 设置每个世界在云端保留的快照份数（1~50，默认 5）。 */
fun QookixApi.cloudSyncSetKeepPerWorld(keep: Int, onResult: (Result<JSONObject>) -> Unit = {}) =
    callObj("cloud_sync_set_keep_per_world", JSONObject().put("keep", keep), onResult)
