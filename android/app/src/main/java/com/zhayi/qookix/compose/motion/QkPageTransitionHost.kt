package com.zhayi.qookix.compose.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.unit.dp
import com.zhayi.qookix.compose.shell.NavDestination

private class PageSnapshotLayers(val layers: Array<GraphicsLayer>) {
    var current = 0
    var lastDest: NavDestination? = null
}

private class PageSwitchSnapshot(val exit: GraphicsLayer?, val enter: GraphicsLayer)

/**
 * 页面切换宿主：在不保留旧页 Composable（避免 AnimatedContent 打断各页 LaunchedEffect）的前提下，
 * 通过 GraphicsLayer 双缓冲录制新旧页绘制指令，实现旧页淡出/位移的退场动画。
 *
 * - 新页仍由 [rememberPageTransition] 做进场；记录到当前 GraphicsLayer 后绘制；
 * - dest 变化的那一帧同步换到另一张图层，旧图层保留上一页最后一帧作为退场快照；
 * - 退场层不参与点击命中，只负责渲染。
 */
@Composable
fun QkPageTransitionHost(
    dest: NavDestination,
    kind: NavTransitionKind,
    pageTransition: PageTransitionState,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val layerA = rememberGraphicsLayer()
    val layerB = rememberGraphicsLayer()
    val holder = remember { PageSnapshotLayers(arrayOf(layerA, layerB)) }

    val snapshot = remember(dest) {
        val exit = if (holder.lastDest != null && holder.lastDest != dest) {
            val prev = holder.layers[holder.current]
            holder.current = 1 - holder.current
            prev
        } else {
            null
        }
        holder.lastDest = dest
        PageSwitchSnapshot(exit, holder.layers[holder.current])
    }

    val animations = QkMotionPolicy.animationsEnabled
    val exitProgress = remember(dest) {
        Animatable(if (snapshot.exit == null || !animations) 1f else 0f)
    }
    LaunchedEffect(dest) {
        if (snapshot.exit != null && animations) {
            exitProgress.animateTo(1f, QookiX.fastEffectsSpec())
        }
    }

    Box(modifier = modifier.fillMaxSize().clipToBounds()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .qkPageLayer(pageTransition)
                .drawWithContent {
                    snapshot.enter.record {
                        this@drawWithContent.drawContent()
                    }
                    drawLayer(snapshot.enter)
                },
        ) {
            content()
        }
        snapshot.exit?.let { exitLayer ->
            val p = exitProgress.value
            if (p < 0.999f) {
                val direction = when (kind) {
                    NavTransitionKind.Forward -> -1f
                    NavTransitionKind.Back -> 1f
                    NavTransitionKind.TopLevel -> 0f
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            alpha = (1f - p).coerceIn(0f, 1f)
                            translationX = direction * 12.dp.toPx() * p
                            translationY = if (direction == 0f) -8.dp.toPx() * p else 0f
                            scaleX = 1f - 0.015f * p
                            scaleY = 1f - 0.015f * p
                        }
                        .drawBehind { drawLayer(exitLayer) },
                )
            }
        }
    }
}
