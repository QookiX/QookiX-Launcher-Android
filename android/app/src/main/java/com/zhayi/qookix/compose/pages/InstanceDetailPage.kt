package com.zhayi.qookix.compose.pages

import com.zhayi.qookix.compose.theme.QkSpacing

import com.zhayi.qookix.compose.bridge.*

import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import com.zhayi.qookix.compose.ui.QkDialog
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import com.zhayi.qookix.compose.ui.QkBusy
import com.zhayi.qookix.compose.ui.QkButton
import com.zhayi.qookix.compose.ui.QkButtonTone
import com.zhayi.qookix.compose.ui.QkCard
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.DeleteOutline
import com.zhayi.qookix.compose.pages.settings.ConfirmDialog
import com.zhayi.qookix.compose.ui.QkEmpty
import com.zhayi.qookix.compose.ui.QkFeedback
import com.zhayi.qookix.compose.ui.QkIconButton
import com.zhayi.qookix.compose.ui.QkIconButton
import com.zhayi.qookix.compose.ui.QkProgressBar
import com.zhayi.qookix.compose.ui.QkTabContent
import com.zhayi.qookix.compose.ui.QkTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import androidx.annotation.StringRes
import com.zhayi.qookix.R
import com.zhayi.qookix.compose.ui.SkeletonList
import com.zhayi.qookix.compose.ui.iconGlyph
import androidx.compose.foundation.shape.RoundedCornerShape
import com.zhayi.qookix.compose.theme.QkRadius
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import com.zhayi.qookix.compose.motion.SharedHero
import com.zhayi.qookix.compose.motion.unclippedBoundsInWindow
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.graphicsLayer
import com.zhayi.qookix.compose.motion.QookiX

/**
 * 实例详情。
 *
 * 对应旧界面 `InstanceDetailView.vue`（533 行）+ 7 个子组件
 * （ContentTab 928 / SavesTab 868 / SettingsTab 820 / KeysTab 662 行）。
 *
 * ── 设计（完全重做）─────────────────────────────────────────────────────
 * 旧界面用**左侧竖排 tab**。横屏下 7 个 tab 竖排会占掉 ~160px 宽度，
 * 而内容区本来就不宽；改用**顶部 TabRow + 横向滚动**：
 * 高度只占 ~48px，宽度可以滑，内容区完整拿回。
 *
 *   ┌──────────────────────────────────────────────────┐
 *   │ ←  26.3  [原版]                    [▶ 启动游戏]  │
 *   ├──────────────────────────────────────────────────┤
 *   │ 内容 │ 存档 │ 按键 │ 设置 │ 文件 │ 日志 │ 崩溃    │ ← 可横滑
 *   ├──────────────────────────────────────────────────┤
 *   │  （当前 tab 的内容）                              │
 *   └──────────────────────────────────────────────────┘
 *
 * 「文件」tab 复用**同一个**文件管理器页面（`FileOps` 抽象），
 * 不再像旧界面那样为实例文件单独写一份。
 */
