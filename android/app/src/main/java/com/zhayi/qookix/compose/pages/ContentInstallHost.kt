package com.zhayi.qookix.compose.pages

import com.zhayi.qookix.compose.ui.QkDialog

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.zhayi.qookix.R
import com.zhayi.qookix.compose.bridge.QookixApi
import com.zhayi.qookix.compose.bridge.friendlyError
import com.zhayi.qookix.compose.bridge.optText
import com.zhayi.qookix.compose.bridge.installContent
import com.zhayi.qookix.compose.bridge.installModpack
import com.zhayi.qookix.compose.bridge.installServerContent
import com.zhayi.qookix.compose.bridge.installServerPlugin
import com.zhayi.qookix.compose.bridge.projectDependencies
import com.zhayi.qookix.compose.bridge.projectVersions
import com.zhayi.qookix.compose.bridge.translateModDescriptions
import com.zhayi.qookix.compose.ui.QkFeedback

/**
 * 「安装内容」的完整状态机 + 两种外壳：[InstallDialog]（弹窗）与
 * [InstallPanel]（详情页左栏常驻面板）。
 *
 * ## 为什么要单独抽出来
 *
 * 这段逻辑原本整个长在 `BrowseRoute` 里（内容中心）。详情页也要能装同一个项目，
 * 复制一份就会出现两套「版本筛选 / 依赖 / 目标实例 / 服务器」逻辑，
 * 改一处漏一处。所以收敛成这一个宿主：**调用方只负责给项目和内容类型**。
 *
 * ## 行为
 *
 * - 插件（Hangar）只能装到服务器，且不选版本（由 Hangar 自己挑）
 * - 模组装到实例 **或**「支持模组的服务器」（fabric/forge/neoforge；纯插件服 paper 不算）
 * - 资源包 / 光影只能装到实例
 * - 进来自动挑第一个非 vanilla 实例 + 该实例对应的最新正式版
 * - 换实例会按它的 MC 版本/加载器重新筛版本（筛空则回退全量）
 * - 版本列表可以按「类型（正式/测试/先行）」和「游戏版本」筛选
 */
