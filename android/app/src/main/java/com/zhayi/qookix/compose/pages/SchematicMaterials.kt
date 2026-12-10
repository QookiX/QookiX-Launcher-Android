package com.zhayi.qookix.compose.pages

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import org.json.JSONObject
import java.io.File

/**
 * 投影预览的材质资源（从客户端 jar 提取、按版本缓存的图集 + 面映射）。
 *
 * ## 为什么只映射「顶 / 底 / 侧」三张
 *
 * 桌面端有完整模型管线（deepslate 重建 elements、cullface、非立方体几何），
 * 手机上没有 JS 运行时。这里退一步：只认整方块（`cube`），三面各取一张贴图；
 * 楼梯/台阶/栅栏这些非整方块继续走纯色 —— 建筑投影里绝大多数是整方块。
 *
 * ## 内存
 *
 * 图集是一张 PNG（常见 4096×几百像素），解码后约十几 MB。只加载一次，
 * 由页面级 `remember` 持有，离开预览页随组合销毁。坐标都在图集像素空间，
 * 渲染时再换算成 UV / 仿射矩阵。
 */
internal class SchematicMaterials(
    val atlas: Bitmap,
    private val layout: Map<String, IntArray>,
    private val faces: Map<String, Face>,
    /** 方块名 → 中文名（来自客户端 zh_cn.json，可能为空）。 */
    private val names: Map<String, String>,
) {
    /** 一个方块三面用的图集贴图键（如 `block/oak_planks`）。 */
    data class Face(
        val up: String,
        val down: String,
        val side: String,
        val cube: Boolean,
    )

    fun face(blockName: String): Face? = faces[blockName]

    /** 贴图在图集里的像素矩形 `[x, y, w, h]`。 */
    fun rect(textureKey: String): IntArray? = layout[textureKey]

    /** 清单里显示的方块名：有中文用中文，否则 null（调用方回退 ID）。 */
    fun displayName(blockName: String): String? = names[blockName]?.takeIf { it.isNotBlank() }

    /**
     * 清单行首的小图标：优先侧面纹理（草方块有草边、玻璃有框，比顶面更好认），
     * 没有侧面就退顶面；都没有返回 null，调用方画纯色块。
     */
    fun iconRect(blockName: String): IntArray? {
        val face = faces[blockName] ?: return null
        return layout[face.side] ?: layout[face.up]
    }

    companion object {
        private const val TAG = "QkSchematicMat"

        /**
         * 从缓存目录加载（Rust 已把 `texture-atlas.png` / `texture-layout.json` /
         * `block-faces.json` 写好）。任何一步失败都返回 null —— 调用方回退纯色，
         * 不能让材质问题把预览整个搞挂。
         */
        fun load(root: String): SchematicMaterials? {
            return runCatching {
                val dir = File(root)
                val atlasFile = File(dir, "texture-atlas.png")
                val layoutFile = File(dir, "texture-layout.json")
                val facesFile = File(dir, "block-faces.json")
                if (!atlasFile.isFile || !layoutFile.isFile || !facesFile.isFile) {
                    Log.w(TAG, "材质文件不全，回退纯色：$root")
                    return null
                }
                val namesFile = File(dir, "block-names.json")
                val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
                val atlas = BitmapFactory.decodeFile(atlasFile.absolutePath, opts)
                    ?: return null

                val layoutObj = JSONObject(layoutFile.readText())
                val layout = HashMap<String, IntArray>(layoutObj.length() * 2)
                val keys = layoutObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val a = layoutObj.optJSONArray(k) ?: continue
                    if (a.length() < 4) continue
                    layout[k] = intArrayOf(a.optInt(0), a.optInt(1), a.optInt(2), a.optInt(3))
                }

                val facesObj = JSONObject(facesFile.readText())
                val faces = HashMap<String, Face>(facesObj.length() * 2)
                val fkeys = facesObj.keys()
                while (fkeys.hasNext()) {
                    val k = fkeys.next()
                    val o = facesObj.optJSONObject(k) ?: continue
                    val up = o.optString("up")
                    val down = o.optString("down")
                    val side = o.optString("side")
                    if (up.isBlank() || down.isBlank() || side.isBlank()) continue
                    faces[k] = Face(up, down, side, o.optBoolean("cube", false))
                }
                val names = HashMap<String, String>()
                if (namesFile.isFile) {
                    val namesObj = runCatching { JSONObject(namesFile.readText()) }.getOrNull()
                    if (namesObj != null) {
                        val nkeys = namesObj.keys()
                        while (nkeys.hasNext()) {
                            val k = nkeys.next()
                            val v = namesObj.optString(k)
                            if (v.isNotBlank()) names[k] = v
                        }
                    }
                }
                Log.i(
                    TAG,
                    "材质就绪：图集 ${atlas.width}×${atlas.height}，贴图 ${layout.size}，方块 ${faces.size}，中文名 ${names.size}",
                )
                SchematicMaterials(atlas, layout, faces, names)
            }.getOrNull()
        }
    }
}
