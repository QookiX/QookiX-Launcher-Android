package com.zhayi.qookix.compose

import com.zhayi.qookix.compose.theme.QkSpacing
import com.zhayi.qookix.compose.ui.QkButton
import com.zhayi.qookix.compose.ui.QkButtonTone

import androidx.compose.ui.res.stringResource
import com.zhayi.qookix.R



import android.graphics.Bitmap
import org.json.JSONObject
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.runtime.withFrameNanos
import com.zhayi.qookix.compose.motion.QookiX
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.isActive
import androidx.compose.runtime.setValue
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import com.zhayi.qookix.compose.ui.QkDialog
import androidx.compose.material3.Text
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import com.zhayi.qookix.compose.bridge.*
import com.zhayi.qookix.compose.pages.AccountPanel
import com.zhayi.qookix.compose.pages.AccountUi
import com.zhayi.qookix.compose.pages.BrowsePage
import com.zhayi.qookix.compose.pages.BrowseType
import com.zhayi.qookix.compose.pages.BrowseRepo
import com.zhayi.qookix.compose.pages.BrowseUiState
import com.zhayi.qookix.compose.pages.CreateInstancePage
import com.zhayi.qookix.compose.pages.CreateRepo
import com.zhayi.qookix.compose.pages.ServerCreatePage
import com.zhayi.qookix.compose.pages.SchematicPreviewRoute
import com.zhayi.qookix.compose.pages.ServerCreateUiState
import com.zhayi.qookix.compose.pages.loadServerVersions
import com.zhayi.qookix.compose.pages.CreateUiState
import com.zhayi.qookix.compose.pages.settings.AppUpdateUiState
import com.zhayi.qookix.compose.pages.settings.loadContributors
import com.zhayi.qookix.compose.pages.DownloadsPage
import com.zhayi.qookix.compose.pages.DownloadsTab
import com.zhayi.qookix.compose.pages.DownloadsUiState
import com.zhayi.qookix.compose.pages.FileEditorOverlay
import com.zhayi.qookix.compose.pages.rememberFileEditor
import com.zhayi.qookix.compose.pages.FileManagerPage
import com.zhayi.qookix.compose.pages.FileManagerUiState
import com.zhayi.qookix.compose.pages.FileOps
import com.zhayi.qookix.compose.pages.fmtBytes
import com.zhayi.qookix.compose.pages.tooLargeToEdit
import com.zhayi.qookix.compose.pages.FrpNodeUi
import com.zhayi.qookix.compose.pages.FrpRoomUi
import com.zhayi.qookix.compose.pages.HomePage
import com.zhayi.qookix.compose.pages.HomeUiState
import com.zhayi.qookix.compose.pages.InstanceFileOps
import com.zhayi.qookix.compose.pages.InstanceDetailPage
import com.zhayi.qookix.compose.pages.InstanceDetailRepo
import com.zhayi.qookix.compose.pages.InstanceDetailToolbar
import com.zhayi.qookix.compose.pages.FileReportUi
import com.zhayi.qookix.compose.pages.MissingItemUi
import com.zhayi.qookix.compose.pages.InstanceDetailUiState
import com.zhayi.qookix.compose.pages.InstanceEntry
import com.zhayi.qookix.compose.pages.ControlButtonUi
import com.zhayi.qookix.compose.pages.SharedUsageUi
import com.zhayi.qookix.compose.pages.rememberInstanceSettings
import com.zhayi.qookix.compose.pages.InstanceTab
import com.zhayi.qookix.compose.pages.InstanceSection
import com.zhayi.qookix.compose.pages.ProjectUi
import com.zhayi.qookix.compose.pages.ContentSelection
import com.zhayi.qookix.compose.pages.ContentVersionUi
import com.zhayi.qookix.compose.pages.DependencyUi
import com.zhayi.qookix.compose.pages.ExportPlanUi
import com.zhayi.qookix.compose.pages.InstallTargetUi
import com.zhayi.qookix.compose.pages.InstallDialog
import com.zhayi.qookix.compose.pages.ServerUi
import com.zhayi.qookix.compose.pages.InstanceUi
import com.zhayi.qookix.compose.pages.InstancesRepo
import com.zhayi.qookix.compose.pages.FrpPage
import com.zhayi.qookix.compose.pages.FrpUiState
import com.zhayi.qookix.compose.pages.FrpTunnelUi
import com.zhayi.qookix.compose.pages.FrpLoginDialog
import com.zhayi.qookix.compose.pages.FrpLoginUiState
import com.zhayi.qookix.compose.pages.FrpLoginPhase
import com.zhayi.qookix.compose.pages.FrpTunnelLogDialog
import com.zhayi.qookix.compose.pages.FrpRoomsPage
import com.zhayi.qookix.compose.pages.InstancesPage
import com.zhayi.qookix.compose.pages.InstancesUiState
import com.zhayi.qookix.compose.pages.FrpRoomsUiState
import com.zhayi.qookix.compose.pages.MorePage
import com.zhayi.qookix.compose.pages.MsLoginFlow
import com.zhayi.qookix.compose.pages.PlaytimePage
import com.zhayi.qookix.compose.pages.PlaytimeRoute
import com.zhayi.qookix.compose.ui.QkFeedback
import com.zhayi.qookix.compose.pages.PlaytimeUiState
import com.zhayi.qookix.compose.pages.InstancePlaytimeUi
import com.zhayi.qookix.compose.pages.DailyPlaytimeUi
import com.zhayi.qookix.compose.pages.MultiplayerPage
import com.zhayi.qookix.compose.pages.MultiplayerRepo
import com.zhayi.qookix.compose.pages.MultiplayerUiState
import com.zhayi.qookix.compose.pages.QookixAccount
import com.zhayi.qookix.compose.pages.QookixAccountSettings
import com.zhayi.qookix.compose.pages.ContentFavorites
import com.zhayi.qookix.compose.pages.ServerDetailPage
import com.zhayi.qookix.compose.pages.ServerDetailRepo
import com.zhayi.qookix.compose.pages.ServerDetailRoute
import com.zhayi.qookix.compose.pages.ServerDetailUiState
import com.zhayi.qookix.compose.pages.ServerFileOps
import com.zhayi.qookix.compose.pages.CapeUi
import com.zhayi.qookix.compose.pages.Skin3dHost
import com.zhayi.qookix.compose.pages.SkinPage
import com.zhayi.qookix.compose.pages.SkinRepo
import com.zhayi.qookix.compose.pages.SkinUiState
import com.zhayi.qookix.compose.pages.NewsItemUi
import com.zhayi.qookix.compose.pages.NewsPage
import com.zhayi.qookix.compose.pages.NewsUiState
import com.zhayi.qookix.compose.pages.TaskUi
import com.zhayi.qookix.compose.pages.TasksRepo
import com.zhayi.qookix.compose.pages.loadNews
import com.zhayi.qookix.compose.pages.parseNews
import com.zhayi.qookix.compose.lansync.LanSyncRoute
import com.zhayi.qookix.compose.pages.settings.AboutPane
import com.zhayi.qookix.compose.pages.settings.AppearancePane
import com.zhayi.qookix.compose.pages.settings.ContentServicesPane
import com.zhayi.qookix.compose.pages.settings.DownloadPane
import com.zhayi.qookix.compose.pages.settings.GamePane
import com.zhayi.qookix.compose.pages.settings.GeneralPane
import com.zhayi.qookix.compose.pages.settings.InfoDialog
import com.zhayi.qookix.compose.pages.settings.MemoryInfoUi
import com.zhayi.qookix.compose.pages.settings.PluginUi
import com.zhayi.qookix.compose.pages.settings.PluginsPane
import com.zhayi.qookix.compose.pages.settings.PluginsUiState
import com.zhayi.qookix.compose.pages.settings.SettingsPage
import com.zhayi.qookix.compose.pages.settings.SettingsPatch
import com.zhayi.qookix.compose.pages.settings.SettingsPlaceholder
import com.zhayi.qookix.compose.pages.settings.SettingsRepo
import com.zhayi.qookix.compose.pages.settings.SettingsTab
import com.zhayi.qookix.compose.pages.settings.SettingsUiState
import com.zhayi.qookix.compose.pages.settings.StoragePane
import com.zhayi.qookix.compose.shell.NavDestination
import com.zhayi.qookix.compose.motion.NavTransitionKind
import com.zhayi.qookix.compose.motion.SharedHero
import com.zhayi.qookix.compose.motion.SharedHeroOverlay
import com.zhayi.qookix.compose.motion.qkPageLayer
import com.zhayi.qookix.compose.motion.rememberPageTransition
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned

/**
 * 冷启动的「渲染器健康检查」是否已跑过。
 *
 * 进程级（不是 remember）：横竖屏重建会把组合整个丢掉，
 * 用 remember 的话旋转一次就会再查一次、再弹一次提示。
 */
private var coldRendererCheckDone = false

/**
 * 页面路由：按当前导航目标渲染对应页面。
 *
 * 未迁移的页面显示明确的占位（避免误以为页面坏了），
 * 迁移进度一眼可见。
 */
