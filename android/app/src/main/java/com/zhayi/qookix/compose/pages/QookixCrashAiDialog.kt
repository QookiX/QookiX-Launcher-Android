package com.zhayi.qookix.compose.pages

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.zhayi.qookix.compose.ui.QkDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.zhayi.qookix.BuildConfig
import com.zhayi.qookix.R
import com.zhayi.qookix.compose.theme.QkSpacing
import org.json.JSONArray
import org.json.JSONObject

private const val CRASH_AI_PREFS = "qookix_crash_ai"
private const val KEY_CONSENTED = "consented"

internal fun hasCrashAiConsent(context: Context): Boolean =
    context.getSharedPreferences(CRASH_AI_PREFS, Context.MODE_PRIVATE).getBoolean(KEY_CONSENTED, false)

internal fun saveCrashAiConsent(context: Context) {
    context.getSharedPreferences(CRASH_AI_PREFS, Context.MODE_PRIVATE)
        .edit().putBoolean(KEY_CONSENTED, true).apply()
}

private fun redactForAi(text: String): String {
    var out = text
    out = out.replace(Regex("""([A-Za-z]:\\Users\\|/home/|/Users/)[^\\/\s]+"""), "$1<user>")
    out = out.replace(Regex("""(?i)(access_token|refresh_token|session_id|password|authorization)\s*[:=]\s*[^\s,;]+"""), "$1=<redacted>")
    return out
}

private fun truncateUtf8Bytes(text: String, maxBytes: Int): Pair<String, Boolean> {
    val bytes = text.toByteArray(Charsets.UTF_8)
    if (bytes.size <= maxBytes) return text to false
    var end = maxBytes
    while (end > 0 && (bytes[end].toInt() and 0xC0) == 0x80) end--
    return (String(bytes, 0, end, Charsets.UTF_8) + "…") to true
}

internal fun buildCrashAiPayload(
    mcVersion: String,
    loader: String,
    rawContent: String,
    localHint: String,
): JSONObject {
    val cleaned = redactForAi(rawContent)
    val (capped, truncated) = truncateUtf8Bytes(cleaned, 12_000)
    val stackLines = cleaned.lineSequence()
        .filter { it.trimStart().startsWith("at ") || it.contains("Exception") || it.contains("Error") }
        .take(12)
        .map { it.take(500) }
        .toList()
    return JSONObject()
        .put("launcher_version", BuildConfig.VERSION_NAME)
        .put(
            "instance",
            JSONObject()
                .put("mc_version", mcVersion)
                .put("loader", loader)
                .put("memory_mb", 0)
                .put("mod_count", 0),
        )
        .put(
            "local",
            JSONObject()
                .put("severity", "error")
                .put("title", localHint.lines().firstOrNull().orEmpty().take(120))
                .put("confidence", 0)
                .put("causes", JSONArray())
                .put("affected_mods", JSONArray()),
        )
        .put("stacktrace", JSONArray(stackLines))
        .put("crash_report", capped)
        .put("crash_report_truncated", truncated)
        .put("log_tail", "")
}

@Composable
internal fun QookixCrashAiDialog(
    filename: String,
    loading: Boolean,
    error: String?,
    analysis: CrashAiAnalysis?,
    onFeedback: (helpful: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var feedbackSent by remember(analysis?.hash) { mutableStateOf(false) }

    QkDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.widthIn(max = 620.dp).fillMaxWidth(0.94f),
        properties = DialogProperties(usePlatformDefaultWidth = false),
        title = {
            Column {
                Text(stringResource(R.string.qookix_crash_ai_title))
                Text(filename, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(QkSpacing.sm),
            ) {
                if (loading) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(stringResource(R.string.qookix_crash_ai_loading), style = MaterialTheme.typography.bodyMedium)
                }
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                }
                analysis?.let { item ->
                    val res = item.result
                    if (res.summary.isNotBlank()) {
                        Text(stringResource(R.string.qookix_crash_ai_summary), style = MaterialTheme.typography.titleSmall)
                        Text(res.summary, style = MaterialTheme.typography.bodyMedium)
                    }
                    if (res.likelyCauses.isNotEmpty()) {
                        Text(stringResource(R.string.qookix_crash_ai_causes), style = MaterialTheme.typography.titleSmall)
                        res.likelyCauses.forEach { cause ->
                            com.zhayi.qookix.compose.ui.QkCard(
                                modifier = Modifier.fillMaxWidth(),
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                contentPadding = PaddingValues(QkSpacing.sm),
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(QkSpacing.xxs)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(cause.title, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                        if (cause.confidence > 0) {
                                            Text(
                                                stringResource(R.string.qookix_crash_ai_confidence, cause.confidence),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    }
                                    if (cause.evidence.isNotBlank()) {
                                        Text(
                                            stringResource(R.string.qookix_crash_ai_evidence, cause.evidence),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    cause.nextSteps.forEach { step ->
                                        Text("• $step", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                    }
                    if (res.needMoreInfo.isNotEmpty()) {
                        Text(stringResource(R.string.qookix_crash_ai_need_info), style = MaterialTheme.typography.titleSmall)
                        res.needMoreInfo.forEach { info ->
                            Text("• $info", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (res.disclaimer.isNotBlank()) {
                        Spacer(Modifier.height(QkSpacing.xxs))
                        Text(res.disclaimer, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                    }
                    if (item.hash.length >= 8) {
                        Row(horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs)) {
                            if (feedbackSent) {
                                Text(stringResource(R.string.qookix_crash_ai_feedback_sent), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            } else {
                                com.zhayi.qookix.compose.ui.QkButton(
                                    text = stringResource(R.string.qookix_crash_ai_helpful),
                                    onClick = { feedbackSent = true; onFeedback(true) },
                                    tone = com.zhayi.qookix.compose.ui.QkButtonTone.Outlined,
                                    compact = true,
                                )
                                com.zhayi.qookix.compose.ui.QkButton(
                                    text = stringResource(R.string.qookix_crash_ai_unhelpful),
                                    onClick = { feedbackSent = true; onFeedback(false) },
                                    tone = com.zhayi.qookix.compose.ui.QkButtonTone.Outlined,
                                    compact = true,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            com.zhayi.qookix.compose.ui.QkButton(
                text = stringResource(R.string.qk_dialog_done),
                onClick = onDismiss,
                tone = com.zhayi.qookix.compose.ui.QkButtonTone.Text,
                compact = true,
            )
        },
    )
}
