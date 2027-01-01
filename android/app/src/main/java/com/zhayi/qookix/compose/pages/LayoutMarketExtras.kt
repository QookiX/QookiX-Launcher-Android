package com.zhayi.qookix.compose.pages

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.zhayi.qookix.R
import com.zhayi.qookix.compose.theme.QkRadius
import com.zhayi.qookix.compose.theme.QkSpacing
import com.zhayi.qookix.compose.ui.QkBottomSheetDialog
import com.zhayi.qookix.compose.ui.QkButton
import com.zhayi.qookix.compose.ui.QkButtonTone
import com.zhayi.qookix.compose.ui.QkDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.kdt.pojavlaunch.CustomControlsActivity
import net.kdt.pojavlaunch.Tools
import net.kdt.pojavlaunch.customcontrols.LayoutConverter
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal val LAYOUT_CATEGORIES = listOf(
    "all" to R.string.layout_market_cat_all,
    "general" to R.string.layout_market_cat_general,
    "pvp" to R.string.layout_market_cat_pvp,
    "survival" to R.string.layout_market_cat_survival,
    "modpack" to R.string.layout_market_cat_modpack,
    "build" to R.string.layout_market_cat_build,
    "parkour" to R.string.layout_market_cat_parkour,
)

internal fun layoutCategoryLabelRes(id: String): Int =
    LAYOUT_CATEGORIES.firstOrNull { it.first == id }?.second ?: R.string.layout_market_cat_general

internal data class LayoutDeviceInfo(
    val model: String,
    val screenRes: String,
    val aspectRatio: String,
)

/** 读取当前设备型号与横屏分辨率，并归类成常见比例桶（无敏感权限、不读取唯一标识符）。 */
internal fun readCurrentDeviceInfo(context: Context): LayoutDeviceInfo {
    val brand = Build.MANUFACTURER.orEmpty().trim()
    val rawModel = Build.MODEL.orEmpty().trim()
    val model = if (brand.isNotEmpty() && !rawModel.startsWith(brand, ignoreCase = true)) {
        "$brand $rawModel"
    } else {
        rawModel
    }.take(64)
    val dm = context.resources.displayMetrics
    val w = maxOf(dm.widthPixels, dm.heightPixels)
    val h = minOf(dm.widthPixels, dm.heightPixels).coerceAtLeast(1)
    val ratio = w.toFloat() / h.toFloat()
    val bucket = when {
        ratio < 1.65f -> "tablet"
        ratio < 1.88f -> "16:9"
        ratio < 2.10f -> "19.5:9"
        ratio < 2.28f -> "20:9"
        else -> "21:9"
    }
    return LayoutDeviceInfo(model = model, screenRes = "${w}x${h}", aspectRatio = bucket)
}

internal val LAYOUT_RATIOS = listOf(
    "all" to R.string.layout_market_ratio_all,
    "16:9" to 0,
    "19.5:9" to 0,
    "20:9" to 0,
    "21:9" to 0,
    "tablet" to R.string.layout_market_ratio_tablet,
)

internal fun formatCompactCount(count: Long): String = when {
    count >= 10_000L -> String.format(Locale.US, "%.1fw", count / 10_000.0)
    count >= 1_000L -> String.format(Locale.US, "%.1fk", count / 1_000.0)
    else -> count.toString()
}

private fun formatEpochShort(epochSec: Long): String {
    if (epochSec <= 0L) return ""
    return runCatching {
        SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date(epochSec * 1000L))
    }.getOrDefault("")
}

/**
 * 复用真实的按键编辑器打开只读预览（不能拖动/编辑/保存，按返回或点左上角直接退出并清理临时文件）。
 */