@Composable
internal fun InstanceDetailPage(
    state: InstanceDetailUiState,
    onTabChange: (InstanceTab) -> Unit,
    onBack: () -> Unit,
    onLaunch: () -> Unit,
    onOpenFiles: () -> Unit,
    qookixAccount: QookixAccount? = null, versionApi: com.zhayi.qookix.compose.bridge.QookixApi? = null,
    /** 游戏文件检查报告：非 null 表示缺文件，显示提示条 + 「补全缺失文件」按钮。 */
    fileReport: FileReportUi? = null,
    /** 触发补全缺失文件（走 repair_instance_files）。 */
    onRepair: (() -> Unit)? = null,
    /** 补全进行中（按钮显示转圈）。 */
    repairing: Boolean = false,
    /** 补全进度：当前阶段文案（来自 install://progress 的 message） */
    repairStage: String = "",
    /** 补全进度：0..1；负值表示未知（画不确定进度条） */
    repairFraction: Float = -1f,
    /**
     * 这个实例**正在进行中**的任务（下载 / 安装 / 补全文件）。
     *
     * ⚠️ 之前详情页完全看不到下载进度、也没有取消入口 ——
     * 用户必须切到下载页才找得到（老 Vue 的 `InstanceDetailView.vue`
     * 是有一条 `installTask` 提示条的，Compose 版漏了）。
     * 现在由 `TasksRepo.activeTaskFor(instanceId)` 提供，非 null 就在这里
     * 画一条带进度条 + 「取消」的提示条。null 表示这个实例没有在跑的任务。
     */
    instanceTask: TaskUi? = null,
    /** 取消 [instanceTask]（调 `cancel_install`）。 */
    onCancelTask: (() -> Unit)? = null,
    /** 复制文本到剪贴板（崩溃报告等求助内容）。 */
    onCopyCrashText: ((String) -> Unit)? = null,
    /** 查看崩溃报告原文（2026-10-21 补）。 */
    onViewCrashRaw: (String, (Result<String>) -> Unit) -> Unit = { _, _ -> },
    /** 读实例日志（AI 崩溃分析需要日志尾部）。 */
    onReadLog: ((Result<String>) -> Unit) -> Unit = { cb ->
        cb(Result.failure(IllegalStateException("日志读取未接入")))
    },
    /** 文件操作实现（实例侧）—— 由外层构造，因为它需要 instanceId。 */
    fileOps: FileOps,
    // 存档：(世界名, 备份文件名) —— 必须带世界名，否则多世界实例会恢复到错的世界
    onBackup: (String) -> Unit,
    onRestore: (String, String) -> Unit,
    onDeleteBackup: (String, String) -> Unit,
    /** 快速进入某个世界（quick-play，直接带着世界启动）。 */
    onLaunchWorld: ((String) -> Unit)? = null,
    /** 正在启动的世界名。 */
    launchingWorld: String? = null,
    onCloudSync: ((String) -> Unit)? = null,
    // 按键
    onLayoutSelect: (String) -> Unit,
    onLayoutEdit: (String) -> Unit,
    onLayoutRename: (String) -> Unit,
    onLayoutDuplicate: (String) -> Unit,
    onLayoutDelete: (String) -> Unit,
    onLayoutImport: () -> Unit,
    onLayoutExport: (String) -> Unit = {},
    /** 拉当前布局的按键列表（D2）。 */
    onLoadControlButtons: () -> Unit = {},
    /** 改某个按键的透传开关（D2）。 */
    onSetControlPassthru: (Int, Boolean) -> Unit = { _, _ -> },
    // 内容
    onToggleContent: (ContentUi, Boolean) -> Unit,
    onUninstallContent: (ContentUi) -> Unit,
    onCheckUpdates: () -> Unit,
    /**
     * 识别未识别的内容（异步：结果通过 `content::identified` 事件逐个推回来）。
     *
     * 用途：手动放进 mods 目录的模组没有元数据（没有名称/图标/来源），
     * 这个功能按 sha1 去 Modrinth/CurseForge 反查补上。
     */
    onIdentify: () -> Unit = {},
    /** 识别进行中（按钮转圈）。 */
    identifying: Boolean = false,
    /** 切换内容分类（审计 H-2）。 */
    onContentKindChange: (String) -> Unit = {},
    onOpenContentProject: (ContentSelection) -> Unit = {},
    /** 「导入文件」：选本地文件复制进当前分类目录（mods / resourcepacks / shaderpacks）。 */
    onImportContent: (() -> Unit)? = null,
    /**
     * 共享游戏文件占用（「文件」页顶部显示）。
     *
     * 为什么要有它：游戏本体**不在实例目录里** —— 刚建的实例目录只有一个
     * instance.json，用户打开「文件」看到空空如也，会以为「什么都没下」
     *（旧 UI 注释里记过这个真机反馈）。
     */
    sharedUsage: SharedUsageUi? = null,
    onApplyUpdate: (ContentUi) -> Unit,
    onLoadLog: () -> Unit,
    onExportLog: () -> Unit = {},
    /** 脱敏上传当前日志或崩溃报告到 mclo.gs。 */
    onUploadMclogs: ((String, (Result<String>) -> Unit) -> Unit)? = null,
    /** D5a「另存为」：把日志文本存成 .txt（弹系统新建文档对话框）。 */
    onSaveLog: (() -> Unit)? = null,
    /**
     * 清空日志页**当前显示的内容**（只清列表，不动磁盘文件）。
     *
     * 和桌面端 `LogViewer.vue` 的「清空」一致：那边清的是 `tasks.clearLogs`
     * 里的内存缓冲。日志文件本身还要留着给崩溃分析用，不能在这里删。
     */
    onClearLog: (() -> Unit)? = null,
    /**
     * 文件页点了投影（.litematic / .schem）→ 打开固定视角预览。
     *
     * 投影是二进制 NBT，进文本编辑器只会看到乱码，必须先在这里分流。
     */
    onOpenSchematicPreview: ((relativePath: String) -> Unit)? = null,
    onLoadCrashes: () -> Unit,
    onAnalyzeCrash: (String) -> Unit,
    /**
     * 强制重新分析（跳过缓存）。
     *
     * 崩溃分析结果按 `实例 + 崩溃文件名` 缓存 —— 用户来回切 tab / 反复点开
     * 同一份报告时不该每次都读一遍日志文件跑一遍规则引擎。但日志是可能变的
     * （比如用户刚补完模组又崩了一次、或替换了报告），所以「重新分析」按钮
     * 必须能绕过缓存。
     */
    onReanalyzeCrash: ((String) -> Unit)? = null,
    onDeleteCrash: ((String) -> Unit)? = null,
    onOpenDiagnostics: (() -> Unit)? = null,
    // 实例设置 tab
    settings: InstanceSettingsUiState = InstanceSettingsUiState(),
    onSettingsChange: (InstanceSettingsPatch) -> Unit = {},
    onSettingsSave: () -> Unit = {},
    settingsSaving: Boolean = false,
    settingsHint: String? = null,
    settingsError: String? = null,
    onDismissSettingsHint: () -> Unit = {},
    /** 设置读取是否成功（UI-01：失败时禁用保存 + 显示重试）。 */
    settingsCanSave: Boolean = true,
    onSettingsRetry: () -> Unit = {},
    /** 放弃设置页未保存改动（UI-02：返回确认后调）。 */
    onSettingsDiscard: () -> Unit = {},
    // ── 导出整合包（实例设置 tab 底部）────────────────────────────────
    exportPlan: ExportPlanUi? = null,
    exportPlanLoading: Boolean = false,
    exporting: Boolean = false,
    exportHint: String? = null,
    onExport: (Boolean, Boolean, Boolean) -> Unit = { _, _, _ -> },
) {
    val compactHeight = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 500
    var expandedContent by remember(state.tab) { mutableStateOf(false) }
    val pager = androidx.compose.foundation.pager.rememberPagerState(initialPage = state.tab.ordinal) { InstanceTab.entries.size }
    Column(modifier = Modifier.fillMaxSize()) {
        // ── Hero：图标 + 名称 + 版本 ──────────────────────────────────
        // 平板/竖屏保留完整 hero；矮屏横屏（<500dp）时实例名与版本已合并进顶栏，省出 ~76dp 垂直空间。
        if (!compactHeight) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = QkSpacing.lg, vertical = QkSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 飞行期间 hero 是**透明的**，但仍然占位、仍然测量位置：
            //  - 占位是必须的：落点坐标靠 onGloballyPositioned 测，真隐藏了就没落点；
            //  - 透明是必须的：飞到位之前不让真实 hero 出现，否则会看到两个图标重叠
            //    （用户：「等他飞到位之后，那个实例的东西再加载出来」）。
            // 落地后 SharedHero.clear() 把 pending 置空，hero 淡入。
            // ⚠️ 落地瞬间**硬切换**，不做淡入：浮层与真实 hero 的位置、尺寸、颜色
            // 完全一致，淡入会让两者在半透明的那几帧里同时露背景 —— 用户看到的
            // 就是「到位之后闪一下」。
            val heroAlpha = if (SharedHero.pending == null) 1f else 0f
            val heroIconFile = state.iconPath?.takeIf { it.isNotBlank() }?.let { java.io.File(it) }?.takeIf { it.isFile }
            Surface(
                modifier = Modifier
                    .size(48.dp)
                    .graphicsLayer { alpha = heroAlpha }
                    .onGloballyPositioned {
                        val heroRect = it.unclippedBoundsInWindow()
                        // 始终记住详情 hero 的位置：返回时浮层从这里起飞。
                        SharedHero.reportDetailHero(heroRect, QkRadius.medium)
                        // 上报**落点**（窗口坐标）：上游的飞行浮层拿它当目标位置。
                        // 只在真有飞行任务时才写，避免平时无谓地触发重组。
                        if (SharedHero.pending != null) {
                            // 测量「点击 → hero 就位」的耗时。
                            // 用户反馈的「图标先卡一下，等那边加载完才飞」就是这个数 ——
                            // 组合是单线程的，详情页组合完之前任何 effect 都跑不了。
                            val dt = (System.nanoTime() - SharedHero.launchedAtNanos) / 1_000_000
                            android.util.Log.i("QkPerf", "hero 就位耗时 ${dt}ms")
                            SharedHero.updateLanding(heroRect, QkRadius.medium)
                        }
                    },
                shape = RoundedCornerShape(QkRadius.medium),
                color = if (heroIconFile != null) androidx.compose.ui.graphics.Color.Transparent else MaterialTheme.colorScheme.primaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (heroIconFile != null) {
                        coil3.compose.AsyncImage(
                            model = heroIconFile,
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                        )
                    } else {
                        Text(
                            text = iconGlyph(state.name),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            }
            Spacer(Modifier.width(QkSpacing.md))
            Column(modifier = Modifier.weight(1f)) {
                // 名字里自带「（1.21.1）3.1.2」这类后缀，和下面的版本信息重复，
                // 而且在 48dp 图标旁边会把名字挤断。拆开显示：
                //   第一行：纯实例名（月落花野）
                //   第二行：加载器 + MC 版本（NeoForge 21.1.251 · 1.21.1）
                val displayName = state.name
                    .substringBefore("（").substringBefore("(")
                    .trim()
                    .ifBlank { state.name }
                Text(
                    text = displayName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                // subtitle 现在已经是「Fabric 0.16.0 · 1.21.1」（见 loadInfo）——
                // 不再从名字里正则提取 MC 版本，否则会和它重复。
                val meta = state.subtitle
                if (meta.isNotBlank()) {
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            // 下载/补全期间不显示：「缺 N 项」只是中间态，红字配进度条像坏了（实测）。
            val fr = fileReport
            val taskRunning = instanceTask != null && !instanceTask.finished
            if (fr != null && !repairing && !taskRunning && onRepair != null) {
                Spacer(Modifier.width(QkSpacing.sm))
                QkButton(
                    text = stringResource(
                        R.string.instance_detail_files_incomplete_short,
                        (fr.total - fr.ok).coerceAtLeast(1),
                    ),
                    onClick = onRepair,
                    tone = QkButtonTone.Text,
                    compact = true,
                )
            }
            Spacer(Modifier.width(QkSpacing.xs))
            PinShortcutAction(state.id, state.name, state.subtitle)
        }
        }

        // ── 顶栏已上移（2026-10-17）────────────────────────────────────
        //
        // 原来这里是一整块自绘标题栏（返回箭头 + 实例名 + 版本 + 启动/修复按钮），
        // 和外层 LauncherShell 的 TopAppBar **重复显示两遍返回箭头和标题**
        // （用户实测指出「左边也有一个返回，两套叠在一起不太好」）。
        //
        // 现在那套内容搬进了顶栏的 title 槽位（见 PageHost 里注册的
        // InstanceDetailToolbar），这里直接删掉 —— 省下约 50dp 竖向空间。
        // ── 游戏文件缺失提示条 ──────────────────────────────────────────
        //
        // 对应旧 UI `InstanceDetailView.vue` 的 `fileReport` 提示条。
        //
        // ⚠️ 为什么这个必须有（2026-10-13 实测定位）：
        // 创建实例的后台安装**中途失败**（网络断流 / 进程被杀 / 磁盘满）时，
        // 实例会停在「只有 instance.json + 一堆空目录」的状态。
        //
        // 而 `check_instance_files` 检查的是 5 个**粗粒度**关键项，
        // 实测它会把「缺 10 个 jar」判成 `ok:5 total:5 can_launch:true` ——
        // 于是前端不触发补全，用户点启动直接崩在
        // `NoClassDefFoundError: com/google/gson/TypeAdapter`，
        // 而且**没有任何提示指向"文件没下完"**。
        //
        // 这个按钮是**用户唯一的恢复入口**：`repair_instance_files`
        // 是逐文件校验的（比 check 细致），即使自动检查漏报，手动点也能补。
        // ── 这个实例正在下载 / 安装 ─────────────────────────────────────
        //
        // 对应老 Vue `InstanceDetailView.vue` 的 `installTask` 提示条
        //（那一条带进度条 + 取消按钮）。
        //
        // ⚠️ 顺序很重要：它必须画在下面的「游戏文件不完整」提示条**之前**，
        // 并且**互斥**——用户刚建完实例点进来，后台正在下载，如果这时
        // 显示「缺 4 项，点补全」，他会以为启动器坏了。
        // 所以这里用 if / else if 而不是两条并列的 if。
        if (instanceTask != null && !instanceTask.finished) {
            // 智能转换对 `instanceTask`（可空参数）不适用，先取成局部量
            @Suppress("NAME_SHADOWING")
            val t = instanceTask
            QkCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = QkSpacing.lg, vertical = QkSpacing.xxs),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentPadding = PaddingValues(start = QkSpacing.md, end = QkSpacing.xs, top = QkSpacing.xs, bottom = QkSpacing.xs),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = t.message.ifBlank { stringResource(R.string.instance_detail_task_installing) },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        Spacer(Modifier.height(QkSpacing.xs))
                        QkProgressBar(
                            progress = t.displayFraction,
                            modifier = Modifier.height(6.dp),
                        )
                        Spacer(Modifier.height(QkSpacing.xxs))
                        Text(
                            text = listOf(t.progressText, t.speedText)
                                .filter { it.isNotBlank() }
                                .joinToString("  ·  "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                    if (onCancelTask != null) {
                        Spacer(Modifier.width(QkSpacing.xs))
                        QkButton(
                            text = stringResource(R.string.instance_detail_cancel),
                            onClick = onCancelTask,
                            tone = QkButtonTone.Text,
                            compact = true,
                        )
                    }
                }
            }
        } else if (repairing) fileReport?.let { report ->
            QkCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = QkSpacing.lg, vertical = QkSpacing.xxs),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.errorContainer,
                contentPadding = PaddingValues(start = QkSpacing.md, end = QkSpacing.xs, top = QkSpacing.xs, bottom = QkSpacing.xs),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = if (repairing) {
                            repairStage.ifBlank { stringResource(R.string.instance_detail_repairing) } +
                                if (repairFraction >= 0f) " ${(repairFraction * 100).toInt()}%" else ""
                        } else {
                            stringResource(R.string.instance_detail_files_incomplete, report.ok, report.total)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (onRepair != null) {
                        QkButton(
                            text = if (repairing) stringResource(R.string.instance_detail_repairing)
                            else stringResource(R.string.instance_detail_repair_files),
                            onClick = onRepair,
                            tone = QkButtonTone.Text,
                            enabled = report.canRepair && !repairing,
                            loading = repairing,
                            compact = true,
                        )
                    }
                }
            }
        }

        // ── tab 条 ────────────────────────────────────────────────────
        //
        // ⚠️ 必须用 ScrollableTabRow，**不能**给 TabRow 套 horizontalScroll。
        // 实测崩溃（2026-10-13）：
        //   IllegalArgumentException: Can't represent a width of 306783378 and height of 0
        //     at TabRowKt$TabRowWithSubcomposeImpl
        // 原因：TabRow 内部用 SubcomposeLayout 算**固有高度**，
        // 而 horizontalScroll 给的是无限宽约束 → 固有高度计算拿到非法约束。
        //
        // ScrollableTabRow 是官方为「tab 放不下要横滑」准备的组件，
        // 它自己处理滚动与指示器，不会再撞上这个问题。
        // 统一 tab 组件（2026-10-17）
        if (!expandedContent) {
            QkTabRow(
                labels = InstanceTab.entries.map { stringResource(it.labelRes) },
                selectedIndex = state.tab.ordinal,
                onSelect = { onTabChange(InstanceTab.entries[it]) },
                pagerState = pager,
            )
        }

        // ── 内容区 ────────────────────────────────────────────────────
        //
        // 给分页器和各标签的纵向滚动提供稳定的有界高度。
        Box(modifier = Modifier.weight(1f)) {
            // ⚠️ tab 内容等**图标落地**再组合：详情页首次组合要 100ms+（161 个模组
            // 的列表），Compose 单线程——这段时间一帧都画不出来。只在首帧挡一下的话，
            // 重组合正好落在飞行途中 → 「飞到一半卡一下」。落地后再付这笔成本，飞行
            // 期间帧预算全给动画；500ms 兜底防内容永不出现。
            var forceReady by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                kotlinx.coroutines.delay(500)
                forceReady = true
            }
            val bodyReady = compactHeight || forceReady || SharedHero.pending == null
            if (!bodyReady) {
                Spacer(Modifier.fillMaxSize())
            } else {
            QkTabContent(
                tabs = InstanceTab.entries,
                selected = state.tab,
                onSelect = onTabChange,
                modifier = Modifier.fillMaxSize(),
                pagerState = pager,
            ) { tab ->
            when (tab) {
                InstanceTab.Saves -> SavesTab(
                state = state,
                onBackup = onBackup,
                onRestore = onRestore,
                onDeleteBackup = onDeleteBackup,
                onLaunchWorld = onLaunchWorld,
                launchingWorld = launchingWorld,
                onCloudSync = onCloudSync,
            )
                InstanceTab.Keys -> KeysTab(state, onLayoutSelect, onLayoutEdit, onLayoutRename, onLayoutDuplicate, onLayoutDelete, onLayoutImport, onLayoutExport, onLoadControlButtons, onSetControlPassthru)
                InstanceTab.Content -> ContentTab(
                    state = state,
                    onToggle = onToggleContent,
                    onUninstall = onUninstallContent,
                    onCheckUpdates = onCheckUpdates,
                    onApplyUpdate = onApplyUpdate,
                    onIdentify = onIdentify,
                    identifying = identifying,
                    onKindChange = onContentKindChange,
                     onOpenProject = onOpenContentProject,
                    onImport = onImportContent,
                )
                InstanceTab.Settings -> InstanceSettingsTab(
                    state = settings,
                    onChange = onSettingsChange,
                    onSave = onSettingsSave,
                    saving = settingsSaving,
                    savedHint = settingsHint,
                    error = settingsError,
                    onDismissHint = onDismissSettingsHint,
                    canSave = settingsCanSave,
                    onRetry = onSettingsRetry,
                    onDiscard = onSettingsDiscard,
                    exportPlan = exportPlan,
                    exportPlanLoading = exportPlanLoading,
                    exporting = exporting,
                    exportHint = exportHint, onExport = onExport,
                )
                InstanceTab.Version -> InstanceModifyVersionTab(instanceId = state.id, api = versionApi)
                // 「文件」tab：内嵌文件浏览器（顶部有共享占用卡）。
                InstanceTab.Files -> FilesTab(
                    ops = fileOps,
                    onOpenSystemFiles = onOpenFiles,
                    onOpenSchematic = onOpenSchematicPreview,
                    // ⚠️ 2026-10-27 按用户要求移除：文件页顶部那张「共享游戏文件」
                    // 占用卡（版本/Java/库/素材）太占地方，把下面的文件列表挤没了。
                    // 传 null 即不渲染该卡；这块信息后面要挪到设置页再看。
                    usage = null,
                )
                InstanceTab.Logs -> LogsTab(state, onLoadLog, onExportLog, onSaveLog, onUploadMclogs, onOpenDiagnostics, onCopyCrashText, onClearLog)
                InstanceTab.Crash -> CrashTab(state, onLoadCrashes, onAnalyzeCrash, onReanalyzeCrash, onDeleteCrash, onOpenDiagnostics, onCopyCrashText, onViewCrashRaw, onReadLog, onUploadMclogs, qookixAccount)
            }
        }
            }   // ← else（推迟一帧的 tab 内容）
            if (compactHeight && (state.tab == InstanceTab.Files || state.tab == InstanceTab.Logs || state.tab == InstanceTab.Crash)) {
                QkCard(
                    onClick = { expandedContent = !expandedContent },
                    shape = RoundedCornerShape(QkRadius.pill),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.92f),
                    contentPadding = PaddingValues(horizontal = QkSpacing.sm, vertical = 6.dp),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = QkSpacing.sm, bottom = QkSpacing.xs),
                ) {
                    Text(
                        text = if (expandedContent) "退出全屏" else "展开",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
        }   // ← Box
    }
}