@Composable
fun ContentInstallHost(
    api: QookixApi,
    /** 要装的项目；null = 关闭状态（不渲染任何东西）。 */
    project: ProjectUi?,
    /** 内容类型（mod / modpack / resourcepack / shader / plugin）。 */
    kind: String,
    /** 进来时预选的版本 id（从版本列表点某个版本进来时用）。 */
    initialVersionId: String? = null,
    /** 没有可用实例时的引导（null = 不显示按钮）。 */
    onCreateTargetInstance: (() -> Unit)? = null,
    /** true = 画成常驻面板（详情页左栏），false = 弹窗。 */
    inline: Boolean = false,
    /** 详情页顶栏的安装按钮用（内联模式下由宿主接管点击）。 */
    handle: ContentInstallHandle? = null,
    onRegisterToolbar: ((@Composable () -> Unit)?) -> Unit = {}, onBackHandlerChanged: ((() -> Boolean)?) -> Unit = {},
    modifier: Modifier = Modifier,
    onDismiss: () -> Unit,
) {
    val start = project ?: return
    val context = androidx.compose.ui.platform.LocalContext.current

    // 当前要装的项目：点「依赖」时换成那个依赖项目继续装（与原对话框一致）
    var target by remember(start.id) { mutableStateOf(start) }
    val effectiveKind = if (target.projectType == "modpack") "modpack" else kind
    val isPlugin = effectiveKind == "plugin"
    val isModpack = effectiveKind == "modpack"

    // 状态全部以入口项目 id 为 key：关掉再打开时整块重置
    var versions by remember(start.id) { mutableStateOf<List<ContentVersionUi>>(emptyList()) }
    var loadingVersions by remember(start.id) { mutableStateOf(false) }
    var version by remember(start.id) { mutableStateOf<String?>(null) }
    var instanceId by remember(start.id) { mutableStateOf<String?>(null) }
    var serverId by remember(start.id) { mutableStateOf<String?>(null) }
    var typeFilter by remember(start.id) { mutableStateOf("all") }
    var gameFilter by remember(start.id) { mutableStateOf("all") }
    var deps by remember(start.id) { mutableStateOf<List<DependencyUi>>(emptyList()) }
    var descZh by remember(start.id) { mutableStateOf<String?>(null) }
    var descLoading by remember(start.id) { mutableStateOf(false) }
    var installing by remember(start.id) { mutableStateOf(false) }
    var error by remember(start.id) { mutableStateOf<String?>(null) }
    var externalPluginUrl by remember(target.id) { mutableStateOf<String?>(null) }
    externalPluginUrl?.let { url ->
        QkDialog(
            onDismissRequest = { externalPluginUrl = null },
            title = { androidx.compose.material3.Text("需手动下载安装") },
            text = { androidx.compose.material3.Text("这个插件未安装。可前往浏览器下载，再将 JAR 放入对应的 Paper 服务器插件目录。") },
            confirmButton = {
                com.zhayi.qookix.compose.ui.QkButton(
                    text = "打开浏览器",
                    onClick = {
                        externalPluginUrl = null
                        runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))) }
                            .onFailure { error = "无法打开浏览器：${it.localizedMessage.orEmpty()}" }
                    },
                    tone = com.zhayi.qookix.compose.ui.QkButtonTone.Text,
                    compact = true,
                )
            },
            dismissButton = {
                com.zhayi.qookix.compose.ui.QkButton(
                    text = "取消",
                    onClick = { externalPluginUrl = null },
                    tone = com.zhayi.qookix.compose.ui.QkButtonTone.Text,
                    compact = true,
                )
            },
        )
    }
    // 版本请求序号：并发只认最后一次，避免「选好了又跳回默认」
    var versionsSeq by remember(start.id) { mutableStateOf(0) }
    var depsSeq by remember(start.id) { mutableStateOf(0) }
    // 目标候选（实例 / 服务器列表）
    var instances by remember(start.id) { mutableStateOf<List<InstallTargetUi>>(emptyList()) }
    var servers by remember(start.id) { mutableStateOf<List<ServerUi>>(emptyList()) }

    /** 拉某个版本的依赖；旧版本/旧请求的迟到响应丢弃。 */
    fun loadDependencies(vid: String) {
        val seq = ++depsSeq
        api.projectDependencies(target.provider, target.id, vid) { dr ->
            if (seq != depsSeq || version != vid) return@projectDependencies
            dr.onSuccess { arr -> deps = parseDependencies(arr, target.provider, context) }
        }
    }

    /** 预选版本优先，否则最新正式版，再否则第一条。 */
    fun pickVersion(list: List<ContentVersionUi>): String? {
        val want = initialVersionId
        if (want != null) {
            list.firstOrNull { it.id == want }?.let { return it.id }
        }
        return list.firstOrNull { it.type == "release" }?.id ?: list.firstOrNull()?.id
    }

    /** 拉版本列表（按目标实例筛选，无结果回退全量）。 */
    fun loadVersions() {
        val seq = ++versionsSeq
        ++depsSeq
        loadingVersions = true
        version = null
        deps = emptyList()
        // 切项目/切目标时先清旧版本列表：新请求较慢或失败时，旧项目的版本还挂在界面上，
        // 用户可能选中一个与当前实例不兼容的版本（mc/loader 已按新目标算过）
        versions = emptyList()
        error = null
        val inst = if (isModpack) null else instances.firstOrNull { it.id == instanceId }
        val server = servers.firstOrNull { it.id == serverId }
        val mc = server?.mcVersion ?: inst?.mcVersion.orEmpty()
        val loader = server?.core ?: inst?.loader?.takeUnless { it == "vanilla" }.orEmpty()
        api.projectVersions(target.provider, target.id, mc, loader) { r ->
            if (seq != versionsSeq) return@projectVersions
            r.fold(
                onSuccess = { json ->
                    var list = parseContentVersions(context, json)
                    // 上游按实例筛选无结果时，回退拉全部版本供选择
                    if (server == null && list.isEmpty() && (mc.isNotBlank() || loader.isNotBlank())) {
                        api.projectVersions(target.provider, target.id, "", "") { r2 ->
                            if (seq != versionsSeq) return@projectVersions
                            r2.onSuccess { all ->
                                list = parseContentVersions(context, all)
                                versions = list
                                val picked = pickVersion(list)
                                version = picked
                                if (!isModpack) picked?.let(::loadDependencies)
                            }
                            r2.onFailure { e ->
                                // e.message 为 null 时 getString 会把字面量 "null" 拼进文案
                                error = context.getString(R.string.version_load_failed, friendlyError(context, e))
                            }
                            loadingVersions = false
                        }
                        return@fold
                    }
                    versions = list
                    val picked = pickVersion(list)
                    version = picked
                    loadingVersions = false
                    // 拉依赖
                    if (!isModpack) picked?.let(::loadDependencies)
                },
                onFailure = { e ->
                    loadingVersions = false
                    // 同上：e.message 可能是 null（会显示成「…：null」）
                    error = context.getString(R.string.version_load_failed, friendlyError(context, e))
                },
            )
        }
    }

    // 打开时：拉目标候选 + 简介译文（与原对话框一致）
    LaunchedEffect(target.id, effectiveKind) {
        error = null
        if (isPlugin || effectiveKind == "mod") {
            api.listHostedServers { r ->
                r.onSuccess { arr ->
                    // 复用 MultiplayerRepo 的解析（不要另抄一份）
                    servers = MultiplayerRepo.parseServers(arr)
                    // 默认目标：只有插件才预选服务器。模组默认装实例 ——
                    // 两边都预选的话 serverId/instanceId 同时非空，
                    // 安装会静默走「服务器」分支（用户以为装进了实例）。
                    if (isPlugin) serverId = servers.firstOrNull { it.core.equals("paper", ignoreCase = true) }?.id
                }
            }
        }
        if (isModpack) {
            loadVersions()
        } else if (!isPlugin) {
            api.listInstances { r ->
                r.onSuccess { arr ->
                    instances = (0 until arr.length()).mapNotNull { i ->
                        val o = arr.optJSONObject(i) ?: return@mapNotNull null
                        InstallTargetUi(
                            id = o.optString("id"),
                            // ⚠️ 2026-10-29（外部审计 B06 核实成立）：
                            // 这里原来读 `version_id` —— 那是「已安装内容的版本 id」，
                            // 实例根本没有这个字段（MinecraftProfile 里叫 `mc_version`）。
                            // 结果 mcVersion 永远为空 → 「按 MC 版本筛选」对模组失效，
                            // 会给出不兼容的版本；无匹配时还会静默回退全量。
                            name = o.optText("name") ?: o.optText("version_id") ?: "",
                            loader = o.optString("loader"),
                            mcVersion = o.optText("mc_version") ?: "",
                        )
                    }
                    instanceId = instances.firstOrNull { it.loader != "vanilla" }?.id
                    loadVersions()
                }
                // 拉不到实例（比如只装了服务器）也要能把版本列出来
                r.onFailure { loadVersions() }
            }
        }
        descLoading = true
        // 翻译服务以 slug 为键（QookixApiContent.kt 明确写了传 id 会「请求成功但查不到译文」）
        val key = target.slug.ifBlank { target.id }
        api.translateModDescriptions(target.provider, listOf(key)) { r ->
            descLoading = false
            r.onSuccess { o ->
                val t = o.optJSONObject("translations")
                descZh = t?.optString(key)?.takeIf { it.isNotBlank() }
            }
        }
    }

    /** 装：整合包独立新建实例；其余走服务器或现有实例。 */
    fun startInstall() {
        if (installing) return
        val vid = version
        if (isModpack) {
            if (vid == null) {
                error = context.getString(R.string.install_select_version)
                return
            }
            installing = true
            error = null
            api.installModpack(target.provider, target.id, vid, target.title) { r ->
                installing = false
                r.fold(
                    onSuccess = { o ->
                        val inst = o.optJSONObject("instance")
                        val name = inst?.optString("name").orEmpty().ifBlank { target.title }
                        val bad = o.optInt("failed", 0) + o.optInt("skippedNoUrl", 0)
                        QkFeedback.show(
                            if (bad > 0) context.getString(R.string.import_partial, bad)
                            else context.getString(R.string.import_done, name),
                        )
                        onDismiss()
                    },
                    onFailure = { e -> error = context.getString(R.string.install_failed, friendlyError(context, e)) },
                )
            }
            return
        }
        val iid = instanceId
        val sid = serverId
        val wantsServer = sid != null && (isPlugin || effectiveKind == "mod")
        if (wantsServer) {
            if (isPlugin) {
                installing = true
                error = null
                api.installServerPlugin(sid!!, target.id, target.title) { r ->
                    installing = false
                    r.fold(
                        onSuccess = { result ->
                            if (result.optBoolean("installed")) {
                                QkFeedback.show(if (result.optBoolean("compatVerified")) "插件安装完成" else "插件已安装，上游未声明兼容版本")
                                onDismiss()
                            } else {
                                externalPluginUrl = result.optText("externalUrl")?.takeIf { url ->
                                    android.net.Uri.parse(url).scheme.equals("https", ignoreCase = true)
                                }
                                if (externalPluginUrl == null) error = "这个插件没有可用的下载链接"
                            }
                        },
                        onFailure = { e -> error = context.getString(R.string.install_failed, e.message) },
                    )
                }
                return
            }
            // 模组：需要版本号（插件那条路由 Hangar 自己挑版本）
            if (vid == null) {
                error = context.getString(R.string.install_pick_server_version)
                return
            }
            installing = true
            error = null
            api.installServerContent(sid!!, target.provider, target.id, vid, effectiveKind) { r ->
                installing = false
                r.fold(
                    onSuccess = {
                        QkFeedback.show(context.getString(R.string.install_started))
                        onDismiss()
                    },
                    onFailure = { e -> error = context.getString(R.string.install_failed, e.message) },
                )
            }
            return
        }
        if (iid == null || vid == null) {
            error = context.getString(R.string.install_pick_instance_version)
            return
        }
        installing = true
        error = null
        api.installContent(iid, target.provider, target.id, vid, effectiveKind) { r ->
            installing = false
            r.fold(
                onSuccess = {
                    QkFeedback.show(context.getString(R.string.install_started))
                    onDismiss()
                },
                onFailure = { e -> error = context.getString(R.string.install_failed, friendlyError(context, e)) },
            )
        }
    }

    /** 换筛选条件后，原来选中的版本可能已经不在了 —— 自动落到第一条。 */
    fun reselectIfFilteredOut(newType: String, newGame: String) {
        val next = filterVersions(versions, newType, newGame)
        // ⚠️ 2026-10-29（外部审计 B16）：筛选结果为空时原来直接 return，
        // `version` 还留着上一个可见版本 —— 列表里看不到它，但「安装」按钮
        // 仍然可用，点下去装的是一个用户以为已经筛掉的版本。
        if (next.isEmpty()) {
            version = null
            return
        }
        if (next.none { it.id == version }) version = next.first().id
    }

    val visibleVersions = filterVersions(versions, typeFilter, gameFilter)
    // 2026-11-02（用户复现：Fabric API 的 26.3 版本被装进 NeoForge 1.21.1 实例）：
    // 面板一直只按「版本数据自己的类型 / 游戏版本」筛选，**从不看目标实例的
    // 加载器和 MC 版本** —— 装进去的 jar 永远不会被加载，用户以为装好了。
    val compatWarning = if (isModpack) null else compatWarningFor(
        kind = effectiveKind,
        // 装到服务器时不查：服务端加载器由服务端自己决定
        target = if (!serverId.isNullOrBlank()) null else instances.firstOrNull { it.id == instanceId },
        version = versions.firstOrNull { it.id == version },
        context = context,
    )
    val gameOptions = remember(versions) { gameVersionOptions(versions) }
    val visibleServers = when {
        isPlugin -> servers.filter { it.core.equals("paper", ignoreCase = true) }
        effectiveKind == "mod" -> servers.filter { it.supportsMods() }
        else -> emptyList()
    }

    val state = InstallUiState(
        project = target,
        kind = effectiveKind,
        isPlugin = isPlugin,
        isModpack = isModpack,
        versions = visibleVersions,
        loadingVersions = loadingVersions,
        selectedVersion = version,
        instances = instances,
        servers = visibleServers,
        selectedInstanceId = instanceId,
        selectedServerId = serverId,
        typeFilter = typeFilter,
        gameVersions = gameOptions,
        gameFilter = gameFilter,
        deps = deps,
        descZh = descZh,
        descLoading = descLoading,
        installing = installing,
        error = error,
        compatWarning = compatWarning,
    )

    val onSelectVersion: (String) -> Unit = { v ->
        version = v
        // 换版本重拉依赖
        if (!isModpack) {
            api.projectDependencies(target.provider, target.id, v) { dr ->
                dr.onSuccess { arr -> deps = parseDependencies(arr, target.provider, context) }
            }
        }
    }
    // 目标二选一：不清掉另一侧的话，两个 id 同时非空 → 模组会被装进服务器目录
    val onSelectInstance: (String?) -> Unit = { id ->
        instanceId = id
        serverId = null
        loadVersions()
    }
    val onSelectServer: (String?) -> Unit = { sid ->
        serverId = sid
        instanceId = null
        if (!isPlugin) loadVersions()
    }
    val onOpenDependency: (DependencyUi) -> Unit = { d ->
        // 切到那个依赖项目继续装（依赖自身也可能有前置，LaunchedEffect 会重拉）
        target = d.asProjectUi()
        error = null
        versions = emptyList()
        deps = emptyList()
        version = null
        // 旧项目的版本/类型筛选对新项目可能一个都不匹配，留着会显示空列表还看不出原因
        typeFilter = "all"
        gameFilter = "all"
    }
    val onTranslate: () -> Unit = {
        descLoading = true
        val key = target.slug.ifBlank { target.id }
        api.translateModDescriptions(target.provider, listOf(key)) { r ->
            descLoading = false
            r.onSuccess { o ->
                val t = o.optJSONObject("translations")
                descZh = t?.optString(key)?.takeIf { it.isNotBlank() }
                    ?: context.getString(R.string.translation_none)
            }
        }
    }

    // 详情页顶栏的「安装」按钮靠这个句柄驱动面板里的安装流程
    if (handle != null) {
        SideEffect {
            handle.installAction = { startInstall() }
            handle.canInstall = state.canInstall
            handle.installing = state.installing
        }
    }

    if (inline) {
        InstallPanel(
            state = state,
            onSelectVersion = onSelectVersion,
            onSelectInstance = onSelectInstance,
            onSelectServer = onSelectServer,
            onTypeFilterChange = { f ->
                typeFilter = f
                reselectIfFilteredOut(f, gameFilter)
            },
            onGameFilterChange = { g ->
                gameFilter = g
                reselectIfFilteredOut(typeFilter, g)
            },
            onOpenDependency = onOpenDependency,
            onTranslate = onTranslate,
            onCreateTargetInstance = onCreateTargetInstance,
            modifier = modifier,
        )
    } else {
        InstallDialog(
            state = state,
            onSelectVersion = onSelectVersion,
            onSelectInstance = onSelectInstance,
            onSelectServer = onSelectServer,
            onTypeFilterChange = { f ->
                typeFilter = f
                reselectIfFilteredOut(f, gameFilter)
            },
            onGameFilterChange = { g ->
                gameFilter = g
                reselectIfFilteredOut(typeFilter, g)
            },
            onOpenDependency = onOpenDependency,
            onTranslate = onTranslate,
            onInstall = { startInstall() },
            onCreateTargetInstance = onCreateTargetInstance,
            onRegisterToolbar = onRegisterToolbar, onBackHandlerChanged = onBackHandlerChanged,
            onDismiss = onDismiss,
        )
    }
}

