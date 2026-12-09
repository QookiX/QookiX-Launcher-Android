package com.zhayi.qookix.compose.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.zhayi.qookix.R
import com.zhayi.qookix.compose.theme.QkRadius
import com.zhayi.qookix.compose.theme.QkSpacing
import com.zhayi.qookix.compose.ui.QkButton
import com.zhayi.qookix.compose.ui.QkButtonTone
import com.zhayi.qookix.compose.ui.QkCard
import org.json.JSONObject

data class CrashCauseUi(
    val id: String,
    val severity: String,
    val title: String,
    val reason: String,
    val advice: String,
    val evidence: String,
    val confidence: Int,
)

data class CrashDetailItemUi(
    val key: String,
    val value: String,
)

data class CrashDiagnosisUi(
    val filename: String,
    val severity: String,
    val title: String,
    val reason: String,
    val advice: String,
    val excerpt: String,
    val confidence: Int,
    val affectedMods: List<String>,
    val causes: List<CrashCauseUi>,
    val stacktrace: List<String>,
    val details: List<CrashDetailItemUi>,
) {
    fun toPlainSummary(): String = buildString {
        appendLine("[$title] (${severityLabel(severity)}, 置信度 $confidence%)")
        if (reason.isNotBlank()) appendLine("原因：$reason")
        if (advice.isNotBlank()) appendLine("建议：$advice")
        if (affectedMods.isNotEmpty()) appendLine("关联模组：${affectedMods.joinToString("、")}")
        if (excerpt.isNotBlank()) appendLine("\n摘录：\n$excerpt")
        if (stacktrace.isNotEmpty()) appendLine("\n堆栈：\n${stacktrace.joinToString("\n")}")
    }.trim()
}

fun parseCrashDiagnosis(filename: String, o: JSONObject): CrashDiagnosisUi {
    val modsArr = o.optJSONArray("affected_mods")
    val mods = buildList {
        if (modsArr != null) {
            for (i in 0 until modsArr.length()) {
                val s = modsArr.optString(i).trim()
                if (s.isNotEmpty()) add(s)
            }
        }
    }
    val causesArr = o.optJSONArray("causes")
    val causes = buildList {
        if (causesArr != null) {
            for (i in 0 until causesArr.length()) {
                val c = causesArr.optJSONObject(i) ?: continue
                add(
                    CrashCauseUi(
                        id = c.optString("id"),
                        severity = c.optString("severity", "unknown"),
                        title = c.optString("title"),
                        reason = c.optString("reason"),
                        advice = c.optString("advice"),
                        evidence = c.optString("evidence"),
                        confidence = c.optInt("confidence", 0),
                    )
                )
            }
        }
    }
    val stackArr = o.optJSONArray("stacktrace")
    val stack = buildList {
        if (stackArr != null) {
            for (i in 0 until stackArr.length()) {
                val s = stackArr.optString(i).trim()
                if (s.isNotEmpty()) add(s)
            }
        }
    }
    val detailsArr = o.optJSONArray("details")
    val details = buildList {
        if (detailsArr != null) {
            for (i in 0 until detailsArr.length()) {
                val d = detailsArr.optJSONObject(i) ?: continue
                val k = d.optString("key").trim()
                val v = d.optString("value").trim()
                if (k.isNotEmpty() && v.isNotEmpty()) add(CrashDetailItemUi(k, v))
            }
        }
    }
    return CrashDiagnosisUi(
        filename = filename,
        severity = o.optString("severity", "unknown"),
        title = o.optString("title").ifBlank { "崩溃诊断结果" },
        reason = o.optString("reason"),
        advice = o.optString("advice"),
        excerpt = o.optString("excerpt"),
        confidence = o.optInt("confidence", 0),
        affectedMods = mods,
        causes = causes,
        stacktrace = stack,
        details = details,
    )
}

private fun severityLabel(s: String): String = when (s) {
    "mod" -> "模组冲突"
    "oom" -> "内存不足"
    "gl" -> "图形渲染"
    "java_ver" -> "Java 版本"
    "jvm" -> "JVM/环境"
    "lwjgl" -> "依赖库"
    else -> "待确认"
}