internal suspend fun launchReadOnlyLayoutPreview(
    context: Context,
    item: SharedControlLayout,
    fromMySubmission: Boolean,
    account: QookixAccount,
    revision: Int? = null,
) {
    val (_, rawJson) = if (fromMySubmission) {
        account.downloadMyControlLayout(item.id)
    } else {
        downloadStaticCommunityLayout(item, revision)
    }
    val tempName = withContext(Dispatchers.IO) {
        if (LayoutConverter.parseLayout(rawJson) == null) {
            throw IOException("布局格式不受支持")
        }
        val dir = File(context.filesDir, "controlmap").apply { mkdirs() }
        val name = "TMP_PREVIEW_${item.id}"
        File(dir, "$name.json").writeText(rawJson, Charsets.UTF_8)
        name
    }
    withContext(Dispatchers.Main) {
        val intent = Intent(context, CustomControlsActivity::class.java).apply {
            putExtra(CustomControlsActivity.EXTRA_LAYOUT, tempName)
            putExtra(CustomControlsActivity.EXTRA_PREVIEW, true)
            putExtra(CustomControlsActivity.EXTRA_VIEW_ONLY, true)
            if (context !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}

/**
 * 布局市场底部筛选抽屉（复用 `QkBottomSheetDialog`，与资源中心 `BrowseFilterSheet` 同一套设计语言）：
 * 玩法分类 / 屏幕比例 / 设备机型匹配 / 只看收藏。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LayoutMarketFilterSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    category: String,
    onCategoryChange: (String) -> Unit,
    aspectRatio: String,
    onAspectRatioChange: (String) -> Unit,
    deviceQuery: String,
    onDeviceQueryChange: (String) -> Unit,
    availableDevices: List<String>,
    authorFilter: String,
    onAuthorFilterChange: (String) -> Unit,
    availableAuthors: List<Pair<String, String>>,
    myDevice: LayoutDeviceInfo,
    favoritesOnly: Boolean,
    onFavoritesOnlyChange: (Boolean) -> Unit,
    onReset: () -> Unit,
) {
    QkBottomSheetDialog(visible = visible, onDismiss = onDismiss) {
        Box(
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .padding(bottom = QkSpacing.sm)
                .width(32.dp)
                .height(4.dp)
                .background(
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                    RoundedCornerShape(QkRadius.badge),
                ),
        )
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.browse_filter),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            QkButton(text = stringResource(R.string.browse_reset), onClick = onReset, tone = QkButtonTone.Text, compact = true)
            QkButton(text = stringResource(R.string.layout_market_filter_done), onClick = onDismiss, tone = QkButtonTone.Filled, compact = true)
        }
        Spacer(Modifier.height(QkSpacing.xs))

        Text(
            text = stringResource(R.string.layout_market_cat_label),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.padding(top = 4.dp, bottom = QkSpacing.sm),
        ) {
            LAYOUT_CATEGORIES.forEach { (id, labelRes) ->
                FilterChip(
                    selected = category == id,
                    onClick = { onCategoryChange(id) },
                    label = { Text(stringResource(labelRes)) },
                )
            }
        }

        Text(
            text = stringResource(R.string.layout_market_filter_ratio),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.padding(top = 4.dp, bottom = QkSpacing.sm),
        ) {
            LAYOUT_RATIOS.forEach { (rid, labelRes) ->
                val label = if (labelRes != 0) stringResource(labelRes) else rid
                FilterChip(
                    selected = aspectRatio == rid,
                    onClick = { onAspectRatioChange(rid) },
                    label = { Text(label) },
                )
            }
            FilterChip(
                selected = aspectRatio == myDevice.aspectRatio,
                onClick = {
                    onAspectRatioChange(if (aspectRatio == myDevice.aspectRatio) "all" else myDevice.aspectRatio)
                },
                label = { Text(stringResource(R.string.layout_market_filter_match_mine, myDevice.aspectRatio)) },
            )
            FilterChip(
                selected = favoritesOnly,
                onClick = { onFavoritesOnlyChange(!favoritesOnly) },
                label = { Text(stringResource(R.string.layout_market_favorites_only)) },
            )
        }

        Text(
            text = stringResource(R.string.layout_market_filter_device),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = deviceQuery,
            onValueChange = onDeviceQueryChange,
            placeholder = { Text(stringResource(R.string.layout_market_filter_device_hint)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = QkSpacing.xs),
        )
        if (availableDevices.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                availableDevices.take(12).forEach { model ->
                    FilterChip(
                        selected = deviceQuery.equals(model, ignoreCase = true),
                        onClick = { onDeviceQueryChange(if (deviceQuery.equals(model, ignoreCase = true)) "" else model) },
                        label = { Text(model) },
                    )
                }
            }
        }
        Spacer(Modifier.height(QkSpacing.sm))
        Text(
            text = stringResource(R.string.layout_market_filter_author),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (availableAuthors.isEmpty()) {
            Text(
                text = stringResource(R.string.layout_market_filter_author_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline,
                modifier = Modifier.padding(top = 4.dp),
            )
        } else {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.padding(top = 4.dp),
            ) {
                availableAuthors.take(16).forEach { (key, label) ->
                    FilterChip(
                        selected = authorFilter.equals(key, ignoreCase = true),
                        onClick = { onAuthorFilterChange(if (authorFilter.equals(key, ignoreCase = true)) "" else key) },
                        label = { Text(label) },
                    )
                }
            }
        }
        Spacer(Modifier.height(QkSpacing.sm))
    }
}

/** 升级或重复导入提示弹窗：新版本显示「是否升级」，同/旧版本显示「已导入过该布局」，并支持选择 A/B/C 适配模式。 */
@Composable
internal fun LayoutReimportDialog(
    item: SharedControlLayout,
    existing: ImportedLayoutRecord,
    onOverwrite: (LayoutAdaptMode) -> Unit,
    onSaveCopy: (LayoutAdaptMode) -> Unit,
    onDismiss: () -> Unit,
) {
    val isUpgrade = item.revision > existing.revision
    var adaptMode by remember { mutableStateOf(LayoutAdaptMode.CLASSIC_DP) }

    QkDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.padding(horizontal = QkSpacing.lg),
        properties = DialogProperties(usePlatformDefaultWidth = false),
        title = {
            Text(
                text = if (isUpgrade) {
                    stringResource(R.string.layout_market_upgrade_title, item.revision)
                } else {
                    stringResource(R.string.layout_market_reimport_title)
                },
                // 使用启动器自定义得意黑斜体展示标题（headlineSmall 为 DisplayFamily）
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontSize = 22.sp,
                    lineHeight = 28.sp,
                ),
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(QkSpacing.sm)) {
                Text(
                    text = if (isUpgrade) {
                        stringResource(
                            R.string.layout_market_upgrade_msg,
                            item.name,
                            existing.revision,
                            item.revision,
                            existing.localName,
                        )
                    } else {
                        stringResource(
                            R.string.layout_market_reimport_msg,
                            item.name,
                            existing.revision,
                            existing.localName,
                        )
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.layout_market_adapt_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                        verticalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                    ) {
                        LayoutAdaptMode.entries.forEach { mode ->
                            QkButton(
                                text = mode.label,
                                onClick = { adaptMode = mode },
                                tone = if (adaptMode == mode) QkButtonTone.Tonal else QkButtonTone.Outlined,
                                compact = true,
                            )
                        }
                    }
                }
            }
        },
        dismissButton = {
            QkButton(
                text = stringResource(R.string.dialog_cancel),
                onClick = onDismiss,
                tone = QkButtonTone.Text,
                compact = true,
            )
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs)) {
                QkButton(
                    text = stringResource(R.string.layout_market_reimport_copy),
                    onClick = { onSaveCopy(adaptMode) },
                    tone = QkButtonTone.Outlined,
                    compact = true,
                )
                QkButton(
                    text = if (isUpgrade) {
                        stringResource(R.string.layout_market_upgrade_confirm)
                    } else {
                        stringResource(R.string.layout_market_reimport_overwrite)
                    },
                    onClick = { onOverwrite(adaptMode) },
                    tone = QkButtonTone.Filled,
                    compact = true,
                )
            }
        },
    )
}