/**
 * 「这个服务端核心能不能加载模组」。
 *
 * 只认 fabric / forge / neoforge —— paper 是插件服，把 mods 列出来
 * 用户点了也装不上（装进 `mods/` 也不会被加载）。
 */
internal fun ServerUi.supportsMods(): Boolean {
    val c = core.trim().lowercase()
    return c == "fabric" || c == "forge" || c == "neoforge"
}

/** 版本列表 → 按类型 + 游戏版本过滤（`"all"` = 不过滤）。 */
internal fun filterVersions(
    versions: List<ContentVersionUi>,
    type: String,
    game: String,
): List<ContentVersionUi> = versions.filter { v ->
    (type == "all" || v.type == type) &&
        (game == "all" || v.supportsGame(game))
}

/**
 * 目标兼容性检查：这个版本能不能装进这个实例。
 *
 * 2026-11-02（用户真机复现）：Fabric API 的 `26.3` 版本被装进了
 * 「NeoForge 1.21.1」的实例，装完游戏里根本不加载 —— 面板只按版本数据
 * 自己的 `type` / `game_versions` 筛，从来没看过**目标实例**的加载器与 MC 版本。
 *
 * 返回 null = 兼容；非空 = 直接展示给用户的原因（同时会禁用「安装」）。
 *
 * 判定顺序刻意保守：
 *  1. 版本没声明 `loaders`（资源包、光影、部分老模组）→ 只查 MC 版本
 *  2. 模组装进原版实例 → 一律不兼容（原版不读 `mods/`）
 *  3. 声明了 `loaders` → 必须命中实例的加载器（NeoForge ≠ Forge，不互相放行）
 *  4. 版本声明了游戏版本且不含实例版本 → 不兼容
 */
