package com.zhayi.qookix.compose.pages

import com.zhayi.qookix.compose.ui.QkFrostedCardLayers
import com.zhayi.qookix.compose.bridge.*
import com.zhayi.qookix.compose.theme.QkSpacing
import com.zhayi.qookix.compose.theme.QkRadius
import com.zhayi.qookix.compose.theme.parseHexColorOrNull
import com.zhayi.qookix.compose.ui.iconGlyph

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.LocalIndication
import com.zhayi.qookix.compose.motion.pressScale
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import com.zhayi.qookix.compose.ui.QkDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PlayArrow
import com.zhayi.qookix.compose.ui.QkDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.zhayi.qookix.R
import androidx.compose.foundation.lazy.itemsIndexed
import com.zhayi.qookix.compose.ui.QkAppear
import com.zhayi.qookix.compose.ui.QkButton
import com.zhayi.qookix.compose.ui.QkButtonTone
import com.zhayi.qookix.compose.ui.QkErrorBar
import com.zhayi.qookix.compose.ui.QkIconButton
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.graphics.graphicsLayer
import com.zhayi.qookix.compose.motion.SharedHero
import com.zhayi.qookix.compose.motion.unclippedBoundsInWindow
import androidx.compose.ui.platform.LocalDensity
import com.zhayi.qookix.compose.motion.estimatedLanding

/**
 * 实例列表页。
 *
 * 对应旧界面 views/InstancesView.vue + components/InstanceCard.vue。
 *
 * 保持等价的行为：
 *   - 「新建实例」按钮放在**页面内容里**（旧实现的注释明确说明：
 *     挂在顶栏会让账号块左右跳，所以改到内容区）
 *   - 实例按分组展示，未归组的单列一节
 *   - 点击进入实例详情
 *   - 空态提示
 *
 * 本页不需要后端调用（数据来自 instances store，已在启动时加载）。
 */
