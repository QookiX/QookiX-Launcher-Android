package com.zhayi.qookix.compose.pages

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import com.zhayi.qookix.compose.ui.QkProgressBar
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zhayi.qookix.R
import com.zhayi.qookix.compose.ComposeMainActivity
import com.zhayi.qookix.compose.motion.QkMotionPolicy
import com.zhayi.qookix.compose.motion.QookiX
import com.zhayi.qookix.compose.theme.QkSpacing
import com.zhayi.qookix.compose.ui.QkButton
import com.zhayi.qookix.compose.ui.QkButtonTone
import com.zhayi.qookix.compose.ui.QkCard
import com.zhayi.qookix.compose.ui.QkCompactSearchField
import com.zhayi.qookix.compose.ui.QkFeedback
import com.zhayi.qookix.compose.ui.QkIconButton
import com.zhayi.qookix.compose.ui.QkTabContent
import com.zhayi.qookix.compose.ui.QkTabRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private fun formatSizeKb(bytes: Int): String =
    if (bytes >= 1024 * 1024) String.format("%.2f MB", bytes / 1048576.0)
    else "${(bytes / 1024).coerceAtLeast(1)} KB"

private fun validHttpUrl(raw: String): Boolean {
    val s = raw.trim()
    return (s.startsWith("https://", ignoreCase = true) || s.startsWith("http://", ignoreCase = true)) && s.length >= 10
}

/**
 * 社区按键布局市场标准内页（方案 A）：
 * - 复用启动器外壳（左侧导航栏 + 顶栏 `LauncherTopBar` + 氛围壁纸 + 磨砂卡片 + `QkFeedback` 提示条）；
 * - 静态索引优先 `jsDelivr` 秒出，后台静默探测 `GitHub Raw` 更新，输入搜索本地实时过滤；
 * - 投稿表单内嵌为同页左右分栏磨砂卡片，横竖屏均不溢出、不挡顶栏。
 */
