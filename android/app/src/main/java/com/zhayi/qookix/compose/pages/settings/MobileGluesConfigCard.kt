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
import androidx.compose.ui.unit.dp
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
                onFailure = { e -> QkFeedback.showError("保存 MG 配置失败：${e.message.orEmpty()}") },
            )
        }
    }

    LaunchedEffect(expanded, api) {
        if (expanded && cfg == null) load()
    }

    SettingsGroup("MobileGlues 参数设置") {
        SettingsRow(
            title = "高级渲染参数",
            subtitle = "配置 config.json（下次启动游戏生效）",
            showDivider = expanded,
        ) {
            QkButton(
                text = if (expanded) "收起" else "展开",
                onClick = { expanded = !expanded },
                tone = QkButtonTone.Text,
                compact = true,
            )
        }
        AnimatedVisibility(visible = expanded) {
            val c = cfg
            if (c == null) {
                Text(
                    text = if (api == null) "当前不可用" else "正在读取配置…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = QkSpacing.md, vertical = QkSpacing.sm),
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = QkSpacing.md, vertical = QkSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                ) {
                    MgChipRow(
                        label = "忽略着色器错误 (enableNoError，26.3+ 推荐 2)",
                        options = listOf(0 to "关", 1 to "Level 1", 2 to "Level 2", 3 to "Level 3"),
                        selected = c.optInt("enableNoError", 2),
                        enabled = !busy,
                        onSelect = { update(JSONObject().put("enableNoError", it)) },
                    )
                    MgChipRow(
                        label = "ANGLE 后端 (enableAngle)",
                        options = listOf(0 to "禁用", 1 to "启用", 2 to "Vulkan", 3 to "GLES"),
                        selected = c.optInt("enableAngle", 0),
                        enabled = !busy,
                        onSelect = { update(JSONObject().put("enableAngle", it)) },
                    )
                    MgChipRow(
                        label = "ANGLE 深度清除修复 (angleDepthClearFixMode)",
                        options = listOf(0 to "禁用", 1 to "模式 1", 2 to "模式 2"),
                        selected = c.optInt("angleDepthClearFixMode", 0),
                        enabled = !busy,
                        onSelect = { update(JSONObject().put("angleDepthClearFixMode", it)) },
                    )
                    MgStringChipRow(
                        label = "伪装 OpenGL 版本 (customGLVersion)",
                        options = listOf("3.2.0", "3.3.0", "4.0.0", "4.1.0", "4.3.0", "4.6.0"),
                        selected = c.optString("customGLVersion", "4.0.0"),
                        enabled = !busy,
                        onSelect = { update(JSONObject().put("customGLVersion", it)) },
                    )
                    MgChipRow(
                        label = "GLSL 缓存大小 (maxGlslCacheSize, MB)",
                        options = listOf(0 to "关", 16 to "16", 32 to "32", 64 to "64", 128 to "128"),
                        selected = c.optInt("maxGlslCacheSize", 32),
                        enabled = !busy,
                        onSelect = { update(JSONObject().put("maxGlslCacheSize", it)) },
                    )
                    MgChipRow(
                        label = "FSR 1 超分 (fsr1Setting)",
                        options = listOf(0 to "关", 1 to "性能", 2 to "平衡", 3 to "质量"),
                        selected = c.optInt("fsr1Setting", 0),
                        enabled = !busy,
                        onSelect = { update(JSONObject().put("fsr1Setting", it)) },
                    )
                    MgChipRow(
                        label = "隐藏 MG 环境信息 (hideMGEnvLevel)",
                        options = listOf(0 to "否", 1 to "部分", 2 to "完全"),
                        selected = c.optInt("hideMGEnvLevel", 0),
                        enabled = !busy,
                        onSelect = { update(JSONObject().put("hideMGEnvLevel", it)) },
                    )
                    MgSwitchRow(
                        title = "Timer Query 扩展",
                        checked = c.optBoolean("enableExtTimerQuery", true),
                        enabled = !busy,
                        onCheckedChange = { update(JSONObject().put("enableExtTimerQuery", it)) },
                    )
                    MgSwitchRow(
                        title = "Direct State Access 扩展",
                        checked = c.optBoolean("enableExtDirectStateAccess", true),
                        enabled = !busy,
                        onCheckedChange = { update(JSONObject().put("enableExtDirectStateAccess", it)) },
                    )
                    MgSwitchRow(
                        title = "Compute Shader 扩展",
                        checked = c.optBoolean("enableExtComputeShader", false),
                        enabled = !busy,
                        onCheckedChange = { update(JSONObject().put("enableExtComputeShader", it)) },
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        QkButton(
                            text = "恢复默认",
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
                                            QkFeedback.show("已恢复 MobileGlues 默认配置")
                                        },
                                        onFailure = { e -> QkFeedback.showError("重置失败：${e.message.orEmpty()}") },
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
