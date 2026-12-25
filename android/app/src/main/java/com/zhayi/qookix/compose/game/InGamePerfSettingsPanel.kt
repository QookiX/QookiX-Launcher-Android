package com.zhayi.qookix.compose.game

import android.content.Context
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.zhayi.qookix.PerfOverlayView
import com.zhayi.qookix.R
import com.zhayi.qookix.compose.theme.QkRadius
import com.zhayi.qookix.compose.theme.QkSpacing
import com.zhayi.qookix.compose.ui.QkButton
import com.zhayi.qookix.compose.ui.QkButtonTone
import kotlin.math.roundToInt

private val PERF_COLORS = listOf(
    AndroidColor.WHITE,
    AndroidColor.parseColor("#7CFC00"),
    AndroidColor.parseColor("#4DD0E1"),
    AndroidColor.parseColor("#FFD54F"),
    AndroidColor.parseColor("#FF9800"),
    AndroidColor.parseColor("#FF5252"),
    AndroidColor.parseColor("#FF80AB"),
)

/**
 * Compose MD3 版性能小窗设置面板（替代 `PerfSettingsDialog.kt`）。
 * 改一项立即保存并刷新性能浮窗。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InGamePerfSettingsPanel(
    onChanged: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val prefs = remember(context) {
        context.getSharedPreferences(PerfOverlayView.PREFS_NAME, Context.MODE_PRIVATE)
    }
    var fontScale by remember { mutableFloatStateOf(prefs.getFloat(PerfOverlayView.KEY_FONT_SCALE, 1f).coerceIn(0.7f, 1.6f)) }
    var bgAlpha by remember { mutableFloatStateOf(prefs.getFloat(PerfOverlayView.KEY_ALPHA, 0.65f).coerceIn(0f, 1f)) }
    var textColor by remember { mutableIntStateOf(prefs.getInt(PerfOverlayView.KEY_COLOR, AndroidColor.WHITE)) }

    val items = remember {
        listOf(
            PerfOverlayView.KEY_SHOW_FPS to R.string.ingame_perf_fps,
            PerfOverlayView.KEY_SHOW_FRAME to R.string.ingame_perf_frame,
            PerfOverlayView.KEY_SHOW_LOW1 to R.string.ingame_perf_low1,
            PerfOverlayView.KEY_SHOW_MAX to R.string.ingame_perf_max,
            PerfOverlayView.KEY_SHOW_CPU to R.string.ingame_perf_cpu,
            PerfOverlayView.KEY_SHOW_MEM to R.string.ingame_perf_mem,
            PerfOverlayView.KEY_SHOW_GPU to R.string.ingame_perf_gpu,
            PerfOverlayView.KEY_SHOW_RENDERER to R.string.ingame_perf_renderer,
            PerfOverlayView.KEY_SHOW_RESOLUTION to R.string.ingame_perf_resolution,
        )
    }
    val checkedMap = remember {
        mutableStateMapOf<String, Boolean>().apply {
            items.forEach { (key, _) -> put(key, prefs.getBoolean(key, true)) }
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.perf_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = QkSpacing.md, vertical = QkSpacing.sm),
        )
        HorizontalDivider(
            modifier = Modifier.padding(horizontal = QkSpacing.sm),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = QkSpacing.md, vertical = QkSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(QkSpacing.xs),
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.ingame_perf_font_scale),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = stringResource(R.string.ingame_perf_scale_format, fontScale),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Slider(
                value = fontScale,
                onValueChange = {
                    fontScale = it
                    prefs.edit().putFloat(PerfOverlayView.KEY_FONT_SCALE, it).apply()
                    onChanged()
                },
                valueRange = 0.7f..1.6f,
            )

            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.ingame_perf_alpha),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = stringResource(R.string.percent_format, (bgAlpha * 100).roundToInt()),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Slider(
                value = bgAlpha,
                onValueChange = {
                    bgAlpha = it
                    prefs.edit().putFloat(PerfOverlayView.KEY_ALPHA, it).apply()
                    onChanged()
                },
                valueRange = 0f..1f,
            )

            Spacer(Modifier.height(2.dp))
            Text(
                text = stringResource(R.string.ingame_perf_color),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(QkSpacing.xs),
            ) {
                PERF_COLORS.forEach { argb ->
                    val selected = textColor == argb
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(RoundedCornerShape(QkRadius.badge + 2.dp))
                            .background(Color(argb))
                            .then(
                                if (selected) {
                                    Modifier.border(
                                        2.dp,
                                        MaterialTheme.colorScheme.primary,
                                        RoundedCornerShape(QkRadius.badge + 2.dp),
                                    )
                                } else {
                                    Modifier
                                },
                            )
                            .clickable {
                                textColor = argb
                                prefs.edit().putInt(PerfOverlayView.KEY_COLOR, argb).apply()
                                onChanged()
                            },
                    )
                }
            }

            Spacer(Modifier.height(QkSpacing.xs))
            Text(
                text = stringResource(R.string.ingame_perf_visible),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            items.forEach { (key, labelRes) ->
                val checked = checkedMap[key] ?: true
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(QkRadius.small))
                        .clickable {
                            val next = !checked
                            checkedMap[key] = next
                            prefs.edit().putBoolean(key, next).apply()
                            onChanged()
                        }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = checked,
                        onCheckedChange = { next ->
                            checkedMap[key] = next
                            prefs.edit().putBoolean(key, next).apply()
                            onChanged()
                        },
                    )
                    Text(
                        text = stringResource(labelRes),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }

        HorizontalDivider(
            modifier = Modifier.padding(horizontal = QkSpacing.sm),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
        )
        Box(modifier = Modifier.padding(horizontal = QkSpacing.md, vertical = QkSpacing.sm)) {
            QkButton(
                text = stringResource(R.string.perf_close),
                onClick = onClose,
                tone = QkButtonTone.Filled,
                compact = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