@Composable
internal fun ControlLayoutMarketPage(
    account: QookixAccount,
    onRegisterToolbar: ((@Composable () -> Unit)?) -> Unit = {},
    onBackHandlerChanged: ((() -> Boolean)?) -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val user by account.user.collectAsState()
    val githubBound = user?.let { it.githubLogin.isNotBlank() && it.githubId > 0L } == true

    var tab by rememberSaveable { mutableIntStateOf(0) } // 0 = 社区市场, 1 = 我的投稿
    var submitting by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var sort by remember { mutableStateOf("latest") } // latest | downloads | favorites | buttons | name
    var category by remember { mutableStateOf("all") }
    var aspectRatio by remember { mutableStateOf("all") }
    var deviceQuery by remember { mutableStateOf("") }
    var authorFilter by remember { mutableStateOf("") }
    var filterOpen by remember { mutableStateOf(false) }
    var favoritesOnly by remember { mutableStateOf(false) }
    var allPublicItems by remember { mutableStateOf<List<SharedControlLayout>>(emptyList()) }
    var statsMap by remember { mutableStateOf<Map<String, LayoutStatsEntry>>(emptyMap()) }
    var favoriteIds by remember { mutableStateOf(readLocalLayoutFavorites(context)) }
    var importedMap by remember { mutableStateOf(readImportedLayoutsMap(context)) }
    var versionsTarget by remember { mutableStateOf<SharedControlLayout?>(null) }
    var detailTarget by remember { mutableStateOf<Pair<SharedControlLayout, Boolean>?>(null) }
    var reimportTarget by remember { mutableStateOf<Triple<SharedControlLayout, ImportedLayoutRecord, Boolean>?>(null) }
    var myItems by remember { mutableStateOf<List<SharedControlLayout>>(emptyList()) }
    var loadingPublic by remember { mutableStateOf(false) }
    var loadingMine by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var busyId by remember { mutableStateOf<String?>(null) }
    var loginOpen by remember { mutableStateOf(false) }
    var githubBindOpen by remember { mutableStateOf(false) }

    // 投稿 / 发布更新表单状态提升到外层，便于顶栏按钮触发提交
    val localLayoutNames = remember(submitting) { readLocalControlLayoutNames(context) }
    var selectedLocal by remember(localLayoutNames) {
        mutableStateOf(
            localLayoutNames.firstOrNull { !it.equals("default", true) } ?: localLayoutNames.firstOrNull().orEmpty(),
        )
    }
    var updatingItem by remember { mutableStateOf<SharedControlLayout?>(null) }
    var submitTitle by remember { mutableStateOf("") }
    LaunchedEffect(selectedLocal, updatingItem) {
        if (updatingItem == null && submitTitle.isBlank()) {
            submitTitle = selectedLocal
        }
    }
    var submitDesc by remember { mutableStateOf("") }
    var submitCategory by remember { mutableStateOf("general") }
    var attachDevice by remember { mutableStateOf(true) }
    val currentDevice = remember(context) { readCurrentDeviceInfo(context) }
    var submitChangelog by remember { mutableStateOf("") }
    var submitSourceType by remember { mutableStateOf("original") }
    var submitSourceUrl by remember { mutableStateOf("") }
    var uploading by remember { mutableStateOf(false) }

    val mergedIds = remember(allPublicItems) { allPublicItems.map { it.id }.toSet() }
    val availableDevices = remember(allPublicItems) {
        allPublicItems.mapNotNull { it.deviceModel.trim().takeIf(String::isNotEmpty) }.distinct().sorted()
    }
    val availableAuthors = remember(allPublicItems) {
        allPublicItems.mapNotNull { item ->
            val key = item.githubLogin.ifBlank { item.qookixUsername.ifBlank { item.author } }.trim()
            if (key.isEmpty()) null else key to item.authorSummary
        }.distinctBy { it.first.lowercase() }.sortedBy { it.second.lowercase() }
    }
    val activeFilterCount = (if (category != "all") 1 else 0) +
        (if (aspectRatio != "all") 1 else 0) +
        (if (deviceQuery.isNotBlank()) 1 else 0) +
        (if (authorFilter.isNotBlank()) 1 else 0) +
        (if (favoritesOnly) 1 else 0)
    val filteredPublic = remember(allPublicItems, query, sort, statsMap, favoriteIds, favoritesOnly, category, aspectRatio, deviceQuery, authorFilter) {
        filterAndSortLayouts(allPublicItems, query, sort, statsMap, favoriteIds, favoritesOnly, category, aspectRatio, deviceQuery, authorFilter)
    }
    val sourceValid = submitSourceType == "original" || validHttpUrl(submitSourceUrl)
    val canSubmit = selectedLocal.isNotBlank() && submitTitle.isNotBlank() && sourceValid && !uploading

    fun loadPublic() {
        scope.launch {
            loadingPublic = true
            error = null
            val res = runCatching { fetchStaticCommunityIndex() }
            res.onSuccess { idx ->
                allPublicItems = idx.items
                loadingPublic = false
                // 并行从 jsDelivr @stats 分支拉取轻量下载/收藏统计（零源站读流量）
                launch {
                    runCatching { fetchStaticLayoutStats() }.onSuccess { statsMap = it }
                }
                // 后台静默探测 GitHub Raw 是否有比 CDN 更新的版本，不阻塞首屏
                launch {
                    val newer = fetchNewerStaticIndexFromRaw(idx.updatedAt)
                    if (newer != null) allPublicItems = newer.items
                }
            }.onFailure { err ->
                error = qookixLayoutErrorText(context, err)
                loadingPublic = false
            }
        }
    }

    fun loadMine() {
        if (user == null) {
            myItems = emptyList()
            return
        }
        scope.launch {
            loadingMine = true
            error = null
            runCatching { account.listMyControlLayouts() }
                .onSuccess { myItems = it }
                .onFailure { error = qookixLayoutErrorText(context, it) }
            loadingMine = false
        }
    }

    fun downloadAndSave(
        item: SharedControlLayout,
        fromMySubmission: Boolean,
        revision: Int? = null,
        overwriteName: String? = null,
        adaptMode: LayoutAdaptMode = LayoutAdaptMode.CLASSIC_DP,
    ) {
        val targetRev = revision ?: item.revision
        scope.launch {
            busyId = item.id
            runCatching {
                val (name, rawJson) = if (fromMySubmission) {
                    account.downloadMyControlLayout(item.id)
                } else {
                    downloadStaticCommunityLayout(item, revision)
                }
                val dm = context.resources.displayMetrics
                val refW = maxOf(dm.widthPixels, dm.heightPixels) / dm.density
                val refH = minOf(dm.widthPixels, dm.heightPixels) / dm.density
                val adapted = adaptLayoutJson(rawJson, adaptMode, refW, refH)
                withContext(Dispatchers.IO) { saveDownloadedControlLayout(context, name, adapted, overwriteName) }
            }.onSuccess { savedName ->
                saveImportedLayoutRecord(context, item.id, savedName, targetRev)
                importedMap = readImportedLayoutsMap(context)
                if (!fromMySubmission) {
                    val prev = statsMap[item.id] ?: LayoutStatsEntry(item.downloads, item.favorites)
                    statsMap = statsMap + (item.id to prev.copy(downloads = prev.downloads + 1L))
                    launch { reportCommunityLayoutDownload(account, item.id) }
                }
                (context as? ComposeMainActivity)?.controlEditorReturnTick?.let { it.value++ }
                QkFeedback.show(context.getString(R.string.layout_market_imported, savedName))
            }.onFailure { err ->
                QkFeedback.showError(qookixLayoutErrorText(context, err))
            }
            busyId = null
        }
    }

    fun toggleFavorite(item: SharedControlLayout) {
        if (user == null) {
            QkFeedback.show(context.getString(R.string.layout_market_fav_need_login))
            loginOpen = true
            return
        }
        val wasFav = item.id in favoriteIds
        val wantFav = !wasFav
        // 乐观更新本地收藏集合与数字
        val nextFavs = if (wantFav) favoriteIds + item.id else favoriteIds - item.id
        favoriteIds = nextFavs
        saveLocalLayoutFavorites(context, nextFavs)
        val prev = statsMap[item.id] ?: LayoutStatsEntry(item.downloads, item.favorites)
        statsMap = statsMap + (item.id to prev.copy(favorites = (prev.favorites + if (wantFav) 1L else -1L).coerceAtLeast(0L)))
        scope.launch {
            runCatching { account.toggleLayoutFavorite(item.id, wantFav) }
                .onSuccess { (serverFav, serverCount) ->
                    val synced = if (serverFav) favoriteIds + item.id else favoriteIds - item.id
                    favoriteIds = synced
                    saveLocalLayoutFavorites(context, synced)
                    val cur = statsMap[item.id] ?: LayoutStatsEntry(item.downloads, item.favorites)
                    statsMap = statsMap + (item.id to cur.copy(favorites = serverCount))
                }
                .onFailure {
                    // 失败回滚
                    val rollback = if (wasFav) favoriteIds + item.id else favoriteIds - item.id
                    favoriteIds = rollback
                    saveLocalLayoutFavorites(context, rollback)
                    statsMap = statsMap + (item.id to prev)
                    QkFeedback.showError(qookixLayoutErrorText(context, it))
                }
        }
    }

    fun openUpdate(item: SharedControlLayout) {
        updatingItem = item
        submitTitle = item.name
        submitDesc = item.description
        submitCategory = item.category.ifBlank { "general" }
        submitSourceType = item.sourceType
        submitSourceUrl = item.sourceUrl
        submitChangelog = ""
        submitting = true
    }

    fun openRealPreview(item: SharedControlLayout, fromMySubmission: Boolean) {
        if (busyId != null) return
        scope.launch {
            busyId = item.id
            runCatching { launchReadOnlyLayoutPreview(context, item, fromMySubmission, account) }
                .onFailure { QkFeedback.showError(qookixLayoutErrorText(context, it)) }
            busyId = null
        }
    }

    fun doSubmit() {
        val file = File(context.filesDir, "controlmap/$selectedLocal.json")
        if (!file.isFile) {
            QkFeedback.showError(context.getString(R.string.app_import_layout_not_found))
            return
        }
        if (!sourceValid) {
            QkFeedback.showError(context.getString(R.string.layout_market_invalid_source_url))
            return
        }
        scope.launch {
            uploading = true
            runCatching {
                val raw = withContext(Dispatchers.IO) { file.readText(Charsets.UTF_8) }
                account.uploadControlLayout(
                    name = submitTitle.ifBlank { selectedLocal },
                    description = submitDesc,
                    sourceType = submitSourceType,
                    sourceUrl = if (submitSourceType == "repost") submitSourceUrl.trim() else "",
                    rawJson = raw,
                    existingId = updatingItem?.id,
                    changelog = submitChangelog,
                    category = submitCategory,
                    deviceInfo = if (attachDevice) currentDevice else null,
                )
            }.onSuccess { item ->
                val msg = if (item.prNumber > 0) {
                    context.getString(R.string.layout_market_uploaded_pr, item.prNumber)
                } else {
                    context.getString(R.string.layout_market_uploaded_pending)
                }
                QkFeedback.show(msg)
                updatingItem = null
                submitDesc = ""
                submitChangelog = ""
                submitSourceUrl = ""
                submitSourceType = "original"
                submitting = false
                tab = 1
                loadMine()
            }.onFailure { err ->
                QkFeedback.showError(qookixLayoutErrorText(context, err))
            }
            uploading = false
        }
    }

    LaunchedEffect(Unit) { loadPublic() }
    LaunchedEffect(user) {
        if (user != null) {
            loadMine()
            launch {
                runCatching { account.listMyLayoutFavoriteIds() }.onSuccess { ids ->
                    favoriteIds = ids
                    saveLocalLayoutFavorites(context, ids)
                }
            }
        } else {
            myItems = emptyList()
        }
    }

    // 顶栏返回箭头 + 系统返回手势统一收口：投稿页返回布局市场，市场页再返回实例按键页
    val loading = if (tab == 0) loadingPublic else loadingMine
    SideEffect {
        onBackHandlerChanged(
            if (submitting) {
                {
                    if (!uploading) submitting = false
                    true
                }
            } else {
                null
            },
        )
        onRegisterToolbar {
            AnimatedContent(
                targetState = submitting,
                modifier = Modifier.fillMaxWidth().clipToBounds(),
                transitionSpec = {
                    if (!QkMotionPolicy.animationsEnabled) {
                        EnterTransition.None togetherWith ExitTransition.None
                    } else {
                        val dir = if (targetState) 1 else -1
                        (slideInHorizontally(QookiX.fastSpatialSpec()) { dir * it / 6 } +
                            fadeIn(QookiX.fastEffectsSpec())) togetherWith
                            (slideOutHorizontally(QookiX.fastEffectsSpec()) { -dir * it / 6 } +
                                fadeOut(QookiX.fastEffectsSpec()))
                    }
                },
                label = "layoutMarketToolbar",
            ) { isSubmit ->
                if (isSubmit) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                    ) {
                        val upd = updatingItem
                        Text(
                            text = if (upd != null) stringResource(R.string.layout_market_update_title, upd.revision + 1)
                            else stringResource(R.string.layout_market_upload_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        QkButton(
                            text = stringResource(R.string.layout_market_upload_confirm),
                            onClick = ::doSubmit,
                            tone = QkButtonTone.Filled,
                            enabled = canSubmit,
                            loading = uploading,
                            compact = true,
                        )
                    }
                } else {
                    LayoutMarketToolbar(
                        query = query,
                        onQueryChange = { query = it.take(40) },
                        sort = sort,
                        onSortChange = { sort = it },
                        activeFilterCount = activeFilterCount,
                        onOpenFilter = { filterOpen = true },
                        loading = loading,
                        onRefresh = { if (tab == 0) loadPublic() else loadMine() },
                        showSubmit = user != null,
                        onOpenSubmit = {
                            updatingItem = null
                            submitChangelog = ""
                            if (githubBound) submitting = true else githubBindOpen = true
                        },
                    )
                }
            }
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            onBackHandlerChanged(null)
            onRegisterToolbar(null)
        }
    }

    if (loginOpen) {
        QookixLoginDialog(account) { loginOpen = false }
    }
    if (githubBindOpen) {
        QookixGitHubBindDialog(
            account = account,
            onBound = {
                githubBindOpen = false
                loadMine()
            },
            onDismiss = { githubBindOpen = false },
        )
    }

    fun requestImport(item: SharedControlLayout, fromMySubmission: Boolean) {
        val existing = importedMap[item.id]
        if (!fromMySubmission && existing != null) {
            reimportTarget = Triple(item, existing, fromMySubmission)
        } else {
            downloadAndSave(item, fromMySubmission = fromMySubmission)
        }
    }

    versionsTarget?.let { target ->
        LayoutVersionsDialog(
            item = target,
            importedRev = importedMap[target.id]?.revision,
            busy = busyId == target.id,
            onImportVersion = { rev ->
                versionsTarget = null
                downloadAndSave(target, fromMySubmission = false, revision = rev)
            },
            onDismiss = { versionsTarget = null },
        )
    }

    detailTarget?.let { (target, isMine) ->
        val st = statsMap[target.id]
        LayoutDetailDialog(
            item = target,
            downloads = st?.downloads ?: target.downloads,
            favorites = st?.favorites ?: target.favorites,
            busy = busyId == target.id,
            sizeText = formatSizeKb(target.rawSize.takeIf { it > 0 } ?: target.compressedSize),
            onPreview = {
                detailTarget = null
                openRealPreview(target, fromMySubmission = isMine)
            },
            onImport = {
                detailTarget = null
                requestImport(target, fromMySubmission = isMine)
            },
            onOpenVersions = if (!isMine && target.versions.size > 1) {
                {
                    detailTarget = null
                    versionsTarget = target
                }
            } else {
                null
            },
            onOpenUrl = { url -> openExternalHttpUrl(context, url) },
            onDismiss = { detailTarget = null },
        )
    }

    LayoutMarketFilterSheet(
        visible = filterOpen,
        onDismiss = { filterOpen = false },
        category = category,
        onCategoryChange = { category = it },
        aspectRatio = aspectRatio,
        onAspectRatioChange = { aspectRatio = it },
        deviceQuery = deviceQuery,
        onDeviceQueryChange = { deviceQuery = it.take(40) },
        availableDevices = availableDevices,
        authorFilter = authorFilter,
        onAuthorFilterChange = { authorFilter = it },
        availableAuthors = availableAuthors,
        myDevice = currentDevice,
        favoritesOnly = favoritesOnly,
        onFavoritesOnlyChange = { favoritesOnly = it },
        onReset = {
            category = "all"
            aspectRatio = "all"
            deviceQuery = ""
            authorFilter = ""
            favoritesOnly = false
        },
    )

    reimportTarget?.let { (target, existing, isMine) ->
        LayoutReimportDialog(
            item = target,
            existing = existing,
            onOverwrite = { mode ->
                reimportTarget = null
                downloadAndSave(target, fromMySubmission = isMine, overwriteName = existing.localName, adaptMode = mode)
            },
            onSaveCopy = { mode ->
                reimportTarget = null
                downloadAndSave(target, fromMySubmission = isMine, adaptMode = mode)
            },
            onDismiss = { reimportTarget = null },
        )
    }

    val labels = listOf(
        stringResource(R.string.layout_market_tab_public),
        stringResource(R.string.layout_market_tab_mine),
    )
    val selectedTab = tab.coerceIn(0, labels.lastIndex)
    val pager = rememberPagerState(initialPage = selectedTab) { labels.size }
    val selectTab: (Int) -> Unit = {
        tab = it
        if (it == 1 && user != null && myItems.isEmpty() && !loadingMine) loadMine()
    }

    AnimatedContent(
        targetState = submitting,
        modifier = Modifier.fillMaxSize(),
        transitionSpec = {
            if (!QkMotionPolicy.animationsEnabled) {
                EnterTransition.None togetherWith ExitTransition.None
            } else {
                val dir = if (targetState) 1 else -1
                (slideInHorizontally(QookiX.fastSpatialSpec()) { dir * it / 5 } +
                    fadeIn(QookiX.fastEffectsSpec())) togetherWith
                    (slideOutHorizontally(QookiX.fastEffectsSpec()) { -dir * it / 5 } +
                        fadeOut(QookiX.fastEffectsSpec()))
            }
        },
        label = "layoutMarketBody",
    ) { isSubmit ->
        if (isSubmit) {
            SubmitLayoutInShell(
                localLayoutNames = localLayoutNames,
                selected = selectedLocal,
                onSelect = { selectedLocal = it },
                title = submitTitle,
                onTitleChange = { submitTitle = it.take(40) },
                desc = submitDesc,
                onDescChange = { submitDesc = it.take(200) },
                category = submitCategory,
                onCategoryChange = { submitCategory = it },
                attachDevice = attachDevice,
                onAttachDeviceChange = { attachDevice = it },
                deviceInfo = currentDevice,
                changelog = submitChangelog,
                onChangelogChange = { submitChangelog = it.take(200) },
                isUpdate = updatingItem != null,
                sourceType = submitSourceType,
                onSourceTypeChange = { submitSourceType = it },
                sourceUrl = submitSourceUrl,
                onSourceUrlChange = { submitSourceUrl = it.take(300) },
                uploading = uploading,
            )
        } else Column(modifier = Modifier.fillMaxSize()) {
        QkTabRow(
            labels = labels,
            selectedIndex = selectedTab,
            onSelect = selectTab,
            minTabWidth = 76,
            pagerState = pager,
        )
        if (loading) {
            Box(
                modifier = Modifier.fillMaxWidth().padding(vertical = QkSpacing.sm),
                contentAlignment = Alignment.Center,
            ) {
                com.zhayi.qookix.compose.ui.QkShapeLoadingIndicator(size = 28.dp)
            }
        }
        if (selectedTab == 0 && authorFilter.isNotBlank()) {
            val authorLabel = availableAuthors.firstOrNull { it.first.equals(authorFilter, ignoreCase = true) }?.second ?: authorFilter
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = QkSpacing.lg, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs),
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.clip(RoundedCornerShape(999.dp)).clickable { authorFilter = "" },
                ) {
                    Text(
                        text = stringResource(R.string.layout_market_filter_author_chip, authorLabel) + "  ×",
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
        }
        error?.let {
            Text(
                text = it,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = QkSpacing.lg, vertical = QkSpacing.xxs),
            )
        }
        QkTabContent(
            tabs = labels.indices.toList(),
            selected = selectedTab,
            onSelect = selectTab,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            pagerState = pager,
        ) { page ->
            when {
                page == 1 && user == null -> MarketCenterPrompt(
                    text = stringResource(R.string.layout_market_login_hint),
                    buttonText = stringResource(R.string.layout_market_login_btn),
                    onClick = { loginOpen = true },
                )
                page == 1 && !githubBound -> MarketCenterPrompt(
                    text = stringResource(R.string.layout_market_bind_github_hint),
                    buttonText = stringResource(R.string.layout_market_bind_github_btn),
                    onClick = { githubBindOpen = true },
                )
                else -> {
                    val list = if (page == 0) filteredPublic else myItems
                    val pageLoading = if (page == 0) loadingPublic else loadingMine
                    if (!pageLoading && list.isEmpty()) {
                        val isFiltered = page == 0 && (activeFilterCount > 0 || query.isNotBlank()) && allPublicItems.isNotEmpty()
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(QkSpacing.sm),
                                modifier = Modifier.padding(QkSpacing.lg),
                            ) {
                                Text(
                                    text = stringResource(
                                        when {
                                            isFiltered -> R.string.layout_market_empty_filtered
                                            page == 0 -> R.string.layout_market_empty_public
                                            else -> R.string.layout_market_empty_mine
                                        },
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (isFiltered) {
                                    QkButton(
                                        text = stringResource(R.string.layout_market_clear_filters),
                                        onClick = {
                                            query = ""
                                            category = "all"
                                            aspectRatio = "all"
                                            deviceQuery = ""
                                            authorFilter = ""
                                            favoritesOnly = false
                                        },
                                        tone = QkButtonTone.Tonal,
                                        compact = true,
                                    )
                                }
                            }
                        }
                    } else {
                        LazyVerticalStaggeredGrid(
                            columns = StaggeredGridCells.Adaptive(minSize = 320.dp),
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = QkSpacing.lg, vertical = QkSpacing.sm),
                            horizontalArrangement = Arrangement.spacedBy(QkSpacing.sm),
                            verticalItemSpacing = QkSpacing.sm,
                        ) {
                            items(list, key = { it.id }) { item ->
                                val st = statsMap[item.id]
                                LayoutMarketCard(
                                    item = item,
                                    isMineTab = page == 1,
                                    isMergedLive = item.id in mergedIds,
                                    downloads = st?.downloads ?: item.downloads,
                                    favorites = st?.favorites ?: item.favorites,
                                    isFavorited = item.id in favoriteIds,
                                    importedRev = importedMap[item.id]?.revision,
                                    busy = busyId == item.id,
                                    onCardClick = { openRealPreview(item, fromMySubmission = page == 1) },
                                    onOpenDetail = { detailTarget = item to (page == 1) },
                                    onAuthorClick = if (page == 0) {
                                        {
                                            val key = item.githubLogin.ifBlank { item.qookixUsername.ifBlank { item.author } }.trim()
                                            if (key.isNotEmpty()) {
                                                authorFilter = if (authorFilter.equals(key, ignoreCase = true)) "" else key
                                            }
                                        }
                                    } else null,
                                    onImport = { requestImport(item, fromMySubmission = page == 1) },
                                    onToggleFavorite = { toggleFavorite(item) },
                                    onOpenVersions = if (page == 0 && item.versions.size > 1) ({ versionsTarget = item }) else null,
                                    onUpdate = if (page == 1 && githubBound) ({ openUpdate(item) }) else null,
                                    onOpenUrl = { url -> openExternalHttpUrl(context, url) },
                                    onDelete = if (page == 1) {
                                        {
                                            scope.launch {
                                                busyId = item.id
                                                runCatching { account.deleteCloudControlLayout(item.id) }
                                                    .onSuccess {
                                                        myItems = myItems.filterNot { it.id == item.id }
                                                        QkFeedback.show(context.getString(R.string.layout_market_deleted))
                                                    }
                                                    .onFailure { QkFeedback.showError(qookixLayoutErrorText(context, it)) }
                                                busyId = null
                                            }
                                        }
                                    } else null,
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
private fun LayoutMarketToolbar(
    query: String,
    onQueryChange: (String) -> Unit,
    sort: String,
    onSortChange: (String) -> Unit,
    activeFilterCount: Int,
    onOpenFilter: () -> Unit,
    loading: Boolean,
    onRefresh: () -> Unit,
    showSubmit: Boolean,
    onOpenSubmit: () -> Unit,
) {
    val focusManager = LocalFocusManager.current
    var sortOpen by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(QkSpacing.xxs),
    ) {
        Text(
            text = stringResource(R.string.layout_market_btn),
            modifier = Modifier.padding(end = QkSpacing.xs),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        QkCompactSearchField(
            value = query,
            onValueChange = onQueryChange,
            placeholder = stringResource(R.string.layout_market_search_hint),
            modifier = Modifier.weight(1f),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
        )
        BadgedBox(
            badge = {
                if (activeFilterCount > 0) {
                    Badge { Text(activeFilterCount.toString()) }
                }
            },
        ) {
            QkIconButton(
                icon = Icons.Filled.FilterList,
                contentDescription = stringResource(R.string.browse_filter),
                onClick = onOpenFilter,
            )
        }
        QkIconButton(
            icon = Icons.Filled.Refresh,
            contentDescription = stringResource(R.string.qookix_account_refresh),
            onClick = onRefresh,
            enabled = !loading,
        )
        Box {
            QkIconButton(
                icon = Icons.AutoMirrored.Filled.Sort,
                contentDescription = stringResource(R.string.browse_sort),
                onClick = { sortOpen = true },
            )
            DropdownMenu(expanded = sortOpen, onDismissRequest = { sortOpen = false }) {
                listOf(
                    "latest" to R.string.layout_market_sort_latest,
                    "downloads" to R.string.layout_market_sort_downloads,
                    "favorites" to R.string.layout_market_sort_favorites,
                    "buttons" to R.string.layout_market_sort_buttons,
                    "name" to R.string.layout_market_sort_name,
                ).forEach { (id, labelRes) ->
                    DropdownMenuItem(
                        text = { Text(stringResource(labelRes)) },
                        onClick = {
                            sortOpen = false
                            onSortChange(id)
                        },
                        trailingIcon = {
                            if (sort == id) {
                                Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                        },
                    )
                }
            }
        }
        if (showSubmit) {
            QkButton(
                text = stringResource(R.string.layout_market_upload_btn),
                onClick = onOpenSubmit,
                tone = QkButtonTone.Tonal,
                icon = Icons.Filled.Upload,
                compact = true,
            )
        }
    }
}

@Composable
private fun MarketCenterPrompt(text: String, buttonText: String, onClick: () -> Unit) {
    Box(modifier = Modifier.fillMaxSize().padding(QkSpacing.lg), contentAlignment = Alignment.Center) {
        QkCard(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(QkSpacing.sm),
            ) {
                Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                QkButton(text = buttonText, onClick = onClick, tone = QkButtonTone.Filled, compact = true)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LayoutMarketCard(
    item: SharedControlLayout,
    isMineTab: Boolean,
    isMergedLive: Boolean,
    downloads: Long,
    favorites: Long,
    isFavorited: Boolean,
    importedRev: Int?,
    busy: Boolean,
    onCardClick: () -> Unit,
    onOpenDetail: () -> Unit,
    onAuthorClick: (() -> Unit)?,
    onImport: () -> Unit,
    onToggleFavorite: () -> Unit,
    onOpenVersions: (() -> Unit)?,
    onUpdate: (() -> Unit)?,
    onOpenUrl: (String) -> Unit,
    onDelete: (() -> Unit)?,
) {
    val hasUpdate = !isMineTab && importedRev != null && item.revision > importedRev
    val isAlreadyLatest = !isMineTab && importedRev != null && !hasUpdate
    QkCard(
        onClick = onCardClick,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentPadding = PaddingValues(horizontal = QkSpacing.md, vertical = QkSpacing.sm),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(QkSpacing.xs)) {
            // ── 顶部：标题 + 轻量版本号，右侧仅放一个状态/来源文字 ──
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs),
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Text(
                        text = "v${item.revision}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline,
                    )
                    SmallTag(
                        text = stringResource(layoutCategoryLabelRes(item.category)),
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    )
                }
                if (isMineTab) {
                    val effectiveStatus = if (isMergedLive && item.status == "pr_open") "merged" else item.status
                    val statusRes = when (effectiveStatus) {
                        "pending" -> R.string.layout_market_status_pending
                        "pr_open" -> R.string.layout_market_status_pr_open
                        "merged" -> R.string.layout_market_status_merged
                        "rejected" -> R.string.layout_market_status_rejected
                        "hidden" -> R.string.layout_market_status_hidden
                        else -> R.string.layout_market_status_published
                    }
                    SmallTag(
                        text = stringResource(statusRes),
                        containerColor = when (effectiveStatus) {
                            "rejected", "hidden" -> MaterialTheme.colorScheme.errorContainer
                            "pending" -> MaterialTheme.colorScheme.tertiaryContainer
                            "merged" -> MaterialTheme.colorScheme.secondaryContainer
                            else -> MaterialTheme.colorScheme.primaryContainer
                        },
                    )
                } else if (hasUpdate) {
                    SmallTag(
                        text = stringResource(R.string.layout_market_ver_update_badge, item.revision),
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    )
                } else if (importedRev != null) {
                    Text(
                        text = stringResource(R.string.layout_market_ver_installed),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                } else {
                    Text(
                        text = stringResource(
                            if (item.sourceType == "repost") R.string.layout_market_source_repost
                            else R.string.layout_market_source_original,
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline,
                    )
                }
            }

            // ── 中部：简介 + 作者行（完整显示 GitHub 名，可点击按作者筛选） + 规格/机型行 ──
            if (item.description.isNotBlank()) {
                Text(
                    text = item.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = item.authorSummary,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (onAuthorClick != null) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .clip(RoundedCornerShape(4.dp))
                        .let { m -> if (onAuthorClick != null) m.clickable(onClick = onAuthorClick) else m }
                        .padding(vertical = 1.dp),
                )
                if (item.sourceType == "repost" && item.sourceUrl.isNotBlank()) {
                    Text(
                        text = stringResource(R.string.layout_market_source_link_open),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .clickable { onOpenUrl(item.sourceUrl) }
                            .padding(horizontal = 4.dp, vertical = 1.dp),
                    )
                }
            }
            val specLine = listOfNotNull(
                "${item.buttons} 键",
                formatSizeKb(item.rawSize.takeIf { it > 0 } ?: item.compressedSize),
                item.aspectRatio.takeIf(String::isNotBlank)?.let {
                    if (it == "tablet") stringResource(R.string.layout_market_ratio_tablet) else it
                },
                item.deviceModel.takeIf(String::isNotBlank),
                item.screenRes.takeIf(String::isNotBlank),
            ).joinToString(" · ")
            Text(
                text = specLine,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            if (isMineTab && item.aiConfidence > 0) {
                val riskText = item.aiRiskLevel.ifBlank { "low" }
                val noteSuffix = if (item.aiRiskNote.isNotBlank()) " · ${item.aiRiskNote}" else ""
                Text(
                    text = stringResource(R.string.layout_market_ai_risk, item.aiConfidence, riskText) + noteSuffix,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (riskText == "high" || riskText == "medium") MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (isMineTab && item.rejectReason.isNotBlank()) {
                Text(
                    text = stringResource(R.string.layout_market_reject_reason, item.rejectReason),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (isMineTab && item.prError.isNotBlank()) {
                Text(
                    text = stringResource(R.string.layout_market_pr_error, item.prError),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))

            // ── 底部操作栏：我的投稿里把 PR 链接与统计放独立一行，避免窄卡上竖排换行 ──
            if (isMineTab) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            Icons.Filled.Download,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = formatCompactCount(downloads),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    if (item.prUrl.isNotBlank() && item.prNumber > 0) {
                        Text(
                            text = stringResource(R.string.layout_market_pr_open_btn, item.prNumber),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .clickable { onOpenUrl(item.prUrl) }
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                        )
                    }
                }
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    QkButton(
                        text = stringResource(R.string.layout_market_detail_btn),
                        onClick = onOpenDetail,
                        tone = QkButtonTone.Text,
                        compact = true,
                    )
                    if (onUpdate != null) {
                        QkButton(
                            text = stringResource(R.string.layout_market_update_btn),
                            onClick = onUpdate,
                            tone = QkButtonTone.Text,
                            compact = true,
                        )
                    }
                    if (onDelete != null) {
                        QkButton(
                            text = stringResource(R.string.ingame_quick_input_delete),
                            onClick = onDelete,
                            tone = QkButtonTone.Text,
                            enabled = !busy,
                            compact = true,
                        )
                    }
                    QkButton(
                        text = stringResource(R.string.layout_market_import_btn),
                        onClick = onImport,
                        tone = QkButtonTone.Tonal,
                        enabled = !busy,
                        loading = busy,
                        compact = true,
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                Icons.Filled.Download,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = formatCompactCount(downloads),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable(onClick = onToggleFavorite)
                                .padding(horizontal = 6.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = if (isFavorited) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp),
                                tint = if (isFavorited) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = formatCompactCount(favorites),
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isFavorited) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                    QkButton(
                        text = stringResource(R.string.layout_market_detail_btn),
                        onClick = onOpenDetail,
                        tone = QkButtonTone.Text,
                        compact = true,
                    )
                    if (onOpenVersions != null) {
                        QkButton(
                            text = stringResource(R.string.layout_market_versions_btn),
                            onClick = onOpenVersions,
                            tone = QkButtonTone.Text,
                            compact = true,
                        )
                    }
                    QkButton(
                        text = when {
                            hasUpdate -> stringResource(R.string.layout_market_update_action, item.revision)
                            isAlreadyLatest -> stringResource(R.string.layout_market_ver_installed)
                            else -> stringResource(R.string.layout_market_import_btn)
                        },
                        onClick = onImport,
                        tone = when {
                            hasUpdate -> QkButtonTone.Filled
                            isAlreadyLatest -> QkButtonTone.Outlined
                            else -> QkButtonTone.Tonal
                        },
                        enabled = !busy,
                        loading = busy,
                        compact = true,
                    )
                }
            }
        }
    }
}

@Composable
private fun SmallTag(text: String, containerColor: androidx.compose.ui.graphics.Color) {
    Surface(shape = MaterialTheme.shapes.small, color = containerColor) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

/**
 * 同外壳内的投稿表单页：横屏双磨砂卡片左右分栏（对齐账号页风格），竖屏单卡片可滚。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SubmitLayoutInShell(
    localLayoutNames: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
    title: String,
    onTitleChange: (String) -> Unit,
    desc: String,
    onDescChange: (String) -> Unit,
    category: String,
    onCategoryChange: (String) -> Unit,
    attachDevice: Boolean,
    onAttachDeviceChange: (Boolean) -> Unit,
    deviceInfo: LayoutDeviceInfo,
    changelog: String,
    onChangelogChange: (String) -> Unit,
    isUpdate: Boolean,
    sourceType: String,
    onSourceTypeChange: (String) -> Unit,
    sourceUrl: String,
    onSourceUrlChange: (String) -> Unit,
    uploading: Boolean,
) {
    val imeOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    Column(modifier = Modifier.fillMaxSize()) {
        if (uploading) QkProgressBar(progress = null)
        BoxWithConstraints(
            modifier = Modifier.weight(1f).fillMaxWidth().padding(
                horizontal = QkSpacing.md,
                vertical = if (imeOpen) 4.dp else QkSpacing.md,
            ),
        ) {
            val compactIme = imeOpen && maxHeight < 180.dp
            // 保持 wide 只依赖宽度，避免键盘弹出时把 formCard 从 Row 切到 else 导致重建、输入框失焦收起输入法。
            val wide = maxWidth >= 560.dp
            val formCard: @Composable (Modifier) -> Unit = { mod ->
                QkCard(
                    modifier = mod,
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    contentPadding = if (compactIme) PaddingValues(horizontal = QkSpacing.sm, vertical = 4.dp) else PaddingValues(QkSpacing.md),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(if (compactIme) 4.dp else QkSpacing.sm),
                    ) {
                        if (!wide && !compactIme) {
                            Text(
                                text = stringResource(R.string.layout_market_pick_local),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                                verticalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                            ) {
                                localLayoutNames.forEach { name ->
                                    QkButton(
                                        text = name,
                                        onClick = { onSelect(name) },
                                        tone = if (selected == name) QkButtonTone.Tonal else QkButtonTone.Outlined,
                                        compact = true,
                                    )
                                }
                            }
                        }
                        // 所有输入框在键盘弹出时保持挂载且 singleLine 不动态切换，防止 InputConnection 被销毁导致键盘瞬缩。
                        OutlinedTextField(
                            value = title,
                            onValueChange = onTitleChange,
                            label = { Text(stringResource(R.string.layout_market_name_label)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = desc,
                            onValueChange = onDescChange,
                            label = { Text(stringResource(R.string.layout_market_desc_label)) },
                            maxLines = 3,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (isUpdate) {
                            OutlinedTextField(
                                value = changelog,
                                onValueChange = onChangelogChange,
                                label = { Text(stringResource(R.string.layout_market_changelog_label)) },
                                maxLines = 2,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        if (!compactIme) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                                verticalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                                itemVerticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = stringResource(R.string.layout_market_cat_label),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                LAYOUT_CATEGORIES.filter { it.first != "all" }.forEach { (id, labelRes) ->
                                    QkButton(
                                        text = stringResource(labelRes),
                                        onClick = { onCategoryChange(id) },
                                        tone = if (category == id) QkButtonTone.Tonal else QkButtonTone.Outlined,
                                        compact = true,
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { onAttachDeviceChange(!attachDevice) },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(checked = attachDevice, onCheckedChange = onAttachDeviceChange)
                                Text(
                                    text = stringResource(R.string.layout_market_attach_device, deviceInfo.model, deviceInfo.aspectRatio),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                            ) {
                                Text(
                                    text = stringResource(R.string.layout_market_source_type_label),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                QkButton(
                                    text = stringResource(R.string.layout_market_source_original),
                                    onClick = { onSourceTypeChange("original") },
                                    tone = if (sourceType == "original") QkButtonTone.Tonal else QkButtonTone.Outlined,
                                    compact = true,
                                )
                                QkButton(
                                    text = stringResource(R.string.layout_market_source_repost),
                                    onClick = { onSourceTypeChange("repost") },
                                    tone = if (sourceType == "repost") QkButtonTone.Tonal else QkButtonTone.Outlined,
                                    compact = true,
                                )
                            }
                        }
                        if (sourceType == "repost") {
                            OutlinedTextField(
                                value = sourceUrl,
                                onValueChange = onSourceUrlChange,
                                label = { Text(stringResource(R.string.layout_market_source_url_label)) },
                                singleLine = true,
                                isError = sourceUrl.isNotBlank() && !validHttpUrl(sourceUrl),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }

            if (wide) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(QkSpacing.md),
                ) {
                    if (!compactIme) {
                        QkCard(
                            modifier = Modifier.weight(0.35f).fillMaxHeight(),
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                        ) {
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                            ) {
                                Text(
                                    text = stringResource(R.string.layout_market_pick_local),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                LazyColumn(
                                    modifier = Modifier.weight(1f).fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                                ) {
                                    items(localLayoutNames, key = { it }) { name ->
                                        QkButton(
                                            text = name,
                                            onClick = { onSelect(name) },
                                            tone = if (selected == name) QkButtonTone.Tonal else QkButtonTone.Outlined,
                                            modifier = Modifier.fillMaxWidth(),
                                            compact = true,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    formCard(Modifier.weight(if (compactIme) 1f else 0.65f).fillMaxHeight())
                }
            } else {
                formCard(Modifier.fillMaxSize())
            }
        }
    }
}
