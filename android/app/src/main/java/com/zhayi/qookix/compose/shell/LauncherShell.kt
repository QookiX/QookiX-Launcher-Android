package com.zhayi.qookix.compose.shell

import com.zhayi.qookix.compose.theme.QkSpacing

import androidx.compose.runtime.remember
import com.zhayi.qookix.compose.motion.pressScale
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import com.zhayi.qookix.compose.ui.QkGlobalFeedbackHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import com.zhayi.qookix.compose.motion.QkMotionPolicy
import com.zhayi.qookix.compose.motion.QookiX
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.zhayi.qookix.R
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.zhayi.qookix.compose.theme.QkRadius
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import com.zhayi.qookix.compose.UiPrefs
import java.io.File

/**
 * 启动器主壳（Material 3）—— 完全重做，不参照旧 Vue 界面。
 *
 * 按 MD3 window size class 自适应两种形态：
 *
 * ── Compact（<600dp，手机竖屏）────────────────────────────────────────
 *   ┌───────────────────────┐
 *   │ TopAppBar             │
 *   ├───────────────────────┤
 *   │ 内容                  │
 *   ├───────────────────────┤
 *   │ NavigationBar（底栏） │
 *   └───────────────────────┘
 *
 * ── Medium / Expanded（≥600dp，手机横屏 / 平板）—— **本项目当前优先** ──
 *   ┌──────────┬──────────────────────┐
 *   │ QookiX   │ TopAppBar            │
 *   │          ├──────────────────────┤
 *   │ ▸ 首页   │                      │
 *   │ ▸ 实例   │ 内容（更宽，可多列） │
 *   │ ▸ 内容   │                      │
 *   │ …        │                      │
 *   └──────────┴──────────────────────┘
 *     常驻侧栏
 *
 * ── 为什么横屏用「常驻侧栏」而不是窄 Rail ──────────────────────────────
 * 手机横过来可用高度只剩 ~411dp：
 *   - 底栏要吃掉 ~60dp（15%）—— 横屏最不缺的是宽度，不该占高度
 *   - 窄 Rail（图标+竖排文字）6 项实测**溢出**，「更多」被裁掉
 * 改用 MD3 在 expanded 宽度下的标准组件 **NavigationDrawerItem**
 * （图标与文字**横排**），每项 ~56dp，6 项 = 336dp，稳稳放得下，
 * 而且中文标签横排比竖排更好读。
 *
 * 这不是两套设计，是同一套 MD3 组件按尺寸切换形态。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LauncherShell(
    current: NavDestination,
    onNavigate: (NavDestination) -> Unit,
    onOpenAccount: () -> Unit = {},
    onCreateInstance: () -> Unit,
    title: String? = null,
    /**
     * 顶栏左侧的返回箭头（null = 不显示）。
     *
     * ⚠️ 2026-10-17 加：二级页面（新建实例 / 实例详情 / 服务器详情 …）
     * 需要返回入口。以前是各页面自己在内容区顶部画一条标题栏，
     * 结果和外层 TopAppBar **重复显示两遍标题**（用户实测截图指出）。
     * 现在统一由 TopAppBar 提供返回箭头 + 标题，页面内部不再自绘。
     */
    onBack: (() -> Unit)? = null,
    /**
     * 侧边栏宽度（dp，2026-10-17 用户可调）。
     *
     * 默认 168（原来是写死的 196）。范围 140~260 在设置页滑杆里约束 ——
     * 140 以下「内容服务」会被截断，260 以上横屏内容区会被挤得太窄。
     */
    sidebarWidthDp: Int = 168,
    /**
     * 顶栏标题区的**自定义内容**（null = 显示普通标题文字）。
     *
     * ⚠️ 2026-10-17 加（用户要求「把搜索条放到标题那个位置」）：
     * 内容中心原来在标题下面又占一行放搜索框 + 两个按钮，
     * 横屏 384dp 高度里白吃掉约 60dp。放进标题行后这部分完全省下来。
     */
    titleContent: (@Composable () -> Unit)? = null,
    backgroundImage: String = "",
    content: @Composable () -> Unit,
) {
    val size = rememberWindowSize()

    val topBar: @Composable () -> Unit = {
        LauncherTopBar(current, title, titleContent, onBack, onCreateInstance, onOpenAccount)
    }

    // ⚠️ 2026-11-30：**两种形态都要吃掉 inset**。
    //
    // 原来这段只有横屏（侧栏）分支里写了，竖屏（底栏）分支完全没有 ——
    // 而竖屏分支是真实可达的（设置里选「竖屏」，或界面缩放把宽度压到 600dp 以下）。
    // 窗口是 `setDecorFitsSystemWindows(false)` 的全屏模式，`adjustResize` 不会缩窗口，
    // 键盘弹出时输入框直接被盖住（横屏那段注释里记的坑，竖屏一模一样）。
    val rootInsets = Modifier
        .then(
            if (UiPrefs.cutoutInset) {
                Modifier.windowInsetsPadding(WindowInsets.displayCutout)
            } else {
                Modifier
            },
        )
        .imePadding()

    if (size.useRail) {
        // ── 侧栏收起 / 展开（2026-10-27）─────────────────────────────
        //
        // 默认收起成 88dp 的图标 rail（省出 80dp 给内容），**长按任一导航项**切换。
        // 宽度用 spatialSpec（spring，dampingRatio 0.8）—— 会轻微冲过目标再回来，
        // 就是用户要的那种「Q 弹」。
        // 默认**收起**（用户要求）：只显示图标，把宽度让给内容；
        // 长按任一导航项弹出文字（168dp）。
        // 之前写反成 true 了，启动就是展开态，和「默认收进去」的要求相反。
        var sidebarExpanded by remember { mutableStateOf(false) }
        val sidebarW by animateDpAsState(
            targetValue = if (sidebarExpanded) 168.dp else 88.dp,
            animationSpec = QookiX.layoutSpec(),
            label = "sidebarW",
        )
        // ── 横屏 / 平板：常驻侧栏（图标+文字横排）────────────────────────
        // ⚠️ 2026-10-27 布局重构：顶栏**贯穿全宽**（原来它只在内容区，
        // 左边被侧栏挡住，看起来像两个独立的头部）。
        // 现在的层次：顶栏（全宽）→ 下面才是 侧栏 + 内容。
        // ⚠️ 2026-10-28（issue #2 最后一条）：横屏挖孔屏的摄像头会压住
        // 最左侧的侧栏 / 最右侧的内容（用户反馈「部分按键受摄像头影响，轻微遮挡」）。
        // 只避让 displayCutout，不动 systemBars —— 后者本来就没问题，
        // 一起加反而会多出一圈空白。
        // ⚠️ 2026-11-08：不要因为键盘弹出就隐藏顶栏 —— 内容页的搜索框就画在顶栏里
        // （BrowsePage 的 BrowseHeader），一隐藏它就退出组合、丢焦点，键盘刚弹出就被收起。
        // 行内输入框的空间问题改用「改成弹窗」解决（见 InstanceSettingsTab）。
        Column(
            // ⚠️ 2026-11-08（横屏问题：键盘遮住文件编辑正文 / 局域网同步输入框）：
            // 必须在**根布局**吃掉 IME inset。窗口是 `setDecorFitsSystemWindows(false)`
            // 的全屏模式，`adjustResize` 不会缩窗口；而各页面自己加的 `imePadding()`
            // 大多落在「可滚动容器」里（fillMaxSize 在滚动里等于不限高），
            // 加了也不缩 —— 表现就是键盘直接盖住输入区。
            // 具体 inset 规则见上方 `rootInsets`（横竖屏共用一份）。
            modifier = Modifier.fillMaxSize().then(rootInsets),
        ) {
            topBar()
            Row(modifier = Modifier.weight(1f)) {
            Surface(
                modifier = Modifier
                    // 2026-10-17：196dp → 168dp（用户反馈侧边栏偏宽，占掉内容区）。
                    // 168dp 仍能放下「内容服务」等 4 字标签（48dp 触控高度不变）。
                    .width(sidebarW)
                    .fillMaxHeight(),
                // ⚠️ 2026-12-09 去掉侧栏底色（原来退到 `surface`，比背景亮一档）。
                //
                // 那层浅色底踩了两个坑，用户实测直接指出「左边有一条颜色不一样的底，
                // 有点丑」：
                //   1. 横屏挖孔屏会被 `WindowInsets.displayCutout` 往里挤，
                //      于是这条浅色带**没有贴到屏幕左边**，看起来像一根浮着的柱子；
                //   2. 它和页面背景只差一档亮度，构不成「分区」的语义，
                //      只构成"这块没画干净"的错觉。
                //
                // 现在完全透明：导航靠图标本身 + 选中滑块区分就够了，
                // 不需要再画一块底板。
                //
                // 竖屏的底栏（下方 NavigationBar）保持不透明 —— 它是贴屏幕底边的
                // 一条独立功能栏，和「浮在内容左侧的柱子」不是一回事。
                color = Color.Transparent,
            ) {
                // ── 选中项的滑动指示器 ──────────────────────────────────────
                //
                // 原来选中态由每一项自己变背景色 → 切换时是「这块灭、那块亮」。
                // 现在一个滑块在项之间移动，带 spring 惯性（ZL2 那种"有重量"）。
                //
                // 用 offset + size 而不是重新排版：它们只走绘制，不触发测量
                //（宽度那种会重排的属性才必须用单调曲线，这里的位移可以用弹性）。
                val density = LocalDensity.current
                val bounds = remember { mutableStateMapOf<NavDestination, Rect>() }
                val ix = remember { Animatable(0f) }
                val iy = remember { Animatable(0f) }
                val iw = remember { Animatable(0f) }
                val ih = remember { Animatable(0f) }
                var pillInitialized by remember { mutableStateOf(false) }

                val activeTab = current.rootTab()
                LaunchedEffect(bounds[activeTab], sidebarExpanded) {
                    val r = bounds[activeTab] ?: return@LaunchedEffect
                    if (!pillInitialized || !QkMotionPolicy.animationsEnabled) {
                        ix.snapTo(r.left)
                        iy.snapTo(r.top)
                        iw.snapTo(r.width)
                        ih.snapTo(r.height)
                        pillInitialized = true
                    } else {
                        val spec = QookiX.fastSpatialSpec<Float>()
                        launch { ix.animateTo(r.left, spec) }
                        launch { iy.animateTo(r.top, spec) }
                        launch { iw.animateTo(r.width, spec) }
                        launch { ih.animateTo(r.height, spec) }
                    }
                }

                // ⚠️ padding 必须放在这个 Box 上，不能放在里面的 Column 上。
                //
                // `boundsInParent()` 报的是**相对直接父容器**的坐标：
                //   · 项挂在 Column 上 → 坐标相对 Column（不含 Column 自身的 padding）
                //   · 指示器挂在 Box 上 → 坐标相对 Box（含 Box 的 padding）
                // 两边差一个 (8dp, 6dp)，表现就是「橙色选中框和图标/文字错位」。
                // 把 padding 挪到 Box 上，Column 不再有 padding，两个坐标系就对齐了。
                Box(modifier = Modifier.verticalScroll(rememberScrollState()).padding(horizontal = QkSpacing.sm, vertical = 6.dp)) {
                    if (iw.value > 1f) {
                        Box(
                            modifier = Modifier
                                .offset { IntOffset(ix.value.roundToInt(), iy.value.roundToInt()) }
                                .size(
                                    with(density) { iw.value.toDp() },
                                    with(density) { ih.value.toDp() },
                                )
                                .background(
                                    // 2026-12-09：secondaryContainer → surfaceContainerHighest。
                                    // 侧栏底色去掉之后，一颗土褐色的滑块成了屏幕上唯一
                                    // 说不清来历的色块（它和紫色封面、白色按钮都不搭）。
                                    // 换成中性底 + 金色图标，选中态靠图标取色表达。
                                    MaterialTheme.colorScheme.surfaceContainerHighest,
                                    RoundedCornerShape(QkRadius.medium),
                                ),
                        )
                    }
                    Column(
                        // 去掉了 verticalScroll：指示器需要稳定的坐标系，
                        // 而且收起态 6 × 48dp = 288dp，横屏 320dp 放得下。
                        modifier = Modifier,
                    ) {
                        NavDestination.bottomBar.forEach { dest ->
                            QkRailItem(
                                dest = dest,
                                selected = dest == current.rootTab(),
                                expanded = sidebarExpanded,
                                onClick = { onNavigate(dest) },
                                onLongPress = { sidebarExpanded = !sidebarExpanded },
                                onBounds = { bounds[dest] = it },
                            )
                        }
                    }
                }
            }

            Scaffold(
                // ⚠️ 必须用 weight(1f)，不能 fillMaxSize()：左边是固定 196dp 的导航栏，
                // fillMaxSize() 会和它**抢宽度**（窄屏/大缩放时内容区被压成一条竖线）。
                modifier = Modifier.weight(1f).fillMaxHeight(),
                containerColor = MaterialTheme.colorScheme.background,
            ) { inner ->
                LauncherContent(inner, backgroundImage, content)
            }
        }
        }
    } else {
        // ── 竖屏：底部 NavigationBar ──────────────────────────────────────
        Scaffold(
            // inset 与侧栏分支共用 rootInsets（挖孔可开关 + IME）：
            // 竖屏下键盘弹出时底栏和内容一起上移，输入框不会被盖住。
            modifier = Modifier.fillMaxSize().then(rootInsets),
            containerColor = MaterialTheme.colorScheme.background,
            topBar = topBar,
            bottomBar = {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                    NavDestination.bottomBar.forEach { dest ->
                        val selected = dest == current.rootTab()
                        val navInteraction = remember { MutableInteractionSource() }
                        NavigationBarItem(
                            selected = selected,
                            onClick = { onNavigate(dest) },
                            interactionSource = navInteraction,
                            modifier = Modifier.pressScale(navInteraction, small = true),
                            icon = {
                                Crossfade(
                                    targetState = selected,
                                    animationSpec = QookiX.fastEffectsSpec(),
                                    label = "navIcon",
                                ) { isSelected ->
                                    Icon(
                                        imageVector = if (isSelected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = stringResource(dest.labelRes),
                                    )
                                }
                            },
                            label = { Text(stringResource(dest.labelRes)) },
                        )
                    }
                }
            },
        ) { inner ->
            LauncherContent(inner, backgroundImage, content)
        }
    }
}

