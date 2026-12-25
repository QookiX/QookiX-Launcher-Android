package com.zhayi.qookix.compose.game

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.zhayi.qookix.R
import com.zhayi.qookix.compose.theme.QkSpacing
import com.zhayi.qookix.compose.ui.QkButton
import com.zhayi.qookix.compose.ui.QkButtonTone
import net.kdt.pojavlaunch.Tools
import net.kdt.pojavlaunch.customcontrols.handleview.DrawerPullButton
import net.kdt.pojavlaunch.prefs.LauncherPreferences
import kotlin.math.roundToInt

/**
 * 快捷设置快照（打开面板时记录；点「取消」或点外部回滚）。
 */
data class QuickSettingsSnapshot(
    val gyroEnabled: Boolean = LauncherPreferences.PREF_ENABLE_GYRO,
    val gyroInvertX: Boolean = LauncherPreferences.PREF_GYRO_INVERT_X,
    val gyroInvertY: Boolean = LauncherPreferences.PREF_GYRO_INVERT_Y,
    val disableGestures: Boolean = LauncherPreferences.PREF_DISABLE_GESTURES,
    val gyroSensitivity: Float = LauncherPreferences.PREF_GYRO_SENSITIVITY,
    val mouseSpeed: Float = LauncherPreferences.PREF_MOUSESPEED,
    val gestureDelay: Int = LauncherPreferences.PREF_LONGPRESS_TRIGGER,
    val resolution: Float = LauncherPreferences.PREF_SCALE_FACTOR,
) {
    fun restore(onResolutionChanged: () -> Unit, onGyroStateChanged: () -> Unit) {
        LauncherPreferences.PREF_ENABLE_GYRO = gyroEnabled
        LauncherPreferences.PREF_GYRO_INVERT_X = gyroInvertX
        LauncherPreferences.PREF_GYRO_INVERT_Y = gyroInvertY
        LauncherPreferences.PREF_DISABLE_GESTURES = disableGestures
        LauncherPreferences.PREF_GYRO_SENSITIVITY = gyroSensitivity
        LauncherPreferences.PREF_MOUSESPEED = mouseSpeed
        LauncherPreferences.PREF_LONGPRESS_TRIGGER = gestureDelay
        LauncherPreferences.PREF_SCALE_FACTOR = resolution
        onGyroStateChanged()
        onResolutionChanged()
    }
}

/**
 * Compose MD3 版游戏内快捷设置面板（替代 `QuickSettingSideDialog.java`）。
 */
