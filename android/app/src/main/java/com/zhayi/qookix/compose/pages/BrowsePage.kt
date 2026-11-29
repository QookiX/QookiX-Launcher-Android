package com.zhayi.qookix.compose.pages

import com.zhayi.qookix.compose.theme.QkSpacing

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import com.zhayi.qookix.compose.motion.pressScale
import androidx.compose.foundation.clickable
import androidx.compose.material3.Button
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import com.zhayi.qookix.compose.motion.qkFadeThrough
import com.zhayi.qookix.compose.motion.qkLayoutMorph
import com.zhayi.qookix.compose.ui.QkCompactSearchField
import com.zhayi.qookix.R
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zhayi.qookix.compose.ui.QkImageWithSkeleton
import com.zhayi.qookix.compose.ui.QkStateCrossfade
import com.zhayi.qookix.compose.ui.SkeletonList

private enum class BrowsePaneState { Loading, Empty, Content }

/**
 * 内容中心（Modrinth / CurseForge 浏览）。
 *
 * ── 设计（完全重做，不参照旧 Vue 界面）──────────────────────────────────
 * 旧界面是「左侧类型栏 + 右侧列表 + 底部安装弹窗」。
 * 这里改成更适合横屏的 MD3 形态：
 *
 *   ┌─────────────────────────────────────────────┐
 *   │ [搜索框……………………]  [模组][整合包][资源包][光影] │  ← 顶栏区
 *   ├─────────────────────────────────────────────┤
 *   │  ┌────────┐ ┌────────┐ ┌────────┐ ┌────────┐ │
 *   │  │ 卡片   │ │ 卡片   │ │ 卡片   │ │ 卡片   │ │  ← 网格（横屏宽，多列）
 *   │  └────────┘ └────────┘ └────────┘ └────────┘ │
 *   └─────────────────────────────────────────────┘
 *
 * **为什么用网格而不是列表**：横屏宽度充裕（本机 ~1800px），
 * 列表会让每行拉得很长、信息密度反而低；网格能一屏看到更多项目，
 * 固定尺寸的项目图标给标题和简介留出空间。
 *
 * 类型筛选用 MD3 的 `FilterChip`（横向一排），比旧界面的左侧竖栏
 * 更省横向空间，也更符合 MD3 规范。
 */