@Composable
private fun LauncherContent(
    inner: PaddingValues,
    backgroundImage: String,
    content: @Composable () -> Unit,
) {
    Box(Modifier.fillMaxSize().padding(inner)) {
        if (backgroundImage.isNotBlank()) {
            // 背景图分两层画：图本身 + 一层纵向 scrim。
            //
            // ⚠️ 2026-12-09 修：原来只有一层 `alpha = 0.30f`。
            // 30% 的图直接压在纯色底上，出来的效果是「一层脏灰膜」——
            // 既没有图的氛围（细节全被压没了），也不够干净（底色和图的色相打架，
            // 整屏发浑）。这是用户设置背景图后观感反而变差的原因。
            //
            // 现在按「图要真看得见、文字要压得住」分成两步：
            //   1. 图用 55% 不透明画出来，顶部保留细节；
            //   2. 在图上盖一层从透明到背景色的纵向渐变 —— 顶部几乎不压，
            //      底部压到 82%，正好是内容区文字最密的地方。
            // 这样顶部有氛围、底部可读，而不是整屏均匀发灰。
            // 文件缺失或读不出来就只剩底色，与之前一致。
            AsyncImage(
                model = remember(backgroundImage) { File(backgroundImage) },
                contentDescription = null,
                modifier = Modifier.matchParentSize(),
                contentScale = ContentScale.Crop,
                alpha = 0.55f,
            )
            val scrim = MaterialTheme.colorScheme.background
            Box(
                Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            0.00f to scrim.copy(alpha = 0.18f),
                            0.45f to scrim.copy(alpha = 0.52f),
                            1.00f to scrim.copy(alpha = 0.82f),
                        ),
                    ),
            )
        }
        content()
        QkGlobalFeedbackHost(Modifier.align(Alignment.TopEnd))
    }
}

