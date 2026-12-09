package com.zhayi.qookix.compose.pages

import android.content.Context
import android.content.ContextWrapper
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zhayi.qookix.R
import com.zhayi.qookix.compose.ComposeMainActivity
import com.zhayi.qookix.compose.bridge.QookixApi
import com.zhayi.qookix.compose.bridge.collectDiagnostics
import com.zhayi.qookix.compose.bridge.deleteDiagnosticReport
import com.zhayi.qookix.compose.bridge.listDiagnosticReports
import com.zhayi.qookix.compose.bridge.readDiagnosticReport
import com.zhayi.qookix.compose.bridge.saveDiagnosticReport
import com.zhayi.qookix.compose.bridge.saveTextFile
import com.zhayi.qookix.compose.theme.QkSpacing
import com.zhayi.qookix.compose.ui.QkBusy
import com.zhayi.qookix.compose.ui.QkButton
import com.zhayi.qookix.compose.ui.QkButtonTone
import com.zhayi.qookix.compose.ui.QkCard
import com.zhayi.qookix.compose.ui.QkDialog
import com.zhayi.qookix.compose.ui.QkEmpty
import com.zhayi.qookix.compose.ui.QkFeedback
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class DiagSectionUi(
    val id: String,
    val title: String,
    val content: String,
)

private data class DiagReportUi(
    val generatedAt: Long,
    val sections: List<DiagSectionUi>,
    val markdown: String,
    val redactedCount: Int,
)

private data class DiagHistoryEntryUi(
    val filename: String,
    val modified: Long,
    val size: Long,
)

/**
 * 环境诊断的内存缓存。
 *
 * 采集要扫实例目录（自检）+ 并发探测 5 个下载源，最坏要等 3 秒；
 * 而「另存为 / 复制 / 来回关开弹窗」都会重开这个对话框 —— 每次都重扫
 * 纯属浪费。按实例缓存 3 分钟，超过就当作过期，「重新采集」永远绕过缓存。
 *
 * 不落盘：诊断里含设备路径等信息，没必要留痕；进程退出即失效。
 */
private object DiagCache {
    private const val TTL_MS = 3 * 60 * 1000L

    private class Entry(val report: DiagReportUi, val at: Long)

    private val entries = mutableMapOf<String, Entry>()

    fun get(key: String): DiagReportUi? {
        val e = entries[key] ?: return null
        if (System.currentTimeMillis() - e.at > TTL_MS) {
            entries.remove(key)
            return null
        }
        return e.report
    }

    fun put(key: String, report: DiagReportUi) {
        entries[key] = Entry(report, System.currentTimeMillis())
    }
}

/**
 * 从 Compose 的 Context 里剥出宿主 Activity。
 *
 * `LocalContext.current` 在对话框/主题包装里拿到的常常是 `ContextThemeWrapper`，
 * 直接 `as ComposeMainActivity` 会失败 —— 那样「另存为」按钮就永远不出现。
 */