// ── 存档 tab ────────────────────────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SavesTab(
    state: InstanceDetailUiState,
    onBackup: (String) -> Unit,
    onRestore: (String, String) -> Unit,
    /** 快速进入某个世界（quick-play）。旧 UI 的 launchWorld。 */
    onLaunchWorld: ((String) -> Unit)? = null,
    /** 正在启动的世界名（用于按钮态）。 */
    launchingWorld: String? = null,
    onDeleteBackup: (String, String) -> Unit,
    onCloudSync: ((String) -> Unit)? = null,
) {
    when {
        state.loading -> Column(modifier = Modifier.padding(QkSpacing.lg)) {
            SkeletonList(rows = 4, rowHeight = 72.dp)
        }
        state.worlds.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            QkEmpty(
                text = stringResource(R.string.instance_detail_no_saves_title),
                hint = stringResource(R.string.instance_detail_no_saves_desc),
                actionText = if (onCloudSync != null) "从云端恢复存档" else null,
                onAction = onCloudSync?.let { cb -> { cb("") } },
            )
        }
        else -> Column(modifier = Modifier.fillMaxSize()) {
            if (onCloudSync != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = QkSpacing.lg, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "共 ${state.worlds.size} 个存档",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    QkButton(
                        text = "云端恢复",
                        onClick = { onCloudSync("") },
                        tone = QkButtonTone.Text,
                        icon = Icons.Filled.CloudDownload,
                        compact = true,
                    )
                }
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = QkSpacing.lg, vertical = QkSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(QkSpacing.sm),
            ) {
            items(state.worlds, key = { it.name }) { w ->
                QkCard(
                    modifier = Modifier.fillMaxWidth().animateItem(),
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = w.name,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = w.meta,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.outline,
                        )
                    }
                    Spacer(Modifier.height(QkSpacing.sm))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                        verticalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                    ) {
                        if (onLaunchWorld != null) {
                            QkButton(
                                text = stringResource(R.string.instance_detail_enter_world),
                                onClick = { onLaunchWorld(w.name) },
                                tone = QkButtonTone.Tonal,
                                icon = Icons.Filled.PlayArrow,
                                enabled = launchingWorld == null,
                                loading = launchingWorld == w.name,
                                compact = true,
                            )
                        }
                        QkButton(
                            text = stringResource(R.string.instance_detail_backup),
                            onClick = { onBackup(w.name) },
                            tone = QkButtonTone.Tonal,
                            icon = Icons.Filled.Save,
                            compact = true,
                        )
                        if (onCloudSync != null) {
                            QkButton(
                                text = "云同步",
                                onClick = { onCloudSync(w.name) },
                                tone = QkButtonTone.Tonal,
                                icon = Icons.Filled.CloudSync,
                                compact = true,
                            )
                        }
                        if (w.backups.isNotEmpty()) {
                            QkButton(
                                text = stringResource(R.string.instance_detail_restore_latest),
                                onClick = { onRestore(w.name, w.backups.first()) },
                                tone = QkButtonTone.Text,
                                icon = Icons.Filled.Restore,
                                compact = true,
                            )
                        }
                    }
                    // 已有备份列表
                    if (w.backups.isNotEmpty()) {
                        Spacer(Modifier.height(QkSpacing.xs))
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        w.backups.forEach { b ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 40.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = b,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                QkIconButton(
                                    icon = Icons.Filled.Restore,
                                    contentDescription = stringResource(R.string.instance_detail_restore),
                                    onClick = { onRestore(w.name, b) },
                                )
                                QkIconButton(
                                    icon = Icons.Filled.Delete,
                                    contentDescription = stringResource(R.string.instance_detail_delete),
                                    onClick = { onDeleteBackup(w.name, b) },
                                    tint = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }
            }
            }
        }
    }
}

