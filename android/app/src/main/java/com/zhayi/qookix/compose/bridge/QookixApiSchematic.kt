package com.zhayi.qookix.compose.bridge

import org.json.JSONObject

/**
 * 投影预览域（.litematic / .schem）。
 *
 * 后端在 `src-tauri/src/schematic.rs`：
 *   · `schematic_open`   解析文件 → manifest（尺寸 / 材料用量 / 区域）
 *   · `schematic_voxels` 导出**降采样体素**（base64，每体素 4 字节 [x,y,z,colorIndex]）
 *   · `schematic_close`  释放会话（整份投影留在 Rust 内存里，最多 2 份）
 *
 * 为什么不是逐区块拉原始方块：桌面端那么做是因为 three.js 要自己生成 mesh；
 * 手机只有固定视角，一次拿降采样结果就够，省掉几千次 JNI 往返。
 */

/** 打开实例里的投影文件（相对路径相对实例根）。 */
fun QookixApi.openInstanceSchematic(
    instanceId: String,
    relativePath: String,
    onResult: (Result<JSONObject>) -> Unit,
) {
    val p = JSONObject()
        .put(
            "source",
            JSONObject()
                .put("kind", "instance")
                .put("instanceId", instanceId)
                .put("relativePath", relativePath),
        )
    callObj("schematic_open", p, onResult)
}

/**
 * 打开任意绝对路径的投影文件（例如拾木帖子附件下载到缓存后的预览）。
 * 后端 `SchematicSource::External { path }` 直接读文件，不依赖实例目录。
 */
fun QookixApi.openExternalSchematic(
    path: String,
    onResult: (Result<JSONObject>) -> Unit,
) {
    val p = JSONObject()
        .put("source", JSONObject().put("kind", "external").put("path", path))
    callObj("schematic_open", p, onResult)
}

/**
 * 取固定视角渲染用的体素。
 *
 * @param maxAxis 成品最长边的体素数（后端会 clamp 到 8..128）；
 *   投影越大、这个值越小，越不容易卡，但也越糊。
 */
fun QookixApi.schematicVoxels(
    sessionId: String,
    maxAxis: Int = 64,
    onResult: (Result<JSONObject>) -> Unit,
) {
    val p = JSONObject()
        .put("sessionId", sessionId)
        .put("maxAxis", maxAxis)
    callObj("schematic_voxels", p, onResult)
}

/** 关闭会话（退出预览页时调，否则 Rust 里最多两份投影常驻内存）。 */
fun QookixApi.closeSchematic(
    sessionId: String,
    onResult: (Result<JSONObject>) -> Unit = {},
) {
    callObj("schematic_close", JSONObject().put("sessionId", sessionId), onResult)
}

/**
 * 确保投影材质资源就绪（首次会解客户端 jar，几十秒；之后读缓存）。
 *
 * 返回的是三个**文件路径**而不是图集内容：图集是几 MB 的 PNG，
 * 走 JNI 传 base64 既慢又容易触发流量保护。Kotlin 直接 `decodeFile` 即可。
 */
fun QookixApi.ensureSchematicResources(
    onResult: (Result<JSONObject>) -> Unit,
) {
    callObj("schematic_resources", JSONObject(), onResult)
}
