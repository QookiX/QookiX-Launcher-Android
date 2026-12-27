package com.zhayi.qookix.compose.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.zhayi.qookix.R
import com.zhayi.qookix.compose.motion.QkMotionPolicy
import com.zhayi.qookix.compose.motion.QookiX
import com.zhayi.qookix.compose.motion.qkExpandVertically
import com.zhayi.qookix.compose.motion.qkShrinkVertically
import com.zhayi.qookix.compose.theme.QkSpacing
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 点击与滑动共用页面的选中状态，手势停稳后才切换业务状态。
 * [pagerState] 可由调用方与页签栏共享，页数必须与 [tabs] 一致。
 */
@Composable
fun <T> QkTabContent(
    tabs: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    skipInterveningPages: Boolean = false,
    pagerState: PagerState? = null,
    content: @Composable (T) -> Unit,
) {
    val selectedIndex = tabs.indexOf(selected).coerceAtLeast(0)
    val pager = pagerState ?: rememberPagerState(initialPage = selectedIndex) { tabs.size }
    val selectTab by rememberUpdatedState(onSelect)
    val currentTabs by rememberUpdatedState(tabs)
    LaunchedEffect(pager, selectedIndex) {
        val distance = kotlin.math.abs(pager.settledPage - selectedIndex)
        if (pager.settledPage != selectedIndex) {
            // 触摸可以打断点击触发的滚动。独立子任务取消时，仍要继续观察手势。
            launch {
                when {
                    // 隔了好几个页签的点击（横屏很常见）：先跳到目标相邻页再平滑滑入，
                    // 既避免整屏扫过中间多页，又保留滑动过渡感而不生硬瞬切。
                    skipInterveningPages && distance > 1 && QkMotionPolicy.animationsEnabled -> {
                        val neighbor = if (pager.settledPage > selectedIndex) selectedIndex + 1 else selectedIndex - 1
                        pager.scrollToPage(neighbor.coerceIn(0, (tabs.size - 1).coerceAtLeast(0)))
                        pager.animateScrollToPage(selectedIndex)
                    }
                    QkMotionPolicy.animationsEnabled -> pager.animateScrollToPage(selectedIndex)
                    else -> pager.scrollToPage(selectedIndex)
                }
            }.join()
        }
        snapshotFlow { pager.settledPage }.collect { page ->
            if (page != selectedIndex) currentTabs.getOrNull(page)?.let(selectTab)
        }
    }
    HorizontalPager(
        state = pager,
        modifier = modifier,
        verticalAlignment = Alignment.Top,
    ) { page ->
        content(tabs[page])
    }
}

/** 统一的内容状态交叉淡入容器（加载 / 空态 / 错误 / 数据）。 */
@Composable
fun <T> QkStateCrossfade(
    targetState: T,
    modifier: Modifier = Modifier,
    label: String = "qkStateCrossfade",
    content: @Composable (T) -> Unit,
) {
    Crossfade(
        targetState = targetState,
        modifier = modifier,
        animationSpec = QookiX.effectsSpec(),
        label = label,
    ) { state ->
        content(state)
    }
}

/** 平滑进度条：确定进度走 [QookiX.progressSpec]，不确定进度展示统一指示器。 */
@Composable
fun QkProgressBar(
    progress: Float?,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = MaterialTheme.colorScheme.surfaceVariant,
) {
    if (progress == null) {
        LinearProgressIndicator(
            modifier = modifier.fillMaxWidth(),
            color = color,
            trackColor = trackColor,
            strokeCap = StrokeCap.Round,
            gapSize = 0.dp,
        )
    } else {
        val target = progress.coerceIn(0f, 1f)
        val animated by animateFloatAsState(
            targetValue = target,
            animationSpec = QookiX.progressSpec(),
            label = "qkProgress",
        )
        LinearProgressIndicator(
            progress = { if (QkMotionPolicy.animationsEnabled) animated else target },
            modifier = modifier.fillMaxWidth(),
            color = color,
            trackColor = trackColor,
            strokeCap = StrokeCap.Round,
            gapSize = 0.dp,
            drawStopIndicator = {},
        )
    }
}

/** 提示条 / 可展开区的平滑显现。 */
@Composable
fun QkBannerVisibility(
    visible: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = qkExpandVertically(),
        exit = qkShrinkVertically(),
    ) {
        content()
    }
}

/** 平滑旋转的展开指示箭头。 */
@Composable
fun QkExpandChevron(
    expanded: Boolean,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    val deg by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = QookiX.fastSpatialSpec(),
        label = "qkChevron",
    )
    val applied = if (QkMotionPolicy.animationsEnabled) deg else if (expanded) 180f else 0f
    Icon(
        imageVector = Icons.Filled.ExpandMore,
        contentDescription = contentDescription,
        tint = tint,
        modifier = modifier.rotate(applied),
    )
}

/**
 * 全应用统一的底部弹窗抽屉。
 *
 * 保持 `Dialog(decorFitsSystemWindows = false)`（不改用会顶出系统状态栏的 `ModalBottomSheet`）。
 */
