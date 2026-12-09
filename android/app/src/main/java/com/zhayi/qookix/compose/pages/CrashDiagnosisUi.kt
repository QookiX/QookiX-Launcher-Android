package com.zhayi.qookix.compose.pages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zhayi.qookix.R
import com.zhayi.qookix.compose.theme.QkRadius
import com.zhayi.qookix.compose.theme.QkSpacing
import com.zhayi.qookix.compose.ui.QkButton
import com.zhayi.qookix.compose.ui.QkButtonTone
import com.zhayi.qookix.compose.ui.QkCard
import com.zhayi.qookix.compose.ui.QkDialog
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
    onCopyText: ((String) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    var showStack by remember { mutableStateOf(false) }

    QkDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(QkSpacing.xxs)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                ) {
                    Surface(
                        shape = RoundedCornerShape(QkRadius.small),
                        color = MaterialTheme.colorScheme.errorContainer,
                    ) {
                        Text(
                            text = "${severityLabel(diagnosis.severity)} · ${diagnosis.confidence}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(horizontal = QkSpacing.xs, vertical = 2.dp),
                        )
                    }
                    Text(
                        text = diagnosis.filename,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = diagnosis.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(QkSpacing.sm),
            ) {
                if (diagnosis.reason.isNotBlank()) {
                    Text(
                        text = diagnosis.reason,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                if (diagnosis.advice.isNotBlank()) {
                    QkCard(
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentPadding = PaddingValues(QkSpacing.sm),
                    ) {
                        Text(
                            text = "处理建议",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        Spacer(Modifier.height(QkSpacing.xxs))
                        Text(
                            text = diagnosis.advice,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
                if (diagnosis.affectedMods.isNotEmpty()) {
                    Text(
                        text = "关联模组",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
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
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = QkSpacing.xs, vertical = QkSpacing.xxs),
                                )
                            }
                        }
                    }
                }
                if (diagnosis.causes.size > 1) {
                    HorizontalDivider()
                    Text(
                        text = "其他命中线索",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    diagnosis.causes.drop(1).forEach { c ->
                        QkCard(
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            contentPadding = PaddingValues(QkSpacing.sm),
                        ) {
                            Text(
                                text = "${c.title}（${c.confidence}%）",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium,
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
                if (diagnosis.excerpt.isNotBlank()) {
                    Text(
                        text = "异常摘录",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Surface(
                        shape = RoundedCornerShape(QkRadius.small),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = diagnosis.excerpt,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                lineHeight = 16.sp,
                            ),
                            modifier = Modifier.padding(QkSpacing.sm),
                        )
                    }
                }
                if (diagnosis.stacktrace.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        QkButton(
                            text = if (showStack) "收起堆栈 (${diagnosis.stacktrace.size})" else "展开堆栈 (${diagnosis.stacktrace.size})",
                            onClick = { showStack = !showStack },
                            tone = QkButtonTone.Text,
                            compact = true,
                        )
                        if (onCopyText != null) {
                            QkButton(
                                text = "复制堆栈",
                                onClick = { onCopyText(diagnosis.stacktrace.joinToString("\n")) },
                                tone = QkButtonTone.Text,
                                compact = true,
                            )
                        }
                    }
                    if (showStack) {
                        Surface(
                            shape = RoundedCornerShape(QkRadius.small),
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = diagnosis.stacktrace.joinToString("\n"),
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    lineHeight = 15.sp,
                                ),
                                modifier = Modifier.padding(QkSpacing.sm),
                            )
                        }
                    }
                }
                if (diagnosis.details.isNotEmpty()) {
                    HorizontalDivider()
                    Text(
                        text = "环境摘要",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    diagnosis.details.forEach { d ->
                        Text(
                            text = "${d.key}: ${d.value}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        confirmButton = {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(QkSpacing.xs),
            ) {
                if (onOpenInstance != null) {
                    QkButton(
                        text = "打开实例",
                        onClick = onOpenInstance,
                        tone = QkButtonTone.Tonal,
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
        },
    )
}
