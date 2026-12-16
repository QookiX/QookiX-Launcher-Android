package com.zhayi.qookix.compose.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.TabPosition
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import com.zhayi.qookix.compose.motion.QookiX

/**
 * 全 App 统一的 **tab 栏**。
 *
 * ⚠️ 2026-10-17 新增。用户指出：「内容存档按键设置文件日志崩溃这些，
 * 跟设置页的常规插件外观下载，我感觉你用的不是同一套，你这是写的两套」，
 * 以及「服务器的控制台文件插件配置只有四个，在横屏上右边会空刷一下，
 * 全部 UI 都要做响应式布局」。
 *
 * ── 为什么需要这个组件 ──────────────────────────────────────────────
 * MD3 的 `TabRow` 是**等分**的（4 个 tab 就各占 1/4，填满宽度），
 * 但 tab 多时每个太窄、文字被截；
 * `ScrollableTabRow` 是**内容宽度**的（每个 tab 按文字宽度），
 * 但 tab 少时右边留一大片空白。
 *
 * 两者都不是「自适应」。所以这里按**估算总宽度**二选一：
 *   - 每个 tab 至少需要 [minTabWidth]（默认 88dp）才舒服
 *   - `tabCount * minTabWidth <= 可用宽度` → 用 `TabRow` 等分填满
 *   - 否则 → 用 `ScrollableTabRow` 横滚（窄屏放不下时）
 *
 * ── 三处调用点 ────────────────────────────────────────────────────
 * 设置页（8 tab）/ 实例详情（7 tab）/ 服务器详情（4 tab），
 * 现在走同一份实现，样式与行为完全一致。
 *
 * @param labels tab 文字，顺序即显示顺序
 * @param selectedIndex 当前选中索引
 * @param onSelect 点击回调
 * @param pagerState 可选；指示条跟随此分页器的位置，不改变选中状态或回调
 */
@Composable
fun QkTabRow(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    /**
     * 每个 tab 的舒适最小宽度；低于这个值就横滚而非挤压。
     *
     * 2026-10-28 从 88 收到 76：411dp 竖屏下 88 只放得下 4.5 个 tab
     *（设置页有 8 个），76 能放 5.4 个，配合下面的渐隐提示够用了。
     */
    minTabWidth: Int = 76,
    pagerState: PagerState? = null,
) {
    if (labels.isEmpty()) return

    // ⚠️ 用 BoxWithConstraints 拿**实际可用宽度**，而不是 screenWidthDp：
    // 竖屏 + 侧边栏场景下，tab 栏的可用宽度比屏幕窄得多
    //（左边还有 168dp 导航栏），用屏幕宽度会误判成「放得下」。
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val availableDp = maxWidth.value
        val neededDp = labels.size * minTabWidth

        // 页签栏不画底板：直接浮在全局氛围背景上，避免在页面上方压出一条硬边色带。
        // 只有横向滚动时的渐隐提示需要一个背景色，用页面底色即可。
        val container = Color.Transparent
        val fadeColor = MaterialTheme.colorScheme.background.copy(alpha = 0.92f)

        if (neededDp <= availableDp) {
            TabRow(
                selectedTabIndex = selectedIndex,
                containerColor = container,
                indicator = { tabPositions -> QkTabIndicator(tabPositions, selectedIndex, pagerState) },
                divider = {},
            ) {
                labels.forEachIndexed { i, label ->
                    QkTab(
                        selected = i == selectedIndex,
                        onClick = { onSelect(i) },
                        label = label,
                    )
                }
            }
        } else {
            Box {
                ScrollableTabRow(
                    // Keep the dragged-to tab in view even before the page settles.
                    selectedTabIndex = (pagerState?.currentPage ?: selectedIndex).coerceIn(labels.indices),
                    edgePadding = 8.dp,
                    containerColor = container,
                    indicator = { tabPositions -> QkTabIndicator(tabPositions, selectedIndex, pagerState) },
                    divider = {},
                ) {
                    labels.forEachIndexed { i, label ->
                        Box(modifier = Modifier.width(minTabWidth.dp)) {
                            QkTab(
                                selected = i == selectedIndex,
                                onClick = { onSelect(i) },
                                label = label,
                            )
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .width(34.dp)
                        // ⚠️ 不能用 fillMaxHeight：这层在 Column 里拿到的是
                        // 「剩余全部高度」的无界约束，会把整条 tab 栏撑成一屏高，
                        // 下面的内容区被挤出去（实测表现：所有 tab 内容全空白）。
                        // Tab 的固定高度是 48dp，照它来。
                        .height(48.dp)
                        .background(
                            Brush.horizontalGradient(
                                listOf(fadeColor.copy(alpha = 0f), fadeColor),
                            ),
                        ),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    // FR-11：光靠 28dp 渐隐，竖屏下几乎看不出来（截图确认：8 个 tab
                    // 只露出 4 个，用户不知道右边还有「游戏内 / 插件 / 关于」）。
                    // 加个箭头，一眼能看出还能滑。
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun QkTabIndicator(
    tabPositions: List<TabPosition>,
    selectedIndex: Int,
    pagerState: PagerState?,
) {
    if (tabPositions.isEmpty()) return
    val position = if (pagerState == null) {
        val current = tabPositions.getOrNull(selectedIndex) ?: return
        val left by animateDpAsState(
            targetValue = current.left,
            animationSpec = QookiX.fastSpatialSpec(),
            label = "tabIndLeft",
        )
        val width by animateDpAsState(
            targetValue = current.width,
            animationSpec = QookiX.fastSpatialSpec(),
            label = "tabIndWidth",
        )
        Modifier.offset { IntOffset(left.roundToPx(), 0) }.width(width)
    } else {
        Modifier.layout { measurable, constraints ->
            // Read the offset in layout so dragging doesn't recompose the tab row.
            // This coordinate stays continuous when the pager changes its nearest page.
            val page = (pagerState.currentPage + pagerState.currentPageOffsetFraction)
                .coerceIn(0f, tabPositions.lastIndex.toFloat())
            val startIndex = page.toInt()
            val start = tabPositions[startIndex]
            val end = tabPositions[(startIndex + 1).coerceAtMost(tabPositions.lastIndex)]
            val fraction = page - startIndex
            val left = lerp(start.left, end.left, fraction).roundToPx()
            val width = lerp(start.width, end.width, fraction).roundToPx()
                .coerceIn(constraints.minWidth, constraints.maxWidth)
            val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
            layout(placeable.width, placeable.height) {
                placeable.placeRelative(left, 0)
            }
        }
    }
    Box(
        Modifier
            .fillMaxWidth()
            .wrapContentSize(Alignment.BottomStart)
            .then(position)
            .height(3.dp)
            .clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
            .background(MaterialTheme.colorScheme.primary),
    )
}

/** 单个 tab（纯文字，与三处页面的既有观感一致）。 */
@Composable
private fun QkTab(selected: Boolean, onClick: () -> Unit, label: String) {
    Tab(
        selected = selected,
        onClick = onClick,
        selectedContentColor = MaterialTheme.colorScheme.primary,
        unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        text = {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
    )
}