@Composable
fun InstancesPage(
    state: InstancesUiState,
    onCreate: () -> Unit,
    onOpen: (String) -> Unit,
    /** 直接启动实例（卡片上的播放按钮）。 */
    onLaunch: (String) -> Unit = {},
    /** 删除实例（长按卡片触发菜单后调用）。 */
    onDelete: (InstanceUi) -> Unit = {},
    /** 分组管理（2026-10-21 补：后端命令一直没 UI）。 */
    onCreateGroup: (String) -> Unit = {},
    onRenameGroup: (String, String) -> Unit = { _, _ -> },
    onDeleteGroup: (String) -> Unit = {},
    onMoveGroup: (Int, Int) -> Unit = { _, _ -> }, // (fromIndex, toIndex)
    pinnedIds: Set<String> = emptySet(),
    onTogglePin: (String) -> Unit = {},
    /**
     * 正在写操作的实例 id（删除中）—— 卡片显示转圈并禁用点击。
     *
     * A2：写操作改由 `CoreState.pending` 驱动，**不再先改列表**；
     * 列表只由 Rust 的 dirty 事件触发重拉后的结果决定。
     */
    pendingIds: Set<String> = emptySet(),
    /** 正在下载 / 安装的任务，复用详情页的 TasksRepo.activeTaskFor。 */
    taskFor: (String) -> TaskUi? = { null },
    /** 写操作失败的文案（页面顶部红字，可自动消失）。 */
    error: String? = null,
    /** 列表读取失败时的重试出口（有 error 才有意义）。 */
    onRetry: (() -> Unit)? = null,
) {
    // 长按选中的实例（非空 = 弹出操作菜单）
    var menuTarget by remember { mutableStateOf<InstanceUi?>(null) }
    var deleteTarget by remember { mutableStateOf<InstanceUi?>(null) }
    // 分组管理对话框（2026-10-21 补）
    var showNewGroupDialog by remember { mutableStateOf(false) }
    var renameGroup by remember { mutableStateOf<Pair<String, String>?>(null) } // (id, oldName)
    var deleteGroupId by remember { mutableStateOf<String?>(null) }
    // 真实分组（排除 all / __ungrouped__）在 sections 里的末位下标，用于判断能否继续下移。
    // ⚠️ 不能用 state.sections.lastIndex：有未归组实例时末尾会多一节「未分组」，
    // 最后一个真实分组就以为自己还能下移 —— 传下去的 toIdx = groups.size 超出
    // PageHost.onMoveGroup 的 `currentOrder.indices` 判断，被静默丢弃，按钮变成死键。
    val lastRealGroupIndex = state.sections.indexOfLast { it.key != "all" && it.key != "__ungrouped__" }
    Column(modifier = Modifier.fillMaxSize()) {
        if (state.sections.isEmpty()) {
            // 读不到 ≠ 没有：错误与重试的区分逻辑在 InstancesEmptyState 里
            InstancesEmptyState(error = error, onRetry = onRetry, onCreate = onCreate)
            return@Column
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = QkSpacing.md, end = QkSpacing.md, top = QkSpacing.xxs, bottom = QkSpacing.md),
            verticalArrangement = Arrangement.spacedBy(QkSpacing.sm),
        ) {
            // 写操作失败的错误条（例如删除实例失败）：不弹窗、不打断，
            // 但必须说出来 —— 以前失败是静默的，用户以为删掉了。
            if (error != null) {
                item(key = "error-banner") {
                    QkErrorBar(
                        message = error,
                        actionText = if (onRetry != null) stringResource(R.string.first_run_retry) else null,
                        onAction = onRetry,
                    )
                }
            }
            // 新建分组按钮（2026-10-21 补）
            item(key = "new-group") {
                QkButton(
                    text = stringResource(R.string.instances_group_new),
                    onClick = { showNewGroupDialog = true },
                    tone = QkButtonTone.Text,
                    icon = Icons.Filled.Add,
                    compact = true,
                )
            }
            state.sections.forEachIndexed { sIdx, section ->
                val isRealGroup = section.key != "all" && section.key != "__ungrouped__"
                item(key = "h-${section.key}") {
                    SectionHeader(
                        name = section.name,
                        count = section.items.size,
                        canManage = isRealGroup,
                        canMoveUp = isRealGroup && sIdx > 0,
                        canMoveDown = isRealGroup && sIdx < lastRealGroupIndex,
                        onRename = { renameGroup = section.key to section.name },
                        onDelete = { deleteGroupId = section.key },
                        onMoveUp = { onMoveGroup(sIdx, sIdx - 1) },
                        onMoveDown = { onMoveGroup(sIdx, sIdx + 1) },
                    )
                }
                itemsIndexed(section.items, key = { _, it -> it.id }) { idx, inst ->
                    // 入场动画：按位置错开 40ms（只在首次组合时播）
                    Box(modifier = Modifier.animateItem()) {
                        QkAppear(index = idx, scope = "instances") {
                            InstanceCard(
                                inst = inst,
                                onClick = { onOpen(inst.id) },
                                onLongClick = { menuTarget = inst },
                                onLaunch = { onLaunch(inst.id) },
                                busy = inst.id in pendingIds,
                                task = taskFor(inst.id),
                            )
                        }
                    }
                }
                item(key = "s-${section.key}") { Spacer(Modifier.height(QkSpacing.xxs)) }
            }
        }
    }

    // ── 长按操作菜单 ──────────────────────────────────────────────────
    //
    // 目前只有「删除」一项，但仍用菜单而不是直接弹确认框：
    //   1. 长按是「我想对这个项做点什么」的意图，先给菜单更符合预期
    //      （万一手滑长按，看到菜单可以直接点别处取消，不会直接进删除确认）
    //   2. 将来加「重命名 / 复制 / 导出」时不用改交互
    menuTarget?.let { target ->
        QkDialog(
            onDismissRequest = { menuTarget = null },
            title = { Text(target.name) },
            text = {
                Column {
                    Text(
                        text = stringResource(R.string.instances_action_prompt),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs)) {
                    QkButton(
                        text = if (target.id in pinnedIds) stringResource(R.string.instances_unpin)
                        else stringResource(R.string.instances_pin),
                        onClick = {
                            menuTarget = null
                            onTogglePin(target.id)
                        },
                        tone = QkButtonTone.Text,
                        compact = true,
                    )
                    QkButton(
                        text = stringResource(R.string.instances_open),
                        onClick = {
                            menuTarget = null
                            onOpen(target.id)
                        },
                        tone = QkButtonTone.Tonal,
                        compact = true,
                    )
                }
            },
            dismissButton = {
                QkButton(
                    text = stringResource(R.string.instances_delete),
                    onClick = {
                        menuTarget = null
                        deleteTarget = target
                    },
                    tone = QkButtonTone.Danger,
                    compact = true,
                )
            },
        )
    }

    // ── 删除确认 ──────────────────────────────────────────────────────
    //
    // ⚠️ 删除实例是**不可撤销**的，而且会连同该实例的存档一起删。
    // 所以文案里必须说清楚「存档会一起删」—— 用户可能以为只删配置。
    deleteTarget?.let { target ->
        QkDialog(
            onDismissRequest = { deleteTarget = null }, icon = { com.zhayi.qookix.compose.ui.QkDeleteInstanceIcon() },
            title = { Text(stringResource(R.string.instances_delete_title, target.name)) },
            text = {
                Text(stringResource(R.string.instances_delete_message))
            },
            confirmButton = {
                QkButton(
                    text = stringResource(R.string.instances_delete),
                    onClick = {
                        val t = target
                        deleteTarget = null
                        onDelete(t)
                    },
                    tone = QkButtonTone.Danger,
                    compact = true,
                )
            },
            dismissButton = {
                QkButton(
                    text = stringResource(R.string.instances_cancel),
                    onClick = { deleteTarget = null },
                    tone = QkButtonTone.Text,
                    compact = true,
                )
            },
        )
    }

    // ── 分组管理对话框（2026-10-21 补）──────────────────────────────
    if (showNewGroupDialog) {
        var name by remember { mutableStateOf("") }
        QkDialog(
            onDismissRequest = { showNewGroupDialog = false },
            title = { Text(stringResource(R.string.instances_group_new)) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.instances_group_name_hint)) },
                    singleLine = true,
                )
            },
            confirmButton = {
                QkButton(
                    text = stringResource(R.string.instances_group_confirm),
                    onClick = {
                        if (name.isNotBlank()) onCreateGroup(name.trim())
                        showNewGroupDialog = false
                    },
                    tone = QkButtonTone.Filled,
                    compact = true,
                )
            },
            dismissButton = {
                QkButton(
                    text = stringResource(R.string.instances_group_cancel),
                    onClick = { showNewGroupDialog = false },
                    tone = QkButtonTone.Text,
                    compact = true,
                )
            },
        )
    }
    renameGroup?.let { pair ->
        val id = pair.first
        val oldName = pair.second
        var name by remember(oldName) { mutableStateOf(oldName) }
        QkDialog(
            onDismissRequest = { renameGroup = null },
            title = { Text(stringResource(R.string.instances_group_rename)) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.instances_group_name_hint)) },
                    singleLine = true,
                )
            },
            confirmButton = {
                QkButton(
                    text = stringResource(R.string.instances_group_confirm),
                    onClick = {
                        if (name.isNotBlank()) onRenameGroup(id, name.trim())
                        renameGroup = null
                    },
                    tone = QkButtonTone.Filled,
                    compact = true,
                )
            },
            dismissButton = {
                QkButton(
                    text = stringResource(R.string.instances_group_cancel),
                    onClick = { renameGroup = null },
                    tone = QkButtonTone.Text,
                    compact = true,
                )
            },
        )
    }
    deleteGroupId?.let { id ->
        QkDialog(
            onDismissRequest = { deleteGroupId = null },
            title = { Text(stringResource(R.string.instances_group_delete)) },
            text = { Text(stringResource(R.string.instances_group_delete)) },
            confirmButton = {
                QkButton(
                    text = stringResource(R.string.instances_group_delete),
                    onClick = {
                        onDeleteGroup(id)
                        deleteGroupId = null
                    },
                    tone = QkButtonTone.Danger,
                    compact = true,
                )
            },
            dismissButton = {
                QkButton(
                    text = stringResource(R.string.instances_group_cancel),
                    onClick = { deleteGroupId = null },
                    tone = QkButtonTone.Text,
                    compact = true,
                )
            },
        )
    }
}

