package com.zhayi.qookix.compose

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 需要**跨页面即时生效**的界面偏好。
 *
 * ## 为什么不用 SharedPreferences 直接读
 *
 * `SharedPreferences` 的变化不会触发 Compose 重组。像「避让挖孔屏」这种开关，
 * 用户在外观页一拨，根布局的 padding 就要立刻跟着变 —— 必须是一个
 * `mutableStateOf`。
 *
 * ## 持久化在哪
 *
 * 真实值仍存在 SharedPreferences（`ComposeMainActivity.cutoutInsetPref()`），
 * 这里只是**内存镜像**：启动时读一次，改的时候同时写两处。
 * 这样既能在重启后保留，又能即时驱动界面。
 */
object UiPrefs {

    /**
     * 是否避让挖孔屏的 `displayCutout`。
     *
     * - `true`（默认）：横屏时给系统挖孔/刘海留出安全边距，内容不会被摄像头压住；
     * - `false`：完全铺满。挖孔屏机型上侧栏会被压住一部分，但视觉更「满」。
     *
     * 为什么要给开关：2026-10-28 加这个避让是为了修 issue #2 的遮挡问题，
     * 但它让四边都多出一点空白 —— 不是挖孔屏的设备上纯属浪费。
     * 用户 2026-10-29 要求能自己关掉。
     */
    var cutoutInset by mutableStateOf(true)

    /**
     * 是否启用背景泛光（主题色径向柔光 + 顶部高光）。
     *
     * 默认开启；关闭后只保留主题底色或用户设置的背景图。
     * 内存镜像保证外观页一拨立即刷新根布局；真实值在 SharedPreferences。
     */
    var ambientGlow by mutableStateOf(true)

    /** 是否启用卡片磨砂效果；关闭后卡片恢复接近实色。 */
    var cardFrosted by mutableStateOf(true)

    /** 卡片磨砂强度 0..100：越高越通透、模糊与高光越明显。 */
    var cardFrostedStrength by mutableStateOf(60)

    /** 背景整体亮度 50..150（100=默认）；同时作用于氛围背景与卡片内的模糊底图。 */
    var backgroundBrightness by mutableStateOf(100)
}

private const val UI_PREFS_NAME = "qookix_ui"
private const val KEY_AMBIENT_GLOW = "ambient_glow"
private const val KEY_CARD_FROSTED = "card_frosted"
private const val KEY_CARD_FROSTED_STRENGTH = "card_frosted_strength"
private const val KEY_BACKGROUND_BRIGHTNESS = "background_brightness"

/** 读取背景泛光偏好。放在 UiPrefs 里，避免再往 ComposeMainActivity 里堆偏好读写。 */
fun loadAmbientGlowPref(context: android.content.Context): Boolean =
    context.getSharedPreferences(UI_PREFS_NAME, android.content.Context.MODE_PRIVATE)
        .getBoolean(KEY_AMBIENT_GLOW, true)

fun saveAmbientGlowPref(context: android.content.Context, on: Boolean) {
    context.getSharedPreferences(UI_PREFS_NAME, android.content.Context.MODE_PRIVATE)
        .edit().putBoolean(KEY_AMBIENT_GLOW, on).apply()
}

fun loadCardFrostedPref(context: android.content.Context): Boolean =
    context.getSharedPreferences(UI_PREFS_NAME, android.content.Context.MODE_PRIVATE)
        .getBoolean(KEY_CARD_FROSTED, true)

fun saveCardFrostedPref(context: android.content.Context, on: Boolean) {
    context.getSharedPreferences(UI_PREFS_NAME, android.content.Context.MODE_PRIVATE)
        .edit().putBoolean(KEY_CARD_FROSTED, on).apply()
}

fun loadCardFrostedStrengthPref(context: android.content.Context): Int =
    context.getSharedPreferences(UI_PREFS_NAME, android.content.Context.MODE_PRIVATE)
        .getInt(KEY_CARD_FROSTED_STRENGTH, 60).coerceIn(0, 100)

fun saveCardFrostedStrengthPref(context: android.content.Context, value: Int) {
    context.getSharedPreferences(UI_PREFS_NAME, android.content.Context.MODE_PRIVATE)
        .edit().putInt(KEY_CARD_FROSTED_STRENGTH, value.coerceIn(0, 100)).apply()
}

fun loadBackgroundBrightnessPref(context: android.content.Context): Int =
    context.getSharedPreferences(UI_PREFS_NAME, android.content.Context.MODE_PRIVATE)
        .getInt(KEY_BACKGROUND_BRIGHTNESS, 100).coerceIn(50, 150)

fun saveBackgroundBrightnessPref(context: android.content.Context, value: Int) {
    context.getSharedPreferences(UI_PREFS_NAME, android.content.Context.MODE_PRIVATE)
        .edit().putInt(KEY_BACKGROUND_BRIGHTNESS, value.coerceIn(50, 150)).apply()
}
