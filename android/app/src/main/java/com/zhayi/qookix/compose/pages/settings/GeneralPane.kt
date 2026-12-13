package com.zhayi.qookix.compose.pages.settings

import com.zhayi.qookix.compose.theme.QkSpacing
import com.zhayi.qookix.compose.ui.QkButton
import com.zhayi.qookix.compose.ui.QkButtonTone

import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.zhayi.qookix.R
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

/**
 * 「常规」设置子页。
 *
 * 对应旧界面 SettingsView.vue 的 general tab。
 * 覆盖 `models.rs::Settings` 里的这几个字段：
 *   close_behavior / keep_open / auto_launch / orientation / mirror
 *
 * ── 设计说明 ────────────────────────────────────────────────────────────
 * 「关闭行为」用 `FilterChip` 而不是下拉框：只有 2~3 个选项时，
 * chip 一眼看全、一点即选，比下拉少一次点击。
 */
@Composable
fun GeneralPane(
    state: SettingsUiState,
    onChange: (SettingsPatch) -> Unit,
    /** 设备可用内存（MB）。0 = 还没探测到（或读不到 /proc/meminfo）。 */
    availableMemoryMb: Int = 0,
    /** 重新探测设备内存。 */
    onRefreshMemory: () -> Unit = {},
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    SettingsPane(title = stringResource(R.string.settings_general)) {
        // 应用内语言切换：API 33+ 直接用系统 LocaleManager（manifest 的 localeConfig
        // 已声明 zh-CN/en）；更低版本退回 AppCompatDelegate。切换后手动 recreate，
        // 确保界面立即按新语言重建（部分 ROM 上 AppCompat 不会自动重建）。
        SettingsGroup(stringResource(R.string.settings_language_group)) {
            SettingsRow(
                title = stringResource(R.string.settings_language),
                subtitle = stringResource(R.string.settings_language_desc),
                column = true,
                showDivider = false,
            ) {
                // 读取当前语言：API 33+ 必须读系统 LocaleManager（切换时写的是它），
                // 读 AppCompatDelegate 会拿到空值，导致选中态永远停在「跟随系统」。
                val currentTag = if (android.os.Build.VERSION.SDK_INT >= 33) {
                    context.getSystemService(android.app.LocaleManager::class.java)
                        ?.applicationLocales?.toLanguageTags().orEmpty()
                } else {
                    AppCompatDelegate.getApplicationLocales().toLanguageTags()
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                ) {
                    listOf(
                        null to R.string.settings_language_system,
                        "zh-CN" to R.string.settings_language_zh,
                        "en" to R.string.settings_language_en,
                    ).forEach { (tag, labelRes) ->
                        val selected = if (tag == null) currentTag.isEmpty()
                        else currentTag.startsWith(tag)
                        FilterChip(
                            selected = selected,
                            onClick = {
                                runCatching {
                                    if (android.os.Build.VERSION.SDK_INT >= 33) {
                                        val lm = context.getSystemService(
                                            android.app.LocaleManager::class.java
                                        )
                                        lm.applicationLocales = if (tag == null)
                                            android.os.LocaleList.getEmptyLocaleList()
                                        else android.os.LocaleList.forLanguageTags(tag)
                                    } else {
                                        AppCompatDelegate.setApplicationLocales(
                                            if (tag == null) LocaleListCompat.getEmptyLocaleList()
                                            else LocaleListCompat.forLanguageTags(tag)
                                        )
                                    }
                                }
                                (context as? android.app.Activity)?.recreate()
                            },
                            label = { Text(stringResource(labelRes)) },
                        )
                    }
                }
            }
        }

        SettingsGroup(stringResource(R.string.settings_launch_group)) {
            SettingsRow(
                title = stringResource(R.string.settings_after_launch),
                subtitle = stringResource(R.string.settings_after_launch_desc),
            column = true,
            ) {
                // 加横向滚动：窄屏下 chip 会溢出，后面的选项点不到（详见 GeneralPane 的说明）
                 FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                 ) {
                    CloseBehavior.entries.forEach { b ->
                        FilterChip(
                            selected = state.closeBehavior == b.id,
                            onClick = { onChange(SettingsPatch.CloseBehavior(b.id)) },
                            label = { Text(stringResource(b.labelRes)) },
                        )
                    }
                }
            }

            SettingsRow(
                title = stringResource(R.string.settings_keep_alive),
                subtitle = stringResource(R.string.settings_keep_alive_desc),
                showDivider = false,
            ) {
                Switch(
                    checked = state.keepOpen,
                    onCheckedChange = { onChange(SettingsPatch.KeepOpen(it)) },
                )
            }
        }

        SettingsGroup(stringResource(R.string.settings_orientation)) {
            SettingsRow(
                title = stringResource(R.string.settings_orientation),
                subtitle = stringResource(R.string.settings_orientation_desc),
                showDivider = false,
            column = true,
            ) {
                // ⚠️ 必须**可横向滚动**（2026-10-16 修）。
                //
                // 踩到的坑：竖屏下这一行只有 ~380dp 宽，三个 chip
                //（跟随系统 / 横屏 / 竖屏）放不下，后两个**溢出屏幕**、
                // 点都点不到 —— 而「界面方向」恰恰是用户在竖屏下最想改的
                // 那一项（想切回横屏），结果正好改不了。
                //
                // 加 horizontalScroll 后，窄屏也能滑到全部选项。
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                ) {
                    // 旧的 "system" 值（历史配置）统一按横屏显示，避免两项都不选中
                    val effectiveOrientation =
                        if (state.orientation == "system") "landscape" else state.orientation
                    OrientationMode.entries.forEach { o ->
                        FilterChip(
                            selected = effectiveOrientation == o.id,
                            onClick = { onChange(SettingsPatch.Orientation(o.id)) },
                            label = { Text(stringResource(o.labelRes)) },
                        )
                    }
                }
            }
        }

        SettingsGroup(stringResource(R.string.settings_download_source_group)) {
            SettingsRow(
                title = stringResource(R.string.settings_mirror),
                subtitle = stringResource(R.string.settings_mirror_desc),
            column = true,
            ) {
                // 加横向滚动：窄屏下 chip 会溢出，后面的选项点不到（详见 GeneralPane 的说明）
                 FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                 ) {
                    MirrorPreset.entries.forEach { mp ->
                        FilterChip(
                            selected = state.mirror == mp.id,
                            onClick = { onChange(SettingsPatch.Mirror(mp.id)) },
                            label = { Text(stringResource(mp.labelRes)) },
                        )
                    }
                }
            }

            SettingsRow(
                title = stringResource(R.string.settings_current_mirror),
                // ⚠️ 必须显示**中文名**而不是 raw id。
                // 原来直接 `state.mirror`，界面上写的是 "official" / "bmclapi" ——
                // 用户看不出这是「已经切过去了」还是「没生效」，
                // 于是报「下载镜像源无法切换」（2026-10-19 实测：点击其实是生效的，
                // settings.json 里的 mirror 确实变了，纯粹是反馈误导）。
                subtitle = MirrorPreset.entries
                    .firstOrNull { it.id == state.mirror }
                    ?.let { stringResource(it.labelRes) }
                    ?: stringResource(R.string.settings_mirror_official),
                showDivider = false,
            ) {
                Text(
                    text = "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.outline,
                )
            }
        }

        // ── 设备信息（D8）───────────────────────────────────────────────
        //
        // 开服时服务端的 `-Xmx` 会被后端钳到「可用内存的 60%」，
        // 不给用户看这个数，他填 4G 实际只跑 1G 时完全不知道该调哪个旋钮。
        // 读的是 /proc/meminfo 的 MemAvailable（真能分配的量），不是总内存。
        SettingsGroup(stringResource(R.string.settings_device_group)) {
            SettingsRow(
                title = stringResource(R.string.settings_device_memory_available),
                subtitle = stringResource(R.string.settings_device_memory_available_desc),
                showDivider = false,
            ) {
                Text(
                    text = if (availableMemoryMb > 0) {
                        stringResource(R.string.settings_device_memory_value, availableMemoryMb)
                    } else {
                        stringResource(R.string.settings_device_memory_unknown)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                QkButton(
                    text = stringResource(R.string.settings_game_detect),
                    onClick = onRefreshMemory,
                    tone = QkButtonTone.Text,
                    compact = true,
                )
            }
        }
    }
}

