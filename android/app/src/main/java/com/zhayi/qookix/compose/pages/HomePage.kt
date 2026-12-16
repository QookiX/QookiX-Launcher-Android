package com.zhayi.qookix.compose.pages

import com.zhayi.qookix.compose.theme.QkSpacing

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zhayi.qookix.R
import com.zhayi.qookix.compose.ui.QkAppear
import com.zhayi.qookix.compose.ui.QkButton
import com.zhayi.qookix.compose.ui.QkButtonTone
import com.zhayi.qookix.compose.ui.QkCard
import com.zhayi.qookix.compose.ui.QkEnter
import com.zhayi.qookix.compose.ui.QkProgressBar
import com.zhayi.qookix.compose.ui.QkSection
import com.zhayi.qookix.compose.ui.scaledScreenWidthDp

/**
 * 首页（门面）。
 *
 * ── 设计取向：游戏启动器的门面感 ────────────────────────────────────────
 * 横屏（本项目优先）下左右分栏：
 *   - 左栏：当前实例的**满幅封面主卡**，文字与「启动游戏」按钮压在图上；
 *   - 右栏：置顶 / 最近实例的**封面网格** + 进行中任务 + 最新新闻。
 *
 * ── 2026-12-09 版式重做 ────────────────────────────────────────────────
 * 上一版是「左侧一个居中卡片 + 右侧一排 150dp 小卡」。实测两个问题：
 *   1. 左栏被 `coerceIn(300, 420)` 夹在 420dp，横屏 853dp 下只占 42%，
 *      屏幕上没有任何一处占据视觉重心 —— 全屏都是同构的小块，看着"空"；
 *   2. 右栏的横排小卡只有 150dp 宽，封面根本看不清，退化成图标 + 两行字。
 * 现在左栏放到 46%（320~480dp），右栏按可用宽度自动 1/2/3 列封面网格。
 */
@Composable
fun HomePage(
    state: HomeUiState,
    onLaunch: () -> Unit,
    /** FR-02：空态卡片上的「创建第一个实例」——跳到实例页（新建入口在那边）。 */
    onCreateInstance: () -> Unit = {},
    onSwitchInstance: () -> Unit,
    onOpenInstance: (String) -> Unit,
    onOpenNews: () -> Unit,
    // 启动阶段文案（检查文件 / 补全 / 启动中）。
    // 比笼统的「启动中…」有用 —— 补全大包要几分钟，用户需要知道在等什么。
    launchStage: String? = null,
    /** 启动进度 0f..1f（来自 `launch://progress`）。 */
    launchProgress: Float = 0f,
    onCancelTask: (Long) -> Unit = {},
) {
    // ── 响应式：横屏左右分栏，竖屏改单列 ────────────────────────────────
    //
    // ⚠️ 用缩放感知的宽度：界面缩放 125% 时 853dp 横屏实际只剩 682dp，
    // 按原始 screenWidthDp 判断会让左栏（比例算）算得过宽、右栏溢出。
    val scaledW = scaledScreenWidthDp()
    val compactHero = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 430
    val wideEnough = scaledW >= 600

    if (wideEnough) {
        // 主卡宽度：可用宽（总宽 - 侧栏 88 - 左右各 20 边距）的 46%，
        // 并保证右栏至少还剩三张卡的宽度才不缩小主卡。
        val heroW = (scaledW * 0.46f).coerceIn(320f, 480f)
        Row(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .width(heroW.dp)
                    .fillMaxHeight()
                    // 注意：这里**不能**加 verticalScroll ——
                    // 主卡用 fillMaxSize 吃掉剩余高度，放进滚动容器会被测成无限高。
                    // 左栏只有这一张卡，本来也不需要滚动。
                    .padding(start = QkSpacing.lg, top = QkSpacing.lg, bottom = QkSpacing.lg),
            ) {
                CurrentInstanceCard(
                    inst = state.current,
                    launching = state.launching,
                    launchStage = launchStage,
                    launchProgress = launchProgress,
                    running = state.current?.id == state.runningInstanceId,
                    onLaunch = onLaunch,
                    onSwitch = onSwitchInstance,
                    onCreateInstance = onCreateInstance,
                    compact = compactHero,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            // ── 右栏：次要信息 ───────────────────────────────────────────
            // 右栏可用宽 = 总宽 - 侧栏 - 页面左右边距 - 主卡 - 两栏之间的 20dp
            val rightW = scaledW - 88f - QkSpacing.lg.value * 2 - heroW - QkSpacing.lg.value
            val columns = when {
                rightW >= 520f -> 3
                rightW >= 290f -> 2
                else -> 1
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState())
                    .padding(
                        start = QkSpacing.lg,
                        end = QkSpacing.lg,
                        top = QkSpacing.lg,
                        bottom = QkSpacing.lg,
                    ),
                verticalArrangement = Arrangement.spacedBy(QkSpacing.lg),
            ) {
                HomeSecondaryContent(
                    state = state,
                    columns = columns,
                    onOpenInstance = onOpenInstance,
                    onOpenNews = onOpenNews,
                    onCancelTask = onCancelTask,
                )
            }
        }
    } else {
        // ── 窄屏（竖屏 / 小窗）：单列纵向排布 ──────────────────────────
        //
        // 主卡 + 次要信息依次堆叠、整页滚动。
        // ⚠️ 主卡在这种场景下用 aspectRatio 定死高度：父容器是滚动容器，
        // 主卡内部的 fillMaxSize 拿不到有界高度。4:3 是「竖屏里够高、
        // 又不至于把首屏全占满」的折中。
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(QkSpacing.md),
        ) {
            QkAppear(scope = "home", index = 0) {
                CurrentInstanceCard(
                    inst = state.current,
                    launching = state.launching,
                    launchStage = launchStage,
                    launchProgress = launchProgress,
                    running = state.current?.id == state.runningInstanceId,
                    onLaunch = onLaunch,
                    onSwitch = onSwitchInstance,
                    onCreateInstance = onCreateInstance,
                    compact = true,
                    modifier = Modifier.fillMaxWidth().aspectRatio(4f / 3f),
                )
            }

            Spacer(Modifier.height(QkSpacing.lg))
            HomeSecondaryContent(
                state = state,
                columns = 2,
                onOpenInstance = onOpenInstance,
                onOpenNews = onOpenNews,
                onCancelTask = onCancelTask,
            )
        }
    }
}

