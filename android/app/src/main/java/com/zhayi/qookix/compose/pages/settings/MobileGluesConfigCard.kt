package com.zhayi.qookix.compose.pages.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.zhayi.qookix.R
import com.zhayi.qookix.compose.bridge.QookixApi
import com.zhayi.qookix.compose.theme.QkSpacing
import com.zhayi.qookix.compose.ui.QkButton
import com.zhayi.qookix.compose.ui.QkButtonTone
import com.zhayi.qookix.compose.ui.QkFeedback
import org.json.JSONObject

/**
 * MobileGlues（MG）渲染器参数设置卡片。
 * 直接读写 `<data_dir>/mobileglues/config.json`。
 */
@Composable
internal fun MobileGluesConfigCard(api: QookixApi?) {
    val ctx = LocalContext.current
    var expanded by remember { mutableStateOf(false) }
    var cfg by remember { mutableStateOf<JSONObject?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun load() {
        val a = api ?: return
        a.callObj("get_mg_config", JSONObject()) { r ->
            r.onSuccess { cfg = it }
        }
    }

    fun update(patch: JSONObject) {
        val a = api ?: return
        busy = true
        a.callObj("save_mg_config", JSONObject().put("config", patch)) { r ->
            busy = false
            r.fold(
                onSuccess = { cfg = it },
                onFailure = { e ->
                    QkFeedback.showError(ctx.getString(R.string.settings_mg_save_failed, e.message.orEmpty()))
                },
            )
        }
    }

    LaunchedEffect(expanded, api) {
        if (expanded && cfg == null) load()
    }

    SettingsGroup(stringResource(R.string.settings_mg_group)) {
        SettingsRow(
            title = stringResource(R.string.settings_mg_title),
            subtitle = stringResource(R.string.settings_mg_subtitle),
            showDivider = expanded,
        ) {
            QkButton(
                text = stringResource(if (expanded) R.string.settings_mg_collapse else R.string.settings_mg_expand),
                onClick = { expanded = !expanded },
                tone = QkButtonTone.Text,
                compact = true,
            )
        }
        AnimatedVisibility(visible = expanded) {
            val c = cfg
            if (c == null) {
                Text(
                    text = stringResource(if (api == null) R.string.settings_mg_unavailable else R.string.settings_mg_loading),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = QkSpacing.md, vertical = QkSpacing.sm),
                )
            } else {
                val off = stringResource(R.string.settings_mg_off)
                val disabled = stringResource(R.string.settings_mg_disabled)
                val enabled = stringResource(R.string.settings_mg_enabled)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = QkSpacing.md, vertical = QkSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                ) {
                    MgChipRow(
                        label = stringResource(R.string.settings_mg_no_error),
                        options = listOf(0 to off, 1 to "Level 1", 2 to "Level 2", 3 to "Level 3"),
                        selected = c.optInt("enableNoError", 2),
                        enabled = !busy,
                        onSelect = { update(JSONObject().put("enableNoError", it)) },
                    )
                    MgChipRow(
                        label = stringResource(R.string.settings_mg_angle),
                        options = listOf(0 to disabled, 1 to enabled, 2 to "Vulkan", 3 to "GLES"),
                        selected = c.optInt("enableAngle", 0),
                        enabled = !busy,
                        onSelect = { update(JSONObject().put("enableAngle", it)) },
                    )
                    MgChipRow(
                        label = stringResource(R.string.settings_mg_angle_depth_fix),
                        options = listOf(
                            0 to disabled,
                            1 to stringResource(R.string.settings_mg_mode_1),
                            2 to stringResource(R.string.settings_mg_mode_2),
                        ),
                        selected = c.optInt("angleDepthClearFixMode", 0),
                        enabled = !busy,
                        onSelect = { update(JSONObject().put("angleDepthClearFixMode", it)) },
                    )
                    MgStringChipRow(
                        label = stringResource(R.string.settings_mg_gl_version),
                        options = listOf("3.2.0", "3.3.0", "4.0.0", "4.1.0", "4.3.0", "4.6.0"),
                        selected = c.optString("customGLVersion", "4.0.0"),
                        enabled = !busy,
                        onSelect = { update(JSONObject().put("customGLVersion", it)) },
                    )
                    MgChipRow(
                        label = stringResource(R.string.settings_mg_glsl_cache),
                        options = listOf(0 to off, 16 to "16", 32 to "32", 64 to "64", 128 to "128"),
                        selected = c.optInt("maxGlslCacheSize", 32),
                        enabled = !busy,
                        onSelect = { update(JSONObject().put("maxGlslCacheSize", it)) },
                    )
                    MgChipRow(
                        label = stringResource(R.string.settings_mg_fsr1),
                        options = listOf(
                            0 to off,
                            1 to stringResource(R.string.settings_mg_fsr_perf),
                            2 to stringResource(R.string.settings_mg_fsr_balanced),
                            3 to stringResource(R.string.settings_mg_fsr_quality),
                        ),
                        selected = c.optInt("fsr1Setting", 0),
                        enabled = !busy,
                        onSelect = { update(JSONObject().put("fsr1Setting", it)) },
                    )
                    MgChipRow(
                        label = stringResource(R.string.settings_mg_hide_env),
                        options = listOf(
                            0 to stringResource(R.string.settings_mg_hide_none),
                            1 to stringResource(R.string.settings_mg_hide_partial),
                            2 to stringResource(R.string.settings_mg_hide_full),
                        ),
                        selected = c.optInt("hideMGEnvLevel", 0),
                        enabled = !busy,
                        onSelect = { update(JSONObject().put("hideMGEnvLevel", it)) },
                    )
                    MgSwitchRow(
                        title = stringResource(R.string.settings_mg_ext_timer),
                        checked = c.optBoolean("enableExtTimerQuery", true),
                        enabled = !busy,
                        onCheckedChange = { update(JSONObject().put("enableExtTimerQuery", it)) },
                    )
                    MgSwitchRow(
                        title = stringResource(R.string.settings_mg_ext_dsa),
                        checked = c.optBoolean("enableExtDirectStateAccess", true),
                        enabled = !busy,
                        onCheckedChange = { update(JSONObject().put("enableExtDirectStateAccess", it)) },
                    )
                    MgSwitchRow(
                        title = stringResource(R.string.settings_mg_ext_compute),
                        checked = c.optBoolean("enableExtComputeShader", false),
                        enabled = !busy,
                        onCheckedChange = { update(JSONObject().put("enableExtComputeShader", it)) },
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        QkButton(
                            text = stringResource(R.string.settings_mg_reset),
                            enabled = !busy,
                            tone = QkButtonTone.Text,
                            compact = true,
                            onClick = {
                                val a = api ?: return@QkButton
                                busy = true
                                a.callObj("reset_mg_config", JSONObject()) { r ->
                                    busy = false
                                    r.fold(
                                        onSuccess = {
                                            cfg = it
                                            QkFeedback.show(ctx.getString(R.string.settings_mg_reset_done))
                                        },
                                        onFailure = { e ->
                                            QkFeedback.showError(
                                                ctx.getString(R.string.settings_mg_reset_failed, e.message.orEmpty()),
                                            )
                                        },
                                    )
                                }
                            },
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                }
            }
        }
    }
}

@Composable
private fun MgChipRow(
    label: String,
    options: List<Pair<Int, String>>,
    selected: Int,
    enabled: Boolean,
    onSelect: (Int) -> Unit,
) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs),
        ) {
            options.forEach { (value, text) ->
                FilterChip(
                    selected = selected == value,
                    enabled = enabled,
                    onClick = { if (selected != value) onSelect(value) },
                    label = { Text(text) },
                )
            }
        }
    }
}

@Composable
private fun MgStringChipRow(
    label: String,
    options: List<String>,
    selected: String,
    enabled: Boolean,
    onSelect: (String) -> Unit,
) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs),
        ) {
            options.forEach { value ->
                FilterChip(
                    selected = selected == value,
                    enabled = enabled,
                    onClick = { if (selected != value) onSelect(value) },
                    label = { Text(value) },
                )
            }
        }
    }
}

@Composable
private fun MgSwitchRow(
    title: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
        )
    }
}