internal fun compatWarningFor(
    kind: String,
    target: InstallTargetUi?,
    version: ContentVersionUi?,
    context: android.content.Context,
): String? {
    if (target == null || version == null) return null
    val instLoader = target.loader.ifBlank { "vanilla" }.lowercase()

    // 仅模组检查加载器；"minecraft"（Modrinth 资源包等）兼容所有加载器。
    if (kind == "mod" && version.loaders.isNotEmpty()) {
        val ok = version.loaders.any { it.equals("minecraft", true) || it.equals(instLoader, true) }
        if (!ok) return context.getString(R.string.install_compat_loader, version.loaders.joinToString(" / "), target.loader)
    } else if (kind == "mod" && instLoader == "vanilla") {
        return context.getString(R.string.install_compat_vanilla)
    }

    if (target.mcVersion.isNotBlank() &&
        version.allGameVersions.isNotEmpty() &&
        version.allGameVersions.none { it.equals(target.mcVersion, ignoreCase = true) }
    ) {
        return context.getString(
            R.string.install_compat_game,
            version.allGameVersions.take(3).joinToString(" / "),
            target.mcVersion,
        )
    }
    return null
}

/** 这个版本支不支持某个游戏版本（用完整列表，不是展示用的那两个）。 */
internal fun ContentVersionUi.supportsGame(game: String): Boolean {
    val all = if (allGameVersions.isNotEmpty()) allGameVersions else gameVersions.split(",").map { it.trim() }
    return all.any { it == game }
}