/**
 * 侧栏项：收起时竖排（图标 + 小字），展开时横排（图标 + 文字）。
 *
 * 为什么不用 `NavigationDrawerItem`：
 *   · 它在 88dp 下会溢出（内置最小内边距比 rail 宽）；
 *   · 它未选中时也画背景，看起来"每个按钮都有个框"（用户指出多余）——
 *     这里只有选中项有 pill 底。
 *
 * 长按切换侧栏展开/收起：手势挂在每一项上，而不是容器 —— 容器的
 * `Column(modifier = …)` 里塞 pointerInput 很容易破坏参数列表结构（踩过）。
 */
@Composable
private fun QkRailItem(
    dest: NavDestination,
    selected: Boolean,
    expanded: Boolean,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    /** 把自己相对父容器的位置/尺寸报上去，供滑动的选中指示器定位。 */
    onBounds: (androidx.compose.ui.geometry.Rect) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    // 注意：这里**不再画自己的背景** —— 选中底色由外层那个滑动 indicator 统一负责，
    // 否则会出现「滑块在动 + 每项自己也变色」的双重效果。
    val fg by animateColorAsState(
        // 选中态用主色（滑块已经是中性底，靠图标取色表达"当前在这"）
        targetValue = if (selected) colors.primary else colors.onSurfaceVariant,
        animationSpec = QookiX.fastEffectsSpec(),
        label = "railFg",
    )
    val icon = if (selected) dest.selectedIcon else dest.unselectedIcon
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }

    val base = Modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(QkRadius.medium))
        .onGloballyPositioned { onBounds(it.boundsInParent()) }
        .pressScale(interaction)
        .combinedClickable(
            interactionSource = interaction,
            indication = androidx.compose.foundation.LocalIndication.current,
            onClick = onClick,
            onLongClick = onLongPress,
        )

    Row(
        modifier = base
            .height(48.dp)
            .padding(horizontal = QkSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (expanded) Arrangement.Start else Arrangement.Center,
    ) {
        Crossfade(
            targetState = selected,
            animationSpec = QookiX.fastEffectsSpec(),
            label = "railIcon",
        ) { isSel ->
            Icon(
                imageVector = if (isSel) dest.selectedIcon else dest.unselectedIcon,
                contentDescription = if (expanded) null else stringResource(dest.labelRes),
                tint = fg,
                modifier = Modifier.size(if (expanded) 22.dp else 24.dp),
            )
        }
        AnimatedVisibility(
            visible = expanded,
            enter = fadeIn(QookiX.fastEffectsSpec()),
            exit = fadeOut(QookiX.fastEffectsSpec()),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.width(QkSpacing.sm))
                Text(
                    text = stringResource(dest.labelRes),
                    style = MaterialTheme.typography.labelLarge,
                    color = fg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

