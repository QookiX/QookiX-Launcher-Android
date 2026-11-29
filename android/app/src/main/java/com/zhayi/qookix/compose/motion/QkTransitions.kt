package com.zhayi.qookix.compose.motion

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.ui.Alignment

/**
 * 页面内与局部转场集合（Tab / 状态 / 折叠容器）。
 *
 * 所有 spec 均走 [QookiX] 且响应 [QkMotionPolicy]：系统关闭动画时自动退化为瞬时切换。
 * 整页切换仍保持 `PageHost` 的 `when (dest)` + [qkPageLayer]（避免 `AnimatedContent` 破坏 `LaunchedEffect`）。
 */

fun qkFadeIn(): EnterTransition =
    fadeIn(animationSpec = QookiX.fastEffectsSpec())

fun qkFadeOut(): ExitTransition =
    fadeOut(animationSpec = QookiX.fastEffectsSpec())

fun qkSlideInRight(): EnterTransition =
    slideInHorizontally(
        animationSpec = QookiX.defaultSpatialSpec(),
        initialOffsetX = { (it * 0.14f).toInt() },
    ) + fadeIn(QookiX.fastEffectsSpec())

fun qkSlideInLeft(): EnterTransition =
    slideInHorizontally(
        animationSpec = QookiX.defaultSpatialSpec(),
        initialOffsetX = { -(it * 0.14f).toInt() },
    ) + fadeIn(QookiX.fastEffectsSpec())

/** 无方向状态切换（加载中 / 错误 / 空态 / 内容）。 */
fun qkFadeThrough(): ContentTransform {
    if (!QkMotionPolicy.animationsEnabled) {
        return EnterTransition.None togetherWith ExitTransition.None
    }
    return fadeIn(QookiX.effectsSpec()) togetherWith fadeOut(QookiX.fastEffectsSpec())
}

/**
 * 同一批内容换排版的切换（卡片网格 ↔ 紧凑列表）。
 *
 * 两套密度差一倍（列宽 220dp ↔ 320dp），纯淡入淡出会看成「两页纸叠在一起」。
 * 进场缩到 0.96、出场放到 1.02，读起来是「同一批卡片在收拢」，而不是换了一页。
 * 高度变化交给 `AnimatedContent` 自带的 `SizeTransform`，这里只管透明度与缩放。
 */
fun qkLayoutMorph(): ContentTransform {
    if (!QkMotionPolicy.animationsEnabled) {
        return EnterTransition.None togetherWith ExitTransition.None
    }
    return (
        fadeIn(animationSpec = QookiX.effectsSpec()) +
            scaleIn(initialScale = 0.96f, animationSpec = QookiX.defaultSpatialSpec())
        ) togetherWith (
        fadeOut(animationSpec = QookiX.fastEffectsSpec()) +
            scaleOut(targetScale = 1.02f, animationSpec = QookiX.fastSpatialSpec())
        )
}

/** 提示条与折叠项单调展开（绝不过冲高度）。 */
fun qkExpandVertically(): EnterTransition =
    if (!QkMotionPolicy.animationsEnabled) {
        EnterTransition.None
    } else {
        expandVertically(
            animationSpec = QookiX.layoutSpec(),
            expandFrom = Alignment.Top,
        ) + fadeIn(QookiX.fastEffectsSpec())
    }

/** 提示条与折叠项单调收起。 */
fun qkShrinkVertically(): ExitTransition =
    if (!QkMotionPolicy.animationsEnabled) {
        ExitTransition.None
    } else {
        shrinkVertically(
            animationSpec = QookiX.layoutSpec(),
            shrinkTowards = Alignment.Top,
        ) + fadeOut(QookiX.fastEffectsSpec())
    }