/**
 * 版本列表里出现过的游戏版本，倒序（新的在前），最多 12 个。
 *
 * 选项完全来自数据本身：不同项目的 MC 版本差异很大，
 * 写死一份 1.21.x 列表只会对一半项目有效。
 */
internal fun gameVersionOptions(versions: List<ContentVersionUi>): List<String> =
    versions.asSequence()
        .flatMap { v ->
            (if (v.allGameVersions.isNotEmpty()) v.allGameVersions.asSequence()
            else v.gameVersions.split(",").asSequence())
        }
        .map { it.trim() }
        // 只留正式版本号（1.21.1 / 26.4）。快照（25w46a）和愚人节版
        // （24w14potato、23w13a_or_b、20w14infinite）在 Fabric API 的
        // game_versions 里有一大把，全列出来会把这行筛选撑成噪音。
        .filter { it.matches(STABLE_VERSION) }
        .distinct()
        .sortedWith(compareByDescending { mcVersionSortKey(it) })
        .take(10)
        .toList()

/** `1.21.1` / `26.4` 这类正式版本号。 */
private val STABLE_VERSION = Regex("^\\d+(\\.\\d+)*$")

/** `1.21.10` > `1.21.9`（按数字比较，不按字符串），非数字段原样保留。 */
internal fun mcVersionSortKey(v: String): String =
    v.split('.').joinToString(".") { part ->
        part.toIntOrNull()?.let { n -> n.toString().padStart(4, '0') } ?: part
    }

/**
 * 依赖跳转：把依赖当成新的待装项目。
 *
 * 依赖项只有 id / 标题 / 平台，其余字段留空 —— [InstallDialog] 只用
 * title / author / downloads / description 做展示，空值不会出错。
 */
internal fun DependencyUi.asProjectUi(): ProjectUi = ProjectUi(
    id = projectId,
    provider = provider,
    title = title,
    description = "",
    author = "",
    iconUrl = "",
    downloads = 0,
)
