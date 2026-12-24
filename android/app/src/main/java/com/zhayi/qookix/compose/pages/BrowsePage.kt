package com.zhayi.qookix.compose.pages

import com.zhayi.qookix.compose.theme.QkSpacing

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import com.zhayi.qookix.compose.motion.pressScale
import androidx.compose.foundation.clickable
import androidx.compose.material3.Button
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.State
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Constraints
import kotlin.math.roundToInt
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import com.zhayi.qookix.compose.motion.SharedHero
import com.zhayi.qookix.compose.motion.estimatedContentLanding
import com.zhayi.qookix.compose.motion.unclippedBoundsInWindow
import androidx.compose.ui.res.stringResource
import com.zhayi.qookix.compose.motion.QookiX
import com.zhayi.qookix.compose.motion.qkFadeThrough
import com.zhayi.qookix.compose.ui.QkCompactSearchField
import androidx.compose.ui.draw.clip
import com.zhayi.qookix.R
import com.zhayi.qookix.compose.theme.qkPressable
import com.zhayi.qookix.compose.ui.QkButton
import com.zhayi.qookix.compose.ui.QkButtonTone
import com.zhayi.qookix.compose.ui.QkCard
import com.zhayi.qookix.compose.ui.QkEmpty
import com.zhayi.qookix.compose.ui.QkIconButton
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zhayi.qookix.compose.ui.QkImageWithSkeleton
import com.zhayi.qookix.compose.ui.QkStateCrossfade
import com.zhayi.qookix.compose.ui.SkeletonList

private enum class BrowsePaneState { Loading, Empty, Content }

/**
 * 内容中心（Modrinth / CurseForge 浏览）。
 *
 * ── 设计（完全重做，不参照旧 Vue 界面）──────────────────────────────────
 * 旧界面是「左侧类型栏 + 右侧列表 + 底部安装弹窗」。
 * 这里改成更适合横屏的 MD3 形态：
 *
 *   ┌─────────────────────────────────────────────┐
 *   │ [搜索框……………………]  [模组][整合包][资源包][光影] │  ← 顶栏区
 *   ├─────────────────────────────────────────────┤
 *   │  ┌────────┐ ┌────────┐ ┌────────┐ ┌────────┐ │
 *   │  │ 卡片   │ │ 卡片   │ │ 卡片   │ │ 卡片   │ │  ← 网格（横屏宽，多列）
 *   │  └────────┘ └────────┘ └────────┘ └────────┘ │
 *   └─────────────────────────────────────────────┘
 *
 * **为什么用网格而不是列表**：横屏宽度充裕（本机 ~1800px），
 * 列表会让每行拉得很长、信息密度反而低；网格能一屏看到更多项目，
 * 固定尺寸的项目图标给标题和简介留出空间。
 *
 * 类型筛选用 MD3 的 `FilterChip`（横向一排），比旧界面的左侧竖栏
 * 更省横向空间，也更符合 MD3 规范。
 */
