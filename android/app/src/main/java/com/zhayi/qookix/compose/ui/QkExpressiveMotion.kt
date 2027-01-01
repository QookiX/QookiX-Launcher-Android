package com.zhayi.qookix.compose.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FolderDelete
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.ListAlt
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PersonRemove
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SyncAlt
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * 单个循环图标帧（图标 + 主色）。
 */
data class MorphIconFrame(
    val icon: ImageVector,
    val tint: Color,
)

/**
 * 1) Material 3 Expressive 风格循环变形图标（类似 Google Files 永久删除弹窗顶部动画）。
 */
@Composable
fun QkMorphingIcon(
    frames: List<MorphIconFrame>,
    modifier: Modifier = Modifier,
    badgeSize: Dp = 56.dp,
    iconSize: Dp = 28.dp,
    intervalMs: Long = 1_300L,
    badgeColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
) {
    if (frames.isEmpty()) return
    var index by remember(frames) { mutableIntStateOf(0) }
    val spin = remember { Animatable(0f) }

    LaunchedEffect(frames, intervalMs) {
        if (frames.size <= 1) return@LaunchedEffect
        while (true) {
            delay(intervalMs)
            index = (index + 1) % frames.size
            spin.snapTo(-22f)
            spin.animateTo(
                targetValue = 0f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
            )
        }
    }

    Box(
        modifier = modifier
            .size(badgeSize)
            .clip(CircleShape)
            .background(badgeColor),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = index,
            transitionSpec = {
                (fadeIn(tween(240)) + scaleIn(
                    initialScale = 0.62f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMediumLow,
                    ),
                )) togetherWith (fadeOut(tween(180)) + scaleOut(targetScale = 0.62f, animationSpec = tween(180)))
            },
            label = "qk_morph_icon",
        ) { i ->
            val frame = frames[i % frames.size]
            Icon(
                imageVector = frame.icon,
                contentDescription = null,
                tint = frame.tint,
                modifier = Modifier
                    .size(iconSize)
                    .graphicsLayer { rotationZ = spin.value },
            )
        }
    }
}

/**
 * 1b) 「水果忍者式斜切下落」删除动画：
 * 图标渐显落位 → 横向随机小角度（±15° 内）一刀划开 → 上下两半同时下落（下快上慢、微歪分离），直接落出画面。
 */
