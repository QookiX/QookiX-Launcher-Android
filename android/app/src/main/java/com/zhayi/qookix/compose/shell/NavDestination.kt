package com.zhayi.qookix.compose.shell

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Newspaper
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Newspaper
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Timeline
import androidx.compose.material.icons.outlined.Settings
import androidx.annotation.StringRes
import androidx.compose.ui.graphics.vector.ImageVector
import com.zhayi.qookix.R

/**
 * 底部导航的入口。
 *
 * 当前手机底栏固定为 5 项（符合 MD3 3~5 项规范）：
 * `Home / Instances / Browse / Multiplayer / Account`（见下方 [bottomBar]）。
 * 「下载」与「更多」仍保留路由，从「我的」或悬浮胶囊进入。
 */
enum class NavDestination(
    val route: String,
    /**
     * ⚠️ 兼容保留：**旧的硬编码中文标签**。
     *
     * i18n 迁移后新代码应使用 [labelRes] + `stringResource(...)`。
     * 这个字段仍保留是因为 `PageHost` / `ComposeMainActivity` 等
     * 非 Composable 上下文暂时还在读它；等那些位置全部迁移完再删。
     */
    /** 真正的标签资源（i18n）。 */
    @StringRes val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
) {
    Home(
        route = "home",
        labelRes = R.string.nav_home,
        selectedIcon = Icons.Filled.Home,
        unselectedIcon = Icons.Outlined.Home,
    ),
    Instances(
        route = "instances",
        labelRes = R.string.nav_instances,
        selectedIcon = Icons.Filled.GridView,
        unselectedIcon = Icons.Outlined.GridView,
    ),
    Browse(
        route = "browse",
        labelRes = R.string.nav_browse,
        selectedIcon = Icons.Filled.Explore,
        unselectedIcon = Icons.Outlined.Explore,
    ),
    Multiplayer(
        route = "multiplayer",
        labelRes = R.string.nav_multiplayer,
        selectedIcon = Icons.Filled.People,
        unselectedIcon = Icons.Outlined.People,
    ),
    Downloads(
        route = "downloads",
        labelRes = R.string.nav_downloads,
        selectedIcon = Icons.Filled.Download,
        unselectedIcon = Icons.Outlined.Download,
    ),
    More(
        route = "more",
        labelRes = R.string.nav_more,
        selectedIcon = Icons.Filled.MoreVert,
        unselectedIcon = Icons.Filled.MoreVert,
    ),

    // ── 以下不在底栏，是二级页（由底栏或页面内跳转进入）──────────────────
    News(
        route = "news",
        labelRes = R.string.nav_news,
        selectedIcon = Icons.Filled.Newspaper,
        unselectedIcon = Icons.Outlined.Newspaper,
    ),
    Skins(
        route = "skins",
        labelRes = R.string.nav_skins,
        selectedIcon = Icons.Filled.Person,
        unselectedIcon = Icons.Outlined.Person,
    ),
    Settings(
        route = "settings",
        labelRes = R.string.nav_settings,
        selectedIcon = Icons.Filled.Settings,
        unselectedIcon = Icons.Outlined.Settings,
    ),
    CreateInstance(
        route = "create-instance",
        labelRes = R.string.nav_create_instance,
        selectedIcon = Icons.Filled.Add,
        unselectedIcon = Icons.Filled.Add,
    ),
    ServerDetail(
        route = "server-detail",
        labelRes = R.string.nav_server_detail,
        selectedIcon = Icons.Filled.Dns,
        unselectedIcon = Icons.Filled.Dns,
    ),
    ServerCreate(
        route = "server-create",
        labelRes = R.string.nav_server_create,
        selectedIcon = Icons.Filled.Add,
        unselectedIcon = Icons.Filled.Add,
    ),
    InstanceDetail(
        route = "instance-detail",
        labelRes = R.string.nav_instance_detail,
        selectedIcon = Icons.Filled.GridView,
        unselectedIcon = Icons.Outlined.GridView,
    ),
    Frp(
        route = "frp",
        labelRes = R.string.nav_frp,
        selectedIcon = Icons.Filled.SwapHoriz,
        unselectedIcon = Icons.Outlined.SwapHoriz,
    ),
    FrpRooms(
        route = "frp-rooms",
        labelRes = R.string.nav_frp_rooms,
        selectedIcon = Icons.Filled.Public,
        unselectedIcon = Icons.Outlined.Public,
    ),
    Playtime(
        route = "playtime",
        labelRes = R.string.nav_playtime,
        selectedIcon = Icons.Filled.Timeline,
        unselectedIcon = Icons.Outlined.Timeline,
    ),
    Account(
        route = "account",
        labelRes = R.string.nav_account,
        selectedIcon = Icons.Filled.AccountCircle,
        unselectedIcon = Icons.Outlined.AccountCircle,
    ),
    QookixAccount(
        route = "qookix-account",
        labelRes = R.string.qookix_account_title,
        selectedIcon = Icons.Filled.AccountCircle,
        unselectedIcon = Icons.Outlined.AccountCircle,
    ),

    /**
     * 内容详情（内容中心点条目进入）。
     *
     * ⚠️ 2026-10-27：从「项目详情对话框」改成独立页面。
     * 弹窗里塞不下 Markdown 正文（旧实现还把正文截断到 500 字），
     * 也不能滚动看版本列表。
     */
    ContentDetail(
        route = "content-detail",
        labelRes = R.string.nav_content_detail,
        selectedIcon = Icons.Filled.Explore,
        unselectedIcon = Icons.Outlined.Explore,
    ),
    /**
     * 局域网直传同步（从桌面端扫码进入，或设置页入口）。
     *
     * 不在底栏；由 `qookix://lan/pair?…` deep link 或设置页跳转进入。
     * 配对参数在 [com.zhayi.qookix.compose.lansync.LanSyncDeepLink]。
     */
    LanSync(
        route = "lan-sync",
        labelRes = R.string.nav_lan_sync,
        selectedIcon = Icons.Filled.SwapHoriz,
        unselectedIcon = Icons.Outlined.SwapHoriz,
    ),
    /**
     * 投影预览（固定视角 + 方块用量）。
     *
     * 从实例文件页点 `.litematic` / `.schem` 进入；参数是
     * (instanceId, 实例内相对路径)，与会话状态一起放在 Activity 层。
     */
    SchematicPreview(
        route = "schematic-preview",
        labelRes = R.string.nav_schematic_preview,
        selectedIcon = Icons.Filled.GridView,
        unselectedIcon = Icons.Outlined.GridView,
    ),
    /** 社区按键布局市场与投稿页（从实例详情「按键」页进入）。 */
    LayoutMarket(
        route = "layout-market",
        labelRes = R.string.layout_market_title,
        selectedIcon = Icons.Filled.GridView,
        unselectedIcon = Icons.Outlined.GridView,
    ),
    ;

    companion object {
        /**
         * 底栏展示的项（2026-10-27 改）：
         * 「下载」「更多」从底栏撤下，换成「我的」（Account）——
         * 下载任务在首页/实例详情/「我的」里都能看到；「更多」的皮肤/统计/
         * 新闻/设置入口全部挪进「我的」。两个页面本身保留，从「我的」进入。
         */
        val bottomBar: List<NavDestination> = listOf(
            Home, Instances, Browse, Multiplayer, Account,
        )
    }
}