/** 关闭行为（对应 `close_behavior`）。 */
enum class CloseBehavior(val id: String, @StringRes val labelRes: Int) {
    Minimize("minimize", R.string.close_behavior_minimize),
    KeepOpen("keep_open", R.string.close_behavior_keep_open),
    Close("close", R.string.close_behavior_close),
}

/** 界面方向（对应 `orientation`）。 */
enum class OrientationMode(val id: String, @StringRes val labelRes: Int) {
    Landscape("landscape", R.string.orientation_landscape),
    Portrait("portrait", R.string.orientation_portrait),
}

/**
 * 下载镜像预设（对应 `mirror`）。
 *
 * ⚠️ 只有 `official` 和 `bmclapi` 两项 —— 与 Rust `mirror.rs::PRESETS`（L26-39）
 * 严格对齐（2026-10-17 修）。
 *
 * 这里曾经还有个 `Custom("custom", "自定义")`，但：
 *   · Rust 的 PRESETS 里**没有** custom（它只认 official / bmclapi 两个 id）
 *   · `resolve_from("custom", custom)` 会去读 `mirror_custom` 字段，
 *     而 **Kotlin 侧从来不写这个字段**（全仓库无写入点）
 *   · 结果：用户点「自定义」→ mirror="custom" → resolve_from 返回**空串**
 *     → 等价于官方源直连。用户以为切到了自定义镜像，**实际什么都没变，
 *     而且没有任何提示**。
 *
 * 要么补一个填 base URL 的输入框并写 `mirror_custom`，要么就别给这个选项。
 * 当前选后者：手机端做自定义镜像属于小众需求，给一个「选了不生效」的选项
 * 比没有更糟。
 */
enum class MirrorPreset(val id: String, @StringRes val labelRes: Int) {
    Official("official", R.string.mirror_preset_official),
    Bmclapi("bmclapi", R.string.mirror_preset_bmclapi),
}