@Composable
private fun SectionHeader(
    name: String,
    count: Int,
    canManage: Boolean = false,
    canMoveUp: Boolean = false,
    canMoveDown: Boolean = false,
    onRename: () -> Unit = {},
    onDelete: () -> Unit = {},
    onMoveUp: () -> Unit = {},
    onMoveDown: () -> Unit = {},
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = QkSpacing.xs, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = name,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(QkSpacing.xs))
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.outline,
        )
        if (canManage) {
            Spacer(Modifier.weight(1f))
            if (canMoveUp) {
                QkIconButton(icon = Icons.Filled.KeyboardArrowUp, contentDescription = null, onClick = onMoveUp)
            }
            if (canMoveDown) {
                QkIconButton(icon = Icons.Filled.KeyboardArrowDown, contentDescription = null, onClick = onMoveDown)
            }
            QkIconButton(icon = Icons.Filled.Edit, contentDescription = null, onClick = onRename)
            QkIconButton(
                icon = Icons.Filled.DeleteOutline,
                contentDescription = null,
                onClick = onDelete,
                tint = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun InstanceCard(
    inst: InstanceUi,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
    onLaunch: () -> Unit = {},
    /** 该实例有写操作在飞（删除中）：显示转圈、禁掉点击，防止重复提交。 */
    busy: Boolean = false,
    /** 正在下载 / 安装游戏文件：卡片显示进度并暂时收起启动按钮。 */
    task: TaskUi? = null,
) {
    val activeTask = task?.takeIf { !it.finished }
    // 按下缩放：combinedClickable 必须显式接收这个 source，
    // 否则它内部自建一个，pressScale 永远收不到按压事件
    val compactHeight = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 500
    val pressSource = remember { MutableInteractionSource() }

    // ── 共享元素：起飞点（2026-10-27）─────────────────────────────────
    // 图标在窗口里的位置 + 颜色，点击瞬间交给 SharedHero；详情页 hero 布局完
    // 后上报落点，浮层才开始飞（两段式，避免"先飞到占位位置再跳一下"）。
    val iconBg = parseHexColorOrNull(inst.colorHex) ?: MaterialTheme.colorScheme.primaryContainer
    val iconFg = MaterialTheme.colorScheme.onPrimaryContainer
    var iconRect by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    // LocalDensity.current 是 @Composable 的读取，不能写在点击回调里 —— 先取好。
    val density = LocalDensity.current
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .pressScale(pressSource)
            // 长按出操作菜单 —— 与文件管理器的交互保持一致
            // （MD3 列表里「长按 = 更多操作」是通用约定；点按仍是进入）
            .combinedClickable(
                interactionSource = pressSource,
                indication = LocalIndication.current,
                enabled = !busy,
                onClick = {
                    // 起飞：把图标位置交给飞行层，详情页 hero 会接住。
                    //
                    // ⚠️ 这里**不**等落点：起飞必须和点击同帧发生（用户反馈
                    // 「点完立马飞，不要等那边加载完成才动」）。落点由 hero 稍后上报，
                    // 动画在 object 里独立跑，到达后改目标、从当前值接续。
                    iconRect?.let { r ->
                        SharedHero.start(
                            from = r,
                            label = iconGlyph(inst.name),
                            background = iconBg,
                            foreground = iconFg,
                            estimate = estimatedLanding(density, compactHeight),
                            iconPath = inst.iconPath?.takeIf { it.isNotBlank() && java.io.File(it).isFile },
                            fromCornerDp = QkRadius.medium,
                            toCornerDp = if (compactHeight) 6.dp else QkRadius.medium,
                            ownerId = inst.id,
                        )
                        // ⚠️ 不要在这里启动飞行循环：卡片马上会被切页销毁，
                        // `rememberCoroutineScope` 一取消循环就死，图标会永远卡住。
                        // 循环由 SharedHeroOverlay（挂在 PageHost 上）驱动。
                    }
                    onClick()
                },
                onLongClick = onLongClick,
            ),
        shape = RoundedCornerShape(QkRadius.card), color = com.zhayi.qookix.compose.ui.qkFrostedSurfaceColor(MaterialTheme.colorScheme.surfaceContainer),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.32f)),
    ) { Box {
        QkFrostedCardLayers(RoundedCornerShape(QkRadius.card), MaterialTheme.colorScheme.surfaceContainer)
        Row(
            modifier = Modifier.padding(QkSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 实例图标位（旧实现是图标或首字母色块）
            Box(
                modifier = Modifier
                    .size(44.dp)
                    // 返回飞行时先隐藏目标卡片自己的图标，等浮层落地再显示；
                    // 否则最后几帧会看到两个图标叠在一起。
                    .graphicsLayer {
                        alpha = if (SharedHero.returning &&
                            SharedHero.pending?.ownerId == inst.id
                        ) 0f else 1f
                    }
                    .clip(RoundedCornerShape(QkRadius.medium))
                    // 记住图标在窗口里的位置（跨页面坐标系必须用 boundsInWindow，
                    // boundsInParent 是相对直接父容器，跨层就错位）
                    .onGloballyPositioned { iconRect = it.unclippedBoundsInWindow() },
                contentAlignment = Alignment.Center,
            ) {
                // 有自定义图标就画图片（用户在「换图标」里选的），否则回落到首字母色块。
                //
                // ⚠️ 2026-10-29：这里以前**只画首字母** —— 后端早就支持 `icon` 字段，
                // update_instance 也写进去了，但前端从不读，所以「换图标」保存成功
                // 却什么都不变。现在补上渲染。
                // ⚠️ 2026-11-05（用户复现：实例列表里 DeceasedCraft 的图标是空白，
                // 而首页同一个实例却显示首字母 D）：`icon` 字段有值、但文件早就
                // 不在了（换数据根 / 清缓存之后常见）。AsyncImage 加载失败时不会
                // 画任何东西，于是留一块空白 —— 这里先确认文件真的存在，不存在
                // 就老老实实回落首字母色块，跟首页行为一致。
                val iconFile = inst.iconPath
                    ?.takeIf { it.isNotBlank() }
                    ?.let { java.io.File(it) }
                    ?.takeIf { it.isFile }
                if (iconFile != null) {
                    coil3.compose.AsyncImage(
                        model = iconFile,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    )
                } else {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        shape = RoundedCornerShape(QkRadius.medium),
                        color = parseHexColorOrNull(inst.colorHex)
                            ?: MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = iconGlyph(inst.name),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.width(QkSpacing.sm))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = inst.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(QkSpacing.xxs))
                Text(
                    text = inst.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
                if (activeTask != null) {
                    Spacer(Modifier.height(QkSpacing.xxs))
                    Text(
                        text = if (isLoaderInstallStage(activeTask.stage)) {
                            val stage = activeTask.message.ifBlank { stringResource(R.string.task_loader_installing) }
                            if (activeTask.progressText.isBlank()) stage
                            else stringResource(R.string.task_stage_with_progress, stage, activeTask.progressText)
                        } else stringResource(R.string.instances_preparing, activeTask.progressText.ifBlank { activeTask.message }),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                }
            }

            if (activeTask != null) {
                // 下载中收起启动按钮：点了也只会重复触发补全，还容易让用户以为能玩
                val loaderProgress = loaderDependencyProgress(activeTask.stage, activeTask.stepDone, activeTask.stepTotal)
                if (loaderProgress == null) androidx.compose.material3.CircularProgressIndicator(
                    modifier = Modifier.size(20.dp), strokeWidth = 2.dp,
                ) else androidx.compose.material3.CircularProgressIndicator(
                    progress = { loaderProgress.fraction }, modifier = Modifier.size(20.dp), strokeWidth = 2.dp,
                )
                Spacer(Modifier.width(QkSpacing.md))
            } else if (busy) {
                // 写操作在飞（删除中）：转圈替代启动按钮，顺便告诉用户「在处理」
                androidx.compose.material3.CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                )
                Spacer(Modifier.width(QkSpacing.md))
            } else {
                QkIconButton(
                    icon = Icons.Filled.PlayArrow,
                    contentDescription = stringResource(R.string.instances_launch),
                    onClick = onLaunch,
                )
            }
        }
    }
    }
}
/**
 * 实例（UI 模型，对应旧 types.ts 的 Instance 关键字段）。
 *
 * [groupId] 是实例所属分组（对应后端 `MinecraftProfile.group`）——
 * 为空表示未归组。它**不由** [InstancesRepo] 填充（那个解析器只取
 * 展示用字段），而是由 `PageHost` 在构造分组时从原始 JSON 取。
 */
data class InstanceUi(
    val id: String,
    val name: String,
    val subtitle: String,
    val colorHex: String? = null,
    val groupId: String? = null,
    /**
     * 实例图标文件的绝对路径（用户在「换图标」里选的）。
     *
     * ⚠️ 2026-10-29 补：后端 **一直支持** 这个字段
     *（`models.rs:38` 的 `Instance.icon`、`instances.rs:151` 读配置、
     *  `instances.rs:241` 走 `update_instance` 写入），
     * 但前端从来没解析、也没渲染过 —— 于是用户「换图标」后
     * 保存成功、提示成功，**界面上什么都不会变**。
     */
    val iconPath: String? = null,
)

data class InstanceSection(
    val key: String,
    val name: String,
    val items: List<InstanceUi>,
)

data class InstancesUiState(
    val sections: List<InstanceSection> = emptyList(),
)





