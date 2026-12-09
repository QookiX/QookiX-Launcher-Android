/*
 * 首页的实例卡片（2026-11-04 从 HomePage.kt 拆出）。
 *
 * 拆分原因：HomePage.kt 顶到 664 行预算后，给空态加一个按钮都得先删两行注释。
 * 而这三块（小节标题 / 主卡 / 最近卡片）本来就是独立组件，与页面布局无关。
 *
 * ⚠️ 2026-12-09 重做（对照 ZL2 的观感差距）：
 *   · 主卡从「居中图标 + 文字 + 按钮」改成**满幅封面 + 文字与按钮压在图上**，
 *     这是游戏启动器该有的海报逻辑，而不是设置页的居中表单；
 *   · 「最近实例」的 150dp 小卡换成 [InstanceCoverCard] 封面网格，
 *     横排小卡在横屏下只能贴边、信息密度也低。
 */

package com.zhayi.qookix.compose.pages

import com.zhayi.qookix.compose.theme.QkRadius
import com.zhayi.qookix.compose.theme.QkSpacing

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zhayi.qookix.R
import com.zhayi.qookix.compose.theme.qkPressable
import com.zhayi.qookix.compose.ui.QkAppear
import com.zhayi.qookix.compose.ui.QkBannerVisibility
import com.zhayi.qookix.compose.ui.QkButton
import com.zhayi.qookix.compose.ui.QkButtonTone
import com.zhayi.qookix.compose.ui.QkCard
import com.zhayi.qookix.compose.ui.QkCover
import com.zhayi.qookix.compose.ui.QkEmpty
import com.zhayi.qookix.compose.ui.QkProgressBar
import com.zhayi.qookix.compose.ui.qkCoverOnLight

/**
 * 首页主卡：当前实例的**满幅封面**。
 *
 * 版式（从上到下）：
 *   0%  ───────────────────────  封面（图 / 生成图）与柔光
 *                               ⌜运行中⌟ 徽标在左上
 *   55% ───────────────────────  渐变开始压暗
 *   ─── 实例名（26sp 展示字体）──  文字区从这里开始
 *   ─── 加载器 / 版本副标题 ─────
 *   ─── [ ▶ 启动游戏 ] [ ⇄ ] ───  启动按钮压在最底部
 *
 * 文字一律放在底部 scrim 之内、用纯白 —— 不在图上做「上半黑字下半白字」
 * 这种一半靠猜的对比度。封面顶部留空，视觉上先给图、后给信息。
 */
@Composable
internal fun CurrentInstanceCard(
    inst: InstanceUi?,
    launching: Boolean,
    // 启动阶段文案：补全大包要几分钟，用户需要知道在等什么
    launchStage: String? = null,
    launchProgress: Float = 0f,
    running: Boolean = false,
    onLaunch: () -> Unit,
    onSwitch: () -> Unit,
    onCreateInstance: () -> Unit = {},
    compact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    QkCard(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentPadding = PaddingValues(0.dp),
        animateSize = false,
    ) {
        if (inst == null) {
            Box(
                modifier = Modifier.fillMaxSize().padding(QkSpacing.xl),
                contentAlignment = Alignment.Center,
            ) {
                QkEmpty(
                    text = stringResource(R.string.home_no_instances),
                    actionText = stringResource(R.string.home_no_instances_hint),
                    onAction = onCreateInstance,
                )
            }
            return@QkCard
        }

        val pad = if (compact) QkSpacing.md else QkSpacing.lg
        Box(Modifier.fillMaxSize()) {
            QkCover(
                imagePath = inst.iconPath,
                name = inst.name,
                colorHex = inst.colorHex,
                seedKey = inst.id,
                // 主卡尺寸大，水印太大会变成噪点
                glyphScale = 0.55f,
                modifier = Modifier.fillMaxSize(),
            ) {
                // 封面是浅底（浅色主题 + 生成图）时，压在图上的文字与按钮全部反色。
                // 由 QkCover 通过 CompositionLocal 告知 —— 真实封面图永远按深底处理。
                val onLight = qkCoverOnLight()
                val fg = if (onLight) Color(0xFF17130F) else Color.White
                if (running) {
                    RunningPill(
                        onLight = onLight,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(QkSpacing.md),
                    )
                }

                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(pad),
                ) {
                    Text(
                        text = instanceDisplayName(inst.name),
                        style = MaterialTheme.typography.headlineSmall,
                        color = fg,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (inst.subtitle.isNotBlank()) {
                        Spacer(Modifier.height(QkSpacing.xxs))
                        Text(
                            text = inst.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = fg.copy(alpha = 0.78f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    Spacer(Modifier.height(if (compact) QkSpacing.sm else QkSpacing.md))

                    // 启动按钮：整屏最强的视觉元素
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        QkButton(
                            text = if (launching) {
                                launchStage ?: stringResource(R.string.home_launching)
                            } else if (running) {
                                stringResource(R.string.home_running)
                            } else {
                                stringResource(R.string.home_launch_game)
                            },
                            onClick = onLaunch,
                            tone = QkButtonTone.Filled,
                            icon = Icons.Filled.PlayArrow,
                            enabled = !launching,
                            loading = launching,
                            // 跟随主题色（QkButtonTone.Filled = primary/onPrimary）。
                            //
                            // 试过「按封面明度反相」的纯黑白方案，理由是怕主题色和
                            // 封面强调色撞色；但这个理由站不住 —— 封面强调色是按实例
                            // 挑的（绿/蓝/紫…），主操作如果跟着封面变就失去了品牌性，
                            // 彩色封面上放品牌色按钮是相册类产品的通行做法。
                            // 明度对比由主题色自身的 tone 保证：深色主题 primary 是
                            // tone 80 的亮色，浅色主题是 tone 40 的深色，两边都压得住。
                            modifier = Modifier
                                .weight(1f)
                                .height(if (compact) 48.dp else 54.dp),
                        )
                        Spacer(Modifier.width(QkSpacing.sm))
                        // 切换实例：压在封面上的半透明块，比实心色块轻
                        Surface(
                            modifier = Modifier
                                .size(if (compact) 48.dp else 54.dp)
                                .clip(MaterialTheme.shapes.extraLarge)
                                .qkPressable { onSwitch() },
                            shape = MaterialTheme.shapes.extraLarge,
                            color = if (onLight) {
                                Color.Black.copy(alpha = 0.07f)
                            } else {
                                Color.White.copy(alpha = 0.16f)
                            },
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Filled.SwapHoriz,
                                    contentDescription = stringResource(R.string.home_switch_instance),
                                    tint = fg,
                                )
                            }
                        }
                    }

                    // 启动进度：`launch://progress` 的百分比一直只写不读（审查 P1-2）。
                    // 补全大实例要好几分钟，光有阶段文案用户不知道还剩多少。
                    QkBannerVisibility(visible = launching && launchProgress > 0f) {
                        Column {
                            Spacer(Modifier.height(QkSpacing.xs))
                            QkProgressBar(progress = launchProgress)
                        }
                    }
                }
            }
        }
    }
}