/** 历史版本归档对话框：列出全部已归档版本，支持一键导入任意历史版本。 */
@Composable
internal fun LayoutVersionsDialog(
    item: SharedControlLayout,
    importedRev: Int?,
    busy: Boolean,
    onImportVersion: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val versions = item.versions.ifEmpty {
        listOf(
            LayoutVersionInfo(
                revision = item.revision,
                changelog = item.changelog,
                buttons = item.buttons,
                rawSize = item.rawSize,
                createdAt = item.updatedAt,
            ),
        )
    }

    QkDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.padding(horizontal = QkSpacing.lg),
        properties = DialogProperties(usePlatformDefaultWidth = false),
        title = { Text(stringResource(R.string.layout_market_versions_title, item.name)) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(QkSpacing.xs),
            ) {
                versions.forEach { v ->
                    val isLatest = v.revision == item.revision
                    val isInstalled = importedRev == v.revision
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = QkSpacing.sm, vertical = QkSpacing.xs),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = "v${v.revision}",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    if (isLatest) {
                                        Text(
                                            text = stringResource(R.string.layout_market_ver_latest),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                    if (isInstalled) {
                                        Text(
                                            text = stringResource(R.string.layout_market_ver_installed),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.secondary,
                                        )
                                    }
                                }
                                if (v.changelog.isNotBlank()) {
                                    Text(
                                        text = v.changelog,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                val dateStr = formatEpochShort(v.createdAt)
                                val meta = listOfNotNull(
                                    dateStr.takeIf(String::isNotBlank),
                                    "${v.buttons} 键".takeIf { v.buttons > 0 },
                                ).joinToString(" · ")
                                if (meta.isNotBlank()) {
                                    Text(
                                        text = meta,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.outline,
                                    )
                                }
                            }
                            QkButton(
                                text = stringResource(R.string.layout_market_import_btn),
                                onClick = { onImportVersion(v.revision) },
                                tone = if (isLatest) QkButtonTone.Filled else QkButtonTone.Tonal,
                                enabled = !busy,
                                compact = true,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            QkButton(
                text = stringResource(R.string.account_close),
                onClick = onDismiss,
                tone = QkButtonTone.Text,
                compact = true,
            )
        },
    )
}

/** 布局详情弹窗（参考 FCL 控制器详情页）：完整简介、更新说明、控件构成、适配设备、作者/来源链接与快捷操作。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LayoutDetailDialog(
    item: SharedControlLayout,
    downloads: Long,
    favorites: Long,
    busy: Boolean,
    sizeText: String,
    onPreview: () -> Unit,
    onImport: () -> Unit,
    onOpenVersions: (() -> Unit)?,
    onOpenUrl: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    QkDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.padding(horizontal = QkSpacing.lg),
        properties = DialogProperties(usePlatformDefaultWidth = false),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs),
            ) {
                Text(item.name, modifier = Modifier.weight(1f, fill = false))
                Text(
                    text = "v${item.revision}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.outline,
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(QkSpacing.xs),
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Text(
                            text = stringResource(layoutCategoryLabelRes(item.category)),
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Text(
                            text = stringResource(
                                if (item.sourceType == "repost") R.string.layout_market_source_repost
                                else R.string.layout_market_source_original,
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    if (downloads > 0L || favorites > 0L) {
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                            Text(
                                text = "↓ ${formatCompactCount(downloads)} · ♥ ${formatCompactCount(favorites)}",
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                Text(
                    text = item.description.ifBlank { stringResource(R.string.layout_market_detail_no_desc) },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (item.changelog.isNotBlank()) {
                    Text(
                        text = stringResource(R.string.layout_market_detail_changelog, item.changelog),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Text(
                    text = stringResource(
                        R.string.layout_market_detail_stats,
                        item.buttons,
                        item.joysticks,
                        item.drawers,
                        sizeText,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val deviceLine = listOfNotNull(
                    item.aspectRatio.takeIf(String::isNotBlank)?.let {
                        if (it == "tablet") stringResource(R.string.layout_market_ratio_tablet) else it
                    },
                    item.deviceModel.takeIf(String::isNotBlank),
                    item.screenRes.takeIf(String::isNotBlank),
                ).joinToString(" · ")
                if (deviceLine.isNotBlank()) {
                    Text(
                        text = stringResource(R.string.layout_market_detail_device, deviceLine),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = stringResource(R.string.layout_market_detail_author, item.authorSummary),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (item.githubLogin.isNotBlank()) {
                        QkButton(
                            text = "@${item.githubLogin}",
                            onClick = { onOpenUrl("https://github.com/${item.githubLogin}") },
                            tone = QkButtonTone.Text,
                            compact = true,
                        )
                    }
                    if (item.sourceType == "repost" && item.sourceUrl.isNotBlank()) {
                        QkButton(
                            text = stringResource(R.string.layout_market_source_link_open),
                            onClick = { onOpenUrl(item.sourceUrl) },
                            tone = QkButtonTone.Text,
                            compact = true,
                        )
                    }
                    if (onOpenVersions != null) {
                        QkButton(
                            text = stringResource(R.string.layout_market_versions_btn),
                            onClick = onOpenVersions,
                            tone = QkButtonTone.Text,
                            compact = true,
                        )
                    }
                }
            }
        },
        dismissButton = {
            QkButton(
                text = stringResource(R.string.account_close),
                onClick = onDismiss,
                tone = QkButtonTone.Text,
                compact = true,
            )
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs)) {
                QkButton(
                    text = stringResource(R.string.layout_market_preview_btn),
                    onClick = onPreview,
                    tone = QkButtonTone.Outlined,
                    enabled = !busy,
                    compact = true,
                )
                QkButton(
                    text = stringResource(R.string.layout_market_import_btn),
                    onClick = onImport,
                    tone = QkButtonTone.Filled,
                    enabled = !busy,
                    loading = busy,
                    compact = true,
                )
            }
        },
    )
}
