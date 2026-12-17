package com.zhayi.qookix.compose.pages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.zhayi.qookix.R
import com.zhayi.qookix.compose.theme.QkSpacing
import com.zhayi.qookix.compose.ui.QkSelectField
import com.zhayi.qookix.compose.ui.QkSelectOption

/**
 * 详情页左栏的常驻安装面板。
 *
 * 和内容中心的安装对话框（[InstallDialog]）共用同一套状态与区块，
 * 区别只有两点：不套对话框壳、不带底部的安装按钮
 * （那个按钮被挪到详情页顶栏了，见 [ContentInstallHandle]）。
 *
 * 内容用 [LazyColumn] 滚：长版本列表不会一次性全组合。
 */
@Composable
fun InstallPanel(
    state: InstallUiState,
    onSelectVersion: (String) -> Unit,
    onSelectInstance: (String?) -> Unit,
    onSelectServer: (String?) -> Unit,
    onTypeFilterChange: (String) -> Unit,
    onGameFilterChange: (String) -> Unit,
    onOpenDependency: (DependencyUi) -> Unit,
    onTranslate: () -> Unit,
    onCreateTargetInstance: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    LazyColumn(modifier = modifier) {
        item(key = "__intro__") {
            // 下载量在详情页顶栏已经显示了，这里不重复
            InstallIntro(state = state, onTranslate = onTranslate, showDownloads = false)
        }
        item(key = "__targets__") {
            InstallTargets(
                state = state,
                onSelectInstance = onSelectInstance,
                onSelectServer = onSelectServer,
                onCreateTargetInstance = onCreateTargetInstance,
            )
        }
        item(key = "__filters__") {
            InstallFilters(
                state = state,
                onTypeFilterChange = onTypeFilterChange,
                onGameFilterChange = onGameFilterChange,
            )
        }
        // 版本逐条铺：上百个版本也只组合可见的那几条
        if (!state.isPlugin) {
            if (state.loadingVersions) {
                item(key = "__versions_loading__") {
                    InstallLoadingRow(stringResource(R.string.install_loading_versions))
                }
            } else if (state.versions.isEmpty()) {
                item(key = "__versions_empty__") {
                    Text(
                        stringResource(R.string.install_no_versions),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                val shown = state.versions.take(80)
                items(shown.size, key = { i -> "__v_${shown[i].id}__" }) { i ->
                    val v = shown[i]
                    VersionRowItem(
                        v = v,
                        selected = state.selectedVersion == v.id,
                        onClick = { onSelectVersion(v.id) },
                        modifier = Modifier.animateItem().padding(bottom = QkSpacing.xxs),
                    )
                }
            }
        }
        item(key = "__extras__") { InstallExtras(state = state, onOpenDependency = onOpenDependency) }
    }
}

/** 简介 + 译文 + 翻译按钮。 */
@Composable
internal fun InstallIntro(
    state: InstallUiState,
    onTranslate: () -> Unit,
    /** 详情页顶栏已经显示过下载量了，面板里不再重复一遍。 */
    showDownloads: Boolean = true,
) {
    val project = state.project
    Column {
        if (showDownloads && project.downloads > 0) {
            Text(
                text = stringResource(R.string.content_detail_downloads, fmtCount(project.downloads)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline,
            )
        }
        if (state.descLoading) {
            Text(stringResource(R.string.install_translating), style = MaterialTheme.typography.bodySmall)
        } else if (!state.descZh.isNullOrBlank()) {
            Text(state.descZh, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(QkSpacing.xxs))
            Text(
                project.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else if (project.description.isNotBlank()) {
            Text(project.description, style = MaterialTheme.typography.bodySmall)
        }
        if (state.descZh.isNullOrBlank() && !state.descLoading && project.description.isNotBlank()) {
            com.zhayi.qookix.compose.ui.QkButton(
                text = stringResource(R.string.install_translate),
                onClick = onTranslate,
                tone = com.zhayi.qookix.compose.ui.QkButtonTone.Text,
                compact = true,
            )
        }
        Spacer(Modifier.height(QkSpacing.sm))
    }
}

/**
 * 安装目标（一个下拉）。
 *
 * 插件 → 服务器（`plugins/`）；模组 → 支持模组的服务器（`mods/`）**或**实例；
 * 其他（资源包/光影）→ 只能实例，且只列非 vanilla 实例
 * （原版实例没有加载器，装了模组也不会被加载）。
 *
 * 2026-10-27：服务器只看「能装模组的核心」—— 纯插件服（paper）根本加载不了
 * mods，列出来点了也会失败。实例和服务器合成一个下拉，选项带「（服务器）」后缀。
 */
@Composable
internal fun InstallTargets(
    state: InstallUiState,
    onSelectInstance: (String?) -> Unit,
    onSelectServer: (String?) -> Unit,
    onCreateTargetInstance: (() -> Unit)?,
) {
    Column {
        if (state.isModpack) {
            Text(
                stringResource(R.string.install_target_modpack),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(QkSpacing.sm))
            return@Column
        }
        // ⚠️ 只有「模组」必须要有加载器。这里的判据原来一律要求存在非 vanilla 实例，
        // 于是**只有原版实例的用户在资源包 / 光影上直接看到「没有可用实例」并 return**，
        // 下面那段「资源包和光影原版就能用」的修复永远走不到（列表根本没渲染）。
        val noInstance = !state.isPlugin &&
            state.instances.none { state.kind != "mod" || it.loader != "vanilla" } &&
            state.servers.isEmpty()
        if (noInstance) {
            Text(
                stringResource(R.string.install_no_instance),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
            // ⚠️ 2026-10-17 加：新用户路径断点修复。
            // 原来只有一句红字，没有任何可点的东西 —— 新用户只能退出对话框、
            // 去实例页、新建、选 Fabric、等下载、再回来重新找这个模组。
            if (onCreateTargetInstance != null) {
                Spacer(Modifier.height(QkSpacing.xs))
                com.zhayi.qookix.compose.ui.QkButton(
                    text = stringResource(R.string.install_create_fabric_instance),
                    onClick = onCreateTargetInstance,
                    tone = com.zhayi.qookix.compose.ui.QkButtonTone.Outlined,
                    compact = true,
                )
            }
            Spacer(Modifier.height(QkSpacing.sm))
            return@Column
        }

        if (state.isPlugin) {
            // 插件只能进服务器；一台都没有时原来整块空白（noInstance 兜底把插件排除了）
            if (state.servers.isEmpty()) {
                Text(
                    stringResource(R.string.install_no_server),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                return@Column
            }
            // 没有第二个目标，没必要给下拉
            val selected = state.servers.firstOrNull { it.id == state.selectedServerId }?.name
                ?: state.servers.firstOrNull()?.name.orEmpty()
            if (state.servers.size <= 1) {
                if (selected.isNotBlank()) {
                    Text(
                        stringResource(R.string.install_target_server_value, selected),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            } else {
                QkSelectField(
                    label = stringResource(R.string.install_target),
                    value = selected,
                    options = state.servers.map { QkSelectOption("s:${it.id}", it.name) },
                    onSelect = { onSelectServer(it.removePrefix("s:")) },
                )
            }
            Spacer(Modifier.height(QkSpacing.sm))
            return@Column
        }

        // ⚠️ 2026-10-29（外部审计 B16 核实成立）：原来**所有**内容都排除原版实例，
        // 但资源包和光影原版就能用（原版客户端本来就支持 resourcepacks / shaderpacks）。
        // 结果只有原版实例的用户在安装面板里看不到任何目标，等于装不了资源包。
        // 只有模组必须有加载器（原版不加载 mods/）。
        val needsLoader = state.kind == "mod"
        val options = buildList {
            state.instances
                .filter { !needsLoader || it.loader != "vanilla" }
                .forEach { i ->
                // 实例名里通常已经带版本（「月落花野（1.21.1）3.1.2」），别再拼一个括号
                val label = if (i.mcVersion.isBlank() || i.name.contains(i.mcVersion)) {
                    i.name
                } else {
                    "${i.name}（${i.mcVersion}）"
                }
                add(QkSelectOption("i:${i.id}", label))
            }
            if (state.serverTargets) {
                state.servers.forEach { s -> add(QkSelectOption("s:${s.id}", "${s.name}（服务器）")) }
            }
        }
        val selectedKey = state.selectedInstanceId?.let { "i:$it" }
            ?: state.selectedServerId?.let { "s:$it" }
        QkSelectField(
            label = stringResource(R.string.install_target),
            value = options.firstOrNull { it.key == selectedKey }?.label.orEmpty(),
            options = options,
            onSelect = { key ->
                if (key.startsWith("s:")) onSelectServer(key.removePrefix("s:"))
                else onSelectInstance(key.removePrefix("i:"))
            },
        )
        Spacer(Modifier.height(QkSpacing.sm))
        // 2026-11-02：目标不兼容时把原因写在这儿（安装按钮会同时置灰）。
        // 用户真机上把 Fabric API 装进 NeoForge 实例，装完游戏里没反应 —— 面板
        // 以前完全不提示，只说「安装成功」。
        state.compatWarning?.let { warn ->
            Text(
                text = warn,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
            Spacer(Modifier.height(QkSpacing.sm))
        }
    }
}

/** 版本筛选：类型（正式/测试/先行）+ 游戏版本（来自版本数据本身），两个下拉。 */
@Composable
internal fun InstallFilters(
    state: InstallUiState,
    onTypeFilterChange: (String) -> Unit,
    onGameFilterChange: (String) -> Unit,
) {
    Column {
        if (state.isPlugin) return@Column
        val typeOptions = listOf(
            QkSelectOption("all", stringResource(R.string.install_type_all)),
            QkSelectOption("release", stringResource(R.string.install_type_release)),
            QkSelectOption("beta", stringResource(R.string.install_type_beta)),
            QkSelectOption("alpha", stringResource(R.string.install_type_alpha)),
        )
        // 游戏版本筛选（2026-10-27 加，用户要求「按版本筛选」）：
        // 选项来自版本列表本身，不猜也不写死。
        val gameOptions = if (state.gameVersions.isEmpty()) {
            emptyList()
        } else {
            listOf(QkSelectOption("all", stringResource(R.string.install_type_all))) +
                state.gameVersions.map { QkSelectOption(it, it) }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs)) {
            QkSelectField(
                label = stringResource(R.string.install_version_type),
                value = typeOptions.firstOrNull { it.key == state.typeFilter }?.label.orEmpty(),
                options = typeOptions,
                onSelect = onTypeFilterChange,
                modifier = Modifier.weight(1f),
            )
            if (gameOptions.isNotEmpty()) {
                QkSelectField(
                    label = stringResource(R.string.install_game_version),
                    value = gameOptions.firstOrNull { it.key == state.gameFilter }?.label
                        ?: if (state.gameFilter == "all") stringResource(R.string.install_type_all)
                        else state.gameFilter, // 别用「全部」掩盖一个仍在生效的旧筛选
                    options = gameOptions,
                    onSelect = onGameFilterChange,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Spacer(Modifier.height(QkSpacing.xs))
    }
}

/** 对话框用的版本列表（面板那边逐条铺，见 [InstallPanel]）。 */
@Composable
internal fun InstallVersionList(state: InstallUiState, onSelectVersion: (String) -> Unit) {
    Column {
        if (state.isPlugin) return@Column
        if (state.loadingVersions) {
            InstallLoadingRow(stringResource(R.string.install_loading_versions))
        } else if (state.versions.isEmpty()) {
            Text(
                stringResource(R.string.install_no_versions),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            // 最多显示 80 条（旧 UI 同款上限，避免列表过长）
            state.versions.take(80).forEach { v ->
                VersionRowItem(
                    v = v,
                    selected = state.selectedVersion == v.id,
                    onClick = { onSelectVersion(v.id) },
                    modifier = Modifier.padding(bottom = QkSpacing.xxs),
                )
            }
        }
    }
}

/** 依赖 + 错误提示。 */
@Composable
internal fun InstallExtras(state: InstallUiState, onOpenDependency: (DependencyUi) -> Unit) {
    Column {
        if (!state.isPlugin && !state.isModpack && state.deps.isNotEmpty()) {
            Spacer(Modifier.height(QkSpacing.sm))
            InstallSectionLabel(stringResource(R.string.install_dependencies))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs)) {
                state.deps.forEach { d ->
                    FilterChip(
                        selected = false,
                        onClick = { onOpenDependency(d) },
                        label = { Text("${d.typeLabel}: ${d.title}") },
                    )
                }
            }
        }
        if (state.error != null) {
            Spacer(Modifier.height(QkSpacing.sm))
            Text(
                text = state.error,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        Spacer(Modifier.height(QkSpacing.sm))
    }
}
