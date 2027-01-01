package com.zhayi.qookix.compose.pages

import org.json.JSONArray
import org.json.JSONObject

/**
 * 布局跨比例适配模式：
 * - [CLASSIC_DP]：A 模式，保留原始固定 dp 与 dynamicX/Y 锚点（Pojav / FCL 原样）
 * - [FRACTION]：B 模式，按屏幕宽/高百分比缩放按钮尺寸（跨 20:9 ↔ 4:3 不易重叠）
 * - [BY_HEIGHT]：C 模式，宽高统一按屏幕高度比例锁定（横屏不同宽度间不变形且体验最稳）
 */
internal enum class LayoutAdaptMode(val label: String) {
    CLASSIC_DP("A 经典 dp"),
    FRACTION("B 百分比"),
    BY_HEIGHT("C 按高度"),
}

/**
 * 无损转换布局 JSON 的尺寸适配字段。
 * 总是从原始基准 JSON 重新计算，避免反复切换模式累积舍入误差。
 */
internal fun adaptLayoutJson(
    baseJson: String,
    mode: LayoutAdaptMode,
    refWidthDp: Float,
    refHeightDp: Float,
): String {
    if (mode == LayoutAdaptMode.CLASSIC_DP) return baseJson
    if (refWidthDp <= 0f || refHeightDp <= 0f) return baseJson
    return runCatching {
        val root = JSONObject(baseJson)
        root.optJSONArray("mControlDataList")?.let { adaptButtonArray(it, mode, refWidthDp, refHeightDp) }
        root.optJSONArray("mJoystickDataList")?.let { adaptButtonArray(it, mode, refWidthDp, refHeightDp) }
        root.optJSONArray("mDrawerDataList")?.let { drawers ->
            for (i in 0 until drawers.length()) {
                val drawer = drawers.optJSONObject(i) ?: continue
                drawer.optJSONObject("properties")?.let { adaptSingleObject(it, mode, refWidthDp, refHeightDp) }
                drawer.optJSONArray("buttonProperties")?.let { adaptButtonArray(it, mode, refWidthDp, refHeightDp) }
            }
        }
        root.toString()
    }.getOrDefault(baseJson)
}

private fun adaptButtonArray(arr: JSONArray, mode: LayoutAdaptMode, refW: Float, refH: Float) {
    for (i in 0 until arr.length()) {
        val obj = arr.optJSONObject(i) ?: continue
        adaptSingleObject(obj, mode, refW, refH)
    }
}

private fun adaptSingleObject(obj: JSONObject, mode: LayoutAdaptMode, refW: Float, refH: Float) {
    val w = obj.optDouble("width", 0.0).toFloat()
    val h = obj.optDouble("height", 0.0).toFloat()
    if (w <= 0f || h <= 0f) return
    when (mode) {
        LayoutAdaptMode.CLASSIC_DP -> return
        LayoutAdaptMode.FRACTION -> {
            obj.put("widthFraction", (w / refW).coerceIn(0.01f, 1f).toDouble())
            obj.put("heightFraction", (h / refH).coerceIn(0.01f, 1f).toDouble())
            obj.put("widthRelativeToHeight", false)
            obj.put("heightRelativeToHeight", false)
        }
        LayoutAdaptMode.BY_HEIGHT -> {
            obj.put("widthFraction", (w / refH).coerceIn(0.01f, 1f).toDouble())
            obj.put("heightFraction", (h / refH).coerceIn(0.01f, 1f).toDouble())
            obj.put("widthRelativeToHeight", true)
            obj.put("heightRelativeToHeight", true)
        }
    }
}