/**
 * 首页次要区（置顶 / 最近实例 / 进行中 / 最新新闻 / 游玩统计）。
 *
 * 抽出来是为了**横屏右栏**与**窄屏单列**共用同一份内容 ——
 * 否则两套布局各写一遍，将来加一个区块就会漏掉一边。
 *
 * @param columns 实例网格列数。由调用方按实际可用宽度决定，这里不做猜测。
 */
@Composable
private fun HomeSecondaryContent(
    state: HomeUiState,
    columns: Int,
    onOpenInstance: (String) -> Unit,
    onOpenNews: () -> Unit,
    onCancelTask: (Long) -> Unit = {},
) {
    if (state.pinned.isNotEmpty()) {
        QkEnter(delayMillis = 0) {
            Column(verticalArrangement = Arrangement.spacedBy(QkSpacing.sm)) {
                QkSection(stringResource(R.string.home_pinned))
                InstanceGrid(
                    instances = state.pinned,
                    columns = columns,
                    onOpen = onOpenInstance,
                    scope = "home_pinned",
                )
            }
        }
    }
    if (state.recent.isNotEmpty()) {
        QkEnter(delayMillis = 45) {
            Column(verticalArrangement = Arrangement.spacedBy(QkSpacing.sm)) {
                QkSection(stringResource(R.string.home_recent_instances))
                InstanceGrid(
                    instances = state.recent,
                    columns = columns,
                    onOpen = onOpenInstance,
                    scope = "home",
                )
            }
        }
    }

    if (state.tasks.isNotEmpty()) {
        QkEnter(delayMillis = 90) {
            Column(verticalArrangement = Arrangement.spacedBy(QkSpacing.sm)) {
                QkSection(stringResource(R.string.home_in_progress))
                state.tasks.forEach { t -> TaskRow(t, onCancel = { onCancelTask(t.id) }) }
            }
        }
    }

    if (state.news.isNotEmpty()) {
        QkEnter(delayMillis = 135) {
            Column(verticalArrangement = Arrangement.spacedBy(QkSpacing.sm)) {
                QkSection(
                    title = stringResource(R.string.home_latest_news),
                    actionText = stringResource(R.string.home_view_all),
                    onAction = onOpenNews,
                )
                state.news.take(4).forEach { n -> NewsRow(n) }
            }
        }
    }

    // 游玩统计（B3）：旧 Vue 首页底部有 PlaytimeCard，迁移时漏了。
    // 独立页「更多 → 游玩统计」还在，这里给首页一个总时长的入口。
    if (state.playtimeSeconds > 0L) {
        QkEnter(delayMillis = 180) {
            Column(verticalArrangement = Arrangement.spacedBy(QkSpacing.sm)) {
                QkSection(stringResource(R.string.home_playtime))
                PlaytimeCard(state.playtimeSeconds)
            }
        }
    }
}

/** 首页游玩统计卡（总时长）。 */
@Composable
private fun PlaytimeCard(seconds: Long) {
    val hours = seconds / 3600
    val minutes = (seconds % 3600) / 60
    QkCard(
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Filled.Schedule,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(QkSpacing.sm))
            Text(
                text = if (hours > 0) {
                    stringResource(R.string.home_playtime_hm, hours, minutes)
                } else {
                    stringResource(R.string.home_playtime_m, minutes)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun TaskRow(t: TaskUi, onCancel: () -> Unit = {}) {
    QkCard(
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = t.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = t.progressText,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(QkSpacing.xs))
            QkButton(
                text = stringResource(R.string.common_cancel),
                onClick = onCancel,
                tone = QkButtonTone.Text,
                compact = true,
            )
        }
        if (isLoaderInstallStage(t.stage) && t.message.isNotBlank()) {
            Text(t.message, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(QkSpacing.xs))
        QkProgressBar(
            progress = t.displayFraction,
            modifier = Modifier.height(QkSpacing.xxs),
        )
    }
}

@Composable
private fun NewsRow(n: NewsItemUi) {
    QkCard(
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = n.title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(QkSpacing.xxs))
        Text(
            text = n.date,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.outline,
        )
    }
}


/** 首页状态。 */
data class HomeUiState(
    val current: InstanceUi? = null,
    val recent: List<InstanceUi> = emptyList(),
    val pinned: List<InstanceUi> = emptyList(),
    val tasks: List<TaskUi> = emptyList(),
    val news: List<NewsItemUi> = emptyList(),
    val launching: Boolean = false,
    /** 正在运行的实例 id（launch://state 推送），用于在卡片上显示「运行中」角标。 */
    val runningInstanceId: String? = null,
    /** 总游玩时长（秒）；0 = 不显示统计卡。 */
    val playtimeSeconds: Long = 0L,
)