// ── 按键（控制布局）tab ─────────────────────────────────────────────────

@Composable
private fun KeysTab(
    state: InstanceDetailUiState,
    onSelect: (String) -> Unit,
    onEdit: (String) -> Unit,
    onRename: (String) -> Unit,
    onDuplicate: (String) -> Unit,
    onDelete: (String) -> Unit,
    onImport: () -> Unit,
    onExport: (String) -> Unit = {},
    /** 拉当前布局的按键列表（D2 按键穿透）。 */
    onLoadControlButtons: () -> Unit = {},
    /** 改某个按键的透传开关（D2）。 */
    onSetPassthru: (Int, Boolean) -> Unit = { _, _ -> },
) {
    var showPassthru by remember { mutableStateOf(false) }
    run {
        val toolbar: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = QkSpacing.lg, vertical = 10.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(QkSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                QkButton(
                    text = stringResource(R.string.instance_detail_import_layout),
                    onClick = onImport,
                    tone = QkButtonTone.Tonal,
                    icon = Icons.Filled.Download,
                    compact = true,
                )
                QkButton(
                    text = stringResource(R.string.instance_detail_passthru),
                    onClick = {
                        showPassthru = true
                        onLoadControlButtons()
                    },
                    tone = QkButtonTone.Text,
                    icon = Icons.Filled.TouchApp,
                    compact = true,
                )
            }
            Spacer(Modifier.height(QkSpacing.xxs))
            Text(
                text = stringResource(R.string.instance_detail_keys_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline,
            )
        }
        }

        if (showPassthru) {
            QkDialog(
                onDismissRequest = { showPassthru = false },
                title = { Text(stringResource(R.string.instance_detail_passthru)) },
                text = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(QkSpacing.xxs),
                    ) {
                        Text(
                            text = stringResource(R.string.instance_detail_passthru_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (state.controlButtons.isEmpty()) {
                            Spacer(Modifier.height(QkSpacing.xs))
                            Text(
                                text = stringResource(R.string.instance_detail_passthru_empty),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        state.controlButtons.forEach { b ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = b.name.ifBlank { "#${b.index}" },
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f),
                                )
                                Switch(
                                    checked = b.passThru,
                                    onCheckedChange = { onSetPassthru(b.index, it) },
                                )
                            }
                        }
                    }
                },
                confirmButton = {
                    QkButton(
                        text = stringResource(R.string.instance_detail_cancel),
                        onClick = { showPassthru = false },
                        tone = QkButtonTone.Text,
                        compact = true,
                    )
                },
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = QkSpacing.lg, end = QkSpacing.lg, bottom = QkSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(QkSpacing.sm),
        ) {
            item { toolbar() }
            if (state.layouts.isEmpty()) item {
                QkEmpty(
                    text = stringResource(R.string.instance_detail_no_layouts_title),
                    hint = stringResource(R.string.instance_detail_no_layouts_desc),
                )
            }
            items(state.layouts, key = { it.name }) { l ->
                QkCard(
                    onClick = { onSelect(l.name) },
                    modifier = Modifier.fillMaxWidth().animateItem(),
                    shape = MaterialTheme.shapes.large,
                    color = if (l.current) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    },
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = l.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = if (l.current) FontWeight.Bold else FontWeight.Normal,
                                    color = if (l.current) {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (l.current) {
                                    Spacer(Modifier.width(QkSpacing.xs))
                                    Text(
                                        text = stringResource(R.string.instance_detail_in_use),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    )
                                }
                            }
                            if (l.meta.isNotBlank()) {
                                Text(
                                    text = l.meta,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.outline,
                                )
                            }
                        }

                        QkIconButton(
                            icon = Icons.Filled.Edit,
                            contentDescription = stringResource(R.string.instance_detail_edit),
                            onClick = { onEdit(l.name) },
                        )
                        QkIconButton(
                            icon = Icons.Filled.Upload,
                            contentDescription = stringResource(R.string.instance_detail_rename),
                            onClick = { onRename(l.name) },
                        )
                        QkIconButton(
                            icon = Icons.Filled.ContentCopy,
                            contentDescription = stringResource(R.string.instance_detail_copy),
                            onClick = { onDuplicate(l.name) },
                        )
                        QkIconButton(
                            icon = Icons.Filled.Share,
                            contentDescription = stringResource(R.string.instance_detail_export_layout),
                            onClick = { onExport(l.name) },
                        )
                        QkIconButton(
                            icon = Icons.Filled.Delete,
                            contentDescription = stringResource(R.string.instance_detail_delete),
                            onClick = { onDelete(l.name) },
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
    }
}

// ── 内容（模组/资源包）tab ──────────────────────────────────────────────

@Composable
private fun ContentTab(
    state: InstanceDetailUiState,
    onToggle: (ContentUi, Boolean) -> Unit,
    onUninstall: (ContentUi) -> Unit,
    onCheckUpdates: () -> Unit,
    /** 识别未识别的内容（异步，结果靠事件推回）。 */
    onIdentify: () -> Unit = {},
    /** 识别进行中。 */
    identifying: Boolean = false,
    /** 切换内容分类（2026-10-17 修审计 H-2：原来 onClick 是空 lambda）。 */
    onKindChange: (String) -> Unit = {},
    /** 「导入文件」：把本地下载好的 jar/zip 复制进当前分类目录（D4）。 */
    onImport: (() -> Unit)? = null,
    onApplyUpdate: (ContentUi) -> Unit,
    onOpenProject: (ContentSelection) -> Unit,
) {
    var unidentified by remember(state.contentKind) { mutableStateOf(false) }
    var searchOpen by remember(state.contentKind) { mutableStateOf(false) }
    var searchQuery by remember(state.contentKind) { mutableStateOf("") }
    if (unidentified) {
        QkDialog(
            onDismissRequest = { unidentified = false },
            title = { Text(stringResource(R.string.instance_project_unidentified)) },
            text = { Text(stringResource(R.string.instance_project_identify_hint)) },
            confirmButton = {
                QkButton(
                    text = stringResource(R.string.instance_project_identify),
                    onClick = { unidentified = false; onIdentify() },
                    tone = QkButtonTone.Text,
                    enabled = !identifying,
                    compact = true,
                )
            },
            dismissButton = {
                QkButton(
                    text = stringResource(R.string.common_cancel),
                    onClick = { unidentified = false },
                    tone = QkButtonTone.Text,
                    compact = true,
                )
            },
        )
    }
    Column(modifier = Modifier.fillMaxSize()) {
        InstanceContentToolbar(
            state = state,
            onKindChange = onKindChange,
            onCheckUpdates = onCheckUpdates,
            onIdentify = onIdentify,
            identifying = identifying,
            onImport = onImport,
            searchOpen = searchOpen,
            onToggleSearch = {
                if (searchOpen) {
                    searchOpen = false
                    searchQuery = ""
                } else {
                    searchOpen = true
                }
            },
        )

        if (searchOpen) {
            com.zhayi.qookix.compose.ui.QkCompactSearchField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = stringResource(R.string.instance_detail_search_placeholder),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = QkSpacing.lg, vertical = QkSpacing.xxs),
                trailing = {
                    QkIconButton(
                        icon = Icons.Filled.Close,
                        contentDescription = null,
                        onClick = {
                            if (searchQuery.isNotEmpty()) searchQuery = "" else searchOpen = false
                        },
                    )
                },
            )
        }

        if (state.loading) {
            Column(
                modifier = Modifier.padding(QkSpacing.lg),
                verticalArrangement = Arrangement.spacedBy(QkSpacing.md),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(QkSpacing.sm),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text(
                        text = stringResource(R.string.instance_detail_content_loading),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                SkeletonList(rows = 4, rowHeight = 64.dp)
            }
            return@Column
        }

        if (state.content.isEmpty()) {
            InstanceContentEmpty()
            return@Column
        }

        val q = searchQuery.trim()
        val filteredContent = if (q.isEmpty()) {
            state.content
        } else {
            state.content.filter { c ->
                c.name.contains(q, ignoreCase = true) ||
                    c.meta.contains(q, ignoreCase = true) ||
                    c.rel.contains(q, ignoreCase = true)
            }
        }

        if (filteredContent.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = QkSpacing.xl),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.instance_detail_search_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            return@Column
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = QkSpacing.lg, end = QkSpacing.lg, bottom = QkSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(QkSpacing.xs),
        ) {
            items(filteredContent, key = { it.rel }) { c ->
                QkCard(
                    modifier = Modifier.fillMaxWidth().animateItem(),
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    contentPadding = PaddingValues(horizontal = QkSpacing.md, vertical = QkSpacing.xs),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val project = c.resourceCenterSelection(state.contentKind)
                        Column(
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).clickable {
                                if (project == null) unidentified = true else onOpenProject(project)
                            },
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(
                                text = c.name,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (c.meta.isNotBlank()) {
                                Text(
                                    text = c.meta,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.outline,
                                )
                            }
                        }
                        if (c.updatable) {
                            QkButton(
                                text = stringResource(R.string.instance_detail_update),
                                onClick = { onApplyUpdate(c) },
                                tone = QkButtonTone.Text,
                                compact = true,
                            )
                        }
                        // 启用/禁用：禁用 = 重命名成 .disabled，这是 Minecraft 的惯例
                        Switch(
                            checked = c.enabled,
                            onCheckedChange = { onToggle(c, it) },
                        )
                        QkIconButton(
                            icon = Icons.Filled.Delete,
                            contentDescription = stringResource(R.string.instance_detail_uninstall),
                            onClick = { onUninstall(c) },
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
    }
}

// ── 占位 tab（明确标注，不假装能用）────────────────────────────────────

/**
 * 「文件」tab：**内嵌**文件浏览器。
 *
 * 旧实现这里只有一个「打开文件浏览器」按钮 —— 用户要进实例详情 →
 * 点按钮 → 才看到文件列表，多一跳。
 *
 * 而「看这个实例有哪些文件」是高频操作（查模组、看配置、找日志），
 * 所以直接把浏览器嵌进 tab 里。
 *
 * 复用同一个 [FileManagerPage]（它本来就是可复用的 composable），
 * 只是数据源换成实例的 [InstanceFileOps]。
 * 另外保留一个「用系统文件管理器打开」的次要入口 ——
 */
@Composable
private fun FilesTab(
    ops: FileOps,
    onOpenSystemFiles: () -> Unit,
    /** 共享游戏文件占用（非 null 时显示占用卡片）。 */
    usage: SharedUsageUi? = null,
    /** 点了投影文件 → 交给外层换页预览（null 时退回文本编辑器）。 */
    onOpenSchematic: ((String) -> Unit)? = null,
) {
    val ctx = LocalContext.current
    // 按 ops 归属缓存：同一组合位置原地切换实例（如崩溃报告跳转）时，
    // 不能把上一个实例的路径/列表状态继续用在新的 ops 上。
    var path by remember(ops) { mutableStateOf("") }
    var state by remember(ops) { mutableStateOf(FileManagerUiState(title = ctx.getString(ops.labelRes))) }
    // 点文件进编辑器（原来 onOpenFile 是空 lambda：点 jar / options.txt 毫无反应）
    val editor = rememberFileEditor(ops, ctx)
    if (FileEditorOverlay(editor)) return
    // `reload()` 是普通局部函数（不是 @Composable），拿不到 stringResource，
    // 所以先在 composable 作用域里取好 Context。

    fun reload() {
        state = state.copy(loading = true, error = null)
        ops.list(path) { r ->
            state = r.fold(
                onSuccess = { state.copy(entries = it, loading = false) },
                onFailure = {
                    state.copy(
                        loading = false,
                        error = ctx.getString(
                            R.string.instance_detail_read_failed,
                            friendlyError(ctx, it),
                        ),
                    )
                },
            )
        }
    }

    // path / ops 变化就重新拉（含首次与切换实例）
    LaunchedEffect(ops, path) { reload() }

    Column(modifier = Modifier.fillMaxSize()) {
        // ── 共享游戏文件占用 ──────────────────────────────────────────
        //
        // 为什么要在文件页顶部显示（旧 UI 注释里记过这个真机反馈）：
        // **游戏本体不在实例目录里** —— 刚建的实例目录只有一个 instance.json，
        // 用户打开「文件」看到空空如也，会以为「什么都没下」。
        // 这张卡把版本 / Java / 库 / 素材的占用摆出来。
        usage?.let { u ->
            QkCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = QkSpacing.lg, vertical = QkSpacing.xs),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Text(
                    text = stringResource(R.string.instance_detail_shared_files_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(QkSpacing.xs))
                if (u.mcVersion.isNotBlank()) {
                    UsageLine(stringResource(R.string.instance_detail_usage_game_version, u.mcVersion), u.versionBytes)
                }
                if (u.javaVersion > 0) {
                    UsageLine("Java ${u.javaVersion}", u.javaBytes)
                }
                UsageLine(stringResource(R.string.instance_detail_usage_libraries), u.librariesBytes)
                UsageLine(stringResource(R.string.instance_detail_usage_assets), u.assetsBytes)
                Spacer(Modifier.height(QkSpacing.xs))
                Text(
                    text = stringResource(R.string.instance_detail_shared_instances, u.instancesTotal),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.outline,
                )
            }
        }

        // 次要入口：批量操作走系统文件管理器更顺手
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = QkSpacing.lg, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.instance_detail_files_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline,
                modifier = Modifier.weight(1f),
            )
            QkButton(
                text = stringResource(R.string.instance_detail_system_file_manager),
                onClick = onOpenSystemFiles,
                tone = QkButtonTone.Text,
                compact = true,
            )
        }

        FileManagerPage(
            // ⚠️ 必须给 `weight(1f)` —— 否则它（内部的 LazyColumn）在
            // Column 里拿不到剩余高度，被上方的占用卡片 + 提示行挤成 0 高，
            // 表现就是「文件列表永远是空的」，但后端其实返回了数据
            //（实测：logcat 里 entries 有 mods / instance.json）。
            //
            // 与 `CreateServerDialog` 的 weight+scroll 是同一类坑：
            // Column 里的子项要「占满剩余空间」就得显式 weight。
            modifier = Modifier.weight(1f),
            state = state.copy(path = path),
            onOpenDir = { path = it },
            onOpenFile = { e ->
                if (onOpenSchematic != null && isSchematicFile(e.name)) {
                    onOpenSchematic(e.rel)
                } else if (!editor.open(e)) {
                    state = state.copy(error = ctx.getString(R.string.file_too_large, e.name, fmtBytes(e.size)))
                }
            },
            onBreadcrumb = { path = it },
            onGoUp = { path = path.substringBeforeLast('/', "") },
            onCreate = { name, isDir ->
                val rel = if (path.isBlank()) name else "$path/$name"
                ops.create(rel, isDir) { r ->
                    r.fold(
                        onSuccess = { reload() },
                        onFailure = { e ->
                            state = state.copy(
                                error = ctx.getString(
                                    R.string.instance_detail_file_op_failed,
                                    friendlyError(ctx, e),
                                ),
                            )
                        },
                    )
                }
            },
            onRename = { e, newName ->
                ops.rename(e.rel, newName) { r ->
                    r.fold(
                        onSuccess = { reload() },
                        onFailure = { err ->
                            state = state.copy(
                                error = ctx.getString(
                                    R.string.instance_detail_file_op_failed,
                                    friendlyError(ctx, err),
                                ),
                            )
                        },
                    )
                }
            },
            onDelete = { e ->
                ops.delete(e.rel) { r ->
                    r.fold(
                        onSuccess = { reload() },
                        onFailure = { err ->
                            state = state.copy(
                                error = ctx.getString(
                                    R.string.instance_detail_file_op_failed,
                                    friendlyError(ctx, err),
                                ),
                            )
                        },
                    )
                }
            },
            onRefresh = { reload() },
        )
    }
}

