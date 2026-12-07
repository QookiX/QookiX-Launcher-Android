/*
 * 首页的实例卡片（2026-11-04 从 HomePage.kt 拆出）。
 *
 * 拆分原因：HomePage.kt 顶到 664 行预算后，给空态加一个按钮都得先删两行注释。
 * 而这三块（小节标题 / 主卡 / 最近卡片）本来就是独立组件，与页面布局无关。
 */

package com.zhayi.qookix.compose.pages

import com.zhayi.qookix.compose.theme.QkSpacing
import com.zhayi.qookix.compose.theme.QkRadius

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import com.zhayi.qookix.compose.motion.pressScale
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import com.zhayi.qookix.R
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zhayi.qookix.compose.ui.QkAppear
import com.zhayi.qookix.compose.ui.QkBannerVisibility
import com.zhayi.qookix.compose.ui.QkButton
import com.zhayi.qookix.compose.ui.QkButtonTone
import com.zhayi.qookix.compose.ui.QkCard
import com.zhayi.qookix.compose.ui.QkEmpty
import com.zhayi.qookix.compose.ui.QkProgressBar
import com.zhayi.qookix.compose.theme.qkPressable

/**
 * 首页（门面）。
 *
 * ── 设计取向：游戏启动器的门面感 ────────────────────────────────────────
 * 这是用户明确要的「混合风格」里的**游戏感那一半**：
 *   - 左侧：当前实例的**主卡片** —— 大、突出、带醒目的「启动游戏」大按钮
 *   - 右侧：最近实例的横向卡片列表 + 进行中任务 + 最新新闻
 *
 * 横屏（本项目优先）下左右分栏；竖屏时自然堆叠成单列。
 *
 * ── 为什么这样布局 ─────────────────────────────────────────────────────
 * 横屏宽度充裕（本机 ~1800dp 可用宽），把「当前实例 + 启动」放左侧固定宽度，
 * 视线不用横跨整屏就能完成最高频动作；右侧放次要信息（可滚动）。
 *
 * 全部用 MD3 组件：Card / Button / LinearProgressIndicator，
 * 靠 surface-container 明度差分层，不画描边。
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
) {
    QkCard(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentPadding = PaddingValues(if (compact) QkSpacing.sm else QkSpacing.lg),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (inst == null) {
                QkEmpty(
                    text = stringResource(R.string.home_no_instances),
                    actionText = stringResource(R.string.home_no_instances_hint),
                    onAction = onCreateInstance,
                )
                return@Column
            }

            // 实例图标（大）
            val heroIconFile = inst.iconPath?.takeIf { it.isNotBlank() }?.let { java.io.File(it) }?.takeIf { it.isFile }
            Surface(
                modifier = Modifier
                    .size(if (compact) 64.dp else 96.dp)
                    .clip(RoundedCornerShape(QkRadius.card)),
                color = if (heroIconFile != null) androidx.compose.ui.graphics.Color.Transparent else MaterialTheme.colorScheme.primaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (heroIconFile != null) {
                        coil3.compose.AsyncImage(
                            model = heroIconFile,
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                        )
                    } else {
                        Text(
                            // ⚠️ 取「首个字母或数字」而不是 take(1)：
                            // 实例名常以版本号开头（如「26.3」），take(1) 只会得到 "2"，
                            // 看起来像页码而不是图标。这里取首个字母/数字组成的短标记。
                            text = iconGlyph(inst.name),
                            style = MaterialTheme.typography.displaySmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            }

            Spacer(Modifier.height(if (compact) QkSpacing.xs else QkSpacing.md))
            Text(
                text = inst.name,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                // 居中卡片里文字也要居中，否则名字贴着左边、图标居中，重心又歪了
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            Spacer(Modifier.height(QkSpacing.xs))
            Text(
                text = inst.subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )

            Spacer(Modifier.height(if (compact) QkSpacing.sm else QkSpacing.lg))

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
                    modifier = Modifier
                        .weight(1f)
                        .height(if (compact) 48.dp else 56.dp),
                )
                Spacer(Modifier.width(QkSpacing.sm))
                // 切换实例
                Surface(
                    modifier = Modifier
                        .size(if (compact) 48.dp else 56.dp)
                        .clip(MaterialTheme.shapes.extraLarge)
                        .qkPressable { onSwitch() },
                    shape = MaterialTheme.shapes.extraLarge,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.SwapHoriz,
                            contentDescription = stringResource(R.string.home_switch_instance),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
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

@Composable
internal fun RecentInstanceCard(inst: InstanceUi, onClick: () -> Unit) {
    QkCard(
        modifier = Modifier.width(150.dp),
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
            val recentIconFile = inst.iconPath?.takeIf { it.isNotBlank() }?.let { java.io.File(it) }?.takeIf { it.isFile }
            Surface(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(QkRadius.medium)),
                color = if (recentIconFile != null) androidx.compose.ui.graphics.Color.Transparent else MaterialTheme.colorScheme.secondaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (recentIconFile != null) {
                        coil3.compose.AsyncImage(
                            model = recentIconFile,
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                        )
                    } else {
                        Text(
                            // 与主卡共用 iconGlyph：实例名常是版本号（「26.3」），
                            // take(1) 只会得到 "2"，看起来像页码。
                            text = iconGlyph(inst.name),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
            }
            Spacer(Modifier.height(QkSpacing.sm))
            Text(
                // ⚠️ 不能直接用 inst.name：它带着「（1.21.1）3.1.2」这类版本后缀，
                // 而这张卡只有 150dp 宽 —— 表现是「月落花野（1.21.1…」永远被截断。
                // 版本信息下面 subtitle 已经有一份（NeoForge 21.1.251），这里只取实例名。
                text = inst.name
                    .substringBefore("（")
                    .substringBefore("(")
                    .trim()
                    .ifBlank { inst.name },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = inst.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
    }
}

internal fun iconGlyph(name: String): String {
    val trimmed = name.trim()
    if (trimmed.isEmpty()) return "?"

    // 有字母：取首个字母
    val letter = trimmed.firstOrNull { it.isLetter() }
    if (letter != null) return letter.uppercase()

    // 纯数字：取「.」前的主版本号，最多 2 字符
    val major = trimmed.substringBefore('.')
    return major.take(2).ifEmpty { "?" }
}