@Composable
fun PageHost(
    dest: NavDestination,
    bridge: RustBridge,
    bridgeReady: Boolean,
    onNavigate: (NavDestination) -> Unit,
    transitionKind: NavTransitionKind = NavTransitionKind.TopLevel,
    activity: ComposeMainActivity? = null,
    /**
     * 设置页改了「外观」（深浅模式 / 主题色）时回调给根节点。
     *
     * ⚠️ 为什么需要这个：`QookiXTheme` 在 `LauncherRoot` 外层，
     * 而设置状态在这一层。不回传的话，用户改完要**重启应用**才生效 ——
     * 那不算"设置能用"。
     *
     * 参数：(themeMode, themeColor)
     */
    onAppearanceChanged: (String, String, Int, String) -> Unit = { _, _, _, _ -> },
    /**
     * 侧边栏宽度变更（dp）。2026-10-17 新增，用户可在外观页拖动调节。
     *
     * 用**独立回调**而不是塞进 onAppearanceChanged：那个已经 4 个参数了，
     * 再加一个要把 6 处调用点全改一遍，容易漏、也容易错位。
     */
    onSidebarWidthChanged: (Int) -> Unit = {},
    onBackgroundImageChanged: (String) -> Unit = {},
    /**
     * 3D 预览渲染方式（compose=省电 / webview=流畅）。
     * 由根节点从 `get_settings` 读出并一路传下来 —— 皮肤页要靠它决定
     * 是"把像素搬回 Compose"还是"让 WebView 直接显示"。
     */
    previewRenderMode: String = "compose",
    /**
     * 顶栏标题的覆盖值（null = 用 NavDestination 的默认标题）。
     *
     * ⚠️ 2026-10-17 加：文件浏览是「实例详情」下钻的一层，但它**不是**一个
     * NavDestination（只是本文件里的 fileBrowserTarget 状态）。
     * 结果进文件浏览后顶栏仍显示「实例详情」，用户以为没跳转成功。
     * 通过这个回调把真实标题报上去。
     */
    /**
     * 由 PageHost 注册一个「内部返回处理器」：返回 true 表示已消费。
     *
     * 用于文件浏览这类**不在 backStack 里**的下钻层 ——
     * 外层点顶栏返回时先问它，它说"我处理了"就不再做 nav 回退。
     */
    onBackHandlerChanged: ((() -> Boolean)?) -> Unit = {},
    onTitleChange: (String?) -> Unit = {},
    /**
     * 由 PageHost 向顶栏**注册一段自定义内容**（null = 清空）。
     *
     * ⚠️ 2026-10-17 加（用户要求「搜索条要跟『内容』标题平着」）：
     * 内容中心的搜索框 / 筛选 / 排序 / 紧凑切换状态都在 PageHost 内部，
     * 而 TopAppBar 在 ComposeMainActivity 外层 —— 必须靠这个回调把
     * 一段 @Composable 递上去，才能让它们出现在标题行里。
     */
    onRegisterToolbar: ((@Composable () -> Unit)?) -> Unit = {},
    /**
     * 当前选中的服务器 / 实例 id。
     *
     * ⚠️ 2026-10-17 从 PageHost 内部状态**提升到调用方**（ComposeMainActivity）。
     * 原因：LauncherShell 的 `if (size.useRail)` 把 content 放在**两个不同的
     * 组合位置**（横屏 Row 里 / 竖屏 Scaffold 里），旋转屏幕时整个 PageHost
     * 子树被销毁重建 —— 内部的 remember 全部清空，`selectedServerId` 变 null，
     * 于是走到 ServerDetail 分支的兜底 `LaunchedEffect { onNavigate(Multiplayer) }`，
     * 用户看到的就是「横屏看详情 → 转竖屏 → 自动退回列表」。
     *
     * `rememberSaveable` 也不够：它依赖稳定的组合位置，跨分支切换照样丢。
     * 提到 Activity 层（它不随屏幕形态重建）才是根治。
     */
    selectedServerId: String? = null,
    onSelectedServerIdChange: (String?) -> Unit = {},
    selectedInstanceId: String? = null,
    onSelectedInstanceIdChange: (String?) -> Unit = {},
    /**
     * 内容中心当前打开的内容详情（null = 只看列表）。
     *
     * 同 selectedInstanceId：NavDestination 是 enum 带不了参数，
     * 且横竖屏切换会重建 PageHost 子树，所以这个会话状态放在 Activity 层。
     */
    selectedContent: ContentSelection? = null,
    onSelectedContentChange: (ContentSelection?) -> Unit = {},
    /**
     * 正在预览的投影（实例 id + 实例内相对路径）。
     *
     * 与 [selectedContent] 同理：带参数、要跨横竖屏重建存活，所以放在 Activity 层。
     */
    schematicInstanceId: String? = null,
    schematicRelativePath: String? = null,
    /** 非空时预览这个绝对路径的文件（拾木附件缓存），优先于实例相对路径。 */
    schematicAbsolutePath: String? = null,
    /** 从文件页打开投影（切到预览页）。 */
    onOpenSchematic: (instanceId: String, relativePath: String) -> Unit = { _, _ -> },
    /** 直接预览任意路径的投影（拾木附件缓存），不经过实例。 */
    onOpenSchematicFile: (absolutePath: String) -> Unit = {},
    /** 退出预览（清掉上面两个参数）。 */
    onCloseSchematic: () -> Unit = {},
) {
    // i18n（2026-10-17）：错误消息在非 Composable 的 lambda 里拼，
    // `stringResource` 用不了，只能靠 Context。这里取一次全程复用。
    val context = androidx.compose.ui.platform.LocalContext.current
    val qookixAccount = remember(context) { QookixAccount(context) }
    val contentFavorites = remember(context) { ContentFavorites(context.applicationContext) }
    LaunchedEffect(qookixAccount) { qookixAccount.restore() }

    // 实例列表在首页与实例页共用 —— 提在这里加载一次，避免两个页面各拉一遍。
    //
    // ⚠️ 但「只加载一次」不够 —— 实例创建/删除后必须重新拉。
    //
    // 实测踩到（2026-10-13）：创建实例成功后导航回列表，列表仍显示「还没有实例」，
    // 用户以为失败 → 再创建一次 → **产生重复实例**（实测产生了 3 个）。
    //
    // 修法：加 `instancesReloadKey` 作为 LaunchedEffect 的 key。
    // 任何「改了实例集合」的操作只需 `instancesReloadKey++` 触发重载。
    //
    // 为什么用 key 而不是直接调 load：LaunchedEffect 首次也要跑（初始加载），
    // 复用同一机制能避免「初始加载」与「手动刷新」两套代码。
    //
    // ⚠️ 2026-10-25（A2 第一步）：列表**不再由这里持有** ——
    // 唯一份在 `CoreState`（StateFlow），这里只读；`instancesReloadKey`
    // 保留为「强制刷新」的触发器（语义 = CoreState.refresh()）。
    // 好处：Rust 侧写操作完成后推 `state://dirty`，全局自动重拉，
    // 不会再有「某个调用点忘了 ++」导致的幽灵 bug。
    val instances by CoreState.instances.collectAsState()
    // 写操作在飞的 key（A2）：用于防重复提交与卡片转圈
    val pendingWrites by CoreState.pending.collectAsState()
    // 实例页的写操作错误（不弹窗、不打断，但必须说出来）
    var instancesError by remember { mutableStateOf<String?>(null) }
    // 读列表失败的原因由 CoreState 统一记录（以前彻底静默 → 显示「还没有实例」）
    val instancesReadError by CoreState.instancesError.collectAsState()
    var instancesReloadKey by remember { mutableStateOf(0) }
    // 置顶实例 id 列表（2026-10-21 补：getPins/setPins 一直没 UI）
    var pinnedIds by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(bridgeReady, instancesReloadKey) {
        if (!bridgeReady) return@LaunchedEffect
        QookixApi(bridge).getPins { r ->
            r.onSuccess { arr ->
                pinnedIds = (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i)
                    o?.optString("id")?.takeIf { it.isNotBlank() }
                }
            }
        }
    }

    // 启动器自更新状态 —— 放在 PageHost 层（2026-10-18）。
    //
    // 原来在 SettingsRoute 内部：切设置 tab 就会清空，
    // 「检查出新版本 → 切 tab → 回来变回当前版本」。
    // 而且下载进度事件要在一个不会被切页销毁的地方监听。
    var appUpdateState by remember { mutableStateOf(AppUpdateUiState()) }

    // 下载进度：Rust `updater::PROGRESS_EVENT` 每 200ms 发一次
    // payload = {"downloaded": u64, "total": u64}
    //
    // ⚠️ 之前**完全没监听** —— 点「下载」只看到一个转圈小圈，
    // 用户不知道下了多少，容易以为卡死（2026-10-18 修）。
    DisposableEffect(bridge) {
        val handler: (String) -> Unit = { payload ->
            runCatching {
                val o = org.json.JSONObject(payload)
                val done = o.optLong("downloaded", 0)
                val total = o.optLong("total", 0)
                appUpdateState = appUpdateState.copy(
                    downloadedBytes = done,
                    totalBytes = total,
                    progress = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else -1f,
                )
            }
        }
        val sub = bridge.listen("app-update-progress", handler)
        onDispose { bridge.unlisten(sub) }
    }
    LaunchedEffect(bridgeReady, instancesReloadKey) {
        if (bridgeReady) {
            // attach 幂等：首次订阅 state://dirty，之后每次只是 refresh()
            CoreState.attach(context, bridge)
        }
    }

    // ── 实例分组（对应旧 UI InstancesView.vue:33-41 的 `sections`）─────────
    //
    // ⚠️ 2026-10-17 补（P2）：原来实例页的分节是**硬编码**的单节「全部」：
    //     listOf(InstanceSection(key = "all", name = "全部", items = instances))
    // 于是 `QookixApi.listInstanceGroups` 全工程零调用点，用户建了分组也看不到分节
    //（旧 UI 是「按组分节 + 未归组单列一节」，见 InstancesView.vue:35-40）。
    //
    // 数据需要两份，缺一不可：
    //   1. 分组本身（id / name）—— `list_instance_groups`
    //   2. 每个实例属于哪个组 —— `list_instances` 里每个对象的 `group` 字段
    //
    // 为什么第 2 份要在这里单独再取一次：展示模型 `InstanceUi` 由
    // `InstancesRepo.parse` 构造，而它**只取展示字段**（id/name/subtitle/icon_color），
    // 把 `group` 丢掉了。这里用「实例 id -> 分组 id」映射表把归属补回 `instances`，
    // 既不用改 InstancesRepo 的解析结果，也不影响首页等其它消费方。
    var groups by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    // 实例 id -> 分组 id：直接从 instances 派生（`InstancesRepo.parse` 已经保留 `group`）。
    // ⚠️ 2026-10-27：以前这里为了拿 `group` 字段**再发一次** `list_instances` ——
    // 冷启动等于把实例目录整个扫两遍（实例/模组多时明显）。现在是纯内存派生。
    val instanceGroupOf: Map<String, String> = remember(instances) {
        instances.mapNotNull { inst -> inst.groupId?.let { inst.id to it } }.toMap()
    }
    LaunchedEffect(bridgeReady, instancesReloadKey) {
        if (!bridgeReady) return@LaunchedEffect
        QookixApi(bridge).listInstanceGroups { r ->
            r.onSuccess { arr ->
                groups = (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    val id = o.optString("id")
                    if (id.isBlank()) null else id to o.optString("name").ifBlank { id }
                }
            }
            // 失败静默：拿不到分组就退化成单节「全部」，不影响实例列表本身可用
        }
    }

    /**
     * 实例页的分节。
     *
     * 规则对齐旧 UI `InstancesView.vue:35-40`：
     *   - 每个分组一节（**空分组也保留** —— 否则刚建好的组看不见，
     *     用户会以为没建成功。旧实现的 `.filter((s) => s.items.length || s.group)`
     *     就是这个语义）
     *   - 未归组的实例收进末尾的「未分组」一节（旧实现 `__ungrouped__`）
     *   - 没有任何分组时退化成单节「全部」，与补接线之前的行为一致
     */
    val instanceSections: List<InstanceSection> = remember(instances, groups, instanceGroupOf) {
        if (instances.isEmpty()) {
            emptyList()
        } else {
            val decorated = instances.map { it.copy(groupId = instanceGroupOf[it.id]) }
            if (groups.isEmpty()) {
                listOf(InstanceSection(key = "all", name = context.getString(R.string.instances_section_all), items = decorated))
            } else {
                buildList {
                    groups.forEach { (gid, gname) ->
                        add(
                            InstanceSection(
                                key = gid,
                                name = gname,
                                items = decorated.filter { it.groupId == gid },
                            ),
                        )
                    }
                    val rest = decorated.filter { it.groupId == null }
                    if (rest.isNotEmpty()) {
                        add(InstanceSection(key = "__ungrouped__", name = context.getString(R.string.instances_section_ungrouped), items = rest))
                    }
                }
            }
        }
    }

    // 任务（下载/安装）状态：由 Rust 的事件流驱动，首页与下载页共用。
    // 用 remember 固定一个 repo 实例（它内部持有订阅，不能每次重组都重建）。
    val tasksRepo = remember(bridge) { TasksRepo(bridge, context) }
    // A2：任务状态也只有一个真相源（`TasksRepo.state`），页面只读。
    // 以前是 `var tasksState` + 单槽 onChange —— 第二个订阅者会把第一个顶掉。
    // 这里保留「当前 tab」这个纯 UI 选择叠加在快照上（不写回 repo）。
    val taskSnapshot by tasksRepo.state.collectAsState()
    var downloadsTab by remember { mutableStateOf(DownloadsTab.Active) }
    val tasksState = taskSnapshot.copy(tab = downloadsTab)

    // ── 实例详情页要能看到「正在下载」并取消 ────────────────────────────
    //
    // 原来详情页完全看不到下载进度、也没有取消入口，只能切到下载页去翻。
    //
    // 只记「本次查看的实例 id」，任务快照仍由外层传下去：
    //   1. `TasksRepo.state` 已经是多订阅安全的 StateFlow，详情页**可以**自己
    //      collect —— 但它每次进出都会重建组合，多一个订阅者就多一次重组；
    //   2. 外层那份 `tasksState` 本来就是全量快照（`DownloadsUiState.active`
    //      里已经带了每个任务的归属实例），够详情页用了。
    //
    LaunchedEffect(dest) {
        // 内容详情同理：离开这一页（不管走返回键还是底栏跳走）都要清掉选中项，
        // 否则下次进内容中心会直接停在详情页上。
        if (dest != NavDestination.ContentDetail) onSelectedContentChange(null)
    }

    // 当前正在查看的服务器（多人页点进去时设置）。
    // 之所以不用路由参数：NavDestination 是 enum，带不了参数；
    // 而这个「选中项」本质是会话状态，放在这里比给每个页面加参数更简单。
    // 当前正在查看的服务器 / 实例 —— 由调用方持有（见签名注释）。

    // 文件浏览器：非空表示「详情页下钻到文件浏览」这一层。
    // 用同一个状态服务实例与服务器两种场景 —— 它们的页面代码完全一样，
    // 只是底层的 FileOps 实现不同（见 FileOps.kt 的注释）。
    var fileBrowserTarget by remember(dest, selectedInstanceId, selectedServerId) { mutableStateOf<FileTarget?>(null) }
    var instanceProjectReturn by remember { mutableStateOf<Pair<String, String>?>(null) }

    // ── 渲染器健康检查（对应旧 UI 的 RendererHintDialog）────────────────
    //
    // 为什么需要：某些渲染器与 MC 版本不匹配时，游戏会**白屏卡住**
    //（1.8.9 + MobileGlues 实测），用户等几十秒被系统收掉 Activity，
    // 完全不知道发生了什么、也不知道该换哪个渲染器。
    //
    // 触发时机：游戏退出后查一次启动日志；后端在里面发现渲染器失败特征
    // **且**当前渲染器不是该版本推荐时，返回一条 issue，我们弹窗提示一键切换。
    var rendererIssue by remember { mutableStateOf<org.json.JSONObject?>(null) }
    // 已处理过的「实例:退出码」组合 —— 避免同一份日志反复弹
    val handledExits = remember { mutableSetOf<String>() }
    val hintPrefs = remember(context) {
        context.getSharedPreferences("qookix_renderer_hint_dismissed", android.content.Context.MODE_PRIVATE)
    }
    fun isRendererHintDismissed(o: org.json.JSONObject): Boolean {
        val id = o.optString("instance_id")
        val used = o.optString("used")
        if (id.isBlank() || used.isBlank()) return false
        return hintPrefs.getBoolean("$id:$used", false)
    }

    // ── 生命周期取消闸 ─────────────────────────────────────────────────
    // checkRendererHealth 走 Handler.postDelayed（游戏退出后延迟 0.6~2.2s 才触发），
    // 用户可能已经离开这个页面 —— 迟到回调再写 rendererIssue 会把状态
    // 写进一个已经不存在的页面。
    //
    // 为什么用 alive 布尔闸而不是 removeCallbacks：
    //   这里的多个循环共用 Main Looper，postDelayed 的句柄没有统一存下来，
    //   要精确 removeCallbacks 就得给每次调度都留 Handler+Runnable 引用，
    //   再在 onDispose 里逐个取消 —— 句柄管理复杂且容易漏。
    //   一个局部布尔闸最简单可靠：DisposableEffect 保证 onDispose 一定执行，
    //   回调醒来后读 alive 就知道自己该不该干活。
    var alive by remember { mutableStateOf(true) }
    DisposableEffect(Unit) { onDispose { alive = false } }

    fun checkRendererHealth(instanceId: String) {
        // 页面已销毁：别再发起请求
        if (!alive) return
        if (instanceId.isBlank()) return
        QookixApi(bridge).checkRendererHealth(instanceId) { r ->
            // 迟到回调：页面可能已经不在了，别写它的状态
            if (!alive) return@checkRendererHealth
            r.onSuccess { o ->
                // 后端返回 null 表示健康 —— 桥会把 JSON null 当成空对象，
                // 所以判断依据是 instance_id 是否为空
                if (o.optString("instance_id").isNotBlank() && !isRendererHintDismissed(o)) {
                    rendererIssue = o
                }
            }
            // 检查失败不打扰用户（旧 UI：`checkRendererHealth` 抛错时静默）
        }
    }

    // ── 按键布局导入：选完文件后的结果接收 ──────────────────────────────
    //
    // ⚠️ 2026-10-27 修（用户原话「按确定没有任何反应」）：原来固定轮询
    // `take_control_import` 40 次（1 次/秒）。用户在系统文件选择器里翻目录
    // 普遍超过 40 秒 —— 轮询结束后才选完文件，control-import.json 就永远
    // 没人读，界面毫无反应。现在宿主在 onActivityResult 写完盘后 tick +1，
    // 结果接收挪到了 InstanceDetailRoute（state 在那边）。

    // ── 冷启动静默检查一次渲染器（D9）──────────────────────────────────
    //
    // 触发时机：启动器起来后查一次「最近一次启动」的日志。之前出现过
    // 某次更新后渲染器配置悄悄失效、用户进游戏才白屏（等几十秒被系统收掉），
    // 完全不知道该换哪个渲染器。
    //
    // 每次进程只查一次（`coldRendererCheckDone` 是进程级的，不用 remember —
    // 否则横竖屏重建组合会再查一次、再弹一次），不阻塞首屏：
    // 失败完全静默，有问题才复用上面那个 rendererIssue 弹窗。
    LaunchedEffect(bridgeReady) {
        if (!bridgeReady || coldRendererCheckDone) return@LaunchedEffect
        coldRendererCheckDone = true
        QookixApi(bridge).checkRendererHealthLatest { r ->
            r.onSuccess { o ->
                if (o.optString("instance_id").isNotBlank() && rendererIssue == null && !isRendererHintDismissed(o)) {
                    rendererIssue = o
                }
            }
        }
    }

    /** 把当前实例的渲染器切成推荐值（弹窗的「切换」按钮）。 */
    fun applyRecommendedRenderer(issue: org.json.JSONObject) {
        val id = issue.optString("instance_id")
        val rec = issue.optString("recommended")
        if (id.isBlank() || rec.isBlank()) return
        // 命令名是 `update_instance`（不是 update_instance_settings），
        // 且 patch 里必须带 `id` —— patch 对象本身就是参数。
        val patch = org.json.JSONObject().put("id", id).put("renderer", rec)
        QookixApi(bridge).updateInstance(patch) { r ->
            r.fold(
                onSuccess = { rendererIssue = null },
                onFailure = { android.util.Log.w("QkRenderer", "切换渲染器失败", it) },
            )
        }
    }


    DisposableEffect(bridgeReady) {
        if (bridgeReady) {
            tasksRepo.start(
                onExit = { instanceId, code ->
                    // 游戏退出后查一次渲染器健康度（旧 UI 的行为：非正常退出延迟一点，
                    // 免得和崩溃弹窗叠在一起）
                    val key = "$instanceId:$code"
                    if (handledExits.add(key)) {
                        val delay = if (code != 0) 2200L else 600L
                        android.os.Handler(android.os.Looper.getMainLooper())
                            .postDelayed({ checkRendererHealth(instanceId) }, delay)
                    }
                },
            )
        }
        onDispose { tasksRepo.stop() }
    }

    // ── 页面切换转场 ────────────────────────────────────────────────────
    //
    // ⚠️ 这里**不能**用 `AnimatedContent` 包整个 `when`（踩过这个坑）。
    //
    // 实测（2026-10-13）：包上之后各页面的 `LaunchedEffect(bridgeReady)`
    // **不再执行** —— 内容页永远空白、新建实例页的版本清单永远加载不出来、
    // 创建按钮因为 version 为空而一直禁用。
    //
    // 原因：AnimatedContent 用自己的 targetState 管理子组合，页面内容被放进
    // 它的子 compose 作用域，effect 的启动/取消时机与外部 bridgeReady 脱钩
    // （动画期间还会有新旧两份内容并存）。
    //
    // 改法：保持 `when` 结构原样（各页 effect 正常跑），转场只做
    // **淡入 + 极轻的纵向位移**，**不做缩放**。
    //
    // ⚠️ 2026-10-27：缩放（0.98 → 1.0）彻底去掉了。原因见下面 `pageScale` 的注释 ——
    // 切页时 `snapTo(0f)` 那一帧必然带着 0.98 渲染出来，眼睛捕捉到的就是
    // 「先缩再放」，也就是用户说的抽搐。只要没有退出动画（旧内容瞬间消失），
    // 任何「进入时缩放」都会被看成抽搐；而退出动画又需要 AnimatedContent，
    // 就是这个函数开头写的那个坑。所以这里选择**单边不缩**。
    //
    // ⚠️ 2026-10-17 二次修：原来用 `animateFloatAsState` + `pageVisible` 的
    // false→true 往返驱动，实机表现为**切页时抽搐一下**。
    //
    // 抽搐有三个来源：
    //   1. `pageVisible=false` 会先渲染一帧"起点状态"，再开始动画 ——
    //      这一帧虽然 alpha=0 看不见，但 scale/translation 已经生效，
    //      页面内容瞬间缩一下再放大，眼睛能捕捉到。
    //   2. `goingDeeper` 用 `remember(dest)` 缓存，但它依赖的 `prevDest`
    //      是在 LaunchedEffect **末尾**才赋值 —— 于是第一次切换用的是
    //      "上一次的上一次"，方向会突然翻转（+28dp 跳 -28dp），画面横跳。
    //   3. 四个独立的 `animateXxxAsState` 各自有启动时机，
    //      首帧不保证同时起跑，会有几毫秒的错位。
    //
    // 改法：改用 `Animatable` 显式驱动 —— 一个协程里按固定顺序
    // `snapTo(起点)` → `animateTo(终点)`，四个值同步推进，不会错位；
    // 也不再需要 `pageVisible` 这个中间状态。
    //
    // 方向在 LaunchedEffect 里**当场算**（用上一次真正生效的 dest），
    // 不放进 `remember` 缓存 —— 避免"用了过期值"。
    // ── 页面转场 ────────────────────────────────────────────────────────
    //
    // 这段改过四轮，每轮都是同一个目标：**起点那一帧不能被看成「跳」**。
    //
    //   · 第 1 轮：全部从同一条 progress 派生 —— 缩放和位移在 snapTo(0) 那一帧
    //     瞬间生效，看起来像「抖一下」。
    //   · 第 2 轮：砍掉 scale 和位移，只留 alpha 0.88→1 —— 变化太小，等于没动画。
    //   · 第 3 轮：alpha 改成 0→1（起点不可见，几何起点也就藏住了），配 16dp
    //     上浮 + tween 240 —— 有了，但和 ZL2 比「没有重量」。
    //   · 第 4 轮（现在）：**alpha 与位移分开驱动**，各用各的曲线。
    //
    // 为什么要拆开：绑在一条 progress 上就只能选一条曲线 ——
    // 给 alpha 用弹性曲线会「瞬间到位」（回弹曲线 t=0.1 就冲到 1，已踩两次），
    // 给位移用无弹性曲线又「没有重量」。而 MD3 Expressive 的规则本来就是两条：
    //   透明度 → effects（dampingRatio = 1，无弹性、快速收敛）
    //   位移   → spatial（dampingRatio = 0.8，带弹性、会轻微过冲）
    //
    // 起点仍在**同一帧**生效：`remember(dest)` 让 visible 初值 false，
    // 这一帧 alpha=0、translationY=16dp —— 完全不可见，所以「起点偏下」
    // 看不出来（第 3 轮的结论：几何动画安全与否，取决于起点是否可见）。
    val pageTransition = rememberPageTransition(dest = dest, kind = transitionKind)

    remember(dest) {
        val t = (System.nanoTime() - SharedHero.launchedAtNanos) / 1_000_000
        if (SharedHero.launchedAtNanos > 0 && t in 0..2000) {
            android.util.Log.i("QkPerf", "PageHost 重组开始（切页后 ${t}ms）")
        }
        true
    }

    var contentOrigin by remember { mutableStateOf(Offset.Zero) }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { contentOrigin = it.localToWindow(Offset.Zero) },
    ) {
    com.zhayi.qookix.compose.motion.QkPageTransitionHost(
        dest = dest,
        kind = transitionKind,
        pageTransition = pageTransition,
        modifier = Modifier.fillMaxSize(),
    ) {
    when (dest) {
            NavDestination.Home -> HomeRoute(
                bridge = bridge,
                bridgeReady = bridgeReady,
                instances = instances,
                tasks = tasksState.active,
                runningInstanceId = tasksRepo.runningInstanceId,
                launchProgress = tasksRepo.launchProgress,
                onNavigate = onNavigate,
                onOpenInstance = { id ->
                    onSelectedInstanceIdChange(id)
                    onNavigate(NavDestination.InstanceDetail)
                },
                pinnedIds = pinnedIds,
            )

            // ⚠️ 内容详情与内容中心共用一个分支/一个组合位置：
            // BrowseRoute 内部的列表状态、滚动位置才能跨「进详情 → 返回」存活。
            NavDestination.Browse, NavDestination.ContentDetail -> BrowseRoute(
                bridge = bridge,
                ready = bridgeReady,
                favorites = contentFavorites,
                openUrl = activity?.let { a -> { url: String -> a.openExternalUrl(url) } },
                // 内容中心「没有可用实例」时的直达入口：跳到新建实例页。
                // 修的是新用户路径断点：原来只提示"需要一个 Fabric 实例"，无路可走。
                onRequestCreateInstance = { onNavigate(NavDestination.CreateInstance) },
        // 把搜索/筛选/排序/紧凑工具栏注册到顶栏（2026-10-17）
        onRegisterToolbar = onRegisterToolbar, onBackHandlerChanged = onBackHandlerChanged,
        activity = activity,
                // 点条目 → 内容详情（2026-10-27：独立页面，不再是弹窗）
                onOpenContent = { p, kind ->
                    onSelectedContentChange(ContentSelection(p, kind))
                    onNavigate(NavDestination.ContentDetail)
                },
                selection = selectedContent,
                onTitleChange = onTitleChange,
                tasks = tasksState,
                onCancelTask = { tasksRepo.cancel(it) },
                // 「投影」页签：安装后打开现有投影预览页，复用文件浏览那套入口。
                instances = instances,
                onOpenSchematic = onOpenSchematic,
                onOpenSchematicFile = onOpenSchematicFile,
            )

        NavDestination.CreateInstance -> CreateRoute(
            bridge = bridge,
            activity = activity,
            bridgeReady = bridgeReady,
            onBack = { onNavigate(NavDestination.Instances) },
            onCreated = {
                // ⚠️ 必须先刷新再导航 —— 否则回到列表页看到的还是旧数据，
                // 用户会以为创建失败（实测踩到：连续创建出 3 个重复实例）。
                instancesReloadKey++
                onNavigate(NavDestination.Instances)
            },
        )


        // 新建服务器 —— 独立页面（2026-10-18 从弹窗改过来）。
        NavDestination.ServerCreate -> ServerCreateRoute(
            bridge = bridge,
            onBack = { onNavigate(NavDestination.Multiplayer) },
            onCreated = { id ->
                onSelectedServerIdChange(id)
                onNavigate(NavDestination.ServerDetail)
            },
        )
        NavDestination.Multiplayer -> MultiplayerRoute(
            bridge = bridge,
            bridgeReady = bridgeReady,
            qookixAccount = qookixAccount,
            onOpenServer = { id ->
                onSelectedServerIdChange(id)
                onNavigate(NavDestination.ServerDetail)
            },
            onNavigate = onNavigate,
        )

        NavDestination.ServerDetail -> {
            val id = selectedServerId
            if (id.isNullOrBlank()) {
                // 直接落到这个页面（没有选中服务器）时退回多人页，
                // 否则会显示一个空壳界面让人困惑
                LaunchedEffect(Unit) { onNavigate(NavDestination.Multiplayer) }
            } else if (fileBrowserTarget == FileTarget.Server) {
                val fileTitle = stringResource(R.string.nav_file)
                DisposableEffect(fileTitle) {
                    onTitleChange(fileTitle)
                    onBackHandlerChanged({ fileBrowserTarget = null; true })
                    onDispose { onBackHandlerChanged(null); onTitleChange(null) }
                }
                FileBrowserRoute(
                    bridge = bridge,
                    bridgeReady = bridgeReady,
                    ops = remember(id) { ServerFileOps(QookixApi(bridge), id) },
                    onBack = { fileBrowserTarget = null },
                )
            } else {
                ServerDetailRoute(
                    bridge = bridge,
                    bridgeReady = bridgeReady,
                    serverId = id,
                    onBack = { onNavigate(NavDestination.Multiplayer) },
                    onOpenFiles = { fileBrowserTarget = FileTarget.Server },
                    // 房间码 / 插件目录路径都要能一键复制 ——
                    // 房间码本来就是发给朋友的，不能复制就得手抄
                    onCopyText = { text -> activity?.copyToClipboard("QookiX", text) },
                    onRegisterToolbar = onRegisterToolbar,
                )
            }
        }

        NavDestination.InstanceDetail -> {
            val id = selectedInstanceId
            if (id.isNullOrBlank()) {
                LaunchedEffect(Unit) { onNavigate(NavDestination.Instances) }
            } else if (fileBrowserTarget == FileTarget.Instance) {
                // 进文件浏览时把标题改掉（否则顶栏还显示「实例详情」）
                val fileTitle = stringResource(R.string.nav_file)
                // 注册「内部返回」（顶栏先问这里，避免跳过详情页），并成对注销：
                // 原来只有 set 没有 clear → 离开后顶栏返回键在别的页面静默失效（P1-7 通路③）
                DisposableEffect(fileTitle) {
                    onTitleChange(fileTitle)
                    onBackHandlerChanged({ fileBrowserTarget = null; true })
                    onDispose { onBackHandlerChanged(null); onTitleChange(null) }
                }
                FileBrowserRoute(
                    bridge = bridge,
                    bridgeReady = bridgeReady,
                    ops = remember(id) { InstanceFileOps(QookixApi(bridge), id) },
                    onBack = { fileBrowserTarget = null },
                    // 从独立文件浏览页点投影 → 直接换页（先退出文件浏览层）
                    onOpenSchematic = { rel ->
                        fileBrowserTarget = null
                        onOpenSchematic(id, rel)
                    },
                )
            } else {
                InstanceDetailRoute(
                    bridge = bridge,
                    bridgeReady = bridgeReady,
                    instanceId = id,
                    activity = activity,
                    qookixAccount = qookixAccount,
                    onBack = {
                        // 反向共享元素：详情 hero 飞回列表卡片图标。没有可用起点时静默跳过。
                        SharedHero.startReturn()
                        onNavigate(NavDestination.Instances)
                    },
                    onOpenFiles = { SharedHero.finish(); fileBrowserTarget = FileTarget.Instance },
                    initialContentKind = instanceProjectReturn?.takeIf { it.first == id }?.second ?: "mod",
                    onOpenContentProject = { selection ->
                        instanceProjectReturn = id to selection.kind
                        onSelectedContentChange(selection)
                        onNavigate(NavDestination.ContentDetail)
                    },
                    tasksRepo = tasksRepo,
                    // 任务列表快照（详情页据此显示「正在下载 + 取消」）
                    tasksState = tasksState,
                    // 把实例信息注册到顶栏（替换掉「实例详情」那个标题）
                    onRegisterToolbar = onRegisterToolbar,
                    // 换图标后要让实例列表重载（D3）
                    onInstanceChanged = { instancesReloadKey++ },
                    onOpenSchematic = onOpenSchematic,
                    onOpenLayoutMarket = { onNavigate(NavDestination.LayoutMarket) },
                )
            }
        }

        NavDestination.Settings -> SettingsRoute(
            bridge = bridge,
            bridgeReady = bridgeReady,
            openUrl = activity?.let { a -> { url: String -> a.openExternalUrl(url) } },
            activity = activity,
            onAppearanceChanged = onAppearanceChanged,
            onSidebarWidthChanged = onSidebarWidthChanged,
            onBackgroundImageChanged = onBackgroundImageChanged,
            updateState = appUpdateState,
            onUpdateStateChange = { appUpdateState = it },
        )

        NavDestination.Skins -> SkinRoute(bridge, bridgeReady, activity, previewRenderMode)

        NavDestination.News -> NewsRoute(
            bridge = bridge,
            ready = bridgeReady,
            openUrl = activity?.let { a -> { url: String -> a.openExternalUrl(url) } },
        )

        NavDestination.More -> MorePage(
            onOpenSkins = { onNavigate(NavDestination.Skins) },
            onOpenNews = { onNavigate(NavDestination.News) },
            onOpenSettings = { onNavigate(NavDestination.Settings) },
            onOpenPlaytime = { onNavigate(NavDestination.Playtime) },
        )

        NavDestination.Instances -> InstancesPage(
            state = InstancesUiState(sections = instanceSections),
            onCreate = { onNavigate(NavDestination.CreateInstance) },
            onOpen = { id ->
                onSelectedInstanceIdChange(id)
                onNavigate(NavDestination.InstanceDetail)
            },
            onLaunch = { id -> InstancesRepo.launch(context, bridge, id) { e -> instancesError = context.getString(R.string.launch_failed_msg, friendlyError(context, e)) } },
            taskFor = { id -> tasksRepo.activeTaskFor(id) },
            onDelete = { target ->
                // A2 写状态机：登记 key → 发请求 → 无论成败解除。
                // **不再本地摘列表**（那是乐观更新）：列表由 Rust 的
                // state://dirty → CoreState.refresh() 的结果决定。
                val key = CoreState.instanceKey(target.id)
                if (CoreState.beginWrite(key)) {
                    instancesError = null
                    QookixApi(bridge).deleteInstance(target.id) { r ->
                        CoreState.endWrite(key)
                        // 成功也要说一声：以前删完列表悄悄少一行，用户不确定删没删掉
                        r.onSuccess { QkFeedback.show(context.getString(R.string.instances_deleted)) }
                        r.onFailure { e ->
                            // 以前这里是静默的：用户以为删掉了，实际还在
                            instancesError = context.getString(
                                R.string.instances_delete_failed,
                                friendlyError(context, e),
                            )
                        }
                    }
                }
            },
            pendingIds = pendingWrites
                .filter { it.startsWith("instance:") }
                .map { it.removePrefix("instance:") }
                .toSet(),
            error = instancesError ?: instancesReadError,
            onRetry = { CoreState.refresh() },
            // 分组管理（2026-10-21 补：后端命令一直没 UI）
            onCreateGroup = { name ->
                QookixApi(bridge).createInstanceGroup(name, null) { r ->
                    r.onSuccess { instancesReloadKey++ }
                }
            },
            onRenameGroup = { id, newName ->
                QookixApi(bridge).renameInstanceGroup(id, newName, null) { r ->
                    r.onSuccess { instancesReloadKey++ }
                }
            },
            onDeleteGroup = { id ->
                QookixApi(bridge).deleteInstanceGroup(id) { r ->
                    r.onSuccess { instancesReloadKey++ }
                }
            },
            onMoveGroup = { fromIdx, toIdx ->
                // 交换两个真实分组的位置，重排后调 reorderInstanceGroups
                val currentOrder = groups.map { it.first }
                if (fromIdx in currentOrder.indices && toIdx in currentOrder.indices) {
                    val swapped = currentOrder.toMutableList()
                    val tmp = swapped[fromIdx]
                    swapped[fromIdx] = swapped[toIdx]
                    swapped[toIdx] = tmp
                    QookixApi(bridge).reorderInstanceGroups(swapped) { r ->
                        r.onSuccess { instancesReloadKey++ }
                    }
                }
            },
            pinnedIds = pinnedIds.toSet(),
            onTogglePin = { id ->
                val newPins = if (id in pinnedIds) pinnedIds.filterNot { it == id } else pinnedIds + id
                val arr = org.json.JSONArray()
                newPins.forEach { pid ->
                    arr.put(org.json.JSONObject()
                        .put("id", pid)
                        .put("type", "instance")
                        .put("target", "home")
                        .put("instance_id", pid))
                }
                QookixApi(bridge).setPins(arr) { r ->
                    r.onSuccess { pinnedIds = newPins }
                }
            },
        )

        NavDestination.Downloads -> DownloadsPage(
            // tasksState 已经叠了 downloadsTab（见声明处）
            state = tasksState,
            onTabChange = { downloadsTab = it },
            onCancel = { id -> tasksRepo.cancel(id) },
            onClearFinished = { tasksRepo.clearFinished() },
        )

        // ⚠️ FRP 隧道页（FrpView.vue 568 行）：登录面板、隧道列表、启停隧道。
        NavDestination.Frp -> FrpRoute(
            bridge = bridge,
            bridgeReady = bridgeReady,
            activity = activity,
            onBack = { onNavigate(NavDestination.Multiplayer) },
            onOpenRooms = { onNavigate(NavDestination.FrpRooms) },
        )

        NavDestination.FrpRooms -> FrpRoomsRoute(
            bridge = bridge,
            bridgeReady = bridgeReady,
            activity = activity,
            onOpenFrpPanel = { onNavigate(NavDestination.Frp) },
        )

        NavDestination.Playtime -> PlaytimeRoute(bridge, bridgeReady)

        NavDestination.QookixAccount -> QookixAccountSettings(
            account = qookixAccount,
            favorites = contentFavorites,
            bridge = bridge,
            onJoinInvite = { code ->
                activity?.getSystemService(android.content.ClipboardManager::class.java)
                    ?.setPrimaryClip(android.content.ClipData.newPlainText("room_code", code))
                QkFeedback.show("已复制房间号 $code，请在多人游戏中加入")
                onNavigate(NavDestination.Multiplayer)
            },
        )

        NavDestination.Account -> AccountRoute(
            bridge = bridge,
            bridgeReady = bridgeReady,
            activity = activity,
            // 「我的」页顶部显示进行中的任务（下载/安装/补全）
            tasks = tasksState.active,
            onCancelTask = { tasksRepo.cancel(it) },
            onNavigate = onNavigate,
        )

        NavDestination.LanSync -> LanSyncRoute(
            bridge = bridge,
            bridgeReady = bridgeReady,
            // 主入口在「我的」，返回也回那里（与 parentOf 保持一致）；
            // deep link 冷启动进来时「我的」是底栏 tab，不会迷路。
            onBack = { onNavigate(NavDestination.Account) },
        )

        NavDestination.SchematicPreview -> {
            val sid = schematicInstanceId
            val srel = schematicRelativePath
            val spath = schematicAbsolutePath
            val external = !spath.isNullOrBlank()
            if (!external && (sid.isNullOrBlank() || srel.isNullOrBlank())) {
                LaunchedEffect(Unit) { onNavigate(NavDestination.Instances) }
            } else {
                // 顶栏返回 / 系统返回都会 pop 掉这一页（不走 onBack），
                // 这里兜底清参数，避免残留到下一次打开。
                // 进预览页时就登记「下次进详情落在文件页」。
                //
                // ⚠️ 不能放到 onDispose 里：pop 回详情页时，Compose 先组合新分支
                // （InstanceDetailRoute 在那一刻 consume 凭据）再 dispose 旧分支 ——
                // 写在 dispose 里就晚了一拍，实测返回后会掉回「内容」页。
                if (!external) {
                    LaunchedEffect(sid) { InstanceEntry.openWithTab(sid!!, InstanceTab.Files) }
                }
                DisposableEffect(Unit) { onDispose { onCloseSchematic() } }
                SchematicPreviewRoute(
                    bridge = bridge,
                    bridgeReady = bridgeReady,
                    instanceId = sid.orEmpty(),
                    relativePath = srel.orEmpty(),
                    onCopyText = { text ->
                        activity?.copyToClipboard("QooKiX", text)
                            ?: QkFeedback.show("当前环境不支持复制")
                    },
                    absolutePath = spath,
                )
            }
        }

        NavDestination.LayoutMarket -> {
            selectedInstanceId?.let { id -> LaunchedEffect(id) { InstanceEntry.openWithTab(id, InstanceTab.Keys) } }
            com.zhayi.qookix.compose.pages.ControlLayoutMarketPage(qookixAccount, onRegisterToolbar, onBackHandlerChanged)
        }
        else -> PlaceholderPage(dest)
    }

    // 共享元素飞行层挪到了文件末尾（转场层**之外**），原因见那里的注释。

    // ── 渲染器建议弹窗（对应旧 UI 的 RendererHintDialog）────────────
    //
    // 文案照抄旧 UI 的要点：说清「当前用什么 → 推荐用什么」+ 为什么，
    // 并给两个明确按钮（切换 / 仍用当前）。
    rendererIssue?.let { issue ->
        val usedName = issue.optString("used_name").ifBlank { issue.optString("used") }
        val recName = issue.optString("recommended_name").ifBlank { issue.optString("recommended") }
        val mcVersion = issue.optString("mc_version")
        val reason = issue.optString("reason")
        QkDialog(
            onDismissRequest = { rendererIssue = null },
            title = { Text(stringResource(R.string.renderer_hint_title)) },
            text = {
                androidx.compose.foundation.layout.Column {
                    Text(
                        text = context.getString(R.string.renderer_hint_current, usedName, recName),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                    )
                    androidx.compose.foundation.layout.Spacer(
                        androidx.compose.ui.Modifier.height(8.dp),
                    )
                    if (reason.isNotBlank()) {
                        Text(reason, style = MaterialTheme.typography.bodySmall)
                        androidx.compose.foundation.layout.Spacer(
                            androidx.compose.ui.Modifier.height(8.dp),
                        )
                    }
                    Text(
                        text = stringResource(R.string.renderer_hint_body, mcVersion, usedName, recName),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = {
                QkButton(
                    text = stringResource(R.string.renderer_hint_switch, recName),
                    onClick = { applyRecommendedRenderer(issue) },
                    tone = QkButtonTone.Text,
                )
            },
            dismissButton = {
                QkButton(
                    text = stringResource(R.string.renderer_hint_keep),
                    onClick = {
                        val id = issue.optString("instance_id")
                        val used = issue.optString("used")
                        if (id.isNotBlank() && used.isNotBlank()) {
                            hintPrefs.edit().putBoolean("$id:$used", true).apply()
                        }
                        rendererIssue = null
                    },
                    tone = QkButtonTone.Text,
                )
            },
            )
            }
            }

            // ⚠️ 飞行浮层必须在**转场层之外**。
            //
            // 之前它挂在 `graphicsLayer(alpha = pageAlpha)` 那个 Box 里面，于是跟着页面
            // 一起 0 → 1 淡入 —— 用户看到的是「切页结束后才出现并开始飞」，
            // 反馈里的「速度太慢」就是这个。放到外面后它从第一帧就是满不透明，
            // 起飞和切页同时发生。
            androidx.compose.runtime.SideEffect { SharedHero.contentOrigin = contentOrigin }
            }
            }

/** 第三方组件与许可证声明（GPL 合规要求，不可省略）。 */
internal const val THIRD_PARTY_LICENSES = """QookiX Launcher Android 本体
  许可证：GPL-3.0
  完整文本：https://www.gnu.org/licenses/gpl-3.0.html

PojavLauncher（部分代码与运行库）
  许可证：LGPL-3.0
  说明：以独立动态库 libpojavexec.so 形式分发，未静态链接。

Terracotta（联机服务）
  许可证：AGPL-3.0
  说明：作为独立进程（:tunnel）运行，通过 localhost HTTP 交互，
        未与本项目链接，因此其 AGPL 条款不传染本项目。

LWJGL / GL4ES / Mesa / SDL
  许可证：MIT / BSD 系

AndroidX / Jetpack Compose
  许可证：Apache-2.0

Coil（图片加载）
  许可证：Apache-2.0

Lottie（动画）
  许可证：Apache-2.0

本项目不含 Minecraft 官方代码或资源。
"""

/** 文件浏览的目标场景。 */
enum class FileTarget { Instance, Server }

/**
 * 实例详情（7 个 tab）。
 *
 * 数据按 tab **懒加载**：只有切到某个 tab 才拉它的数据 ——
 * 一进页面就并发拉 7 份（内容/存档/按键/日志…）既慢又浪费，
 * 而且大部分用户只看其中一两个。
 */
@Composable
private fun InstanceDetailRoute(
    bridge: RustBridge,
    bridgeReady: Boolean,
    instanceId: String,
    /** 宿主 Activity：日志「另存为」与「导入文件」都要弹系统选择器。 */
    activity: ComposeMainActivity? = null,
    qookixAccount: QookixAccount? = null, onOpenLayoutMarket: () -> Unit = {},
    onBack: () -> Unit,
    onOpenFiles: () -> Unit,
    initialContentKind: String,
    onOpenContentProject: (ContentSelection) -> Unit,
    /** 任务仓库：判断该实例是否已有进行中的下载（防止重复开任务）。 */
    tasksRepo: TasksRepo,
    /**
     * 任务列表快照（由外层那份**同一个**事件订阅维护）。
     *
     * ⚠️ 之所以要把它传进来而不是在这里再 `start()` 一次 `TasksRepo`：
     * `TasksRepo.onChange` 是**单槽位**（`private var onChange`），
     * 第二个订阅者会把第一个顶掉；而且详情页每次进出都重建订阅，
     * 事件还会漏。共用外层那一份最省事也最不容易错。
     */
    tasksState: DownloadsUiState,
    /** 向顶栏注册实例信息（名字/版本/加载器/按钮）。 */
    onRegisterToolbar: ((@Composable () -> Unit)?) -> Unit = {},
    /**
     * 实例元数据变了（换图标等）—— 通知外层刷新实例列表。
     *
     * 列表数据由 PageHost 持有（`instancesReloadKey`），详情页改不到，
     * 只能靠这个回调触发一次重载，否则回到列表还是旧图标。
     */
    onInstanceChanged: () -> Unit = {},
    /** 文件页里点了投影文件（.litematic / .schem）→ 打开预览。 */
    onOpenSchematic: (instanceId: String, relativePath: String) -> Unit = { _, _ -> },
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val api = remember(bridge) { QookixApi(bridge) }
    val repo = remember(api) { InstanceDetailRepo(api, context) }

    var state by remember(instanceId) {
        // 崩溃弹窗的「查看日志 / 崩溃分析」走一次性凭据进来：初始 tab 直接落到
        // 目标页。consume 取走即清空，正常从侧栏进入不会带上一次的残留 tab。
        val entryTab = InstanceEntry.consume(instanceId)
        mutableStateOf(
            InstanceDetailUiState(
                id = instanceId,
                contentKind = initialContentKind,
                tab = entryTab ?: InstanceTab.Content,
            ),
        )
    }

    // ── 按键布局导入：选完文件后的结果接收 ──────────────────────────────
    //
    // ⚠️ 2026-10-27 修（用户原话「按确定没有任何反应」）：原来固定轮询
    // `take_control_import` 40 次（1 次/秒）。用户在系统文件选择器里翻目录
    // 普遍超过 40 秒 —— 轮询结束后才选完文件，control-import.json 就永远
    // 没人读，界面毫无反应。现在宿主在 onActivityResult 写完盘后 tick +1，
    // 这里 collect 到就立刻取走结果（onLayoutImport 里另有 10 秒短轮询兜底）。
    /** 按键布局列表的强制重载计数（导入完必须重载，否则列表看不出变化）。 */
    var keysReload by remember(instanceId) { mutableStateOf(0) }

    /**
     * 存档 tab 的强制重载计数（2026-10-29，外部审计 B22）。
     *
     * 和 [keysReload] 同一个坑：所有「备份/恢复/删备份」成功的回调都只写
     * `state = state.copy(tab = InstanceTab.Saves)` —— 用户本来就在存档 tab 时
     * `tab` 没变化，加载 effect 的 key 也不变，协程不会重启，列表就一直停在操作前。
     * 表现成「点了备份，列表里没有新备份」/「删了备份它还在」。
     */
    var savesReload by remember(instanceId) { mutableStateOf(0) }

    fun consumeControlImport(s: String?) {
        val o = runCatching { org.json.JSONObject(s ?: "") }.getOrNull() ?: return
        if (o.optBoolean("ok")) {
            // 成功：回到按键 tab 并**强制重载列表** ——
            // 只在 Keys tab 时切 tab 不改变 state.tab，LaunchedEffect 不会重启，
            // 列表就一直停在导入前（用户看到的就是「导入了但列表没变」）。
            state = state.copy(tab = InstanceTab.Keys)
            keysReload += 1
            android.widget.Toast.makeText(
                context,
                context.getString(R.string.control_import_done, o.optString("saved_as", "")),
                android.widget.Toast.LENGTH_SHORT,
            ).show()
        } else if (o.has("error")) {
            state = state.copy(
                error = o.optText("error") ?: context.getString(R.string.import_failed, ""),
            )
        }
    }

    LaunchedEffect(activity) {
        val act = activity ?: return@LaunchedEffect
        var last = act.controlImportTick.value
        act.controlImportTick.collect { tick ->
            if (tick != last) {
                last = tick
                api.takeControlImport { pr ->
                    pr.onSuccess { s -> consumeControlImport(s) }
                }
            }
        }
    }

    // 启动阶段文案（检查文件 / 补全 / 启动中）
    var launchStage by remember(instanceId) { mutableStateOf<String?>(null) }

    // 游戏文件检查报告（缺文件时非 null，显示提示条 + 补全按钮）
    var fileReport by remember(instanceId) { mutableStateOf<FileReportUi?>(null) }
    var repairing by remember(instanceId) { mutableStateOf(false) }
    // 识别未识别内容的任务状态（异步：结果靠 content::identified 事件推回）
    var identifying by remember(instanceId) { mutableStateOf(false) }
    // 导出整合包（体检结果 + 三项开关 + 进行中 + 提示）
    var exportPlan by remember(instanceId) { mutableStateOf<ExportPlanUi?>(null) }
    var exportPlanLoading by remember(instanceId) { mutableStateOf(false) }
    var exporting by remember(instanceId) { mutableStateOf(false) }
    var exportHint by remember(instanceId) { mutableStateOf<String?>(null) }

    // 切到实例设置 tab 时自动拉取导出体检结果（此前只在点「导出」按钮时才调，
    // 而按钮本身依赖 exportPlan != null 才可点击，导致导出按钮永远禁用）。
    LaunchedEffect(bridgeReady, instanceId, state.tab) {
        if (!bridgeReady || state.tab != InstanceTab.Settings || exportPlanLoading) return@LaunchedEffect
        exportPlanLoading = true
        api.planModpackExport(instanceId) { pr ->
            exportPlanLoading = false
            pr.onSuccess { o ->
                val bundled = o.optJSONArray("bundled")
                var count = 0
                var bytes = 0L
                if (bundled != null) {
                    for (i in 0 until bundled.length()) {
                        val b = bundled.optJSONObject(i) ?: continue
                        count += b.optInt("count", 1)
                        bytes += b.optLong("bytes", 0)
                    }
                }
                exportPlan = ExportPlanUi(
                    fileName = o.optString("file_name").ifBlank { o.optString("fileName") },
                    mcVersion = o.optString("mc_version").ifBlank { o.optString("mcVersion") },
                    loader = o.optString("loader"),
                    linked = o.optInt("linked", 0),
                    bundledCount = count,
                    bundledBytes = if (bytes > 0) bytes else o.optLong("bundledBytes", o.optLong("bundled_bytes", 0)),
                    hasSaves = o.optBoolean("hasSaves", o.optBoolean("has_saves", false)),
                    hasScreenshots = o.optBoolean("hasScreenshots", o.optBoolean("has_screenshots", false)),
                    hasConfig = o.optBoolean("hasConfig", o.optBoolean("has_config", false)),
                )
            }
        }
    }

    // ── 共享游戏文件占用（「文件」tab 顶部的卡片）────────────────────────
    //
    // ⚠️ 2026-10-17 补接线：`InstanceDetailPage` 早就声明了
    // `sharedUsage: SharedUsageUi? = null` 这个参数（它有默认值，所以**不传也能编译**），
    // 于是这个调用点一直没赋值 —— 参数恒为 null，卡片永远不渲染，
    // `QookixApi.sharedGameUsage` 也全工程零调用点。
    //
    // 为什么这张卡重要（旧 UI `InstanceDetailView.vue:88-104` 记过同一个真机反馈）：
    // **游戏本体不在实例目录里** —— 刚建的实例目录只有一个 instance.json，
    // 用户打开「文件」看到空空如也，会以为「什么都没下」。
    //
    // 数据源现成：Rust `shared_game_usage`（`src-tauri/src/instance_files.rs:427`）
    // → `QookixApi.sharedGameUsage`（`QookixApi.kt:832`），返回
    // mcVersion / versionBytes / javaVersion / javaBytes /
    // librariesBytes / assetsBytes / instancesTotal。
    var sharedUsage by remember(instanceId) { mutableStateOf<SharedUsageUi?>(null) }

    // ── 监听 `content::identified`（识别结果逐个文件推回来）────────────
    //
    // 旧 UI 的 ContentTab 就是这么做的：收到事件后**就地更新那一行**的
    // name/icon/authors。不监听的话「识别」按钮看起来完全没效果
    //（只能整页重刷，而识别是异步的，重刷往往还没出结果）。
    DisposableEffect(bridgeReady, instanceId) {
        if (!bridgeReady) {
            onDispose { }
        } else {
            val sub = bridge.listen("content::identified") { payload ->
                runCatching {
                    val o = org.json.JSONObject(payload)
                    // 只处理当前实例 + 当前分类的事件
                    if (o.optString("instanceId") != instanceId) return@runCatching
                    val filename = o.optString("filename")
                    val name = o.optString("name")
                    val icon = o.optString("icon")
                    val authors = o.optJSONArray("authors")?.let { arr ->
                        (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }
                    }.orEmpty()
                    // 就地更新那一行（避免整页重刷）
                    state = state.copy(
                        content = state.content.map { item ->
                            if (item.rel.endsWith(filename) || item.name == filename) {
                                item.copy(
                                    name = name.ifBlank { item.name },
                                    meta = if (authors.isNotEmpty()) authors.joinToString(", ") else item.meta,
                                )
                            } else item
                        },
                    )
                }.onFailure { android.util.Log.w("InstanceDetail", "解析 content::identified 失败", it) }
            }
            onDispose { bridge.unlisten(sub) }
        }
    }

    // 内容更新完成提示统一由 `onApplyUpdate` 的命令回调处理：
    // Rust 的 apply_update 是同步等待安装完成的，命令返回时事件也已发出；
    // 两边都处理会弹两次并重载两次，而全局事件本身又缺实例/分类过滤，容易串台。

    // 游戏运行时实时日志（A2）：后端后台跟随日志文件，新增行通过
    // `launch://log` 推送（payload：{instanceId, stream, line}）。
    // 不监听的话日志面板只有启动那一刻的快照，看不到游戏运行中的输出。
    DisposableEffect(bridgeReady, instanceId) {
        if (!bridgeReady) {
            onDispose { }
        } else {
            val sub = bridge.listen("launch://log") { payload ->
                runCatching {
                    val o = org.json.JSONObject(payload)
                    if (o.optString("instanceId") != instanceId) return@runCatching
                    val line = o.optString("line")
                    if (line.isNotEmpty()) {
                        // 只保留最近 2000 行，避免长跑游戏把内存吃光
                        state = state.copy(logs = (state.logs + line).takeLast(2000))
                    }
                }.onFailure { android.util.Log.w("InstanceDetail", "解析 launch://log 失败", it) }
            }
            onDispose { bridge.unlisten(sub) }
        }
    }
    var launchingWorld by remember(instanceId) { mutableStateOf<String?>(null) }

    // ── 实例设置 tab 的状态 ────────────────────────────────────────────
    // 单独管理而不是塞进 InstanceDetailUiState：
    // 它有「dirty（未保存）」与「saving」这类**编辑态**，
    // 与其它 tab 的「展示态」性质不同，混在一起容易互相干扰。
    // 值 / 载入 / 保存都收在 InstanceSettingsController 里（进 tab 时读真实配置）。
    val settingsCtl = rememberInstanceSettings(instanceId, state.tab, api, context)
    // ⚠️ 必须 key 到 instanceId（与上面三个一致）：否则在实例 A 打开重命名框、
    // 退出来进实例 B 时，B 会凭空弹出指向 A 的重命名框（状态串台）。
    var renameTarget by remember(instanceId) { mutableStateOf<String?>(null) }
    // 复制按键布局的目标（2026-10-17 修审计 H-3：原来和重命名共用一个状态）
    var duplicateTarget by remember(instanceId) { mutableStateOf<String?>(null) }
    // 布局操作（复制/删除）的错误提示
    // 换图标面板（D3）：游戏素材图标 + 本地图片导入
    var showIconPicker by remember(instanceId) { mutableStateOf(false) }
    var gameIcons by remember(instanceId) { mutableStateOf<List<org.json.JSONObject>>(emptyList()) }
    var gameIconsLoading by remember(instanceId) { mutableStateOf(false) }
    // ⚠️ 危险操作的二次确认（2026-10-17 加，真机/审查发现 5 处直接执行）。
    //
    // 原来这些操作点一下就执行、**没有任何确认**：
    //   - 删除皮肤（不可恢复）
    //   - 删除存档备份（备份是唯一回滚手段）
    //   - 删除控制布局（整套按键配置）
    //   - 卸载模组/资源包（文件直接删）
    //   - **恢复存档备份**（覆盖当前存档，进度直接丢失）
    //
    // 用一个通用的 pending 状态：存「标题 + 说明 + 确认按钮文字 + 真正要执行的动作」。
    var dangerConfirm by remember(instanceId) {
        mutableStateOf<DangerConfirm?>(null)
    }


    // 进页面检查一次游戏文件完整性：提示条要在用户点启动**之前**就告诉他
    // 「文件不完整」，不能只依赖启动流程里那次（崩了再回来才知道）。
    LaunchedEffect(bridgeReady, instanceId) {
        if (!bridgeReady) return@LaunchedEffect
        api.checkInstanceFiles(instanceId) { r ->
            fileReport = r.getOrNull()?.let { o ->
                if (o.optBoolean("can_launch", false)) {
                    null  // 后端说能启动就不显示提示条
                } else {
                    val arr = o.optJSONArray("missing")
                    FileReportUi(
                        ok = o.optInt("ok", 0),
                        total = o.optInt("total", 0),
                        advice = o.optString("advice"),
                        missing = (0 until (arr?.length() ?: 0)).mapNotNull { i ->
                            arr?.optJSONObject(i)?.let { m ->
                                MissingItemUi(
                                    kind = m.optString("kind"),
                                    detail = m.optString("detail"),
                                    // 默认 true：后端没给字段时按可修处理
                                    // （不给用户「不能修」的错误暗示）
                                    fixable = m.optBoolean("fixable", true),
                                )
                            }
                        },
                    )
                }
            }
        }
    }

    // 换图标面板（D3）：打开时才去拉游戏素材图标列表
    LaunchedEffect(showIconPicker, instanceId) {
        if (!showIconPicker) return@LaunchedEffect
        // 换实例后必须清旧图标，否则 B 读取失败时会显示 A 的图标并被误选到 B 上
        gameIcons = emptyList(); gameIconsLoading = true
        api.extractGameIcons(instanceId) { r ->
            gameIconsLoading = false
            r.onSuccess { arr ->
                gameIcons = (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i) }
            }
            r.onFailure { e -> QkFeedback.showError(context.getString(R.string.instance_detail_read_failed, e.message.orEmpty())) }
        }
    }

    // 基本信息：进页面就拉
    LaunchedEffect(bridgeReady, instanceId) {
        if (!bridgeReady) return@LaunchedEffect
        repo.loadInfo(instanceId) { r ->
            r.onSuccess { (name, sub, icon) -> state = state.copy(name = name, subtitle = sub, iconPath = icon) }
            // ⚠️ 2026-10-19 补：失败**必须**记录。
            // 原来这里是空的 —— `get_instance` 一旦失败（实例 JSON 损坏、
            // 命令异常等），`state.name` 就永远是空串；而顶栏「启动游戏」
            // 按钮是 `enabled = state.name.isNotBlank()`，于是按钮永久灰掉、
            // 点了没反应，界面上没有任何解释。
            r.onFailure { e ->
                android.util.Log.w(
                    "PageHost",
                    "读取实例基本信息失败（$instanceId）: ${e.message}",
                )
                state = state.copy(
                    error = context.getString(
                        R.string.load_failed,
                        friendlyError(context, e),
                    ),
                )
            }
        }
    }

    // 共享游戏文件占用：进页面就拉一次（数据要遍历 versions/runtimes/libraries/assets
    // 算目录大小，比较重，所以只在 instanceId 变化时拉，不跟着 tab 切换重复拉）。
    //
    // 失败静默降级（保持 null，少一张卡而已）—— 与旧 UI
    // `InstanceDetailView.vue:100-103` 的处理一致：统计失败不该影响文件页本身。
    LaunchedEffect(bridgeReady, instanceId) {
        if (!bridgeReady) return@LaunchedEffect
        sharedUsage = null
        api.sharedGameUsage(instanceId) { r ->
            sharedUsage = r.getOrNull()?.let { o ->
                SharedUsageUi(
                    mcVersion = o.optString("mcVersion"),
                    versionBytes = o.optLong("versionBytes", 0),
                    javaVersion = o.optInt("javaVersion", 0),
                    javaBytes = o.optLong("javaBytes", 0),
                    librariesBytes = o.optLong("librariesBytes", 0),
                    assetsBytes = o.optLong("assetsBytes", 0),
                    instancesTotal = o.optInt("instancesTotal", 0),
                )
            }
        }
    }

    // Only the Keys tab needs reloading when the native editor returns.
    val editorReturn = activity?.controlEditorReturnTick?.collectAsState()?.value ?: 0
    val keysEditorReturn = if (state.tab == InstanceTab.Keys) editorReturn else 0
    LaunchedEffect(bridgeReady, instanceId, state.tab, keysReload, savesReload, keysEditorReturn) {
        if (!bridgeReady) return@LaunchedEffect
        // 只有**第一次**进这个页签才显示骨架屏。已经读过数据的页签切回来时保留旧列表、
        // 静默刷新 —— 否则每滑一次都先闪一帧骨架（读目录是异步的，最快也要一帧）。
        val firstVisit = state.tab !in state.loadedTabs
        state = state.copy(
            loading = firstVisit,
            error = null,
            loadedTabs = state.loadedTabs + state.tab,
        )
        when (state.tab) {
            InstanceTab.Saves -> repo.loadWorlds(instanceId) { r ->
                state = r.fold(
                    onSuccess = { state.copy(worlds = it, loading = false) },
                    onFailure = { state.copy(loading = false, error = context.getString(R.string.saves_read_failed, friendlyError(context, it))) },
                )
            }
            InstanceTab.Keys -> repo.loadLayouts { r ->
                state = r.fold(
                    onSuccess = { state.copy(layouts = it, loading = false) },
                    onFailure = { state.copy(loading = false, error = context.getString(R.string.read_failed, friendlyError(context, it))) },
                )
            }
            InstanceTab.Content -> {
                // ⚠️ 2026-10-23 真机反馈「列表里有 3 个模组，页签却写 模组 0 / 材质包 0 / 光影 0」：
                // `contentKinds[].count` **从来没有任何写入点**（只有 DEFAULT_CONTENT_KINDS 里的 0），
                // 因为这里只加载了「当前」kind。改成：三类各查一次条数写回 chips，
                // 当前 kind 顺便把列表也填上（只多两次轻量查询，都是本地扫目录）。
                state.contentKinds.forEach { k ->
                    repo.loadContent(k.id, instanceId) { r ->
                        val isCurrent = state.tab == InstanceTab.Content && k.id == state.contentKind
                        r.getOrNull()?.let { list ->
                            state = state.copy(
                                contentKinds = state.contentKinds.map { kk ->
                                    if (kk.id == k.id) kk.copy(count = list.size) else kk
                                },
                            )
                            if (isCurrent) {
                                state = state.copy(content = list, loading = false)
                            }
                        }
                        val err = r.exceptionOrNull()
                        if (isCurrent && err != null) {
                            state = state.copy(
                                loading = false,
                                error = context.getString(R.string.read_failed, friendlyError(context, err)),
                            )
                        }
                    }
                }
            }
            else -> state = state.copy(loading = false)
        }
    }

    // 重命名对话框（按键布局）
    renameTarget?.let { target ->
        RenameDialog(
            target = target,
            onDismiss = { renameTarget = null },
            title = context.getString(R.string.layout_rename_title),
            label = context.getString(R.string.layout_rename_label),
            confirmText = context.getString(R.string.layout_rename_confirm),
            onConfirm = { newName ->
                renameTarget = null
                api.renameControlLayout(
                    target.removeSuffix(".json"),
                    newName.removeSuffix(".json"),
                ) { r ->
                    r.fold(
                        onSuccess = { state = state.copy(tab = InstanceTab.Keys); keysReload += 1 },
                        onFailure = { e -> state = state.copy(error = context.getString(R.string.layout_rename_failed, e.message ?: "")) },
                    )
                }
            },
        )
    }

    // 复制对话框（按键布局）—— 2026-10-17 修审计 H-3。
    //
    // 原来 `onLayoutDuplicate = { name -> renameTarget = name }`，
    // 点「复制」图标却弹出**重命名**对话框，确认后走 renameControlLayout ——
    // 用户的原始布局被改名，等于丢了一份；真正的
    // `duplicateControlLayout`（QookixApi:762）全工程零调用。
    duplicateTarget?.let { target ->
        RenameDialog(
            target = target,
            title = context.getString(R.string.layout_copy_title),
            label = context.getString(R.string.layout_new_name),
            confirmText = context.getString(R.string.common_copy),
            onDismiss = { duplicateTarget = null },
            onConfirm = { newName ->
                duplicateTarget = null
                api.duplicateControlLayout(
                    target.removeSuffix(".json"),
                    newName.removeSuffix(".json"),
                ) { r ->
                    r.fold(
                        onSuccess = {
                            // 触发按键 tab 重新加载，新布局出现在列表里
                            state = state.copy(tab = InstanceTab.Keys)
                            keysReload += 1
                        },
                        onFailure = { e ->
                            state = state.copy(error = context.getString(R.string.layout_copy_failed, friendlyError(context, e)))
                        },
                    )
                }
            },
        )
    }

    // ── 换图标面板（D3）───────────────────────────────────────────────
    //
    // `extract_game_icons`（从游戏素材抽图标）+ `import_instance_image`
    // （导入本地图片）两个后端能力一直零调用 —— 实例只有首字母色块。
    if (showIconPicker) {
        QkDialog(
            onDismissRequest = { showIconPicker = false },
            title = { androidx.compose.material3.Text(context.getString(R.string.instance_detail_change_icon)) },
            text = {
                androidx.compose.foundation.layout.Column {
                    if (gameIconsLoading) {
                        com.zhayi.qookix.compose.ui.QkShapeLoadingIndicator(
                            size = 20.dp,
                        )
                    } else if (gameIcons.isEmpty()) {
                        androidx.compose.material3.Text(
                            context.getString(R.string.instance_detail_icon_no_game_icons),
                            style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                        )
                    } else {
                        androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                            columns = androidx.compose.foundation.lazy.grid.GridCells.Adaptive(minSize = 64.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(220.dp),
                            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(QkSpacing.xs),
                            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(QkSpacing.xs),
                        ) {
                            items(gameIcons.size) { i ->
                                val ic = gameIcons[i]
                                QkButton(
                                    text = ic.optString("label").ifBlank { ic.optString("name") },
                                    onClick = {
                                        val p = ic.optString("path")
                                        if (p.isNotBlank()) {
                                            api.updateInstance(
                                                org.json.JSONObject().put("id", instanceId).put("icon", p)
                                            ) { r ->
                                                r.fold(
                                                    onSuccess = {
                                                        showIconPicker = false
                                                        state = state.copy(iconPath = p)
                                                        QkFeedback.show(context.getString(R.string.instance_detail_icon_set))
                                                        onInstanceChanged()
                                                    },
                                                    onFailure = { e ->
                                                        state = state.copy(error = context.getString(R.string.instance_detail_icon_set_failed, e.message ?: ""))
                                                    },
                                                )
                                            }
                                        }
                                    },
                                    tone = QkButtonTone.Text,
                                    compact = true,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                QkButton(
                    text = context.getString(R.string.instance_detail_icon_from_file),
                    onClick = {
                        // 从本地选一张图片导入
                        activity?.pickImage { path ->
                            if (path.isNullOrBlank()) return@pickImage
                            api.importInstanceImage(path) { r ->
                                r.fold(
                                    onSuccess = { dest ->
                                        api.updateInstance(
                                            org.json.JSONObject().put("id", instanceId).put("icon", dest)
                                        ) { ur ->
                                            ur.fold(
                                                onSuccess = {
                                                    showIconPicker = false
                                                    state = state.copy(iconPath = dest)
                                                    QkFeedback.show(context.getString(R.string.instance_detail_icon_set))
                                                    onInstanceChanged()
                                                },
                                                onFailure = { e ->
                                                    state = state.copy(error = context.getString(R.string.instance_detail_icon_set_failed, e.message ?: ""))
                                                },
                                            )
                                        }
                                    },
                                    onFailure = { e ->
                                        state = state.copy(error = context.getString(R.string.instance_detail_icon_set_failed, e.message ?: ""))
                                    },
                                )
                            }
                        }
                    },
                    tone = QkButtonTone.Text,
                )
            },
            dismissButton = {
                QkButton(
                    text = context.getString(R.string.instance_detail_cancel),
                    onClick = { showIconPicker = false },
                    tone = QkButtonTone.Text,
                )
            },
        )
    }

    // ── 「这个实例正在下什么」──────────────────────────────────────────
    //
    // ⚠️ 这里**刻意不按 id 匹配**（`tasksState.active.find { it.id == id }`）。
    // `TaskUi.id` 是 Rust 的 `taskId`（Long，全局自增），和实例 id 是两套
    // 完全不同的编号 —— 写成 `it.id == instanceId` 从类型上就编不过，
    // 而「按实例名匹配」也不行：`TaskUi.title` 只在事件里带 `instanceName`
    // 时才是实例名（见 TasksRepo.titleFor），创建实例的后台安装通常不带，
    // 那时 title 是空/来源，匹配必然落空。
    //
    // 所以走外层那个「当前查询实例」的槽位：先把 instanceId 交给外层，
    // 由 `tasksRepo.activeTaskFor(instanceId)`（按 Entry.instanceId 精确匹配）
    // 算出结果再传回来。用 remember(instanceId, tasksState) 而不是
    // LaunchedEffect，是因为后者要多等一帧才出结果（提示条会闪一下）。
    val instanceTask = remember(instanceId, tasksState) { tasksRepo.activeTaskFor(instanceId) }


    // 启动 / 修复文件 —— 顶栏和页面内共用同一份实现。
    //
    // ⚠️ 必须提取成变量：它们是两块 UI（顶栏按钮 + 页面内提示条的「补全文件」）
    // 共用的动作，复制两份容易改一处漏一处。
    val launchAction: () -> Unit = {
        repo.launch(
            instanceId = instanceId,
            onStage = { launchStage = it },
        ) { r ->
            launchStage = null
            r.onFailure { e ->
                // 把后端哨兵错误翻译成人话
                // （`INSTANCE_NOT_INSTALLED` 直接甩给用户等于没说）
                val raw = e.message.orEmpty()
                state = state.copy(
                    error = when {
                        raw.contains("INSTANCE_NOT_INSTALLED") -> context.getString(R.string.launch_not_installed)
                        raw.contains("NO_ACCOUNT") -> context.getString(R.string.no_account_hint)
                        else -> context.getString(R.string.launch_failed_msg, raw)
                    },
                )
            }
        }
    }

    val repairAction: () -> Unit = {
        // ⚠️ 防重入必须查 TasksRepo，不能只看局部 repairing：
        // 局部状态在离开页面后重置，能对同一实例再开一次任务，
        // 于是两条任务抢同一条带宽（实测速度掉到十几 KB/s）。
        if (!(repairing || tasksRepo.hasActiveTaskFor(instanceId))) {
            repairing = true
            api.repairInstanceFiles(instanceId) { r ->
                repairing = false
                r.fold(
                    onSuccess = {
                        api.checkInstanceFiles(instanceId) { cr ->
                            if (cr.getOrNull()?.optBoolean("can_launch", false) == true) {
                                fileReport = null
                            }
                        }
                    },
                    onFailure = { e ->
                        state = state.copy(error = context.getString(R.string.repair_failed, e.message))
                    },
                )
            }
        }
    }

    // ── 补全进度（2026-10-23）─────────────────────────────────────────
    // 横幅上原来只有一个转圈，用户看不出"到底在下什么、还要多久"。
    // 后端在补全时一直发 `install://progress`（阶段文案 + done/total），
    // 这里转成「阶段 + 百分比」，横幅据此画确定进度条。
    // 注意只在 `repairing` 时采纳：别的任务（导入、装插件）也发同一个事件。
    var repairStage by remember { mutableStateOf("") }
    var repairFraction by remember { mutableStateOf(-1f) }
    DisposableEffect(bridge) {
        val sub = bridge.listen("install://progress") { payload ->
            val info = runCatching {
                val o = org.json.JSONObject(payload)
                // 只采纳当前实例的「补全」任务（游戏本体 / Java 运行时下载），
                // 否则同页其他实例或同实例的插件/内容安装会把进度串过来。
                val eventInstance = o.optString("instanceId")
                val source = o.optString("source")
                if (eventInstance != instanceId || (source != "游戏本体" && source != "Java 运行时")) {
                    null
                } else {
                    Triple(o.optString("message"), o.optInt("done", 0), o.optInt("total", 0))
                }
            }.getOrNull()
            info?.let { (msg, done, total) ->
                if (repairing) {
                    repairStage = msg
                    repairFraction = if (total > 0) done.toFloat() / total else -1f
                }
            }
        }
        onDispose { bridge.unlisten(sub) }
    }

    // ── 把实例信息注册到顶栏（2026-10-17）────────────────────────────
    //
    // 用户反馈：「实例详情页左上角有个返回，还有实例名字和原版，
    // 左边**也有一个返回** —— 两套标题栏叠在一起不太好。可以把实例名、
    // 版本、加载器、启动游戏和扳手全放到最上面那个标题栏，
    // 把现在那个『实例详情』替换掉，这样底下空间也能大一点。」
    //
    // 改法：页面内那套自绘标题栏整块删掉，改由这里注册到
    // LauncherShell 的 TopAppBar.title 槽位 ——
    // 和内容中心搜索框用的是同一个机制。
    //
    // ⚠️ 必须放在 launchAction / repairAction **之后**：
    // Kotlin 局部变量不能前向引用（这里要捕获它们）。
    SideEffect {
        onRegisterToolbar {
            InstanceDetailToolbar(
                name = state.name,
                subtitle = state.subtitle,
                iconPath = state.iconPath,
                // ⚠️ 2026-10-19 修：原来这里是 `state.name.isNotBlank()` ——
                // 拿「实例名有没有加载出来」决定「能不能启动」，是错的。
                // `get_instance` 一旦失败（实例 JSON 损坏、IPC 抖动），
                // `state.name` 为空 → 启动按钮永久 `enabled=false`，
                // 用户看到的是「按钮点不动」，而不是「读取失败」。
                // 现在只避开「正在补全文件」这一个明确不该启动的时刻，
                // 其余情况都允许点 —— 真正的失败由 onClick 报出来。
                canLaunch = !repairing,
                repairing = repairing,
                onLaunch = launchAction,
                onRepair = repairAction,
                onChangeIcon = { showIconPicker = true },
            )
        }
    }
    DisposableEffect(Unit) { onDispose { onRegisterToolbar(null) } }

    LaunchedEffect(instanceId, state.error) {
        val message = state.error ?: return@LaunchedEffect
        QkFeedback.showError(message)
        state = state.copy(error = null)
    }
    LaunchedEffect(instanceId, settingsCtl.hint) {
        val message = settingsCtl.hint ?: return@LaunchedEffect
        QkFeedback.show(message)
        settingsCtl.hint = null
    }

    var showDiagnostics by remember { mutableStateOf(false) }
    var cloudSyncWorld by remember { mutableStateOf<String?>(null) }

    // 崩溃分析结果缓存：崩溃报告文件名 → 结论。
    //
    // 一次分析要读崩溃日志全文再跑 60 条规则，而用户会来回切 tab、反复点开
    // 同一份报告 —— 每次都重算纯属浪费。但报告内容可能变（补完模组又崩了），
    // 所以「重新分析」用 force=true 绕过缓存，失败时也顺手把旧结论失效掉。
    val crashAnalysisCache = remember(instanceId) {
        mutableMapOf<String, com.zhayi.qookix.compose.pages.CrashDiagnosisUi>()
    }

    fun analyzeCrash(file: String, force: Boolean) {
        if (!force) {
            crashAnalysisCache[file]?.let { cached ->
                state = state.copy(crashDiagnosis = cached, crashHint = cached.toPlainSummary())
                return
            }
        }
        api.analyzeCrashLog(instanceId, file) { r ->
            r.fold(
                onSuccess = { o ->
                    val diag = com.zhayi.qookix.compose.pages.parseCrashDiagnosis(file, o)
                    crashAnalysisCache[file] = diag
                    state = state.copy(crashDiagnosis = diag, crashHint = diag.toPlainSummary())
                },
                onFailure = { e ->
                    crashAnalysisCache.remove(file)
                    state = state.copy(
                        crashDiagnosis = null,
                        crashHint = context.getString(R.string.crash_analyze_failed, e.message),
                    )
                },
            )
        }
    }

    InstanceDetailPage(
        state = state,
        onTabChange = { state = state.copy(tab = it) },
        onBack = onBack,
        onLaunch = launchAction,
        onOpenFiles = onOpenFiles,
        qookixAccount = qookixAccount, versionApi = api, onOpenLayoutMarket = onOpenLayoutMarket,
        fileOps = remember(instanceId) { InstanceFileOps(api, instanceId) },
        // 「文件」tab 顶部的共享占用卡（见上方 sharedUsage 状态的注释）
        sharedUsage = sharedUsage,
        fileReport = fileReport,
        instanceTask = instanceTask,
        onCancelTask = instanceTask?.let { t -> { tasksRepo.cancel(t.id) } },
        repairing = repairing,
        repairStage = repairStage,
        repairFraction = repairFraction,
        onCopyCrashText = { text ->
            // 复制到剪贴板（写走 Rust 的 writeClipboardText 桥）
            QookixApi(bridge).writeClipboard(text) { _ -> }
        },
        onViewCrashRaw = { filename, onResult ->
            api.getCrashReportContent(instanceId, filename, onResult)
        },
        onReadLog = { cb -> api.readInstanceLog(instanceId, cb) },
        // 只清界面里已加载的行，磁盘上的 launch-*.log / latest.log 保持不动 ——
        // 崩溃分析还要读它们，而且桌面端「清空」也同样是清内存缓冲。
        onClearLog = { state = state.copy(logs = emptyList()) },
        // 文件页点了 .litematic / .schem → 换页到投影预览
        onOpenSchematicPreview = { rel -> onOpenSchematic(instanceId, rel) },
        onRepair = repairAction,
        onLaunchWorld = { world ->
            launchingWorld = world
            // quick-play：带着世界名启动。
            // ⚠️ launch_game 的签名是 (instance_id, world, server) —— **没有 accountUuid**，
            // 账号由后端 resolve_launch_account 自己定（见 commands.rs:196-197）。
            // 这里只负责把 world 传到位。
            repo.launch(
                instanceId = instanceId,
                world = world,
                onStage = { launchStage = it },
            ) { r ->
                launchingWorld = null
                launchStage = null
                r.onFailure { e ->
                    state = state.copy(error = context.getString(R.string.enter_world_failed, friendlyError(context, e)))
                }
            }
        },
        launchingWorld = launchingWorld,
        onBackup = { world ->
            api.createWorldBackup(instanceId, world) { r ->
                r.fold(
                    onSuccess = {
                        state = state.copy(tab = InstanceTab.Saves)
                        savesReload += 1
                        QkFeedback.show(context.getString(R.string.backup_created))
                    },
                    onFailure = { e -> state = state.copy(error = context.getString(R.string.backup_create_failed, e.message ?: "")) },
                )
            }
        },
        onRestore = { world, file ->
            // ⚠️ 恢复备份会覆盖当前存档、进度不可撤销 —— 必须二次确认。
            // world 由行内传下来（以前这里取 worlds.first()，多世界实例会恢复进错的世界）。
            dangerConfirm = DangerConfirm(
                title = context.getString(R.string.backup_restore_title),
                message = context.getString(R.string.backup_restore_msg, file),
                confirmText = context.getString(R.string.backup_restore_confirm),
                action = {
                    api.restoreWorldBackup(instanceId, world, file) { r ->
                        r.fold(
                            onSuccess = {
                                state = state.copy(tab = InstanceTab.Saves)
                                savesReload += 1
                                QkFeedback.show(context.getString(R.string.backup_restored))
                            },
                            onFailure = { e -> state = state.copy(error = context.getString(R.string.backup_restore_failed, e.message ?: "")) },
                        )
                    }
                },
            )
        },
        onDeleteBackup = { world, file ->
            dangerConfirm = DangerConfirm(
                title = context.getString(R.string.backup_delete_title),
                message = context.getString(R.string.backup_delete_msg),
                confirmText = context.getString(R.string.backup_delete_confirm),
                action = {
                    api.deleteWorldBackup(instanceId, world, file) { r ->
                        r.fold(
                            onSuccess = { state = state.copy(tab = InstanceTab.Saves); savesReload += 1 },
                            onFailure = { e -> state = state.copy(error = context.getString(R.string.backup_delete_failed, e.message ?: "")) },
                        )
                    }
                },
            )
        },
        onLayoutSelect = { name ->
            api.setCurrentControlLayout(name) { r ->
                r.fold(
                    onSuccess = { state = state.copy(tab = InstanceTab.Keys); keysReload += 1 },
                    onFailure = { e -> state = state.copy(error = context.getString(R.string.layout_select_failed, e.message ?: "")) },
                )
            }
        },
        onLayoutEdit = { name -> api.openControlLayoutEditor(name, preview = false, saveAs = null) },
        onLayoutRename = { name -> renameTarget = name },
        onLayoutDuplicate = { name -> duplicateTarget = name },
        onLayoutDelete = { name ->
            dangerConfirm = DangerConfirm(
                title = context.getString(R.string.layout_delete_title, name),
                message = context.getString(R.string.layout_delete_msg),
                confirmText = context.getString(R.string.layout_delete_confirm),
                action = {
                    api.deleteControlLayout(name) { r ->
                        r.fold(
                            onSuccess = { state = state.copy(tab = InstanceTab.Keys); keysReload += 1 },
                            onFailure = { e -> state = state.copy(error = context.getString(R.string.layout_delete_failed, e.message ?: "")) },
                        )
                    }
                },
            )
        },
        onLayoutImport = {
            // 导入控制布局。
            //
            // 命令名是 `pick_control_layout`（核对自 api.ts）。
            // 它**自己会回调宿主弹系统文件选择器**，所以这里不用先弹 ——
            // 我一开始想写成 `import_control_layout`，编译期才发现没这条命令。
            api.pickControlLayout { r ->
                r.onFailure { e ->
                    android.util.Log.w("PageHost", "导入布局失败: ${e.message}")
                }
            }
            // 选完文件后的结果接收：正常走上面的 collect（事件驱动），
            // 这里再兜一个 10 秒的短轮询，覆盖「结果先落盘、collect 还没挂上」的竞态。
            var importPolls = 0
            fun pollControlImport() {
                if (importPolls++ > 10) return
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                    api.takeControlImport { pr ->
                        pr.onSuccess { s -> consumeControlImport(s) }
                        pr.onFailure { pollControlImport() }
                    }
                }, 1000L)
            }
            pollControlImport()
        },
        // Native export opens the Android share chooser; returning from the bridge does not mean the user exported a file.
        onLayoutExport = { name ->
            api.exportControlLayout(name.removeSuffix(".json")) { r ->
                r.onFailure { e ->
                    state = state.copy(error = context.getString(R.string.layout_export_failed, e.message ?: ""))
                }
            }
        },
        // 按键穿透设置（D2）：`get_control_buttons` / `set_control_button_passthru`
        // 一直零调用 —— 按键挡住游戏画面时用户关不掉。
        onLoadControlButtons = {
            api.getControlButtons { r ->
                r.fold(
                    onSuccess = { arr ->
                        state = state.copy(
                            controlButtons = (0 until arr.length()).mapNotNull { i ->
                                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                                ControlButtonUi(
                                    index = o.optInt("index", i),
                                    name = o.optString("name"),
                                    passThru = o.optBoolean("passThru", false),
                                )
                            },
                        )
                    },
                    onFailure = { e ->
                        state = state.copy(error = context.getString(R.string.instance_detail_passthru_failed, e.message ?: ""))
                    },
                )
            }
        },
        onSetControlPassthru = { index, enabled ->
            api.setControlButtonPassthru(index, enabled) { r ->
                r.fold(
                    onSuccess = { arr ->
                        state = state.copy(
                            controlButtons = (0 until arr.length()).mapNotNull { i ->
                                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                                ControlButtonUi(
                                    index = o.optInt("index", i),
                                    name = o.optString("name"),
                                    passThru = o.optBoolean("passThru", false),
                                )
                            },
                        )
                    },
                    onFailure = { e ->
                        state = state.copy(error = context.getString(R.string.instance_detail_passthru_failed, e.message ?: ""))
                    },
                )
            }
        },
        // ⚠️ 2026-10-21 真机修：以前只调 API、不更新 state.content，
        // 开关 UI 靠 state.content[i].enabled 驱动 → 点了没反应，
        // 要切走再切回（重新 loadContent）才看到变化。
        // 现在乐观更新本地 state，失败时回滚并提示。
        onToggleContent = { c, enabled ->
            val prev = c.enabled
            val kindAtClick = state.contentKind
            state = state.copy(content = state.content.map { if (it.rel == c.rel) it.copy(enabled = enabled) else it })
            api.toggleContentEnabled(instanceId, kindAtClick, c.rel, enabled) { r ->
                r.onFailure { e ->
                    val message = context.getString(R.string.update_failed, e.message)
                    state = if (state.contentKind != kindAtClick || state.tab != InstanceTab.Content) {
                        state.copy(error = message)
                    } else {
                        state.copy(
                            content = state.content.map {
                                // 只回滚仍停留在本次乐观值的那一条，避免盖掉期间的其他变化
                                if (it.rel == c.rel && it.enabled == enabled) it.copy(enabled = prev) else it
                            },
                            error = message,
                        )
                    }
                }
            }
        },
        // 切换内容分类（2026-10-17 修审计 H-2）。
        //
        // 原来 FilterChip 的 onClick 是空 lambda，注释谎称「由外层处理」——
        // 但 ContentTab 形参里根本没有 onKindChange，外层也没传。
        // 现在补上，并且切分类后**重新加载该分类的内容**（否则只高亮不换数据）。
        onContentKindChange = { kind ->
            state = state.copy(contentKind = kind, content = emptyList(), loading = true)
            repo.loadContent(kind, instanceId) { r ->
                if (state.tab != InstanceTab.Content || state.contentKind != kind) return@loadContent
                state = r.fold(
                    onSuccess = { state.copy(content = it, loading = false) },
                    onFailure = { state.copy(loading = false, error = context.getString(R.string.load_failed, friendlyError(context, it))) },
                )
            }
        },
        onUninstallContent = { c ->
            dangerConfirm = DangerConfirm(
                title = context.getString(R.string.content_uninstall_title, c.name),
                message = context.getString(R.string.content_uninstall_msg),
                confirmText = context.getString(R.string.common_uninstall),
                // ⚠️ 2026-10-21 真机修：以前只调 API、不从 state.content 移除，
                // 列表不变 → 要切走再切回才看到删除生效。
                // 现在乐观移除该行，失败时重载整个分类兜底。
                action = {
                    val kindAtClick = state.contentKind
                    state = state.copy(content = state.content.filterNot { it.rel == c.rel })
                    api.uninstallContent(instanceId, kindAtClick, c.rel) { r ->
                        r.onFailure { e ->
                            val message = context.getString(R.string.update_failed, e.message)
                            if (state.contentKind != kindAtClick || state.tab != InstanceTab.Content) {
                                state = state.copy(error = message)
                            } else {
                                // 失败后从后端重载该分类，而不是拿旧列表快照整体覆盖：
                                // 卸载期间可能还有别的增删/重载，快照回滚会把这些操作一起抹掉。
                                repo.loadContent(kindAtClick, instanceId) { lr ->
                                    if (state.contentKind == kindAtClick && state.tab == InstanceTab.Content) {
                                        state = lr.fold(
                                            onSuccess = { state.copy(content = it, loading = false, error = message) },
                                            onFailure = { state.copy(loading = false, error = message) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                },
            )
        },
        //
        // ⚠️ 2026-10-17 修：以前这里是 `{ }` —— 把「检查更新」的结果**整个丢弃**了。
        // 后果有两层：
        //   1. `updatable` 永远保持 loadContent 时的初值，用户点了检查更新也看不到「更新」按钮；
        //   2. 即便有按钮，`applyUpdate` 需要的 `new_version_id` 根本无从获得 → 更新必然失败。
        //
        // 现在把结果按 filename 回填到对应行的 `latestVersionId`，同时把 `updatable` 置 true。
        onCheckUpdates = {
            api.checkUpdates(instanceId, state.contentKind) { r ->
                r.fold(
                    onSuccess = { arr ->
                        // 每条 update 形如：
                        // {filename, projectId, currentVersion, latestVersion, latestVersionId, projectTitle, kind, provider}
                        val byName = (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i) }
                            .associateBy { it.optString("filename") }
                        if (byName.isEmpty()) {
                            QkFeedback.show(context.getString(R.string.update_none))
                        } else {
                            val updated = state.content.map { c ->
                                val u = byName[c.rel]
                                if (u == null) c else c.copy(
                                    updatable = true,
                                    latestVersionId = u.optString("latestVersionId"),
                                    projectId = u.optString("projectId").ifBlank { c.projectId },
                                    provider = u.optString("provider").ifBlank { c.provider },
                                )
                            }
                            state = state.copy(
                                content = updated,
                            )
                            QkFeedback.show(context.getString(R.string.updates_found, byName.size))
                        }
                    },
                    onFailure = { e -> state = state.copy(error = context.getString(R.string.update_check_failed, e.message ?: "")) },
                )
            }
        },

        // ── 识别未识别的内容 ────────────────────────────────────────────
        //
        // 异步任务：`identify_content` 立刻返回，真正的识别结果通过
        // `content::identified` 事件**逐个文件**推回来（见 browse.rs）。
        // 所以这里要：① 起任务；② 监听事件并就地更新那一行。
        onIdentify = {
            if (identifying) return@InstanceDetailPage
            identifying = true
            api.identifyContent(instanceId, state.contentKind) { r ->
                identifying = false
                r.onFailure { e -> android.util.Log.d("InstanceDetail", "静默识别未完成: ${e.message}") }
            }
        },
        identifying = identifying,
        exportPlan = exportPlan,
        exportPlanLoading = exportPlanLoading,
        exporting = exporting,
        exportHint = exportHint,
        onExport = { cfg, saves, shots ->
            if (exporting) return@InstanceDetailPage
            exporting = true
            exportHint = null
            // 先体检（纯本地统计，不联网）—— 失败不挡导出，静默降级
            api.planModpackExport(instanceId) { pr ->
                pr.onSuccess { o ->
                    val bundled = o.optJSONArray("bundled")
                    var count = 0
                    var bytes = 0L
                    if (bundled != null) {
                        for (i in 0 until bundled.length()) {
                            val b = bundled.optJSONObject(i) ?: continue
                            count += b.optInt("count", 1)
                            bytes += b.optLong("bytes", 0)
                        }
                    }
                    exportPlan = ExportPlanUi(
                        fileName = o.optString("file_name").ifBlank { o.optString("fileName") },
                        mcVersion = o.optString("mc_version").ifBlank { o.optString("mcVersion") },
                        loader = o.optString("loader"),
                        linked = o.optInt("linked", 0),
                        bundledCount = count,
                        bundledBytes = if (bytes > 0) bytes else o.optLong("bundledBytes", o.optLong("bundled_bytes", 0)),
                        hasSaves = o.optBoolean("hasSaves", o.optBoolean("has_saves", false)),
                        hasScreenshots = o.optBoolean("hasScreenshots", o.optBoolean("has_screenshots", false)),
                        hasConfig = o.optBoolean("hasConfig", o.optBoolean("has_config", false)),
                    )
                }
                // 体检失败就带着空统计导出（不挡流程）
                // ⚠️ 2026-10-29（审计 B07）：Rust 的 ExportOptions 是
                // #[serde(rename_all = "camelCase")]，这里原来发 snake_case，
                // serde 静默忽略未知键 → 用户勾的存档/截图/配置全被丢掉。
                // Rust 侧同时加了 alias 兜底，这里改成正名。
                val options = org.json.JSONObject()
                    .put("includeSaves", saves)
                    .put("includeScreenshots", shots)
                    .put("includeConfig", cfg)
                api.exportModpack(instanceId, options) { er ->
                    exporting = false
                    er.fold(
                        onSuccess = { res ->
                            val name = res.optString("file_name").ifBlank { res.optString("fileName") }
                            val bytes = res.optLong("bytes", 0)
                            QkFeedback.show(context.getString(R.string.export_done, name, fmtBytes(bytes)))
                        },
                        onFailure = { e -> exportHint = context.getString(R.string.export_failed, e.message) },
                    )
                }
            }
        },
        // ⚠️ 2026-10-17 修：以前只传 `(instanceId, c.rel)` 两个参数，
        // 而 Rust 需要 6 个（commands.rs:1079-1086）→ 更新必然失败。
        // 现在把 kind / oldFilename / provider / projectId / newVersionId 都传过去。
        onOpenContentProject = onOpenContentProject,
        onApplyUpdate = { c ->
            val newId = c.latestVersionId
            val kindAtClick = state.contentKind
            if (newId.isBlank()) {
                QkFeedback.show(context.getString(R.string.update_none_for, c.name))
            } else {
                api.applyUpdate(
                    instanceId = instanceId,
                    kind = kindAtClick,
                    oldFilename = c.rel,
                    provider = c.provider,
                    projectId = c.projectId,
                    newVersionId = newId,
                ) { r ->
                    r.fold(
                        onSuccess = {
                            QkFeedback.show(context.getString(R.string.update_done_for, c.name))
                            // 更新期间用户可能切了分类：只刷新发起时那个分类，且仅当仍在当前分类才回写 UI。
                            repo.loadContent(kindAtClick, instanceId) { lr ->
                                if (state.contentKind == kindAtClick && state.tab == InstanceTab.Content) {
                                    state = lr.fold(
                                        onSuccess = { state.copy(content = it, loading = false) },
                                        onFailure = { state.copy(loading = false) },
                                    )
                                }
                            }
                        },
                        onFailure = { e -> state = state.copy(error = context.getString(R.string.update_failed, e.message)) },
                    )
                }
            }
        },
        onLoadLog = {
            api.readInstanceLog(instanceId) { r ->
                r.fold(
                    onSuccess = { text -> state = state.copy(logs = text.lines().takeLast(3000)) },
                    onFailure = { e -> state = state.copy(error = context.getString(R.string.instance_detail_log_load_failed, e.message ?: "")) },
                )
            }
        },
        onExportLog = { api.exportInstanceLogs(instanceId) { r -> r.onFailure { e -> state = state.copy(error = context.getString(R.string.update_failed, e.message)) } } },
        onUploadMclogs = { content, cb -> uploadMclogsWithFeedback(context, api, content, cb) },
        // D5a「另存为」：走系统「新建文档」选择器拿 content:// URI，再交给
        // Rust 的 save_text_file 写回（它内部对 content:// 走 ContentResolver）。
        // 与上面的「导出 zip」区别：那个走分享面板，这个直接落成 .txt 文件。
        onSaveLog = activity?.let { act ->
            {
                if (state.logs.isNotEmpty()) {
                    val content = state.logs.joinToString("\n")
                    val stamp = java.text.SimpleDateFormat(
                        "yyyyMMdd-HHmmss",
                        java.util.Locale.US,
                    ).format(java.util.Date())
                    act.createTextDocument("log-$stamp.txt") { uri ->
                        // 用户取消选择时 uri 为 null，静默收场
                        if (uri != null) {
                            api.saveTextFile(uri, content) { r ->
                                state = r.fold(
                                    onSuccess = {
                                        QkFeedback.show(context.getString(R.string.instance_detail_save_log_done))
                                        state
                                    },
                                    onFailure = { e ->
                                        state.copy(
                                            error = context.getString(
                                                R.string.instance_detail_save_log_failed,
                                                friendlyError(context, e),
                                            ),
                                        )
                                    },
                                )
                            }
                        }
                    }
                }
            }
        },
        // D4「导入文件」：把本地下载好的 jar/zip 复制进当前分类目录。
        // 后端按 kind 决定落到 mods / resourcepacks / shaderpacks。
        onImportContent = activity?.let { act ->
            {
                // 不限定 MIME：模组是 .jar、资源包是 .zip，各机型的 provider
                // 给的 MIME 五花八门，限定成 application/java-archive 会漏文件。
                act.pickFileByMime("*/*") { path ->
                    if (!path.isNullOrBlank()) {
                        val kind = state.contentKind
                        val fileName = path.substringAfterLast('/')
                        api.importLocalFile(instanceId, kind, path) { r ->
                            r.fold(
                                onSuccess = {
                                    QkFeedback.show(context.getString(R.string.instance_detail_import_file_done, fileName))
                                    repo.loadContent(kind, instanceId) { lr ->
                                        state = lr.fold(
                                            onSuccess = { state.copy(content = it, loading = false) },
                                            onFailure = { state.copy(loading = false) },
                                        )
                                    }
                                },
                                onFailure = { e ->
                                    state = state.copy(
                                        error = context.getString(
                                            R.string.instance_detail_import_file_failed,
                                            friendlyError(context, e),
                                        ),
                                    )
                                },
                            )
                        }
                    }
                }
            }
        },
        onLoadCrashes = {
            // 崩溃日志是「文件名列表」，不是内容 —— 内容要点了「分析」才拉。
            // ⚠️ list_crash_logs 返回的是**对象数组**（[{filename, ...}]），
            // 不是字符串数组 —— 之前用 optString(i) 读，拿到的是整个对象的
            // JSON 文本当文件名用，analyze 就报「非法的文件名」。
            api.listCrashLogs(instanceId) { r ->
                r.fold(
                    onSuccess = { arr ->
                        val names = (0 until arr.length()).mapNotNull { i ->
                            val o = arr.optJSONObject(i)
                            (o?.optString("filename").orEmpty().ifBlank { arr.optString(i) })
                                .takeIf { it.isNotBlank() }
                        }
                        state = state.copy(crashLogs = names)
                    },
                    onFailure = { e -> state = state.copy(error = context.getString(R.string.instance_detail_crash_list_failed, e.message ?: "")) },
                )
            }
        },
        settings = settingsCtl.value,
        onSettingsChange = settingsCtl::applyPatch,
        onSettingsSave = settingsCtl::save,
        settingsSaving = settingsCtl.saving,
        settingsHint = null,
        settingsError = settingsCtl.error,
        onDismissSettingsHint = { settingsCtl.hint = null; settingsCtl.error = null },
        // 2026-11-04（审计 UI-01/UI-02）：读失败禁用保存 + 给重试；离开前确认放弃改动
        settingsCanSave = settingsCtl.canSave,
        onSettingsRetry = settingsCtl::retry,
        onSettingsDiscard = {
            settingsCtl.discard()
            // 确认放弃修改后直接退出详情页；不再依赖 BackDispatcher 同步派发
            // （状态更新要等重组才禁用 BackHandler，同步派发会被同一个回调二次拦截）。
            onBack()
        },
        onAnalyzeCrash = { file -> analyzeCrash(file, force = false) },
        onReanalyzeCrash = { file -> analyzeCrash(file, force = true) },
        onDeleteCrash = { file ->
            api.deleteCrashLog(instanceId, file) { r ->
                r.fold(
                    onSuccess = {
                        QkFeedback.show("已删除 $file")
                        api.listCrashLogs(instanceId) { lr ->
                            lr.onSuccess { arr ->
                                val list = buildList {
                                    for (i in 0 until arr.length()) {
                                        val s = arr.optJSONObject(i)?.optString("filename")
                                            ?: arr.optString(i)
                                        if (s.isNotBlank()) add(s)
                                    }
                                }
                                state = state.copy(crashLogs = list)
                            }
                        }
                    },
                    onFailure = { e -> QkFeedback.show(e.message ?: "删除失败") },
                )
            }
        },
        onOpenDiagnostics = { showDiagnostics = true },
        onCloudSync = { w -> cloudSyncWorld = w },
    )

    if (showDiagnostics) {
        com.zhayi.qookix.compose.pages.DiagnosticsDialog(
            api = api,
            instanceId = instanceId,
            onCopyText = { text ->
                QookixApi(bridge).writeClipboard(text) { _ ->
                    QkFeedback.show("已复制到剪贴板")
                }
            },
            onDismiss = { showDiagnostics = false },
        )
    }

    cloudSyncWorld?.let { targetWorld ->
        val mcVersion = state.subtitle.split(" · ").firstOrNull().orEmpty()
        com.zhayi.qookix.compose.pages.CloudSyncDialog(
            api = api,
            bridge = bridge,
            instanceId = instanceId,
            instanceName = state.name.ifBlank { instanceId },
            world = targetWorld,
            gameVersion = mcVersion,
            onOpenUrl = { url -> activity?.openExternalUrl(url) },
            onCopyText = { text -> QookixApi(bridge).writeClipboard(text) { _ -> } },
            onRestored = { savesReload += 1 },
            onDismiss = { cloudSyncWorld = null },
        )
    }

    // 危险操作确认框。放在这里而不是各调用点内联，保证**所有**危险操作
    // 都走同一条确认路径，不会有漏网的。
    dangerConfirm?.let { dc ->
        com.zhayi.qookix.compose.pages.settings.ConfirmDialog(
            title = dc.title,
            message = dc.message,
            confirmText = dc.confirmText,
            danger = true,
            onDismiss = { dangerConfirm = null },
            onConfirm = {
                dangerConfirm = null
                dc.action()
            },
        )
    }
}

/** 内容中心每页条数。与 `BrowseRepo.search` 里的 pageSize 必须一致。 */
internal const val BROWSE_PAGE_SIZE = 20

/**
 * 应用版本号。
 *
 * 从 APK 的 PackageInfo 读 —— 与 `tauri.conf.json` 的 version 一致
 * （构建时由 tauri 写进 versionName）。
 */
internal fun currentAppVersion(ctx: android.content.Context): String = runCatching {
    ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: ctx.getString(R.string.unknown)
}.getOrDefault(ctx.getString(R.string.unknown))





























































































/**
 * 危险操作的待确认项。
 *
 * 用法：[PageHost] 里把「真正要执行的动作」存进 lambda，先弹确认框，
 * 用户点确认后才 `action()`。这样**执行路径不会绕过确认** ——
 * 比在每个调用点各写一遍 if/else 安全。
 */
data class DangerConfirm(
    val title: String,
    val message: String,
    val confirmText: String = "",
    val action: () -> Unit,
)

































@Composable
private fun ServerCreateRoute(
    bridge: RustBridge,
    onBack: () -> Unit,
    onCreated: (String) -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val api = remember(bridge) { QookixApi(bridge) }
    val routeScope = rememberCoroutineScope()
    var state by remember(api) { mutableStateOf(ServerCreateUiState()) }
    val request = state.versionsRequest

    LaunchedEffect(api, request) {
        loadServerVersions(api, request.core) { result ->
            if (routeScope.isActive) {
                state = state.finishVersions(request, result) { error ->
                    context.getString(R.string.server_version_load_failed, error.message)
                }
            }
        }
    }

    ServerCreatePage(
        state = state,
        onNameChange = { if (!state.creating) state = state.copy(name = it) },
        onCoreChange = { if (!state.creating && it != state.core) state = state.reloadVersions(it) },
        onVersionChange = {
            if (!state.creating && request == state.versionsRequest && it in state.versions) {
                state = state.copy(version = it)
            }
        },
        onRetryVersions = { if (state.versionsError != null) state = state.reloadVersions() },
        onBack = onBack,
        onCreate = create@{
            if (!state.canCreate) return@create
            state = state.copy(creating = true, createError = null)
            api.createHostedServer(state.name.trim(), state.core, state.version) { result ->
                if (routeScope.isActive) {
                    val id = (result.getOrNull()?.opt("id") as? String)?.takeIf { it.isNotBlank() }
                    if (id != null) {
                        onCreated(id)
                    } else {
                        state = state.copy(
                            creating = false,
                            createError = result.exceptionOrNull()?.message
                                ?: context.getString(R.string.error_bad_response),
                        )
                    }
                }
            }
        },
    )
}