/**
 * 日志 tab。
 *
 * 与「控制台」的区别：控制台是**服务器**的实时输出，这里是**客户端游戏**的日志。
 * 客户端日志在游戏退出后才完整，所以是「读一次」而不是流式。
 */
@Composable
private fun LogsTab(
    state: InstanceDetailUiState,
    onLoadLog: () -> Unit,
    onExportLog: () -> Unit = {},
    onSaveLog: (() -> Unit)? = null,
    onUploadMclogs: ((String, (Result<String>) -> Unit) -> Unit)? = null,
    onOpenDiagnostics: (() -> Unit)? = null,
    /** 复制整份日志到剪贴板（求助时贴给别人的最快方式）。 */
    onCopyText: ((String) -> Unit)? = null,
    /** 清空当前显示的日志（只清列表，不删文件）。 */
    onClearLog: (() -> Unit)? = null,
) {
    // ⚠️ key 必须带 state.id：切到另一个实例时组合树可能不销毁（tab 没变），
    // Unit 会让日志/崩溃列表一直显示上一个实例的
    LaunchedEffect(state.id) { onLoadLog() }
    val listState = rememberLazyListState()
    val logScope = rememberCoroutineScope()
    LaunchedEffect(state.logs.size) {
        if (state.logs.isNotEmpty()) {
            listState.scrollToItem(state.logs.lastIndex)
        }
    }

    if (state.logs.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                QkEmpty(
                    text = stringResource(R.string.instance_detail_no_logs),
                    hint = stringResource(R.string.instance_detail_no_logs_desc),
                    actionText = stringResource(R.string.instance_detail_reload),
                    onAction = onLoadLog,
                )
                if (onOpenDiagnostics != null) {
                    Spacer(Modifier.height(QkSpacing.sm))
                    QkButton(
                        text = "环境诊断",
                        onClick = onOpenDiagnostics,
                        tone = QkButtonTone.Tonal,
                        compact = true,
                    )
                }
            }
        }
        return
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = QkSpacing.lg, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.instance_detail_log_lines, state.logs.size),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            if (onOpenDiagnostics != null) {
                QkButton(
                    text = "诊断",
                    onClick = onOpenDiagnostics,
                    tone = QkButtonTone.Text,
                    compact = true,
                )
            }
            if (onCopyText != null) {
                QkButton(
                    text = "复制",
                    onClick = {
                        val text = state.logs.joinToString("\n")
                        if (text.isNotEmpty()) {
                            onCopyText(text)
                            QkFeedback.show("已复制 ${state.logs.size} 行日志")
                        }
                    },
                    tone = QkButtonTone.Text,
                    compact = true,
                )
            }
            if (onClearLog != null) {
                QkButton(
                    text = "清空",
                    onClick = {
                        onClearLog()
                        QkFeedback.show("已清空显示（日志文件未删除，可点「重新读取」恢复）")
                    },
                    tone = QkButtonTone.Text,
                    compact = true,
                )
            }
            QkButton(
                text = "到底部",
                onClick = {
                    logScope.launch {
                        if (state.logs.isNotEmpty()) listState.animateScrollToItem(state.logs.lastIndex)
                    }
                },
                tone = QkButtonTone.Text,
                compact = true,
            )
            QkButton(
                text = stringResource(R.string.instance_detail_export_log),
                onClick = onExportLog,
                tone = QkButtonTone.Text,
                compact = true,
            )
            if (onUploadMclogs != null && state.logs.isNotEmpty()) {
                MclogsUploadButton { cb -> onUploadMclogs(state.logs.joinToString("\n"), cb) }
            }
            if (onSaveLog != null) {
                QkButton(
                    text = stringResource(R.string.instance_detail_save_log),
                    onClick = onSaveLog,
                    tone = QkButtonTone.Text,
                    compact = true,
                )
            }
            QkButton(
                text = stringResource(R.string.instance_detail_refresh),
                onClick = onLoadLog,
                tone = QkButtonTone.Text,
                compact = true,
            )
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = QkSpacing.sm, vertical = QkSpacing.xxs),
        ) {
            items(state.logs) { line ->
                // 日志按级别着色 —— 满屏同色时「哪行是错误」要靠肉眼找，很慢
                val color = when {
                    line.contains("ERROR", true) || line.contains("FATAL", true) ->
                        MaterialTheme.colorScheme.error
                    line.contains("WARN", true) -> MaterialTheme.colorScheme.tertiary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                Text(
                    text = line,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = FontFamily.Monospace,
                    ),
                    color = color,
                    modifier = Modifier.padding(vertical = 1.dp),
                )
            }
        }
    }
}