@Composable
fun InGameQuickSettingsPanel(
    snapshot: QuickSettingsSnapshot,
    onResolutionChanged: () -> Unit,
    onGyroStateChanged: () -> Unit,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
    onDrawerStyleChanged: () -> Unit = {},
    onPickMenuIcon: () -> Unit = {},
    onResetMenuIcon: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val supportsGyro = remember(context) { Tools.deviceSupportsGyro(context) }
    val overlayPrefs = remember(context) {
        context.getSharedPreferences(DrawerPullButton.PREFS_NAME, Context.MODE_PRIVATE)
    }
    var btnSizeDp by remember { mutableFloatStateOf(overlayPrefs.getInt(DrawerPullButton.KEY_SIZE_DP, 36).toFloat()) }
    var btnBgAlpha by remember { mutableFloatStateOf(overlayPrefs.getInt(DrawerPullButton.KEY_BG_ALPHA, 100).toFloat()) }
    var btnBorderAlpha by remember { mutableFloatStateOf(overlayPrefs.getInt(DrawerPullButton.KEY_BORDER_ALPHA, 100).toFloat()) }

    var resolution by remember(snapshot) { mutableFloatStateOf((snapshot.resolution * 100f).coerceIn(25f, 100f)) }
    var gyroEnabled by remember(snapshot) { mutableStateOf(snapshot.gyroEnabled) }
    var gyroInvertX by remember(snapshot) { mutableStateOf(snapshot.gyroInvertX) }
    var gyroInvertY by remember(snapshot) { mutableStateOf(snapshot.gyroInvertY) }
    var gyroSensitivity by remember(snapshot) { mutableFloatStateOf((snapshot.gyroSensitivity * 100f).coerceIn(25f, 300f)) }
    var mouseSpeed by remember(snapshot) { mutableFloatStateOf((snapshot.mouseSpeed * 100f).coerceIn(25f, 300f)) }
    var disableGestures by remember(snapshot) { mutableStateOf(snapshot.disableGestures) }
    var gestureDelay by remember(snapshot) { mutableIntStateOf(snapshot.gestureDelay.coerceIn(100, 1000)) }

    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.quick_setting_title),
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
            SliderHeader(
                label = stringResource(R.string.mcl_setting_title_resolution_scaler),
                value = stringResource(R.string.percent_format, resolution.roundToInt()),
            )
            Slider(
                value = resolution,
                onValueChange = {
                    resolution = it
                    LauncherPreferences.PREF_SCALE_FACTOR = it.roundToInt() / 100f
                    onResolutionChanged()
                },
                valueRange = 25f..100f,
            )

            if (supportsGyro) {
                ToggleRow(
                    label = stringResource(R.string.preference_enable_gyro_title),
                    checked = gyroEnabled,
                    onCheckedChange = {
                        gyroEnabled = it
                        LauncherPreferences.PREF_ENABLE_GYRO = it
                        onGyroStateChanged()
                    },
                )
                if (gyroEnabled) {
                    ToggleRow(
                        label = stringResource(R.string.preference_gyro_invert_x_axis),
                        checked = gyroInvertX,
                        onCheckedChange = {
                            gyroInvertX = it
                            LauncherPreferences.PREF_GYRO_INVERT_X = it
                            onGyroStateChanged()
                        },
                    )
                    ToggleRow(
                        label = stringResource(R.string.preference_gyro_invert_y_axis),
                        checked = gyroInvertY,
                        onCheckedChange = {
                            gyroInvertY = it
                            LauncherPreferences.PREF_GYRO_INVERT_Y = it
                            onGyroStateChanged()
                        },
                    )
                    SliderHeader(
                        label = stringResource(R.string.preference_gyro_sensitivity_title),
                        value = stringResource(R.string.percent_format, gyroSensitivity.roundToInt()),
                    )
                    Slider(
                        value = gyroSensitivity,
                        onValueChange = {
                            gyroSensitivity = it
                            LauncherPreferences.PREF_GYRO_SENSITIVITY = it.roundToInt() / 100f
                        },
                        valueRange = 25f..300f,
                    )
                }
            }

            SliderHeader(
                label = stringResource(R.string.mcl_setting_title_mousespeed),
                value = stringResource(R.string.percent_format, mouseSpeed.roundToInt()),
            )
            Slider(
                value = mouseSpeed,
                onValueChange = {
                    mouseSpeed = it
                    LauncherPreferences.PREF_MOUSESPEED = it.roundToInt() / 100f
                },
                valueRange = 25f..300f,
            )

            ToggleRow(
                label = stringResource(R.string.mcl_disable_gestures),
                checked = disableGestures,
                onCheckedChange = {
                    disableGestures = it
                    LauncherPreferences.PREF_DISABLE_GESTURES = it
                },
            )
            if (!disableGestures) {
                SliderHeader(
                    label = stringResource(R.string.mcl_setting_title_longpresstrigger),
                    value = stringResource(R.string.millisecond_format, gestureDelay),
                )
                Slider(
                    value = gestureDelay.toFloat(),
                    onValueChange = {
                        val ms = (it / 10f).roundToInt() * 10
                        gestureDelay = ms.coerceIn(100, 1000)
                        LauncherPreferences.PREF_LONGPRESS_TRIGGER = gestureDelay
                    },
                    valueRange = 100f..1000f,
                )
            }

            HorizontalDivider(
                modifier = Modifier.padding(vertical = QkSpacing.xs),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
            )
            Text(
                text = stringResource(R.string.ingame_menu_btn_section),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
            SliderHeader(
                label = stringResource(R.string.ingame_menu_btn_size),
                value = stringResource(R.string.ingame_menu_btn_dp_format, btnSizeDp.roundToInt()),
            )
            Slider(
                value = btnSizeDp,
                onValueChange = {
                    btnSizeDp = it
                    overlayPrefs.edit().putInt(DrawerPullButton.KEY_SIZE_DP, it.roundToInt()).apply()
                    onDrawerStyleChanged()
                },
                valueRange = 28f..64f,
            )
            SliderHeader(
                label = stringResource(R.string.ingame_menu_btn_bg_alpha),
                value = stringResource(R.string.percent_format, btnBgAlpha.roundToInt()),
            )
            Slider(
                value = btnBgAlpha,
                onValueChange = {
                    btnBgAlpha = it
                    overlayPrefs.edit().putInt(DrawerPullButton.KEY_BG_ALPHA, it.roundToInt()).apply()
                    onDrawerStyleChanged()
                },
                valueRange = 0f..100f,
            )
            SliderHeader(
                label = stringResource(R.string.ingame_menu_btn_border_alpha),
                value = stringResource(R.string.percent_format, btnBorderAlpha.roundToInt()),
            )
            Slider(
                value = btnBorderAlpha,
                onValueChange = {
                    btnBorderAlpha = it
                    overlayPrefs.edit().putInt(DrawerPullButton.KEY_BORDER_ALPHA, it.roundToInt()).apply()
                    onDrawerStyleChanged()
                },
                valueRange = 0f..100f,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs),
            ) {
                QkButton(
                    text = stringResource(R.string.ingame_menu_btn_pick_icon),
                    onClick = onPickMenuIcon,
                    tone = QkButtonTone.Tonal,
                    compact = true,
                    modifier = Modifier.weight(1f),
                )
                QkButton(
                    text = stringResource(R.string.ingame_menu_btn_reset_icon),
                    onClick = onResetMenuIcon,
                    tone = QkButtonTone.Outlined,
                    compact = true,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        HorizontalDivider(
            modifier = Modifier.padding(horizontal = QkSpacing.sm),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = QkSpacing.md, vertical = QkSpacing.sm),
            horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs),
        ) {
            QkButton(
                text = stringResource(android.R.string.cancel),
                onClick = {
                    snapshot.restore(onResolutionChanged, onGyroStateChanged)
                    onCancel()
                },
                tone = QkButtonTone.Outlined,
                compact = true,
                modifier = Modifier.weight(1f),
            )
            QkButton(
                text = stringResource(android.R.string.ok),
                onClick = {
                    LauncherPreferences.DEFAULT_PREF.edit()
                        .putBoolean("enableGyro", gyroEnabled)
                        .putBoolean("gyroInvertX", gyroInvertX)
                        .putBoolean("gyroInvertY", gyroInvertY)
                        .putBoolean("disableGestures", disableGestures)
                        .putInt("gyroSensitivity", gyroSensitivity.roundToInt())
                        .putInt("mousespeed", mouseSpeed.roundToInt())
                        .putInt("timeLongPressTrigger", gestureDelay)
                        .putInt("resolutionRatio", resolution.roundToInt())
                        .apply()
                    onConfirm()
                },
                tone = QkButtonTone.Filled,
                compact = true,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun SliderHeader(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun ToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
    Spacer(Modifier.height(0.dp))
}