/**
 * 严重级别配色。
 *
 * 原来所有级别共用一个 `errorContainer` 红块 —— 但「内存不足」和「图形渲染」
 * 的危险程度完全不同，全标红等于没有优先级。按类分组给色：
 *   · 红（error）：内存不足、模组冲突 —— 不改配置/不改模组就起不来
 *   · 橙（tertiary）：图形渲染、Java 版本 —— 能救，但要换东西
 *   · 中性：环境/依赖库、未识别 —— 信息量不足
 */
@Composable
private fun severityColors(severity: String): Pair<Color, Color> {
    val c = MaterialTheme.colorScheme
    return when (severity) {
        "oom", "mod" -> c.errorContainer to c.onErrorContainer
        "gl", "java_ver" -> c.tertiaryContainer to c.onTertiaryContainer
        "jvm", "lwjgl" -> c.secondaryContainer to c.onSecondaryContainer
        else -> c.surfaceContainerHighest to c.onSurfaceVariant
    }
}

/**
 * 崩溃诊断详情。
 *
 * ── 2026-12-10 改版：从「一个窄弹窗」变成「页面式宽弹窗」──────────────
 * 旧版是一个 420dp 高的窄对话框，所有内容挤在一列里往下滚，横屏下左边空掉
 * 一大片、右边堆成一条。现在：
 *   · 宽度放到屏宽 94%（上限 1080dp），横屏铺开；
 *   · ≥680dp 时切**两栏**：左栏是"怎么修"（原因 / 建议 / 模组 / 其他线索），
 *     右栏是"证据"（异常摘录 / 堆栈 / 环境摘要），各自独立滚动；
 *   · 窄屏自动退回单列，行为与旧版一致；
 *   · 严重级别按类型配色，不再是清一色红块。
 *
 * 没有做成独立导航页面是有意的：崩溃信息是**上下文弹层**，做成页面就得进
 * 返回栈、要处理"从哪个页面弹出来的"，而且实例详情里已经有崩溃 tab 承担
 * 常态入口。这里只是把同一份内容按大屏重新排布。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CrashDiagnosisDialog(
    diagnosis: CrashDiagnosisUi,
    /**
     * 「重新诊断」。传 null 就不显示这个按钮 ——
     * 崩溃后自动弹出的场景里结果是刚算出来的，重算没有意义。
     */
    onReanalyze: (() -> Unit)? = null,
    onOpenDiagnostics: (() -> Unit)? = null,
    /** 传了就多一个「打开实例」入口（自动弹窗用，手动打开的场景本来就在实例页）。 */
    onOpenInstance: (() -> Unit)? = null,
    /** 直达实例详情的「日志」页 —— 桌面端 CrashDialog 的「查看日志」。 */
    onOpenLogs: (() -> Unit)? = null,
    /** 直达实例详情的「崩溃」页 —— 桌面端 CrashDialog 的「崩溃分析」。 */
    onOpenCrashes: (() -> Unit)? = null,
    /**
     * 「不再自动弹出」。只在崩溃后自动弹出的场景给（手动打开的窗口没有这个语义）。
     * 关掉后仍会保留崩溃报告与诊断，只是不再主动打扰。
     */
    onDisableAuto: (() -> Unit)? = null,
    onCopyText: ((String) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    var showStack by remember(diagnosis.filename) { mutableStateOf(false) }
    val (sevBg, sevFg) = severityColors(diagnosis.severity)

    // 弹窗给**确定高度**，内容区才能拿到确定高度。
    //
    // ⚠️ 2026-12-10 修（用户反馈「右半边滑不到底」）：
    // 上一版给两栏 Row 写了一个算出来的高度（屏高 × 0.92 − 188dp），
    // 但外层的 `QkDialog` 里内容盒是 `weight(1f, fill = false)` ——
    // 它能用的高度取决于标题和按钮实际占多少，和那个估算值不一定相等。
    // 估算偏大时 Row 比可见区域高，底部被父布局裁掉，而栏自己的滚动区
    // 按 Row 的高度算 → 永远滚不到最后一行。
    //
    // 现在把弹窗高度定死为屏高 90%，内容盒拿到的是「剩余空间」这个确定值，
    // 两栏直接 fillMaxHeight 对齐，不再有估算误差。
    val config = androidx.compose.ui.platform.LocalConfiguration.current
    val screenHeight = config.screenHeightDp.dp
    // 两栏的阈值取 680dp：再窄下去左右各 300dp 出头，摘录的等宽文本会频繁折行。
    // 用屏宽算而不是 `BoxWithConstraints.maxWidth` —— 那个是 SubcomposeLayout，
    // 放进 `weight(1f)` 的高度链里会让内容拿不到确定高度，滚动直接失效。
    val twoPane = (config.screenWidthDp.dp * 0.94f) >= 680.dp

    // 用原生 Dialog + Surface 自绘容器，而不是复用 QkDialog。
    //
    // ⚠️ 为什么：QkDialog 内部的内容盒是 `weight(1f, fill = false)` —— 高度由
    // 内容自己决定、只是被上限截断。在这种盒子里放 `fillMaxHeight` 的两栏，
    // 两栏的高度会等于**内容高度**而不是**可视高度**，于是永远不溢出、
    // 也就永远滚不动，多出来的部分是被父层裁掉的（用户看到的「滑不到底」）。
    // 这里要的是「定高容器 + 内部滚动」，QkDialog 的语义不适用。
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .widthIn(max = 1080.dp)
                .fillMaxWidth(0.94f)
                .height(screenHeight * 0.90f),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
        ) {
            Column(modifier = Modifier.fillMaxSize().padding(QkSpacing.xl)) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(QkSpacing.sm),
                ) {
                    Surface(shape = RoundedCornerShape(QkRadius.pill), color = sevBg) {
                        Text(
                            text = "${severityLabel(diagnosis.severity)} · ${diagnosis.confidence}%",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = sevFg,
                            modifier = Modifier.padding(horizontal = QkSpacing.sm, vertical = 3.dp),
                        )
                    }
                    Text(
                        text = diagnosis.title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        modifier = Modifier.weight(1f),
                    )
                }
                Text(
                    text = diagnosis.filename,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            Spacer(Modifier.height(QkSpacing.md))
            // weight(1f) 在外层定高 Column 里拿到的是**确定高度**，
            // 两栏 fillMaxHeight 后才能真正溢出并滚动。
            Box(Modifier.fillMaxWidth().weight(1f)) {
                val left: @Composable ColumnScope.() -> Unit = {
                    if (diagnosis.reason.isNotBlank()) {
                        Text(
                            text = diagnosis.reason,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    if (diagnosis.advice.isNotBlank()) {
                        QkCard(
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            contentPadding = PaddingValues(QkSpacing.md),
                        ) {
                            Text(
                                text = "处理建议",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            Spacer(Modifier.height(QkSpacing.xxs))
                            Text(
                                text = diagnosis.advice,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                    if (diagnosis.affectedMods.isNotEmpty()) {
                        SectionLabel("关联模组")
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                            verticalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                        ) {
                            diagnosis.affectedMods.forEach { mod ->
                                Surface(
                                    shape = RoundedCornerShape(QkRadius.small),
                                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                ) {
                                    Text(
                                        text = mod,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(horizontal = QkSpacing.sm, vertical = QkSpacing.xxs),
                                    )
                                }
                            }
                        }
                    }
                    if (diagnosis.causes.size > 1) {
                        SectionLabel("其他命中线索")
                        diagnosis.causes.drop(1).forEach { c ->
                            QkCard(
                                modifier = Modifier.fillMaxWidth(),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                contentPadding = PaddingValues(QkSpacing.sm),
                                ) {
                                Text(
                                    text = "${c.title}（${c.confidence}%）",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                if (c.advice.isNotBlank()) {
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = c.advice,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }

                val right: @Composable ColumnScope.() -> Unit = {
                    if (diagnosis.excerpt.isNotBlank()) {
                        SectionLabel("异常摘录")
                        CodeBlock(diagnosis.excerpt)
                    }
                    if (diagnosis.stacktrace.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "调用堆栈（${diagnosis.stacktrace.size}）",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            QkButton(
                                text = if (showStack) "收起" else "展开",
                                onClick = { showStack = !showStack },
                                tone = QkButtonTone.Text,
                                compact = true,
                            )
                            if (onCopyText != null) {
                                QkButton(
                                    text = "复制",
                                    onClick = { onCopyText(diagnosis.stacktrace.joinToString("\n")) },
                                    tone = QkButtonTone.Text,
                                    compact = true,
                                )
                            }
                        }
                        if (showStack) {
                            CodeBlock(diagnosis.stacktrace.joinToString("\n"))
                        }
                    }
                    if (diagnosis.details.isNotEmpty()) {
                        SectionLabel("环境摘要")
                        QkCard(
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            contentPadding = PaddingValues(QkSpacing.sm),
                        ) {
                            diagnosis.details.forEach { d ->
                                Row(Modifier.fillMaxWidth()) {
                                    Text(
                                        text = d.key,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.widthIn(min = 96.dp),
                                    )
                                    Text(
                                        text = d.value,
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                }

                if (twoPane) {
                    // ⚠️ 2026-12-10：**整页一个滚动**，两栏并排放在里面一起滚。
                    //
                    // 试过「两栏各自 verticalScroll」，在这套布局里反复出问题：
                    // 外面的容器是 weight 高度、里面是 ScrollColumn、再里面是带
                    // 自定义测量的 QkCard —— 滚动范围会按错误的（偏小的）内容高度
                    // 计算，表现为「滚到某张卡片的顶边就停住」。
                    // 单滚动容器没有这个问题，而且整页一起滚更符合"看一份报告"的直觉。
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState()),
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(QkSpacing.xl)) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(QkSpacing.sm),
                                content = left,
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(QkSpacing.sm),
                                content = right,
                            )
                        }
                        // 末尾留白：滚到底时最后一张卡不贴着视口边缘，
                        // 否则看起来像「下面还有内容被切了」。
                        Spacer(Modifier.height(QkSpacing.sm))
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(QkSpacing.sm),
                    ) {
                        left()
                        if (diagnosis.excerpt.isNotBlank() || diagnosis.stacktrace.isNotEmpty() ||
                            diagnosis.details.isNotEmpty()
                        ) {
                            HorizontalDivider()
                        }
                        right()
                    }
                }
            }
            Spacer(Modifier.height(QkSpacing.md))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(QkSpacing.xs),
            ) {
                if (onOpenLogs != null) {
                    QkButton(
                        text = "查看日志",
                        onClick = onOpenLogs,
                        tone = QkButtonTone.Tonal,
                        compact = true,
                    )
                }
                if (onOpenCrashes != null) {
                    QkButton(
                        text = "崩溃分析",
                        onClick = onOpenCrashes,
                        tone = QkButtonTone.Tonal,
                        compact = true,
                    )
                }
                if (onOpenInstance != null) {
                    QkButton(
                        text = "打开实例",
                        onClick = onOpenInstance,
                        tone = QkButtonTone.Tonal,
                        compact = true,
                    )
                }
                if (onDisableAuto != null) {
                    QkButton(
                        text = "不再自动弹出",
                        onClick = onDisableAuto,
                        tone = QkButtonTone.Text,
                        compact = true,
                    )
                }
                if (onOpenDiagnostics != null) {
                    QkButton(
                        text = "环境诊断",
                        onClick = onOpenDiagnostics,
                        tone = QkButtonTone.Tonal,
                        compact = true,
                    )
                }
                if (onReanalyze != null) {
                    QkButton(
                        text = "重新诊断",
                        onClick = onReanalyze,
                        tone = QkButtonTone.Text,
                        compact = true,
                    )
                }
                if (onCopyText != null) {
                    QkButton(
                        text = stringResource(R.string.instance_detail_copy),
                        onClick = { onCopyText(diagnosis.toPlainSummary()) },
                        tone = QkButtonTone.Text,
                        compact = true,
                    )
                }
                QkButton(
                    text = stringResource(R.string.instance_detail_close),
                    onClick = onDismiss,
                    tone = QkButtonTone.Text,
                    compact = true,
                )
            }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Medium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** 等宽代码块：摘录与堆栈共用，避免两处各写一份字号/行高。 */
@Composable
private fun CodeBlock(text: String) {
    Surface(
        shape = RoundedCornerShape(QkRadius.small),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall.copy(
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                lineHeight = 16.sp,
            ),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(QkSpacing.sm),
        )
    }
}