/**
 * 崩溃分析 tab。
 *
 * 对应旧界面的「崩溃」页：列出崩溃日志 → 点开分析 → 给出可能原因。
 *
 * 这个 tab 的价值很实际：游戏崩溃时用户看到的只是「闪退」，
 * 而崩溃日志能说明是**内存不足 / 模组冲突 / 渲染器问题** —— 差别很大。
 */
@Composable
private fun CrashTab(
    state: InstanceDetailUiState,
    onLoadCrashes: () -> Unit,
    onAnalyze: (String) -> Unit,
    /** 强制重算（绕过分析缓存）；不传就退回 [onAnalyze]。 */
    onReanalyze: ((String) -> Unit)? = null,
    onDeleteCrash: ((String) -> Unit)? = null,
    onOpenDiagnostics: (() -> Unit)? = null,
    /** 复制崩溃报告正文（拿去求助用）。 */
    onCopyCrashText: ((String) -> Unit)? = null,
    /** 查看崩溃报告原文（2026-10-21 补：getCrashReportContent 一直没 UI）。 */
    onViewRaw: (String, (Result<String>) -> Unit) -> Unit = { _, _ -> },
    /** 读实例日志（AI 崩溃分析需要「崩溃前发生了什么」的日志尾部）。 */
    onReadLog: ((Result<String>) -> Unit) -> Unit = { cb ->
        cb(Result.failure(IllegalStateException("日志读取未接入")))
    },
    onUploadMclogs: ((String, (Result<String>) -> Unit) -> Unit)? = null,
    qookixAccount: QookixAccount? = null,
) {
    LaunchedEffect(state.id) { onLoadCrashes() }

    // 分析结果弹层。结果由 state.crashDiagnosis / crashHint 承载。
    var dismissed by remember(state.crashHint, state.crashDiagnosis) { mutableStateOf(false) }
    val diag = state.crashDiagnosis
    if (diag != null && !dismissed) {
        CrashDiagnosisDialog(
            diagnosis = diag,
            onReanalyze = { (onReanalyze ?: onAnalyze)(diag.filename) },
            onOpenDiagnostics = onOpenDiagnostics,
            onCopyText = onCopyCrashText,
            onDismiss = { dismissed = true },
        )
    } else if (state.crashHint.isNotBlank() && !dismissed) {
        CrashReportDialog(
            title = stringResource(R.string.instance_detail_crash_analysis),
            body = state.crashHint,
            onDismiss = { dismissed = true },
            onCopy = onCopyCrashText?.let { cb -> { cb(state.crashHint) } },
        )
    }

    if (state.crashLogs.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = stringResource(R.string.instance_detail_no_crashes),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(QkSpacing.xs))
                Text(
                    text = stringResource(R.string.instance_detail_no_crashes_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(QkSpacing.md))
                Row(horizontalArrangement = Arrangement.spacedBy(QkSpacing.sm)) {
                    QkButton(
                        text = stringResource(R.string.instance_detail_recheck),
                        onClick = onLoadCrashes,
                        tone = QkButtonTone.Tonal,
                        compact = true,
                    )
                    if (onOpenDiagnostics != null) {
                        QkButton(
                            text = "环境诊断报告",
                            onClick = onOpenDiagnostics,
                            tone = QkButtonTone.Outlined,
                            compact = true,
                        )
                    }
                }
            }
        }
        return
    }

    // 查看原文对话框（2026-10-21 补）
    var rawFilename by remember { mutableStateOf<String?>(null) }
    var rawContent by remember { mutableStateOf<String?>(null) }
    val aiContext = androidx.compose.ui.platform.LocalContext.current
    val aiScope = rememberCoroutineScope()
    val qookixUser = qookixAccount?.user?.collectAsState()?.value
    var aiLoginOpen by remember { mutableStateOf(false) }
    var aiConsentFile by remember { mutableStateOf<String?>(null) }
    var aiTargetFile by remember { mutableStateOf<String?>(null) }
    var aiLoading by remember { mutableStateOf(false) }
    var aiError by remember { mutableStateOf<String?>(null) }
    var aiResult by remember { mutableStateOf<CrashAiAnalysis?>(null) }
    val aiMclogs = rememberMclogsUiState()

    fun startAiAnalyze(fname: String) {
        val acc = qookixAccount ?: return
        aiTargetFile = fname; aiLoading = true; aiError = null; aiResult = null; aiMclogs.reset()
        onViewRaw(fname) { r ->
            r.onSuccess { text ->
                aiMclogs.rawText = text
                // 先读日志尾部，再连同内存/模组数一起交给 AI ——
                // 崩溃报告只说「怎么死的」，日志尾部才说「死之前发生了什么」。
                onReadLog { logRes ->
                    val logTail = logRes.getOrNull()
                        ?.lineSequence()?.toList()?.takeLast(100)?.joinToString("\n")
                        .orEmpty()
                    val memMb = deviceMemoryMb(aiContext)
                    val modCount = state.content.count { it.rel.startsWith("mods/") }
                    aiScope.launch {
                        try {
                            val parts = state.subtitle.split(" · ")
                            val payload = buildCrashAiPayload(
                                parts.lastOrNull().orEmpty(),
                                parts.firstOrNull().orEmpty(),
                                text,
                                state.crashHint,
                                memMb,
                                modCount,
                                logTail,
                            )
                            aiResult = acc.analyzeCrashWithAi(payload)
                        } catch (e: Exception) {
                            aiError = qookixErrorText(aiContext, e)
                        } finally {
                            aiLoading = false
                        }
                    }
                }
            }
            r.onFailure {
                aiLoading = false
                aiError = it.message ?: "读取失败"
            }
        }
    }

    if (aiLoginOpen && qookixAccount != null) {
        QookixLoginDialog(qookixAccount) { aiLoginOpen = false }
    }
    aiConsentFile?.let { fname ->
        QkDialog(
            onDismissRequest = { aiConsentFile = null },
            title = { Text(stringResource(R.string.qookix_crash_ai_consent_title)) },
            text = { Text(stringResource(R.string.qookix_crash_ai_consent_body)) },
            confirmButton = {
                QkButton(
                    text = stringResource(R.string.dialog_confirm),
                    onClick = {
                        saveCrashAiConsent(aiContext)
                        aiConsentFile = null
                        startAiAnalyze(fname)
                    },
                    tone = QkButtonTone.Text,
                    compact = true,
                )
            },
            dismissButton = {
                QkButton(
                    text = stringResource(R.string.dialog_cancel),
                    onClick = { aiConsentFile = null },
                    tone = QkButtonTone.Text,
                    compact = true,
                )
            },
        )
    }
    aiTargetFile?.let { fname ->
        QookixCrashAiDialog(
            filename = fname,
            loading = aiLoading,
            error = aiError,
            analysis = aiResult,
            onFeedback = { helpful, reason, detail ->
                val hash = aiResult?.hash ?: return@QookixCrashAiDialog
                aiScope.launch {
                    runCatching { qookixAccount?.submitCrashAiFeedback(hash, helpful, reason, detail) }
                }
            },
            onDismiss = { aiTargetFile = null },
            onUploadMclogs = if (onUploadMclogs != null && aiMclogs.rawText.isNotBlank()) ({ aiMclogs.trigger(onUploadMclogs) }) else null,
            mclogsUploading = aiMclogs.uploading, mclogsUrl = aiMclogs.url, mclogsError = aiMclogs.error,
        )
    }
    rawFilename?.let { fname ->
        CrashReportDialog(
            title = fname,
            body = rawContent ?: stringResource(R.string.instance_detail_loading),
            onDismiss = { rawFilename = null; rawContent = null },
            onCopy = onCopyCrashText?.let { cb -> { cb(rawContent ?: "") } },
        )
    }

    var pendingDeleteCrash by remember { mutableStateOf<String?>(null) }
    pendingDeleteCrash?.let { fname ->
        ConfirmDialog(
            title = "删除崩溃报告",
            message = "确定删除 $fname？删除后无法恢复。",
            confirmText = "删除",
            danger = true,
            onDismiss = { pendingDeleteCrash = null },
            onConfirm = {
                pendingDeleteCrash = null
                onDeleteCrash?.invoke(fname)
            },
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = QkSpacing.lg, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "共 ${state.crashLogs.size} 份报告",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            if (onOpenDiagnostics != null) {
                QkButton(
                    text = "环境诊断",
                    onClick = onOpenDiagnostics,
                    tone = QkButtonTone.Text,
                    compact = true,
                )
            }
            QkButton(
                text = stringResource(R.string.instance_detail_refresh),
                onClick = onLoadCrashes,
                tone = QkButtonTone.Text,
                compact = true,
            )
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = QkSpacing.lg, vertical = QkSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(QkSpacing.sm),
        ) {
        // 报告名唯一，显式 key 避免列表刷新时按位置复用错位
        items(state.crashLogs, key = { it }) { name ->
            QkCard(
                modifier = Modifier.fillMaxWidth().animateItem(),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.errorContainer,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = name,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontFamily = FontFamily.Monospace,
                            ),
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = stringResource(R.string.instance_detail_analyze_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                    QkButton(
                        text = stringResource(R.string.instance_detail_analyze),
                        onClick = { onAnalyze(name) },
                        tone = QkButtonTone.Tonal,
                        compact = true,
                    )
                    if (qookixAccount != null) {
                        Spacer(Modifier.width(QkSpacing.xs))
                        QkButton(
                            text = stringResource(R.string.qookix_crash_ai_btn),
                            onClick = {
                                when {
                                    qookixUser == null -> aiLoginOpen = true
                                    !hasCrashAiConsent(aiContext) -> aiConsentFile = name
                                    else -> startAiAnalyze(name)
                                }
                            },
                            tone = QkButtonTone.Tonal,
                            compact = true,
                        )
                    }
                    Spacer(Modifier.width(QkSpacing.xs))
                    QkButton(
                        text = stringResource(R.string.instance_detail_view_raw),
                        onClick = {
                            rawFilename = name
                            rawContent = null
                            onViewRaw(name) { r ->
                                r.onSuccess { rawContent = it }
                                r.onFailure { rawContent = it.message ?: "读取失败" }
                            }
                        },
                        tone = QkButtonTone.Outlined,
                        compact = true,
                    )
                    if (onDeleteCrash != null) {
                        QkIconButton(
                            icon = Icons.Filled.DeleteOutline,
                            contentDescription = "删除崩溃报告",
                            onClick = { pendingDeleteCrash = name },
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
            }
        }
        }
    }
}

/** 崩溃分析结果弹层（内容较长，用可滚动的对话框）。 */
@Composable
private fun CrashReportDialog(
    title: String,
    body: String,
    onDismiss: () -> Unit,
    /** 复制正文（发给朋友/贴论坛求助用）。旧 UI 的 copyRaw。 */
    onCopy: (() -> Unit)? = null,
) {
    QkDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
                modifier = Modifier
                    .heightIn(max = 400.dp)
                    .verticalScroll(rememberScrollState()),
            )
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs)) {
                if (onCopy != null) {
                    QkButton(
                        text = stringResource(R.string.instance_detail_copy),
                        onClick = onCopy,
                        tone = QkButtonTone.Text,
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

/** 实例详情的 tab（7 个，对齐旧界面）。 */
/**
 * 游戏文件检查结果（只在**缺文件**时非 null）。
 *
 * 对应旧 UI `InstanceDetailView.vue` 的 `fileReport`：
 * 创建实例时的后台安装一旦失败（网络断流 / 进程被杀 / 磁盘满），
 * 实例会停在「只有 instance.json」的状态 ——
 * 界面看不出原因、也没有补救入口。
 *
 * 这个提示条把「缺什么」和「怎么补」摆到启动按钮下面。
 */
data class FileReportUi(
    val ok: Int = 0,
    val total: Int = 0,
    /** 缺的项，每项一句人话说明 + 是否可自动修复。 */
    val missing: List<MissingItemUi> = emptyList(),
    /** 后端给的建议。 */
    val advice: String = "",
) {
    /** 只要有「可修」的项就允许点补全（全是不可修时按钮禁用）。 */
    val canRepair: Boolean get() = missing.any { it.fixable }
}

/** 缺失项。`fixable=false` 表示补全也修不好（如加载器版本号为空，得换游戏版本）。 */
data class MissingItemUi(
    val kind: String = "",
    val detail: String = "",
    val fixable: Boolean = true,
)
enum class InstanceTab(@StringRes val labelRes: Int) {
    Content(R.string.instance_detail_tab_content),
    Saves(R.string.instance_detail_tab_saves),
    Keys(R.string.instance_detail_tab_keys),
    Settings(R.string.instance_detail_tab_settings), Version(R.string.instance_detail_tab_version),
    Files(R.string.instance_detail_tab_files),
    Logs(R.string.instance_detail_tab_logs),
    Crash(R.string.instance_detail_tab_crash),
}

/** 存档（世界）。 */
data class WorldUi(
    val name: String,
    val meta: String,
    val backups: List<String> = emptyList(),
)

/** 控制布局。 */
data class LayoutUi(
    val name: String,
    val meta: String = "",
    val current: Boolean = false,
)

/** 布局里的一个虚拟按键（按键穿透设置用，D2）。 */
data class ControlButtonUi(
    /** 在 mControlDataList 里的下标（写回时用它定位）。 */
    val index: Int,
    val name: String,
    /** 是否透传触摸（true = 不拦截，交给游戏）。 */
    val passThru: Boolean,
)

/** 已装内容项。 */
data class ContentUi(
    val rel: String,
    val name: String,
    val meta: String = "",
    val enabled: Boolean = true,
    val updatable: Boolean = false,
    /**
     * 内容来源：`modrinth` / `curseforge` / `manual`。
     *
     * ⚠️ 对应 Rust `InstalledContent.source`（models.rs:108），也正是
     * `apply_update` 需要的 `provider` 参数（commands.rs:1083）。
     * 缺了它就无法构造更新请求 —— 这是审计报的"apply_update 数据结构缺口"。
     */
    val provider: String = "",
    /** 项目 id（`apply_update` 的 `project_id`，commands.rs:1084）。 */
    val projectId: String = "",
    /** 当前已装版本 id，用于判断"有没有新版本"。 */
    val versionId: String = "",
    /**
     * 有更新时可升级到的目标版本 id（`apply_update` 的 `new_version_id`，commands.rs:1085）。
     * 由「检查更新」回填；为空表示暂无可用更新。
     */
    val latestVersionId: String = "",
)

/** 内容分类（带数量，用于 chip 标签）。 */
data class ContentKind(val id: String, @StringRes val labelRes: Int, val count: Int)

/**
 * 内容分类的固定四种（和旧 Vue 的 kind 取值一致）。
 *
 * count 在 list_content 返回后才知道 —— 这里先给 0，
 * 切分类时按实际条数更新（见 PageHost 的 onContentKindChange）。
 *
 * ⚠️ 「世界」是存档，不走 list_content 的 kind（它在存档 tab 里），
 * 所以这里只列三种真正的内容类型 + 「全部」。
 */
private val DEFAULT_CONTENT_KINDS: List<ContentKind> = listOf(
    ContentKind("mod", R.string.instance_detail_kind_mod, 0),
    ContentKind("resourcepack", R.string.instance_detail_kind_resourcepack, 0),
    ContentKind("shader", R.string.instance_detail_kind_shader, 0),
)

data class InstanceDetailUiState(
    val id: String = "",
    val name: String = "",
    val subtitle: String = "",
    val iconPath: String? = null,
    // ⚠️ 默认「内容」而不是「存档」—— 与旧 UI 一致（InstanceDetailView.vue:
    // `const tab = ref("content")`）。用户点进实例最常看的是「装了哪些模组」，
    // 而不是「有哪些存档」。
    val tab: InstanceTab = InstanceTab.Content,
    val loading: Boolean = false,
    /**
     * 已经加载过（至少进过一次）的页签。
     *
     * 切页签时只有**第一次**要显示骨架屏；已经读过数据的页签再切回来时保留旧列表静默刷新，
     * 否则每滑一次都会先闪一帧骨架（读目录是异步的，最少也要一帧）。
     */
    val loadedTabs: Set<InstanceTab> = emptySet(),
    val error: String? = null,
    // 各 tab 的数据
    val worlds: List<WorldUi> = emptyList(),
    val layouts: List<LayoutUi> = emptyList(),
    /** 当前布局的虚拟按键列表（按键穿透设置用，D2；空 = 没读或还没生成布局）。 */
    val controlButtons: List<ControlButtonUi> = emptyList(),
    val content: List<ContentUi> = emptyList(),
    /**
     * 内容分类（模组/资源包/光影/世界）。
     *
     * ⚠️ 2026-10-17 补（审计 H-2 的更深一层）：这个字段**从来没有被赋值过**，
     * 一直是 emptyList —— 也就是说分类 chips 从来没显示过。
     * 审计报告只发现了 onClick 是空 lambda，没发现整个列表是空的。
     *
     * 现在给固定四种分类（和旧 Vue 的 kind 取值一致），count 由 loadContent 后更新。
     */
    val contentKinds: List<ContentKind> = DEFAULT_CONTENT_KINDS,
    val contentKind: String = "mod",
    val logs: List<String> = emptyList(),
    /** 崩溃日志文件名列表（list_crash_logs 返回的是文件名，不是内容）。 */
    val crashLogs: List<String> = emptyList(),
    /** 崩溃分析结果（点「分析」后由外层写入）。 */
    val crashHint: String = "",
    val crashDiagnosis: CrashDiagnosisUi? = null,
)

/**
 * 共享游戏文件占用。
 *
 * 对应 Rust `shared_game_usage` 的返回（字段名已核对）：
 * mcVersion / versionBytes / javaVersion / javaBytes /
 * librariesBytes / assetsBytes / instancesTotal
 */
data class SharedUsageUi(
    val mcVersion: String = "",
    val versionBytes: Long = 0,
    val javaVersion: Int = 0,
    val javaBytes: Long = 0,
    val librariesBytes: Long = 0,
    val assetsBytes: Long = 0,
    val instancesTotal: Int = 0,
)

/** 一行「名字 + 大小」。 */
@Composable
private fun UsageLine(label: String, bytes: Long) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = fmtBytes(bytes),
            style = MaterialTheme.typography.bodySmall.copy(
                fontFamily = FontFamily.Monospace,
            ),
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}
























/**
 * 实例详情的**顶栏内容**（2026-10-17 新增）。
 *
 * 用户反馈：「点进实例之后，可以把实例名字、版本、加载器、启动游戏和扳手
 * 全放到最上面那个标题栏，把现在那个『实例详情』替换掉，底下空间也能大一点。」
 *
 * 原来页面内有**两套标题栏**：
 *   ① 外层 LauncherShell 的 TopAppBar（「实例详情」+ 返回箭头）
 *   ② 页面自绘的 Row（返回箭头 + 实例名 + 版本 + 启动/修复按钮）
 * 两套叠在一起既重复又浪费约 50dp 竖向空间。
 *
 * 现在把 ② 的内容整体搬进 ① 的 title 槽位，② 删掉。
 * 布局：`实例名 · 版本 · 加载器  [修复][启动]`
 */
@Composable
fun InstanceDetailToolbar(
    name: String,
    /** 版本 + 加载器（如「原版 26.3」「Fabric 0.20.0 1.21.8」）。 */
    subtitle: String,
    iconPath: String? = null,
    canLaunch: Boolean,
    repairing: Boolean,
    onLaunch: () -> Unit,
    onRepair: (() -> Unit)? = null,
    /** 打开换图标面板（D3）。 */
    onChangeIcon: (() -> Unit)? = null,
) {
    val compactHeight = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 500
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (compactHeight && name.isNotBlank()) {
            val displayName = name.substringBefore("（").substringBefore("(").trim().ifBlank { name }
            val heroAlpha = if (SharedHero.pending == null) 1f else 0f
            val barIconFile = iconPath?.takeIf { it.isNotBlank() }?.let { java.io.File(it) }?.takeIf { it.isFile }
            Surface(
                modifier = Modifier
                    .size(26.dp)
                    .graphicsLayer { alpha = heroAlpha }
                    .onGloballyPositioned {
                        val rect = it.unclippedBoundsInWindow()
                        SharedHero.reportDetailHero(rect, 6.dp)
                        if (SharedHero.pending != null) SharedHero.updateLanding(rect, 6.dp)
                    },
                shape = RoundedCornerShape(6.dp),
                color = if (barIconFile != null) androidx.compose.ui.graphics.Color.Transparent else MaterialTheme.colorScheme.primaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (barIconFile != null) {
                        coil3.compose.AsyncImage(
                            model = barIconFile,
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                        )
                    } else {
                        Text(
                            text = iconGlyph(displayName),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = displayName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        } else {
            Text(
                text = "实例",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
        }

        Spacer(Modifier.width(8.dp))

        // 「修复文件」常驻（不绑在「检查说不完整」上）：
        // check_instance_files 粒度太粗，会把「缺 10 个 jar」判成 can_launch=true。
        // 若只在它报缺时才显示入口，用户就没有任何恢复手段。
        if (onRepair != null) {
            if (repairing) {
                Box(modifier = Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                    )
                }
            } else {
                QkIconButton(
                    icon = Icons.Filled.Build,
                    contentDescription = stringResource(R.string.instance_detail_repair_game_files_cd),
                    onClick = onRepair,
                )
            }
        }

        // 换图标（D3）：`extract_game_icons` / `import_instance_image`
        // 一直零调用 —— 实例只能用首字母色块，没有真正的图标。
        if (onChangeIcon != null) {
            QkIconButton(
                icon = Icons.Filled.Image,
                contentDescription = stringResource(R.string.instance_detail_change_icon),
                onClick = onChangeIcon,
            )
        }

        QkButton(
            text = stringResource(R.string.instance_detail_launch),
            onClick = onLaunch,
            tone = QkButtonTone.Filled,
            icon = Icons.Filled.PlayArrow,
            enabled = canLaunch,
            compact = true,
        )
    }
}

/** 设备总内存（MB），给 AI 崩溃分析当上下文用。读不到返回 0。 */
private fun deviceMemoryMb(context: android.content.Context): Int {
    return try {
        val am = context.getSystemService(android.app.ActivityManager::class.java)
        val info = android.app.ActivityManager.MemoryInfo()
        am?.getMemoryInfo(info)
        (info.totalMem / 1048576L).toInt()
    } catch (_: Throwable) {
        0
    }
}