private tailrec fun Context.findComposeActivity(): ComposeMainActivity? = when (this) {
    is ComposeMainActivity -> this
    is ContextWrapper -> baseContext.findComposeActivity()
    else -> null
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DiagnosticsDialog(
    api: QookixApi,
    instanceId: String? = null,
    onCopyText: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var tab by remember { mutableIntStateOf(0) } // 0 = 当前诊断, 1 = 历史报告
    val context = LocalContext.current
    val activity = remember(context) { context.findComposeActivity() }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var report by remember { mutableStateOf<DiagReportUi?>(null) }
    /** 当前展示的是不是缓存（后面标一句来源，免得用户以为网络结果是实时的）。 */
    var fromCache by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }

    var history by remember { mutableStateOf<List<DiagHistoryEntryUi>>(emptyList()) }
    var historyLoading by remember { mutableStateOf(false) }
    var viewingFile by remember { mutableStateOf<String?>(null) }
    var viewingContent by remember { mutableStateOf<String?>(null) }

    fun collectNow(force: Boolean = false) {
        val key = instanceId ?: "device"
        if (!force) {
            DiagCache.get(key)?.let { cached ->
                loading = false
                error = null
                report = cached
                fromCache = true
                return
            }
        }
        loading = true
        error = null
        api.collectDiagnostics(instanceId) { r ->
            loading = false
            r.fold(
                onSuccess = { o ->
                    val arr = o.optJSONArray("sections")
                    val sections = buildList {
                        if (arr != null) {
                            for (i in 0 until arr.length()) {
                                val s = arr.optJSONObject(i) ?: continue
                                add(
                                    DiagSectionUi(
                                        id = s.optString("id"),
                                        title = s.optString("title"),
                                        content = s.optString("content"),
                                    )
                                )
                            }
                        }
                    }
                    val rep = DiagReportUi(
                        generatedAt = o.optLong("generated_at", System.currentTimeMillis() / 1000L),
                        sections = sections,
                        markdown = o.optString("markdown"),
                        redactedCount = o.optInt("redacted_count", 0),
                    )
                    report = rep
                    fromCache = false
                    DiagCache.put(key, rep)
                },
                onFailure = { e -> error = e.message ?: "诊断采集失败" },
            )
        }
    }

    fun loadHistory() {
        historyLoading = true
        api.listDiagnosticReports { r ->
            historyLoading = false
            r.onSuccess { arr ->
                history = buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        add(
                            DiagHistoryEntryUi(
                                filename = o.optString("filename"),
                                modified = o.optLong("modified", 0L),
                                size = o.optLong("size", 0L),
                            )
                        )
                    }
                }
            }
        }
    }

    LaunchedEffect(instanceId) {
        collectNow()
        loadHistory()
    }

    viewingFile?.let { fname ->
        QkDialog(
            onDismissRequest = { viewingFile = null; viewingContent = null },
            title = { Text(fname, style = MaterialTheme.typography.titleSmall) },
            text = {
                Text(
                    text = viewingContent ?: stringResource(R.string.instance_detail_loading),
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp)
                        .verticalScroll(rememberScrollState()),
                )
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs)) {
                    QkButton(
                        text = stringResource(R.string.instance_detail_copy),
                        onClick = { viewingContent?.let(onCopyText) },
                        tone = QkButtonTone.Text,
                        enabled = viewingContent != null,
                        compact = true,
                    )
                    QkButton(
                        text = stringResource(R.string.instance_detail_close),
                        onClick = { viewingFile = null; viewingContent = null },
                        tone = QkButtonTone.Text,
                        compact = true,
                    )
                }
            },
        )
    }

    QkDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(QkSpacing.xs)) {
                Text("环境诊断报告")
                Row(horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs)) {
                    FilterChip(
                        selected = tab == 0,
                        onClick = { tab = 0 },
                        label = { Text("当前采集") },
                    )
                    FilterChip(
                        selected = tab == 1,
                        onClick = {
                            tab = 1
                            loadHistory()
                        },
                        label = { Text("历史 (${history.size})") },
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 400.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(QkSpacing.sm),
            ) {
                if (tab == 0) {
                    when {
                        loading -> QkBusy(
                            label = "正在采集设备、Java 与日志信息…",
                            modifier = Modifier.fillMaxWidth().padding(vertical = QkSpacing.lg),
                        )
                        error != null -> Text(
                            text = error.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                        report != null -> {
                            val rep = report!!
                            if (fromCache) {
                                Text(
                                    text = "3 分钟内采集过，直接复用结果；点「重新采集」可强制重扫",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (rep.redactedCount > 0) {
                                Text(
                                    text = "已自动脱敏 ${rep.redactedCount} 处路径/令牌等敏感信息",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            rep.sections.forEach { sec ->
                                QkCard(
                                    modifier = Modifier.fillMaxWidth(),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    contentPadding = PaddingValues(QkSpacing.sm),
                                ) {
                                    Text(
                                        text = sec.title,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Spacer(Modifier.height(QkSpacing.xxs))
                                    Text(
                                        text = sec.content,
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.sp,
                                            lineHeight = 16.sp,
                                        ),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                } else {
                    when {
                        historyLoading -> QkBusy(
                            label = "正在读取历史报告…",
                            modifier = Modifier.fillMaxWidth().padding(vertical = QkSpacing.lg),
                        )
                        history.isEmpty() -> QkEmpty(
                            text = "暂无保存的诊断报告",
                            hint = "在当前采集页点击「保存」即可归档，最多保留 20 份",
                        )
                        else -> {
                            val fmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }
                            history.forEach { item ->
                                QkCard(
                                    modifier = Modifier.fillMaxWidth(),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    contentPadding = PaddingValues(QkSpacing.sm),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = item.filename,
                                                style = MaterialTheme.typography.bodySmall.copy(
                                                    fontFamily = FontFamily.Monospace,
                                                ),
                                                fontWeight = FontWeight.Medium,
                                            )
                                            Text(
                                                text = "${fmt.format(Date(item.modified * 1000L))} · ${(item.size / 1024).coerceAtLeast(1)} KB",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        QkButton(
                                            text = "查看",
                                            onClick = {
                                                viewingFile = item.filename
                                                viewingContent = null
                                                api.readDiagnosticReport(item.filename) { r ->
                                                    r.onSuccess { viewingContent = it }
                                                    r.onFailure { viewingContent = it.message ?: "读取失败" }
                                                }
                                            },
                                            tone = QkButtonTone.Text,
                                            compact = true,
                                        )
                                        QkButton(
                                            text = "删除",
                                            onClick = {
                                                api.deleteDiagnosticReport(item.filename) { r ->
                                                    r.onSuccess {
                                                        QkFeedback.show("已删除 ${item.filename}")
                                                        loadHistory()
                                                    }
                                                }
                                            },
                                            tone = QkButtonTone.Danger,
                                            compact = true,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(QkSpacing.xs),
            ) {
                if (tab == 0) {
                    QkButton(
                        text = "重新采集",
                        onClick = { collectNow(force = true) },
                        tone = QkButtonTone.Text,
                        enabled = !loading,
                        compact = true,
                    )
                    QkButton(
                        text = if (saving) "保存中…" else "保存",
                        onClick = {
                            val rep = report ?: return@QkButton
                            saving = true
                            api.saveDiagnosticReport(rep.markdown, rep.generatedAt) { r ->
                                saving = false
                                r.onSuccess { fname ->
                                    QkFeedback.show("已保存 $fname")
                                    loadHistory()
                                }
                                r.onFailure { e ->
                                    QkFeedback.show(e.message ?: "保存失败")
                                }
                            }
                        },
                        tone = QkButtonTone.Tonal,
                        enabled = !loading && !saving && report != null,
                        compact = true,
                    )
                    // 另存为 .md：和桌面端 `save_report`（另存为文件）等价。
                    // 复制全文适合聊天窗口，落成文件适合附到 issue / 发给别人。
                    if (activity != null) {
                        QkButton(
                            text = "另存为…",
                            onClick = {
                                val rep = report ?: return@QkButton
                                val stamp = SimpleDateFormat(
                                    "yyyyMMdd-HHmmss",
                                    Locale.US,
                                ).format(Date())
                                activity.createTextDocument(
                                    "diagnostics-$stamp.md",
                                    "text/markdown",
                                ) { uri ->
                                    if (uri == null) return@createTextDocument
                                    api.saveTextFile(uri, rep.markdown) { r ->
                                        r.onSuccess { QkFeedback.show("已保存诊断报告") }
                                        r.onFailure { e -> QkFeedback.show(e.message ?: "保存失败") }
                                    }
                                }
                            },
                            tone = QkButtonTone.Text,
                            enabled = report != null,
                            compact = true,
                        )
                    }
                    QkButton(
                        text = "复制全文",
                        onClick = { report?.markdown?.let(onCopyText) },
                        tone = QkButtonTone.Text,
                        enabled = report != null,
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