/**
 * 这个页面**属于**哪个主 tab。
 *
 * 用途：侧栏 / 底部导航的高亮判断。
 * 进入二级页面（设置、下载任务、实例详情、内容详情…）时仍要高亮它所属的一级入口 ——
 * 否则用户会失去位置感（2026-10-28 真机：在设置页时侧栏 5 项全不高亮，看不出自己在哪）。
 */
fun NavDestination.rootTab(): NavDestination = when (this) {
    NavDestination.Home -> NavDestination.Home

    NavDestination.Instances,
    NavDestination.CreateInstance,
    NavDestination.InstanceDetail,
    NavDestination.SchematicPreview,
    NavDestination.LayoutMarket,
    -> NavDestination.Instances

    NavDestination.Browse,
    NavDestination.ContentDetail,
    -> NavDestination.Browse

    NavDestination.Multiplayer,
    NavDestination.ServerDetail,
    NavDestination.ServerCreate,
    NavDestination.Frp,
    NavDestination.FrpRooms,
    -> NavDestination.Multiplayer

    NavDestination.Account,
    NavDestination.QookixAccount,
    NavDestination.Downloads,
    NavDestination.More,
    NavDestination.News,
    NavDestination.Skins,
    NavDestination.Settings,
    NavDestination.Playtime,
    NavDestination.LanSync,
    -> NavDestination.Account
}