@Composable
fun QkBottomSheetDialog(
    visible: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val animations = QkMotionPolicy.animationsEnabled
    var rendered by remember { mutableStateOf(visible) }
    LaunchedEffect(visible) {
        if (visible) rendered = true
        else if (!animations) rendered = false
    }
    if (!rendered) return

    val screenHeightDp = LocalConfiguration.current.screenHeightDp
    val sheetMaxHeight = (screenHeightDp * 0.85f).dp
    val startOffset = 96.dp.coerceAtMost((screenHeightDp * 0.15f).dp)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        var shown by remember { mutableStateOf(!animations) }
        // 关闭时先播退场再移除 Dialog；重开时也要把 shown 拉回 true，
        // 否则在退场 200ms 内快速重开会卡在透明/偏移状态。
        LaunchedEffect(visible) {
            if (visible) {
                shown = true
            } else {
                shown = false
                if (animations) delay(200)
                rendered = false
            }
        }
        val slide by animateDpAsState(
            targetValue = if (shown) 0.dp else startOffset,
            animationSpec = if (shown) QookiX.defaultSpatialSpec() else QookiX.layoutSpec(),
            label = "qkSheetSlide",
        )
        val fade by animateFloatAsState(
            targetValue = if (shown) 1f else 0f,
            animationSpec = QookiX.effectsSpec(),
            label = "qkSheetFade",
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
            contentAlignment = Alignment.BottomCenter,
        ) {
            // 遮罩层随抽屉一起淡入淡出
            Box(
                Modifier
                    .matchParentSize()
                    .background(Color.Black.copy(alpha = 0.36f * fade)),
            )
            Surface(
                modifier = modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { }
                    .heightIn(max = sheetMaxHeight)
                    .graphicsLayer {
                        alpha = fade.coerceIn(0f, 1f)
                        translationY = slide.toPx()
                    },
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = QkSpacing.lg)
                        .padding(top = QkSpacing.sm, bottom = 28.dp),
                    content = content,
                )
            }
        }
    }
}

/**
 * 全应用统一的对话框容器（替代原生 `AlertDialog`）。
 *
 * 带 [QookiX.defaultSpatialSpec] 弹簧缩放（0.92 -> 1.0）与 [QookiX.effectsSpec] 淡入，
 * 内容区支持 [animateContentSize] 平滑高度过渡（如加载态切换至结果/报错）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QkDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    shape: Shape = MaterialTheme.shapes.extraLarge,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.97f),
    iconContentColor: Color = MaterialTheme.colorScheme.secondary,
    titleContentColor: Color = MaterialTheme.colorScheme.onSurface,
    textContentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    properties: DialogProperties = DialogProperties(),
) {
    val cfg = LocalConfiguration.current
    val compactHeight = cfg.screenHeightDp < 480
    val maxDialogHeight = (cfg.screenHeightDp * 0.9f).dp
    val outerPad = if (compactHeight) QkSpacing.md else QkSpacing.xl
    val headGap = if (compactHeight) QkSpacing.sm else QkSpacing.md
    val bodyGap = if (compactHeight) QkSpacing.md else QkSpacing.xl
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = properties,
    ) {
        DialogWindowAnimations()
        Surface(
            modifier = modifier
                .widthIn(min = 280.dp, max = 560.dp)
                .heightIn(max = maxDialogHeight),
            shape = shape,
            color = containerColor,
            tonalElevation = 0.dp,
            shadowElevation = 8.dp,
        ) {
            Column(
                modifier = Modifier
                    .padding(outerPad)
                    .animateContentSize(animationSpec = QookiX.layoutSpec()),
            ) {
                if (icon != null) {
                    CompositionLocalProvider(LocalContentColor provides iconContentColor) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = headGap),
                            contentAlignment = Alignment.Center,
                        ) { icon() }
                    }
                }
                if (title != null) {
                    CompositionLocalProvider(LocalContentColor provides titleContentColor) {
                        ProvideTextStyle(if (compactHeight) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall) {
                            Box(
                                modifier = Modifier.padding(bottom = headGap),
                                contentAlignment = if (icon != null) Alignment.Center else Alignment.CenterStart,
                            ) { title() }
                        }
                    }
                }
                if (text != null) {
                    CompositionLocalProvider(LocalContentColor provides textContentColor) {
                        ProvideTextStyle(MaterialTheme.typography.bodyMedium) {
                            Box(
                                modifier = Modifier
                                    .weight(weight = 1f, fill = false)
                                    .padding(bottom = bodyGap),
                            ) { text() }
                        }
                    }
                }
                Box(modifier = Modifier.align(Alignment.End)) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs, Alignment.End),
                        verticalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                    ) {
                        dismissButton?.invoke()
                        confirmButton()
                    }
                }
            }
        }
    }
}

/** 给 Dialog 窗口挂上缩放+淡入/退出的窗口动画（退场由系统在窗口销毁时播放）。 */
@Composable
private fun DialogWindowAnimations() {
    if (!QkMotionPolicy.animationsEnabled) return
    val view = LocalView.current
    DisposableEffect(view) {
        val window = (view.parent as? DialogWindowProvider)?.window
        if (window != null) window.setWindowAnimations(R.style.QkDialogWindowAnimation)
        onDispose { }
    }
}
