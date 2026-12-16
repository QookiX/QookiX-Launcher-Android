package com.zhayi.qookix.compose.pages.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.zhayi.qookix.compose.UiPrefs
import com.zhayi.qookix.compose.saveBackgroundBrightnessPref
import com.zhayi.qookix.compose.saveCardFrostedPref
import com.zhayi.qookix.compose.saveCardFrostedStrengthPref
import com.zhayi.qookix.compose.theme.QkSpacing

/**
 * 卡片效果设置：磨砂卡片开关 + 强度滑杆。
 * 实时写入 UiPrefs 内存镜像，所有 QkCard 立即重组生效；松手时写入 SharedPreferences。
 */
@Composable
internal fun CardEffectSettingsGroup() {
    val context = LocalContext.current
    val enabled = UiPrefs.cardFrosted
    var strength by remember { mutableStateOf(UiPrefs.cardFrostedStrength.coerceIn(0, 100).toFloat()) }

    SettingsGroup(stringResource(R.string.settings_appearance_card_effect_group)) {
        SettingsRow(
            title = stringResource(R.string.settings_appearance_card_frosted),
            subtitle = stringResource(R.string.settings_appearance_card_frosted_desc),
            showDivider = enabled,
        ) {
            Switch(
                checked = enabled,
                onCheckedChange = { on ->
                    UiPrefs.cardFrosted = on
                    saveCardFrostedPref(context, on)
                },
            )
        }
        if (enabled) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = QkSpacing.md, vertical = 4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.settings_appearance_card_frosted_strength),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "${strength.toInt()}%",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Slider(
                    value = strength,
                    onValueChange = { v ->
                        strength = v
                        UiPrefs.cardFrostedStrength = v.toInt()
                    },
                    onValueChangeFinished = {
                        saveCardFrostedStrengthPref(context, strength.toInt())
                    },
                    valueRange = 0f..100f,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/** 背景亮度设置：50%~150%，统一作用于背景图/氛围背景与卡片内模糊底图。 */
@Composable
internal fun BackgroundBrightnessSettingsGroup() {
    val context = LocalContext.current
    var brightness by remember {
        mutableStateOf(UiPrefs.backgroundBrightness.coerceIn(50, 150).toFloat())
    }
    SettingsGroup(stringResource(R.string.settings_appearance_background_effect_group)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = QkSpacing.md, vertical = 4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.settings_appearance_background_brightness),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.settings_appearance_background_brightness_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = "${brightness.toInt()}%",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Slider(
                value = brightness,
                onValueChange = { v ->
                    brightness = v
                    UiPrefs.backgroundBrightness = v.toInt()
                },
                onValueChangeFinished = {
                    saveBackgroundBrightnessPref(context, brightness.toInt())
                },
                valueRange = 50f..150f,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