@Composable
@kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
fun BrowsePage(
    state: BrowseUiState,
    showingFavorites: Boolean = false,
    @androidx.annotation.StringRes emptyMessage: Int? = null,
    onSearch: () -> Unit,
    onOpenProject: (ProjectUi) -> Unit,
    /** 打开安装对话框（装模组 / 资源包 / 光影 / 插件）。 */
    onInstall: (ProjectUi) -> Unit = {},
    /** 滑到底部时请求下一页（追加）。⚠️ 这个回调曾经声明了但零引用，表现为「永远只有前 20 条」。 */
    onLoadMore: () -> Unit,
    /** 加载下一页中（底部转圈；也在滚动回调里防重入）。 */
    loadingMore: Boolean = false,
    /**
     * 是否还有下一页。false 时**不再**触发 onLoadMore。
     *
     * 由上层根据「上一页返回条数是否满页」判断 —— 这一层拿不到 total
     *（BrowseRepo 只解析 hits，丢掉了 total），所以不能自己算。
     */
    hasMore: Boolean = true,
    /**
     * 网格滚动状态。
     *
     * ⚠️ 2026-10-27：由调用方（BrowseRoute）持有 —— 点进内容详情页时
     * 列表这一层会从组合里暂时消失，`rememberLazyGridState()` 建在这里
     * 会一起丢，返回后滚动位置回到顶部。
     */
    gridState: androidx.compose.foundation.lazy.grid.LazyGridState =
        rememberLazyGridState(),
) {
    Column(modifier = Modifier.fillMaxSize()) {
        // 工具栏（搜索 + 筛选 + 排序）放在顶栏 BrowseToolbar 中，省去页内占高。
        val paneState = when {
            state.loading && state.items.isEmpty() -> BrowsePaneState.Loading
            state.items.isEmpty() -> BrowsePaneState.Empty
            else -> BrowsePaneState.Content
        }
        QkStateCrossfade(
            targetState = paneState,
            modifier = Modifier.fillMaxSize(),
            label = "browsePane",
        ) { mode ->
            when (mode) {
                BrowsePaneState.Loading -> {
                    SkeletonList(rows = 3, rowHeight = 160.dp)
                }

                BrowsePaneState.Empty -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = when {
                                    emptyMessage != null -> stringResource(emptyMessage)
                                    state.query.isBlank() -> stringResource(R.string.browse_search_hint)
                                    else -> stringResource(R.string.browse_no_results)
                                },
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            state.error?.let { err ->
                                Spacer(Modifier.height(QkSpacing.xs))
                                Text(
                                    text = err,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                                // 搜索失败后原本只能改筛选条件才能重发请求 —— 网络恢复后没有入口
                                Spacer(Modifier.height(QkSpacing.sm))
                                Button(onClick = onSearch) { Text(stringResource(R.string.common_retry)) }
                            }
                        }
                    }
                }

                BrowsePaneState.Content -> {
                    // ── 触底加载下一页 ──────────────────────────────────
                    val paging by remember(gridState) {
                        derivedStateOf {
                            val total = gridState.layoutInfo.totalItemsCount
                            val last = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
                            if (total <= 0 || last < 0) false else last >= total - 3
                        }
                    }
                    LaunchedEffect(gridState, hasMore, loadingMore) {
                        snapshotFlow { paging }
                            .distinctUntilChanged()
                            .filter { it }
                            .collect {
                                if (hasMore && !loadingMore) onLoadMore()
                            }
                    }

                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = if (state.compact) 320.dp else 220.dp),
                        state = gridState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(if (state.compact) 8.dp else 12.dp),
                        verticalArrangement = Arrangement.spacedBy(if (state.compact) 6.dp else 12.dp),
                    ) {
                        items(state.items, key = { it.contentKey }) { p ->
                            ProjectItem(
                                p = p,
                                compact = state.compact,
                                onClick = { onOpenProject(p) },
                                onInstall = { onInstall(p) },
                            )
                        }
                        if (!showingFavorites) item(key = "__browse_tail__") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = QkSpacing.md),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (loadingMore) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(22.dp),
                                        strokeWidth = 2.dp,
                                    )
                                } else if (!hasMore) {
                                    Text(
                                        text = stringResource(R.string.browse_no_more),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.outline,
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

@Composable
internal fun ContentProjectIcon(iconUrl: String, modifier: Modifier) {
    QkImageWithSkeleton(
        model = iconUrl.takeIf { it.isNotBlank() },
        modifier = modifier
            .background(MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.shapes.small)
            .padding(4.dp),
        cornerRadius = 0.dp,
        contentScale = ContentScale.Fit,
    )
}

/**
 * 一个内容项：卡片 ↔ 紧凑行之间的过渡。
 *
 * 两套排版里图标、标题、简介、下载量是**同一批元素**，所以这里用 `SharedTransitionLayout`
 * 按 key 把它们配对：换排版时补间的是**位置和尺寸**，不是各自淡出再淡入。
 * 只靠 `AnimatedContent` 的透明度过渡时，看着像整页被换掉。
 *
 * 外层 `AnimatedContent` 仍保留：卡片底色/圆角/安装按钮这些确实没有对应物的部分走淡入淡出，
 * 共享元素则叠在上层一路飞过去。
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun ProjectItem(
    p: ProjectUi,
    compact: Boolean,
    onClick: () -> Unit,
    onInstall: () -> Unit,
) {
    SharedTransitionLayout(modifier = Modifier.fillMaxWidth()) {
        AnimatedContent(
            targetState = compact,
            transitionSpec = { qkLayoutMorph() },
            label = "browseItemMorph",
        ) { isCompact ->
            if (isCompact) {
                ProjectRowCompact(p, onClick, onInstall, this@SharedTransitionLayout, this)
            } else {
                ProjectCard(p, onClick, onInstall, this@SharedTransitionLayout, this)
            }
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun ProjectCard(
    p: ProjectUi,
    onClick: () -> Unit,
    onInstall: () -> Unit,
    shared: SharedTransitionScope,
    anim: AnimatedVisibilityScope,
) {
    val pressSource = remember { MutableInteractionSource() }
    Card(
        onClick = onClick,
        interactionSource = pressSource,
        modifier = Modifier.pressScale(pressSource),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(modifier = Modifier.padding(QkSpacing.sm)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs),
            ) {
                ContentProjectIcon(p.iconUrl, with(shared) { Modifier.sharedElement(rememberSharedContentState("item-icon"), anim) }.size(48.dp))
                Column {
                    Text(
                        text = p.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = with(shared) { Modifier.sharedElement(rememberSharedContentState("item-title"), anim) },
                    )
                    Text(
                        text = p.author,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.height(QkSpacing.xs))
            Text(
                text = p.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                minLines = 2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = with(shared) { Modifier.sharedElement(rememberSharedContentState("item-desc"), anim) },
            )
            Spacer(Modifier.height(QkSpacing.xs))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = fmtCount(p.downloads),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.weight(1f).then(with(shared) { Modifier.sharedElement(rememberSharedContentState("item-count"), anim) }),
                )
                Button(
                    onClick = onInstall,
                    modifier = Modifier.height(28.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                ) {
                    Text(stringResource(R.string.browse_install), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}


/** 下载量格式化：1234 → 1.2k，1234567 → 1.2M。 */
internal fun fmtCount(n: Long): String = when {
    n < 1000 -> n.toString()
    n < 1_000_000 -> String.format("%.1fk", n / 1000.0)
    else -> String.format("%.1fM", n / 1_000_000.0)
}

/** 内容类型（对应旧界面的左侧类型栏）。 */
enum class BrowseType(val id: String, @androidx.annotation.StringRes val labelRes: Int) {
    Mod("mod", R.string.browse_type_mod),
    Modpack("modpack", R.string.browse_type_modpack),
    Resourcepack("resourcepack", R.string.browse_type_resourcepack),
    Shader("shader", R.string.browse_type_shader),

    /**
     * 服务器插件 —— 走 PaperMC 的 Hangar 平台（不是 Modrinth/CurseForge）。
     *
     * ⚠️ 选了它以后**安装目标从「实例」变成「服务器」**：
     * 插件装进服务器的 plugins 目录，跟客户端的 mod 不是一回事。
     * 旧 UI 的这个入口漏了会导致「无法从内容中心给服务器装插件」。
     */
    Plugin("plugin", R.string.browse_type_plugin),
}

/** 项目（UI 模型）。 */
data class ProjectUi(
    val id: String,
    /** 翻译服务以 slug 为键；缺省时退回 id（如依赖项目只有 id）。 */
    val slug: String = "",
    val provider: String,
    val title: String,
    val description: String,
    val author: String,
    val iconUrl: String,
    val downloads: Long,
    val projectType: String = "",
)

data class BrowseUiState(
    val query: String = "",
    // ⚠️ 字面量 "mod" 而不是 BrowseType.Mod.id —— Kotlin 2.0.21 的 FIR 编译器
    // 在处理「data class 默认参数引用同文件 enum」时会内部崩溃
    // （ClassCastException: FirPropertySymbol → FirEnumEntrySymbol，报错行就是这一行）。
    // 值等价（BrowseType.Mod.id == "mod"）。这和 CreateInstancePage 里）
    // Loader.Vanilla.id 那个是同一个 bug。
    val type: String = "mod",
    /**
     * 加载器筛选（fabric / forge / neoforge / quilt / vanilla）。
     *
     * 空串 = 全部（不过滤）。取值与 [BrowseRepo.LoaderOption.id] 一致，
     * 落到请求前会经 [BrowseRepo.loaderFacet] 映射（vanilla → 空串）。
     */
    val loader: String = "",
    /** 排序方式（默认按下载量）。取值见 [BrowseRepo.SORTS]。 */
    val sort: String = "downloads",
    /**
     * 紧凑模式（2026-10-17 新增，用户要求）。
     *
     * false = 卡片网格（48dp 图标和两行简介）
     * true  = 紧凑列表（40dp 图标和单行简介）
     *
     * 紧凑模式下同样面积能多看 3~4 倍的项目 —— 想快速扫一眼有什么可装的时很有用。
     */
    val compact: Boolean = false,
    val items: List<ProjectUi> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
)

/**
 * 内容中心的**顶栏工具栏**：搜索框 + 筛选 + 排序 + 紧凑切换。
 *
 * ⚠️ 2026-10-17 新增（用户要求「把搜索条放到『内容』那两个字的同一行」）。
 *
 * 为什么放顶栏：
 * 横屏可用高度只有 384dp，原来这行在页面内单独占约 60dp。
 * 塞进 TopAppBar 的 title 槽位后，**和标题共用同一行**，这 60dp 全部还给列表。
 *
 * 四个元素宽度分配：
 *   - 搜索框沿用剩余宽度，压低纵向高度
 *   - 筛选 / 排序 / 紧凑：固定 40dp 图标按钮
 * 窄屏（竖屏 384dp）时搜索框会自动收窄，但四个按钮始终可见。
 */
@kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun BrowseToolbar(
    query: String,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onOpenFilter: () -> Unit,
    activeFilterCount: Int,
    sort: String,
    onSortChange: (String) -> Unit,
    compact: Boolean,
    onCompactChange: (Boolean) -> Unit,
    /** 页面标题（2026-10-17：用户要求「内容」两个字必须保留）。空串 = 用默认资源文案。 */
    title: String = "",
    /**
     * 整页翻译（2026-10-29 从列表里挪到顶栏，用户要求）。
     *
     * null = 不显示这个按钮（别的页面复用本工具栏时不传即可）。
     */
    onTranslatePage: (() -> Unit)? = null,
    /** 整页翻译进行中：按钮位置换成转圈，同时禁止重复触发。 */
    translatingPage: Boolean = false,
    translationEnabled: Boolean = true,
    sortOptions: List<BrowseRepo.SortOption> = BrowseRepo.SORTS,
) {
    val focusManager = LocalFocusManager.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(QkSpacing.xxs),
    ) {
        Text(
            text = title.ifBlank { stringResource(R.string.browse_title) },
            modifier = Modifier.padding(end = QkSpacing.sm),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )

        QkCompactSearchField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier.weight(1f),
            placeholder = stringResource(R.string.browse_search),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {
                focusManager.clearFocus()
                onSearch()
            }),
        )

        // 筛选（有激活条件时显示数字徽标）
        FilterBadge(count = activeFilterCount) {
            IconButton(onClick = onOpenFilter, modifier = Modifier.size(40.dp)) {
                Icon(
                    Icons.Filled.Tune,
                    contentDescription = stringResource(R.string.browse_filter),
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        // 整页翻译（2026-10-29：用户要求从列表第一行挪到标题栏）
        if (onTranslatePage != null) {
            if (translatingPage) {
                Box(modifier = Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                }
            } else {
                IconButton(onClick = onTranslatePage, enabled = translationEnabled, modifier = Modifier.size(40.dp)) {
                    Icon(
                        imageVector = Icons.Filled.Translate,
                        contentDescription = stringResource(R.string.browse_translate_page),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        // 排序
        var sortOpen by remember { mutableStateOf(false) }
        Box {
            IconButton(onClick = { sortOpen = true }, modifier = Modifier.size(40.dp)) {
                Icon(
                    Icons.Filled.Sort,
                    contentDescription = stringResource(R.string.browse_sort),
                    modifier = Modifier.size(20.dp),
                )
            }
            DropdownMenu(expanded = sortOpen, onDismissRequest = { sortOpen = false }) {
                sortOptions.forEach { s ->
                    DropdownMenuItem(
                        text = { Text(stringResource(s.labelRes)) },
                        onClick = {
                            sortOpen = false
                            onSortChange(s.id)
                        },
                        trailingIcon = {
                            if (sort == s.id) {
                                Icon(
                                    Icons.Filled.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        },
                    )
                }
            }
        }

        // 紧凑模式切换（图标本身也淡入淡出，否则点了之后只有列表在动）
        IconButton(onClick = { onCompactChange(!compact) }, modifier = Modifier.size(40.dp)) {
            AnimatedContent(
                targetState = compact,
                transitionSpec = { qkFadeThrough() },
                label = "browseCompactIcon",
            ) { isCompact ->
                Icon(
                    imageVector = if (isCompact) Icons.Filled.ViewAgenda else Icons.Filled.GridView,
                    contentDescription = if (isCompact) stringResource(R.string.browse_switch_to_cards)
                    else stringResource(R.string.browse_switch_to_compact),
                    modifier = Modifier.size(20.dp),
                    tint = if (isCompact) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * 紧凑列表行（2026-10-17 新增，用户要求「加一个更紧凑的展示方式」）。
 *
 * 每项高 72dp，显示 40dp 图标、单行简介和右侧安装按钮。
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun ProjectRowCompact(
    p: ProjectUi,
    onClick: () -> Unit,
    onInstall: () -> Unit,
    shared: SharedTransitionScope,
    anim: AnimatedVisibilityScope,
) {
    val pressSource = remember { MutableInteractionSource() }
    Card(
        onClick = onClick,
        interactionSource = pressSource,
        modifier = Modifier
            .fillMaxWidth()
            .height(72.dp)
            .pressScale(pressSource),
        shape = MaterialTheme.shapes.small,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = QkSpacing.sm, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ContentProjectIcon(
                p.iconUrl,
                with(shared) { Modifier.sharedElement(rememberSharedContentState("item-icon"), anim) }
                    .size(40.dp),
            )

            Spacer(Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = p.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = with(shared) { Modifier.sharedElement(rememberSharedContentState("item-title"), anim) },
                )
                Text(
                    text = p.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = with(shared) { Modifier.sharedElement(rememberSharedContentState("item-desc"), anim) },
                )
                // 作者与下载量拆成两个元素：作者没有对应物，跟卡片一起淡入淡出；
                // 下载量是共享元素，从卡片左下角飞到这里。
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "${p.author} · ",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Text(
                        text = fmtCount(p.downloads),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline,
                        maxLines = 1,
                        modifier = with(shared) {
                            Modifier.sharedElement(rememberSharedContentState("item-count"), anim)
                        },
                    )
                }
            }

            Spacer(Modifier.width(8.dp))

            // 安装：紧凑模式下用图标按钮（省宽度给标题）
            IconButton(
                onClick = onInstall,
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = stringResource(R.string.browse_install),
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}
