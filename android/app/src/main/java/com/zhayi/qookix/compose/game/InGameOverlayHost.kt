package com.zhayi.qookix.compose.game

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.zhayi.qookix.R
import com.zhayi.qookix.compose.theme.QkRadius
import com.zhayi.qookix.compose.theme.QkSpacing
import com.zhayi.qookix.compose.motion.QookiX
import com.zhayi.qookix.control.MenuEntry
import net.kdt.pojavlaunch.prefs.LauncherPreferences
import java.io.File

/** 当前显示的游戏内 Compose 覆盖面板。 */
enum class InGamePanel {
    None,
    Menu,
    PerfMenu,
    EditorMenu,
    QuickSettings,
    PerfSettings,
    Terracotta,
    QuickInput,
}

/**
 * 游戏内统一的 Compose MD3 侧边覆盖层宿主。
 *
 * 所有显隐/滑入动画全部在 `graphicsLayer`（GPU 合成阶段）完成，
 * 避免在游戏实时渲染期间触发逐帧 measure / layout 重排。
 */
@Composable
fun InGameOverlayHost(
    panel: InGamePanel,
    gameEntries: List<MenuEntry>,
    perfEntries: List<MenuEntry>,
    editorEntries: List<MenuEntry>,
    quickSnapshot: QuickSettingsSnapshot,
    filesDir: File,
    onDismiss: () -> Unit,
    onGameEntryClick: (Int) -> Unit,
    onPerfEntryClick: (Int) -> Unit,
    onEditorEntryClick: (Int) -> Unit,
    onResolutionChanged: () -> Unit,
    onGyroStateChanged: () -> Unit,
    onPerfChanged: () -> Unit,
    onDrawerStyleChanged: () -> Unit = {},
    onPickMenuIcon: () -> Unit = {},
    onResetMenuIcon: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val open = panel != InGamePanel.None
    val progress by animateFloatAsState(
        targetValue = if (open) 1f else 0f,
        animationSpec = QookiX.defaultSpatialSpec(),
        label = "inGamePanelSlide",
    )
    if (!open && progress <= 0.005f) return

    val panelWidth = 288.dp
    val panelWidthPx = with(LocalDensity.current) { panelWidth.toPx() }
    val shownPanel = remember { arrayOf(panel) }
    if (panel != InGamePanel.None) shownPanel[0] = panel
    val active = if (open) panel else shownPanel[0]

    Box(modifier = modifier.fillMaxSize()) {
        // 半透明遮罩（点击外部关闭 / 快捷设置自动回滚）
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = progress }
                .background(Color.Black.copy(alpha = 0.42f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    enabled = open,
                ) {
                    if (active == InGamePanel.QuickSettings) {
                        quickSnapshot.restore(onResolutionChanged, onGyroStateChanged)
                    }
                    onDismiss()
                },
        )

        // 右侧滑出 MD3 卡片面板（纯 translationX，0 逐帧重排）
        Surface(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .width(panelWidth)
                .graphicsLayer {
                    translationX = (1f - progress) * panelWidthPx
                },
            shape = RoundedCornerShape(topStart = QkRadius.large, bottomStart = QkRadius.large),
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f),
            tonalElevation = 6.dp,
            shadowElevation = 12.dp,
        ) {
            AnimatedContent(
                targetState = active,
                transitionSpec = {
                    fadeIn(QookiX.fastEffectsSpec()) togetherWith fadeOut(QookiX.fastEffectsSpec())
                },
                label = "inGamePanelContent",
            ) { target ->
                when (target) {
                    InGamePanel.Menu -> InGameMenuListContent(
                        title = stringResource(R.string.qk_menu_title_ingame),
                        subtitle = stringResource(R.string.qk_menu_subtitle_hint),
                        entries = gameEntries,
                        onEntryClick = onGameEntryClick,
                    )
                    InGamePanel.PerfMenu -> InGameMenuListContent(
                        title = stringResource(R.string.perf_title),
                        subtitle = stringResource(R.string.qk_menu_subtitle_hint),
                        entries = perfEntries,
                        onEntryClick = onPerfEntryClick,
                    )
                    InGamePanel.EditorMenu -> {
                        var snapEnabled by remember { mutableStateOf(LauncherPreferences.PREF_CONTROL_SNAP) }
                        InGameMenuListContent(
                            title = stringResource(R.string.qk_menu_title_editor),
                            subtitle = stringResource(R.string.qk_menu_subtitle_editor),
                            entries = editorEntries,
                            onEntryClick = onEditorEntryClick,
                            headerContent = {
                                androidx.compose.foundation.layout.Row(
                                    modifier = Modifier.padding(horizontal = QkSpacing.md, vertical = QkSpacing.xs),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = stringResource(R.string.ingame_editor_snap),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Switch(
                                        checked = snapEnabled,
                                        onCheckedChange = { enabled ->
                                            snapEnabled = enabled
                                            LauncherPreferences.PREF_CONTROL_SNAP = enabled
                                            LauncherPreferences.DEFAULT_PREF
                                                ?.edit()?.putBoolean("controlSnap", enabled)?.apply()
                                        },
                                    )
                                }
                            },
                        )
                    }
                    InGamePanel.QuickSettings -> InGameQuickSettingsPanel(
                        snapshot = quickSnapshot,
                        onResolutionChanged = onResolutionChanged,
                        onGyroStateChanged = onGyroStateChanged,
                        onCancel = onDismiss,
                        onConfirm = onDismiss,
                        onDrawerStyleChanged = onDrawerStyleChanged,
                        onPickMenuIcon = onPickMenuIcon,
                        onResetMenuIcon = onResetMenuIcon,
                    )
                    InGamePanel.PerfSettings -> InGamePerfSettingsPanel(
                        onChanged = onPerfChanged,
                        onClose = onDismiss,
                    )
                    InGamePanel.Terracotta -> InGameTerracottaPanel(
                        filesDir = filesDir,
                        onClose = onDismiss,
                    )
                    InGamePanel.QuickInput -> InGameQuickInputPanel(
                        onBack = { onGameEntryClick(-1) },
                        onClose = onDismiss,
                    )
                    InGamePanel.None -> Unit
                }
            }
        }
    }
}