/** 封面上的状态徽标（运行中 / 正在启动）。 */
@Composable
private fun RunningPill(onLight: Boolean, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(QkRadius.pill),
        color = if (onLight) Color.White.copy(alpha = 0.72f) else Color.Black.copy(alpha = 0.45f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = QkSpacing.sm, vertical = QkSpacing.xxs + 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(7.dp)
                    .background(Color(0xFF6BE06B), CircleShape),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.home_running),
                style = MaterialTheme.typography.labelMedium,
                color = if (onLight) Color(0xFF17130F) else Color.White,
            )
        }
    }
}

/**
 * 实例封面卡（网格用）。
 *
 * 16:10 的封面 + 两行文字，和内容中心的整合包卡片是同一套「图在上、字在下」
 * 的库式版式 —— 用户扫的是封面，不是名字。
 */
@Composable
internal fun InstanceCoverCard(
    inst: InstanceUi,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    QkCard(
        modifier = modifier.fillMaxWidth(),
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentPadding = PaddingValues(0.dp),
        animateSize = false,
    ) {
        QkCover(
            imagePath = inst.iconPath,
            name = inst.name,
            colorHex = inst.colorHex,
            seedKey = inst.id,
            glyphScale = 0.46f,
            // 卡面本身没有压在图上的一段长文字，不需要压暗；
            // 保留水印字母，网格里靠它区分实例。
            scrim = false,
            modifier = Modifier.fillMaxWidth().aspectRatio(16f / 10f),
        )
        Column(Modifier.padding(QkSpacing.sm)) {
            Text(
                text = instanceDisplayName(inst.name),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (inst.subtitle.isNotBlank()) {
                Text(
                    text = inst.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * 实例网格。
 *
 * 为什么手写分块而不用 `LazyVerticalGrid`：这些网格都挂在
 * `Column(verticalScroll)` 里（首页右栏 / 竖屏单列），嵌套同方向的
 * 可滚动容器会被测量成无限高度，直接崩。实例数量本来也只有几个到几十个，
 * `chunked` 后按行铺完全够用，还省掉一层滚动容器。
 */
@Composable
internal fun InstanceGrid(
    instances: List<InstanceUi>,
    columns: Int,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
    scope: String = "home",
) {
    val cols = columns.coerceAtLeast(1)
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(QkSpacing.sm),
    ) {
        instances.chunked(cols).forEachIndexed { rowIndex, row ->
            Row(horizontalArrangement = Arrangement.spacedBy(QkSpacing.sm)) {
                row.forEachIndexed { colIndex, inst ->
                    Box(Modifier.weight(1f)) {
                        QkAppear(scope = scope, index = rowIndex * cols + colIndex) {
                            InstanceCoverCard(inst, onClick = { onOpen(inst.id) })
                        }
                    }
                }
                // 末行不足一整行时补空位，否则最后一张会被拉成整行宽
                repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/**
 * 实例的展示名。
 *
 * `InstanceUi.name` 带着「（1.21.1）3.1.2」这类版本后缀，而卡片宽度有限 ——
 * 直接用会让名字永远被截断成「月落花野（1.21.1…」。版本信息副标题里已经有一份。
 */
internal fun instanceDisplayName(name: String): String =
    name.substringBefore("（").substringBefore("(").trim().ifBlank { name }
