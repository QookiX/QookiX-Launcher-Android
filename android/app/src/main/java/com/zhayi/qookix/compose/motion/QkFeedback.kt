package com.zhayi.qookix.compose.motion

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.delay

private const val PRESSED_SCALE = QookiX.PRESS_SCALE
private const val PRESSED_SCALE_SMALL = 0.90f
private const val PRESSED_ALPHA = 0.75f

/**
 * 按下缩放（遵循 [QkMotionPolicy.animationsEnabled]，关动效时无缩放）。
 * 使用非累加布尔态 + 离屏兜底，防止列表重排/翻页吞掉 Release 导致卡片永久停在缩小态。
 */
fun Modifier.pressScale(
    interactionSource: MutableInteractionSource,
    small: Boolean = false,
): Modifier = composed {
    if (!QkMotionPolicy.animationsEnabled) return@composed this
    var pressed by remember { mutableStateOf(false) }
    var pointerDown by remember { mutableStateOf(false) }
    LaunchedEffect(interactionSource) {
        try {
            interactionSource.interactions.collect { ev ->
                when (ev) {
                    is PressInteraction.Press -> pressed = true
                    is PressInteraction.Release, is PressInteraction.Cancel -> pressed = false
                }
            }
        } finally {
            pressed = false
        }
    }
    LaunchedEffect(pressed, pointerDown) {
        if (pressed && !pointerDown) {
            delay(140L)
            if (!pointerDown) pressed = false
        }
    }
    val scale by animateFloatAsState(
        targetValue = if (pressed) {
            if (small) PRESSED_SCALE_SMALL else PRESSED_SCALE
        } else {
            1f
        },
        animationSpec = QookiX.pressSpec(),
        label = "pressScale",
    )
    this
        .pointerInput(Unit) {
            try {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Final)
                        pointerDown = event.changes.any { it.pressed }
                    }
                }
            } finally {
                pointerDown = false
                pressed = false
            }
        }
        .scale(scale)
}

/** 按下透明度（遵循无障碍与动效策略，无过冲）。 */
fun Modifier.pressAlpha(
    interactionSource: MutableInteractionSource,
): Modifier = composed {
    if (!QkMotionPolicy.animationsEnabled) return@composed this
    var pressed by remember { mutableStateOf(false) }
    var pointerDown by remember { mutableStateOf(false) }
    LaunchedEffect(interactionSource) {
        try {
            interactionSource.interactions.collect { ev ->
                when (ev) {
                    is PressInteraction.Press -> pressed = true
                    is PressInteraction.Release, is PressInteraction.Cancel -> pressed = false
                }
            }
        } finally {
            pressed = false
        }
    }
    LaunchedEffect(pressed, pointerDown) {
        if (pressed && !pointerDown) {
            delay(140L)
            if (!pointerDown) pressed = false
        }
    }
    val alpha by animateFloatAsState(
        targetValue = if (pressed) PRESSED_ALPHA else 1f,
        animationSpec = QookiX.fastEffectsSpec(),
        label = "pressAlpha",
    )
    this
        .pointerInput(Unit) {
            try {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Final)
                        pointerDown = event.changes.any { it.pressed }
                    }
                }
            } finally {
                pointerDown = false
                pressed = false
            }
        }
        .alpha(alpha)
}

/** 选中态缩放（遵循动效策略与快空间弹簧）。 */
fun Modifier.selectedScale(selected: Boolean): Modifier = composed {
    if (!QkMotionPolicy.animationsEnabled) return@composed this
    val scale by animateFloatAsState(
        targetValue = if (selected) 1.04f else 1f,
        animationSpec = QookiX.fastSpatialSpec(),
        label = "selectedScale",
    )
    this.scale(scale)
}