@Composable
@kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
fun BrowsePage(
    state: BrowseUiState,
    showingFavorites: Boolean = false,
    @androidx.annotation.StringRes emptyMessage: Int? = null,
    onSearch: () -> Unit,
    onOpenProject: (ProjectUi) -> Unit,
    /** 打开安装对话框（装模组 / 资源包 / 光影 / 插件）。 */
    onInstall: (ProjectUi) -> Unit = {},
    /** 滑到底部时请求下一页（追加）。⚠️ 这个回调曾经声明了但零引用，表现为「永远只有前 20 条」。 */
    onLoadMore: () -> Unit,
    /** 加载下一页中（底部转圈；也在滚动回调里防重入）。 */
    loadingMore: Boolean = false,
    /**
     * 是否还有下一页。false 时**不再**触发 onLoadMore。
     *
     * 由上层根据「上一页返回条数是否满页」判断 —— 这一层拿不到 total
     *（BrowseRepo 只解析 hits，丢掉了 total），所以不能自己算。
     */
    hasMore: Boolean = true,
    /**
     * 网格滚动状态。
     *
     * ⚠️ 2026-10-27：由调用方（BrowseRoute）持有 —— 点进内容详情页时
     * 列表这一层会从组合里暂时消失，`rememberLazyGridState()` 建在这里
     * 会一起丢，返回后滚动位置回到顶部。
     */
    gridState: androidx.compose.foundation.lazy.grid.LazyGridState =
        rememberLazyGridState(),
) {
    Column(modifier = Modifier.fillMaxSize()) {
        // 工具栏（搜索 + 筛选 + 排序）放在顶栏 BrowseToolbar 中，省去页内占高。
        val paneState = when {
            state.loading && state.items.isEmpty() -> BrowsePaneState.Loading
            state.items.isEmpty() -> BrowsePaneState.Empty
            else -> BrowsePaneState.Content
        }
        QkStateCrossfade(
            targetState = paneState,
            modifier = Modifier.fillMaxSize(),
            label = "browsePane",
        ) { mode ->
            when (mode) {
                BrowsePaneState.Loading -> {
                    BrowseLoadingView(provider = state.provider)
                }

                BrowsePaneState.Empty -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            QkEmpty(
                                text = when {
                                    emptyMessage != null -> stringResource(emptyMessage)
                                    state.query.isBlank() -> stringResource(R.string.browse_search_hint)
                                    else -> stringResource(R.string.browse_no_results)
                                },
                                hint = state.error,
                                actionText = if (state.error != null) stringResource(R.string.common_retry) else null,
                                onAction = if (state.error != null) onSearch else null,
                            )
                        }
                    }
                }

                BrowsePaneState.Content -> {
                    // ── 触底加载下一页 ──────────────────────────────────
                    val paging by remember(gridState) {
                        derivedStateOf {
                            val total = gridState.layoutInfo.totalItemsCount
                            val last = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
                            if (total <= 0 || last < 0) false else last >= total - 3
                        }
                    }
                    // ⚠️ hasMore / loadingMore **不能**放进 LaunchedEffect 的 key：
                    // 它们每翻完一页都会变 → effect 重启 → `snapshotFlow` 重新发出**当前值**
                    //（此时用户仍在底部 = true，而 distinctUntilChanged 的记忆已丢）
                    // → 立刻又调一次 onLoadMore → 一页接一页**自动翻完整个结果集**，
                    // 用户根本没滚动（对 Modrinth 还容易撞限流）。
                    // 用 rememberUpdatedState 只更新读取到的值，collector 存活期不变。
                    val hasMoreNow = rememberUpdatedState(hasMore)
                    val loadingMoreNow = rememberUpdatedState(loadingMore)
                    LaunchedEffect(gridState) {
                        snapshotFlow { paging }
                            .distinctUntilChanged()
                            .filter { it }
                            .collect {
                                if (hasMoreNow.value && !loadingMoreNow.value) onLoadMore()
                            }
                    }

                    // 整页只跑一个进度；卡片图标靠 graphicsLayer 读它缩放（绘制阶段），
                    // 不再让每张卡各跑 3 个 animateDpAsState —— 那会让 Coil 按每一帧的
                    // 新尺寸反复解码图标，同时几十张卡一起重组/测量，切紧凑模式必卡。
                    val compactProgress = animateFloatAsState(
                        targetValue = if (state.compact) 1f else 0f,
                        animationSpec = QookiX.layoutSpec(),
                        label = "browseCompact",
                    )

                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = if (state.compact) 320.dp else 220.dp),
                        state = gridState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(if (state.compact) 8.dp else 12.dp),
                        verticalArrangement = Arrangement.spacedBy(if (state.compact) 6.dp else 12.dp),
                    ) {
                        items(state.items, key = { it.contentKey }) { p ->
                            ProjectItem(
                                p = p,
                                compact = state.compact,
                                compactProgress = compactProgress,
                                onClick = { onOpenProject(p) },
                                    onInstall = { onInstall(p) },
                                    modifier = Modifier.animateItem(
                                        fadeInSpec = QookiX.fastEffectsSpec(),
                                        placementSpec = QookiX.defaultSpatialSpec(),
                                    fadeOutSpec = QookiX.fastEffectsSpec(),
                                ),
                            )
                        }
                        if (!showingFavorites) item(key = "__browse_tail__") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = QkSpacing.md),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (loadingMore) {
                                    com.zhayi.qookix.compose.ui.QkShapeLoadingIndicator(size = 26.dp, containerColor = MaterialTheme.colorScheme.secondaryContainer, color = MaterialTheme.colorScheme.onSecondaryContainer)
                                } else if (!hasMore) {
                                    Text(
                                        text = stringResource(R.string.browse_no_more),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.outline,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ContentProjectIcon(iconUrl: String, modifier: Modifier) {
    QkImageWithSkeleton(
        model = iconUrl.takeIf { it.isNotBlank() },
        modifier = modifier
            .background(MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.shapes.small)
            .padding(4.dp),
        cornerRadius = 0.dp,
        contentScale = ContentScale.Fit,
    )
}

/**
 * 一个内容项：卡片 ↔ 紧凑行。
 *
 * 共享同一个 Card 与图标节点；图标用固定 48dp 解码、只缩放 graphicsLayer，
 * 内边距/圆角/描述区瞬时切换，位置变化交给 LazyVerticalGrid 的 `animateItem()`。
 * 避免 `SharedTransitionLayout` 在 Lazy 列表中引起的卡顿与回收崩溃。
 */
@Composable
private fun ProjectItem(
    p: ProjectUi,
    compact: Boolean,
    compactProgress: State<Float>,
    onClick: () -> Unit,
    onInstall: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 这些值只随 compact 翻转一次，不做逐帧动画；真正的视觉过渡交给图标缩放
    // 和 LazyVerticalGrid 的 animateItem，避免每张卡每帧都触发测量。
    val cornerRadius = if (compact) 8.dp else 12.dp

    val density = LocalDensity.current
    var iconRect by remember { mutableStateOf<Rect?>(null) }
    val iconBg = MaterialTheme.colorScheme.primaryContainer
    val iconFg = MaterialTheme.colorScheme.onPrimaryContainer
    // 固定 48dp 解码尺寸，紧凑模式只缩放图层：Coil 不会因为每帧尺寸变化反复解码。
    val iconModifier = Modifier
        .size(48.dp)
        .graphicsLayer {
            val s = 1f - 0.1666667f * compactProgress.value
            scaleX = s
            scaleY = s
            // 内容详情返回时，先隐藏目标卡片自己的图标，等浮层落回来再显示。
            alpha = if (SharedHero.returning &&
                SharedHero.pending?.ownerId == p.contentKey
            ) 0f else 1f
        }
        .onGloballyPositioned { iconRect = it.unclippedBoundsInWindow() }
    QkCard(
        onClick = {
            // 内容卡片 → 详情顶栏图标：和实例卡片共用飞行浮层。
            // 起点在点击同帧交给浮层，终点由顶栏图标布局后上报。
            iconRect?.let { r ->
                SharedHero.start(
                    from = r,
                    label = p.title.trim().take(1).uppercase().ifEmpty { "?" },
                    background = iconBg,
                    foreground = iconFg,
                    estimate = estimatedContentLanding(density),
                    iconUrl = p.iconUrl.takeIf { it.isNotBlank() },
                    fromCornerDp = 8.dp,
                    toCornerDp = 8.dp,
                    // 返回飞行时靠它找到目标卡片，先隐藏自己的图标再落地。
                    ownerId = p.contentKey,
                )
            }
            onClick()
        },
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(cornerRadius),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentPadding = PaddingValues(0.dp),
    ) {
        Layout(
            content = {
                // 0: 图标（固定 48dp 解码 + graphicsLayer 缩放 + SharedHero）
                ContentProjectIcon(p.iconUrl, iconModifier)
                // 1: 标题
                Text(
                    text = p.title,
                    style = if (compact) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleSmall,
                    fontWeight = if (compact) FontWeight.SemiBold else FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                // 2: 作者
                Text(
                    text = p.author,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                // 3: 紧凑态分隔点「·」
                Text(
                    text = "·",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                    maxLines = 1,
                    modifier = Modifier.graphicsLayer {
                        alpha = compactProgress.value.coerceIn(0f, 1f)
                    },
                )
                // 4: 下载量（随 compactProgress 在左下角与作者右侧之间平滑飞行）
                Text(
                    text = fmtCount(p.downloads),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                    maxLines = 1,
                )
                // 5: 描述（随 compactProgress 在图标下方与标题下方之间平滑飞行）
                Text(
                    text = p.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    minLines = if (compact) 1 else 2,
                    maxLines = if (compact) 1 else 2,
                    overflow = TextOverflow.Ellipsis,
                )
                // 6: 安装/+ 变形按钮
                MorphInstallButton(compactProgress = compactProgress, onClick = onInstall)
            },
        ) { measurables, constraints ->
            val t = compactProgress.value.coerceIn(0f, 1f)
            fun lerpInt(a: Int, b: Int, f: Float): Int = (a + (b - a) * f).roundToInt()

            val totalW = constraints.maxWidth.coerceAtLeast(0)
            val padH = lerpInt(QkSpacing.sm.roundToPx(), 8.dp.roundToPx(), t)
            val padV = lerpInt(QkSpacing.sm.roundToPx(), 6.dp.roundToPx(), t)
            val innerW = (totalW - padH * 2).coerceAtLeast(0)
            val xsPx = QkSpacing.xs.roundToPx()
            val gap1Px = 1.dp.roundToPx()
            val iconGapExp = xsPx
            val iconGapCmp = 8.dp.roundToPx()
            val btnGap = 8.dp.roundToPx()
            val dotGap = 4.dp.roundToPx()

            val iconP = measurables[0].measure(Constraints())
            val btnP = measurables[6].measure(Constraints())
            val dotP = measurables[3].measure(Constraints())
            val dlP = measurables[4].measure(Constraints(maxWidth = (innerW / 2).coerceAtLeast(0)))

            val textXExp = padH + iconP.width + iconGapExp
            val textWExp = (innerW - iconP.width - iconGapExp - btnP.width - btnGap).coerceAtLeast(0)
            val textXCmp = padH + iconP.width + iconGapCmp
            val textWCmp = (innerW - iconP.width - iconGapCmp - btnP.width - btnGap).coerceAtLeast(0)

            val titleP = measurables[1].measure(Constraints(maxWidth = lerpInt(textWExp, textWCmp, t).coerceAtLeast(0)))
            val authorMaxWCmp = (textWCmp - dlP.width - dotP.width - dotGap * 2).coerceAtLeast(0)
            val authorP = measurables[2].measure(Constraints(maxWidth = lerpInt(textWExp, authorMaxWCmp, t).coerceAtLeast(0)))
            val descP = measurables[5].measure(Constraints(maxWidth = lerpInt(innerW, textWCmp, t).coerceAtLeast(0)))

            val btnX = padH + innerW - btnP.width

            // 展开态坐标 (t = 0)
            val iconYExp = padV
            val btnYExp = padV + (iconP.height - btnP.height) / 2
            val titleYExp = padV + ((iconP.height - titleP.height - authorP.height) / 2).coerceAtLeast(0)
            val authorYExp = titleYExp + titleP.height
            val descXExp = padH
            val descYExp = padV + iconP.height + xsPx
            val dlXExp = padH
            val dlYExp = descYExp + descP.height + xsPx
            val totalHExp = dlYExp + dlP.height + padV

            // 紧凑态坐标 (t = 1)
            val metaHCmp = maxOf(authorP.height, dlP.height, dotP.height)
            val textBlockHCmp = titleP.height + gap1Px + descP.height + gap1Px + metaHCmp
            val contentHCmp = maxOf(iconP.height, textBlockHCmp, btnP.height)
            val iconYCmp = padV + (contentHCmp - iconP.height) / 2
            val btnYCmp = padV + (contentHCmp - btnP.height) / 2
            val textTopCmp = padV + (contentHCmp - textBlockHCmp) / 2
            val titleYCmp = textTopCmp
            val descXCmp = textXCmp
            val descYCmp = titleYCmp + titleP.height + gap1Px
            val authorYCmp = descYCmp + descP.height + gap1Px + (metaHCmp - authorP.height) / 2
            val dotXCmp = textXCmp + authorP.width + dotGap
            val dotYCmp = descYCmp + descP.height + gap1Px + (metaHCmp - dotP.height) / 2
            val dlXCmp = dotXCmp + dotP.width + dotGap
            val dlYCmp = descYCmp + descP.height + gap1Px + (metaHCmp - dlP.height) / 2
            val totalHCmp = padV * 2 + contentHCmp

            val layoutH = lerpInt(totalHExp, totalHCmp, t).coerceAtLeast(0)
            layout(totalW, layoutH) {
                iconP.placeRelative(padH, lerpInt(iconYExp, iconYCmp, t))
                titleP.placeRelative(lerpInt(textXExp, textXCmp, t), lerpInt(titleYExp, titleYCmp, t))
                authorP.placeRelative(lerpInt(textXExp, textXCmp, t), lerpInt(authorYExp, authorYCmp, t))
                dotP.placeRelative(dotXCmp, lerpInt(authorYExp, dotYCmp, t))
                dlP.placeRelative(lerpInt(dlXExp, dlXCmp, t), lerpInt(dlYExp, dlYCmp, t))
                descP.placeRelative(lerpInt(descXExp, descXCmp, t), lerpInt(descYExp, descYCmp, t))
                btnP.placeRelative(btnX, lerpInt(btnYExp, btnYCmp, t))
            }
        }
    }
}


/**
 * 紧凑卡片右下的 `+` 与展开卡片的「安装」共用一个固定尺寸按钮：
 * 背景、图标、文字全部按 `compactProgress` 在绘制阶段过渡，不额外组合第二套布局。
 */
@Composable
private fun MorphInstallButton(compactProgress: State<Float>, onClick: () -> Unit) {
    val bg = MaterialTheme.colorScheme.primary
    val fg = MaterialTheme.colorScheme.onPrimary
    val label = stringResource(R.string.browse_install)
    Box(
        modifier = Modifier
            .size(width = 64.dp, height = 32.dp)
            .drawBehind {
                // compactProgress: 1 = 紧凑（显示 +，无底色），0 = 展开（显示安装，实心）
                val p = compactProgress.value.coerceIn(0f, 1f)
                drawRoundRect(
                    color = lerp(bg, Color.Transparent, p),
                    cornerRadius = CornerRadius(size.height / 2f),
                )
            }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Filled.Add,
            contentDescription = null,
            tint = bg,
            modifier = Modifier
                .size(18.dp)
                .graphicsLayer {
                    val p = compactProgress.value.coerceIn(0f, 1f)
                    alpha = p
                    scaleX = 0.85f + 0.15f * p
                    scaleY = 0.85f + 0.15f * p
                },
        )
        Text(
            text = label,
            color = fg,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.graphicsLayer {
                val p = compactProgress.value.coerceIn(0f, 1f)
                alpha = 1f - p
                scaleX = 0.85f + 0.15f * (1f - p)
                scaleY = 0.85f + 0.15f * (1f - p)
            },
        )
    }
}

/** 下载量格式化：1234 → 1.2k，1234567 → 1.2M。 */
internal fun fmtCount(n: Long): String = when {
    n < 1000 -> n.toString()
    n < 1_000_000 -> String.format("%.1fk", n / 1000.0)
    else -> String.format("%.1fM", n / 1_000_000.0)
}

/** 内容类型（对应旧界面的左侧类型栏）。 */
enum class BrowseType(val id: String, @androidx.annotation.StringRes val labelRes: Int) {
    Mod("mod", R.string.browse_type_mod),
    Modpack("modpack", R.string.browse_type_modpack),
    Resourcepack("resourcepack", R.string.browse_type_resourcepack),
    Shader("shader", R.string.browse_type_shader),

    /**
     * 服务器插件 —— 走 PaperMC 的 Hangar 平台（不是 Modrinth/CurseForge）。
     *
     * ⚠️ 选了它以后**安装目标从「实例」变成「服务器」**：
     * 插件装进服务器的 plugins 目录，跟客户端的 mod 不是一回事。
     * 旧 UI 的这个入口漏了会导致「无法从内容中心给服务器装插件」。
     */
    Plugin("plugin", R.string.browse_type_plugin),
}

/** 项目（UI 模型）。 */
data class ProjectUi(
    val id: String,
    /** 翻译服务以 slug 为键；缺省时退回 id（如依赖项目只有 id）。 */
    val slug: String = "",
    val provider: String,
    val title: String,
    val description: String,
    val author: String,
    val iconUrl: String,
    val downloads: Long,
    val projectType: String = "",
)

data class BrowseUiState(
    val query: String = "",
    // ⚠️ 字面量 "mod" 而不是 BrowseType.Mod.id —— Kotlin 2.0.21 的 FIR 编译器
    // 在处理「data class 默认参数引用同文件 enum」时会内部崩溃
    // （ClassCastException: FirPropertySymbol → FirEnumEntrySymbol，报错行就是这一行）。
    // 值等价（BrowseType.Mod.id == "mod"）。这和 CreateInstancePage 里）
    // Loader.Vanilla.id 那个是同一个 bug。
    val type: String = "mod",
    /**
     * 加载器筛选（fabric / forge / neoforge / quilt / vanilla）。
     *
     * 空串 = 全部（不过滤）。取值与 [BrowseRepo.LoaderOption.id] 一致，
     * 落到请求前会经 [BrowseRepo.loaderFacet] 映射（vanilla → 空串）。
     */
    val loader: String = "",
    /** 排序方式（默认按下载量）。取值见 [BrowseRepo.SORTS]。 */
    val sort: String = "downloads",
    /**
     * 下载平台（"all" / "modrinth" / "curseforge"）。取值见 [BrowseRepo.PROVIDERS]。
     *
     * 默认 "all"：结果不过滤，请求落到 modrinth —— 与加选择器之前的行为一致。
     */
    val provider: String = "all",
    /**
     * 紧凑模式（2026-10-17 新增，用户要求）。
     *
     * false = 卡片网格（48dp 图标和两行简介）
     * true  = 紧凑列表（40dp 图标和单行简介）
     *
     * 紧凑模式下同样面积能多看 3~4 倍的项目 —— 想快速扫一眼有什么可装的时很有用。
     */
    val compact: Boolean = false,
    val items: List<ProjectUi> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
)

/**
 * 内容中心的**顶栏工具栏**：搜索框 + 筛选 + 排序 + 紧凑切换。
 *
 * ⚠️ 2026-10-17 新增（用户要求「把搜索条放到『内容』那两个字的同一行」）。
 *
 * 为什么放顶栏：
 * 横屏可用高度只有 384dp，原来这行在页面内单独占约 60dp。
 * 塞进 TopAppBar 的 title 槽位后，**和标题共用同一行**，这 60dp 全部还给列表。
 *
 * 四个元素宽度分配：
 *   - 搜索框沿用剩余宽度，压低纵向高度
 *   - 筛选 / 排序 / 紧凑：固定 40dp 图标按钮
 * 窄屏（竖屏 384dp）时搜索框会自动收窄，但四个按钮始终可见。
 */
@kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun BrowseToolbar(
    query: String,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onOpenFilter: () -> Unit,
    activeFilterCount: Int,
    sort: String,
    onSortChange: (String) -> Unit,
    compact: Boolean,
    onCompactChange: (Boolean) -> Unit,
    /** 页面标题（2026-10-17：用户要求「内容」两个字必须保留）。空串 = 用默认资源文案。 */
    title: String = "",
    /**
     * 整页翻译（2026-10-29 从列表里挪到顶栏，用户要求）。
     *
     * null = 不显示这个按钮（别的页面复用本工具栏时不传即可）。
     */
    onTranslatePage: (() -> Unit)? = null,
    /** 整页翻译进行中：按钮位置换成转圈，同时禁止重复触发。 */
    translatingPage: Boolean = false,
    translationEnabled: Boolean = true,
    sortOptions: List<BrowseRepo.SortOption> = BrowseRepo.SORTS,
    /**
     * 下载平台选择（仅「发现」tab 传值）。null = 不显示这组 chip
     *（收藏 / 投影 / 插件类型都隐藏）。取值见 [BrowseRepo.PROVIDERS]。
     */
    provider: String? = null,
    onProviderChange: (String) -> Unit = {},
) {
    val focusManager = LocalFocusManager.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(QkSpacing.xxs),
    ) {
        Text(
            text = title.ifBlank { stringResource(R.string.browse_title) },
            modifier = Modifier.padding(end = QkSpacing.sm),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )

        QkCompactSearchField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier.weight(1f),
            placeholder = stringResource(R.string.browse_search),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {
                focusManager.clearFocus()
                onSearch()
            }),
        )

        // 下载平台（发现 tab）：平滑展开/收起，让左侧搜索框在「发现 / 收藏」切换时跟着过渡
        var lastProvider by remember { mutableStateOf(provider ?: BrowseRepo.PROVIDERS.first().id) }
        if (provider != null) lastProvider = provider
        AnimatedVisibility(
            visible = provider != null,
            enter = if (com.zhayi.qookix.compose.motion.QkMotionPolicy.animationsEnabled) {
                fadeIn(QookiX.fastEffectsSpec()) + expandHorizontally(QookiX.fastSpatialSpec(), expandFrom = Alignment.End)
            } else {
                androidx.compose.animation.EnterTransition.None
            },
            exit = if (com.zhayi.qookix.compose.motion.QkMotionPolicy.animationsEnabled) {
                fadeOut(QookiX.fastEffectsSpec()) + shrinkHorizontally(QookiX.fastSpatialSpec(), shrinkTowards = Alignment.End)
            } else {
                androidx.compose.animation.ExitTransition.None
            },
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(QkSpacing.xxs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BrowseRepo.PROVIDERS.forEach { p ->
                    FilterChip(
                        selected = lastProvider == p.id,
                        onClick = { onProviderChange(p.id) },
                        label = { Text(stringResource(p.labelRes)) },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        ),
                    )
                }
            }
        }

        // 筛选（有激活条件时显示数字徽标）
        FilterBadge(count = activeFilterCount) {
            QkIconButton(
                icon = Icons.Filled.Tune,
                contentDescription = stringResource(R.string.browse_filter),
                onClick = onOpenFilter,
            )
        }

        // 整页翻译（2026-10-29：用户要求从列表第一行挪到标题栏）
        if (onTranslatePage != null) {
            AnimatedContent(
                targetState = translatingPage,
                transitionSpec = {
                    if (com.zhayi.qookix.compose.motion.QkMotionPolicy.animationsEnabled) {
                        fadeIn(QookiX.fastEffectsSpec()) togetherWith fadeOut(QookiX.fastEffectsSpec())
                    } else {
                        androidx.compose.animation.EnterTransition.None togetherWith androidx.compose.animation.ExitTransition.None
                    }
                },
                label = "translateBtn",
            ) { loading ->
                if (loading) {
                    Box(modifier = Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                    }
                } else {
                    QkIconButton(
                        icon = Icons.Filled.Translate,
                        contentDescription = stringResource(R.string.browse_translate_page),
                        onClick = onTranslatePage,
                        enabled = translationEnabled,
                    )
                }
            }
        }

        // 排序
        var sortOpen by remember { mutableStateOf(false) }
        Box {
            QkIconButton(
                icon = Icons.Filled.Sort,
                contentDescription = stringResource(R.string.browse_sort),
                onClick = { sortOpen = true },
            )
            DropdownMenu(expanded = sortOpen, onDismissRequest = { sortOpen = false }) {
                sortOptions.forEach { s ->
                    DropdownMenuItem(
                        text = { Text(stringResource(s.labelRes)) },
                        onClick = {
                            sortOpen = false
                            onSortChange(s.id)
                        },
                        trailingIcon = {
                            if (sort == s.id) {
                                Icon(
                                    Icons.Filled.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        },
                    )
                }
            }
        }

        // 紧凑模式切换（图标本身也淡入淡出，否则点了之后只有列表在动）
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(androidx.compose.foundation.shape.CircleShape)
                .qkPressable { onCompactChange(!compact) },
            contentAlignment = Alignment.Center,
        ) {
            AnimatedContent(
                targetState = compact,
                transitionSpec = { qkFadeThrough() },
                label = "browseCompactIcon",
            ) { isCompact ->
                Icon(
                    imageVector = if (isCompact) Icons.Filled.ViewAgenda else Icons.Filled.GridView,
                    contentDescription = if (isCompact) stringResource(R.string.browse_switch_to_cards)
                    else stringResource(R.string.browse_switch_to_compact),
                    modifier = Modifier.size(20.dp),
                    tint = if (isCompact) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}