@Composable
fun QkShredIcon(
    frames: List<MorphIconFrame>,
    modifier: Modifier = Modifier,
    size: Dp = 64.dp,
    iconSize: Dp = 46.dp,
) {
    if (frames.isEmpty()) return
    // 每轮随机一个小幅横向切角（-15°..15°）与轻微水平偏移方向
    var index by remember(frames) { mutableIntStateOf(0) }
    val tilts = remember { listOf(-12f, 10f, -8f, 14f, -15f, 7f) }
    val progress = remember { Animatable(0f) }

    LaunchedEffect(frames) {
        while (true) {
            progress.snapTo(0f)
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 1_350, easing = LinearEasing),
            )
            index = (index + 1) % frames.size
        }
    }

    val p = progress.value
    // 0.00..0.18 渐显出现；0.18..0.28 一刀划开；0.28..0.84 两半同时重力下落（下快上慢）落出画面；0.84..1.00 留白
    val enterAlpha = (p / 0.16f).coerceIn(0f, 1f)
    val enterScale = 0.86f + 0.14f * FastOutSlowInEasing.transform((p / 0.18f).coerceIn(0f, 1f))
    val cutSweep = ((p - 0.18f) / 0.08f).coerceIn(0f, 1f)
    val fallT = ((p - 0.26f) / 0.58f).coerceIn(0f, 1f)
    val topFall = fallT * fallT
    val botFall = Math.pow(fallT.toDouble(), 1.8).toFloat()
    // 刀锋切完后直接从 3dp 缝宽平滑拉开（不再先闭合再张开，消除「切了两下」的错觉）
    val gapHalf = 0.032f + FastOutSlowInEasing.transform((fallT / 0.25f).coerceIn(0f, 1f)) * 0.048f
    val exitFade = 1f - ((p - 0.72f) / 0.14f).coerceIn(0f, 1f)

    val frame = frames[index % frames.size]
    val cutAngle = tilts[index % tilts.size]
    // 固定挂载两个常驻图层（不在切开瞬间切换 if/else 分支重建视图，彻底消除切开时的掉帧卡顿）
    val bgColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val isFalling = cutSweep >= 1f
    val isCutting = cutSweep > 0f && cutSweep < 1f
    val enterTilt = cutAngle * (0.35f + 0.65f * FastOutSlowInEasing.transform((p / 0.18f).coerceIn(0f, 1f)))
    val topRot = if (isFalling) cutAngle - 8f * topFall else enterTilt
    val botRot = if (isFalling) cutAngle + 10f * botFall else enterTilt
    val curScale = if (isFalling || isCutting) 1f else enterScale
    val curAlpha = if (isFalling) exitFade else enterAlpha

    Box(
        modifier = modifier
            .size(width = size, height = size)
            .drawWithContent {
                clipRect(left = -60f, top = -60f, right = this.size.width + 60f, bottom = this.size.height * 0.96f) {
                    this@drawWithContent.drawContent()
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        // 上半截（切开前画完整图标；切开中画上半刀锋线；切开后画上半下落）
        Box(
            modifier = Modifier
                .size(iconSize)
                .graphicsLayer {
                    scaleX = curScale; scaleY = curScale
                    rotationZ = topRot
                    translationX = if (isFalling) -this.size.width * 0.10f * topFall else 0f
                    translationY = if (isFalling) this.size.height * 1.15f * topFall else 0f
                    alpha = curAlpha
                }
                .drawWithContent {
                    if (isFalling) {
                        clipRect(left = -20f, top = -20f, right = this.size.width + 20f, bottom = (this.size.height * (0.50f - gapHalf)).coerceAtLeast(0f)) {
                            this@drawWithContent.drawContent()
                        }
                    } else {
                        this@drawWithContent.drawContent()
                        if (isCutting) {
                            val midY = this.size.height * 0.50f
                            drawLine(color = bgColor, start = Offset(-8f, midY), end = Offset(this.size.width * cutSweep, midY), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) { Icon(imageVector = frame.icon, contentDescription = null, tint = frame.tint, modifier = Modifier.size(iconSize)) }
        // 下半截（仅在切开完成后显示，常驻节点不重建）
        Box(
            modifier = Modifier
                .size(iconSize)
                .graphicsLayer {
                    rotationZ = botRot
                    translationX = this.size.width * 0.08f * botFall
                    translationY = this.size.height * 1.55f * botFall
                    alpha = if (isFalling) exitFade else 0f
                }
                .drawWithContent {
                    if (isFalling) {
                        clipRect(left = -20f, top = (this.size.height * (0.50f + gapHalf)).coerceAtMost(this.size.height), right = this.size.width + 20f, bottom = this.size.height + 20f) {
                            this@drawWithContent.drawContent()
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) { Icon(imageVector = frame.icon, contentDescription = null, tint = frame.tint, modifier = Modifier.size(iconSize)) }
    }
}

/** 预设：删除实例 / 文件（一刀劈开 + 碎纸消失）。 */
@Composable
fun QkDeleteInstanceIcon(modifier: Modifier = Modifier) {
    QkShredIcon(
        modifier = modifier,
        frames = listOf(
            MorphIconFrame(Icons.Rounded.FolderDelete, Color(0xFFF6C445)),
            MorphIconFrame(Icons.Rounded.Extension, Color(0xFF56C97D)),
            MorphIconFrame(Icons.Rounded.Public, Color(0xFF5EA8FF)),
            MorphIconFrame(Icons.Rounded.DeleteForever, Color(0xFFEF6C66)),
        ),
    )
}

/** 预设：删除云端快照（一刀劈开 + 碎纸消失）。 */
@Composable
fun QkDeleteCloudIcon(modifier: Modifier = Modifier) {
    QkShredIcon(
        modifier = modifier,
        frames = listOf(
            MorphIconFrame(Icons.Rounded.CloudOff, Color(0xFF5EA8FF)),
            MorphIconFrame(Icons.Rounded.Inventory2, Color(0xFFF6C445)),
            MorphIconFrame(Icons.Rounded.DeleteForever, Color(0xFFEF6C66)),
        ),
    )
}

/** 预设：删除账号（一刀劈开 + 碎纸消失）。 */
@Composable
fun QkDeleteAccountIcon(modifier: Modifier = Modifier) {
    QkShredIcon(
        modifier = modifier,
        frames = listOf(
            MorphIconFrame(Icons.Rounded.PersonRemove, Color(0xFFEF6C66)),
            MorphIconFrame(Icons.Rounded.Key, Color(0xFFF6C445)),
            MorphIconFrame(Icons.Rounded.Shield, Color(0xFF5EA8FF)),
        ),
    )
}

/** 预设：断开云同步 / 解除绑定授权（一刀劈开 + 滑落消失）。 */
@Composable
fun QkDisconnectIcon(modifier: Modifier = Modifier) {
    QkShredIcon(
        modifier = modifier,
        frames = listOf(
            MorphIconFrame(Icons.Rounded.LinkOff, Color(0xFF5EA8FF)),
            MorphIconFrame(Icons.Rounded.Key, Color(0xFFF6C445)),
            MorphIconFrame(Icons.Rounded.CloudOff, Color(0xFF9AA4B2)),
        ),
    )
}

/** 预设：发现新版本更新。 */
@Composable
fun QkUpdateIcon(modifier: Modifier = Modifier) {
    QkMorphingIcon(
        modifier = modifier,
        frames = listOf(
            MorphIconFrame(Icons.Rounded.SystemUpdate, MaterialTheme.colorScheme.primary),
            MorphIconFrame(Icons.Rounded.AutoAwesome, Color(0xFFF6C445)),
            MorphIconFrame(Icons.Rounded.Download, Color(0xFF56C97D)),
        ),
    )
}

/** 预设：上次启动失败提示。 */
@Composable
fun QkLaunchFailIcon(modifier: Modifier = Modifier) {
    QkMorphingIcon(
        modifier = modifier,
        frames = listOf(
            MorphIconFrame(Icons.Rounded.WarningAmber, Color(0xFFF5A623)),
            MorphIconFrame(Icons.Rounded.Description, Color(0xFF5EA8FF)),
            MorphIconFrame(Icons.Rounded.Build, Color(0xFFEF6C66)),
        ),
    )
}

/** 预设：首次启动组件准备。 */
@Composable
fun QkSetupLoadingIcon(modifier: Modifier = Modifier, badgeSize: Dp = 20.dp, iconSize: Dp = 13.dp) {
    QkMorphingIcon(
        modifier = modifier, badgeSize = badgeSize, iconSize = iconSize, intervalMs = 950L,
        frames = listOf(
            MorphIconFrame(Icons.Rounded.Extension, Color(0xFF56C97D)),
            MorphIconFrame(Icons.Rounded.Memory, Color(0xFF5EA8FF)),
            MorphIconFrame(Icons.Rounded.Inventory2, Color(0xFFF6C445)),
            MorphIconFrame(Icons.Rounded.Bolt, Color(0xFFFF9F43)),
        ),
    )
}

/** 预设：内容中心搜索加载。 */
@Composable
fun QkBrowseLoadingIcon(modifier: Modifier = Modifier, badgeSize: Dp = 22.dp, iconSize: Dp = 14.dp) {
    QkMorphingIcon(
        modifier = modifier, badgeSize = badgeSize, iconSize = iconSize, intervalMs = 950L,
        frames = listOf(
            MorphIconFrame(Icons.Rounded.Search, MaterialTheme.colorScheme.primary),
            MorphIconFrame(Icons.Rounded.Extension, Color(0xFF56C97D)),
            MorphIconFrame(Icons.Rounded.Palette, Color(0xFFF6C445)),
            MorphIconFrame(Icons.Rounded.AutoAwesome, Color(0xFFFF9F43)),
            MorphIconFrame(Icons.Rounded.Public, Color(0xFF5EA8FF)),
        ),
    )
}

/** 预设：局域网直传 / 内网穿透连接。 */
@Composable
fun QkLanLoadingIcon(modifier: Modifier = Modifier, badgeSize: Dp = 56.dp, iconSize: Dp = 28.dp) {
    QkMorphingIcon(
        modifier = modifier, badgeSize = badgeSize, iconSize = iconSize, intervalMs = 1_000L,
        frames = listOf(
            MorphIconFrame(Icons.Rounded.Wifi, Color(0xFF5EA8FF)),
            MorphIconFrame(Icons.Rounded.QrCode2, Color(0xFFF6C445)),
            MorphIconFrame(Icons.Rounded.Hub, Color(0xFF56C97D)),
            MorphIconFrame(Icons.Rounded.SyncAlt, Color(0xFFFF9F43)),
        ),
    )
}

/** 预设：投影预览解析。 */
@Composable
fun QkSchematicLoadingIcon(modifier: Modifier = Modifier, badgeSize: Dp = 56.dp, iconSize: Dp = 28.dp) {
    QkMorphingIcon(
        modifier = modifier, badgeSize = badgeSize, iconSize = iconSize, intervalMs = 1_000L,
        frames = listOf(
            MorphIconFrame(Icons.Rounded.ViewInAr, Color(0xFF5EA8FF)),
            MorphIconFrame(Icons.Rounded.Layers, Color(0xFF56C97D)),
            MorphIconFrame(Icons.Rounded.ListAlt, Color(0xFFF6C445)),
            MorphIconFrame(Icons.Rounded.Brush, Color(0xFFFF9F43)),
        ),
    )
}

/**
 * 2) Material 3 Expressive 形状变形加载器（Shape Morphing LoadingIndicator）。
 * 纯 Canvas 极坐标参数插值 + 弹簧节奏，零额外依赖。
 */
@Composable
fun QkShapeLoadingIndicator(
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    color: Color = MaterialTheme.colorScheme.primary,
    containerColor: Color = Color.Transparent,
) {
    val shapes = remember {
        listOf(
            // (瓣数, 振幅, 椭圆拉长比)
            Triple(4, 0.20f, 1.0f),  // 四叶草
            Triple(8, 0.12f, 1.0f),  // 八角曲奇
            Triple(4, 0.10f, 1.0f),  // 圆角方
            Triple(2, 0.14f, 0.88f), // 胶囊椭圆
            Triple(6, 0.18f, 1.0f),  // 六瓣花
            Triple(0, 0.00f, 1.0f),  // 圆形
        )
    }
    val animEnabled = com.zhayi.qookix.compose.motion.QkMotionPolicy.animationsEnabled
    var stage by remember { mutableIntStateOf(0) }
    val morph = remember { Animatable(0f) }
    val angle = if (animEnabled) {
        val infinite = rememberInfiniteTransition(label = "qk_shape_rot")
        infinite.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 4_200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "qk_shape_angle",
        ).value
    } else {
        0f
    }

    LaunchedEffect(animEnabled) {
        if (!animEnabled) return@LaunchedEffect
        while (true) {
            delay(520L)
            morph.snapTo(0f)
            morph.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = 0.62f,
                    stiffness = Spring.StiffnessMediumLow,
                ),
            )
            stage = (stage + 1) % shapes.size
            morph.snapTo(0f)
        }
    }

    val from = shapes[stage % shapes.size]
    val to = shapes[(stage + 1) % shapes.size]
    val t = morph.value.coerceIn(0f, 1.25f)

    Box(
        modifier = modifier
            .size(size)
            .let { if (containerColor != Color.Transparent) it.clip(CircleShape).background(containerColor) else it },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(if (containerColor != Color.Transparent) size * 0.66f else size)) {
            val w = this.size.width
            val h = this.size.height
            val cx = w / 2f
            val cy = h / 2f
            val baseR = min(w, h) * 0.40f
            val steps = 72
            val path = Path()

            rotate(degrees = angle, pivot = Offset(cx, cy)) {
                for (i in 0..steps) {
                    val theta = (i.toFloat() / steps) * (2f * PI.toFloat())
                    val rFrom = baseR * (1f + from.second * cos(from.first * theta))
                    val rTo = baseR * (1f + to.second * cos(to.first * theta))
                    val r = rFrom + (rTo - rFrom) * t
                    val stretch = from.third + (to.third - from.third) * t
                    val x = cx + r * cos(theta)
                    val y = cy + r * stretch * sin(theta)
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()
                drawPath(path = path, color = color)
            }
        }
    }
}

/**
 * 3) Material 3 Expressive 波浪进度条（WavyProgressIndicator）。
 * - `progress` in `0f..1f`：已完成段呈平滑匀速正弦波，留出 MD3E 间隔后未完成段呈浅色直线。
 * - `progress < 0f`：不确定态，浅色轨道上有一段波浪平滑从左向右滑过。
 */
@Composable
fun QkWavyProgressIndicator(
    progress: Float,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    strokeWidth: Dp = 3.dp,
    amplitude: Dp = 1.8.dp,
) {
    val animEnabled = com.zhayi.qookix.compose.motion.QkMotionPolicy.animationsEnabled
    val phase = if (animEnabled) {
        val infinite = rememberInfiniteTransition(label = "qk_wavy")
        infinite.animateFloat(
            initialValue = 0f,
            targetValue = (2f * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1_000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "qk_wavy_phase",
        ).value
    } else {
        0f
    }
    val slide = if (animEnabled && progress < 0f) {
        val infinite = rememberInfiniteTransition(label = "qk_wavy_indet")
        infinite.animateFloat(
            initialValue = -0.35f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1_400, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "qk_wavy_slide",
        ).value
    } else {
        0f
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(amplitude * 2 + strokeWidth + 2.dp),
    ) {
        val w = size.width
        val cy = size.height / 2f
        val strokePx = strokeWidth.toPx()
        val ampPx = amplitude.toPx()
        val wavelength = 32.dp.toPx()
        val gapPx = 4.dp.toPx()
        val step = 1.5.dp.toPx()

        val segStart: Float
        val segEnd: Float
        if (progress < 0f) {
            // 不确定态：完整轨道 + 滑过的波浪段
            drawLine(
                color = trackColor,
                start = Offset(0f, cy),
                end = Offset(w, cy),
                strokeWidth = strokePx,
                cap = StrokeCap.Round,
            )
            segStart = (w * slide).coerceIn(0f, w)
            segEnd = (w * (slide + 0.35f)).coerceIn(0f, w)
        } else {
            val clamped = progress.coerceIn(0f, 1f)
            segStart = 0f
            segEnd = w * clamped
            val trackStart = (segEnd + if (segEnd > 0.5f) gapPx else 0f).coerceAtMost(w)
            if (trackStart < w) {
                drawLine(
                    color = trackColor,
                    start = Offset(trackStart, cy),
                    end = Offset(w, cy),
                    strokeWidth = strokePx,
                    cap = StrokeCap.Round,
                )
            }
        }

        if (segEnd - segStart > 0.5f) {
            val path = Path()
            var x = segStart
            var first = true
            while (x <= segEnd) {
                val y = cy + ampPx * sin((x / wavelength) * (2f * PI.toFloat()) - phase)
                if (first) {
                    path.moveTo(x, y)
                    first = false
                } else {
                    path.lineTo(x, y)
                }
                x += step
            }
            val endY = cy + ampPx * sin((segEnd / wavelength) * (2f * PI.toFloat()) - phase)
            path.lineTo(segEnd, endY)
            drawPath(
                path = path,
                color = color,
                style = Stroke(width = strokePx, cap = StrokeCap.Round),
            )
        }
    }
}
