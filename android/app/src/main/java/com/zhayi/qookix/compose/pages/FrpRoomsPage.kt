package com.zhayi.qookix.compose.pages

import com.zhayi.qookix.compose.theme.QkSpacing

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import com.zhayi.qookix.compose.ui.QkDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import com.zhayi.qookix.R
import com.zhayi.qookix.compose.ui.QkStateCrossfade
import com.zhayi.qookix.compose.ui.SkeletonList

private enum class FrpRoomsPaneState { Loading, Error, Empty, Content }

/**
 * FRP 联机房间（旧界面 `FrpRoomsView.vue` / 344 行 / 9 个命令）。
 *
 * 与「陶瓦联机」的区别：陶瓦是独立进程 + localhost HTTP、要 TUN；
 * FRP 是 frpc 把端口暴露到公网节点中转、不要 VPN。两种并存。
 *
 * **房主**与**访客**操作不同，按钮文案按 `isHost` 切换：
 *   房主：「开启」/「关闭」；访客：「加入」/「离开」。
 * 访客加入后拿到的 `connect` 地址（如 `127.0.0.1:25565`）**必须显示**，
 * 只显示「已加入」不给地址等于没用。
 */
@Composable
fun FrpRoomsPage(
    state: FrpRoomsUiState,
    onRefresh: () -> Unit,
    onCreate: (name: String, nodeId: Int, localPort: Int, password: String?) -> Unit,
    onEnter: (FrpRoomUi) -> Unit,
    onEnterWithPassword: (FrpRoomUi, String) -> Unit = { _, _ -> },
    onExit: (FrpRoomUi) -> Unit,
    onOpenConnect: (String) -> Unit,
    /**
     * 读系统剪贴板（密码框的「粘贴」按钮）。
     *
     * 为什么不用输入框自带的长按粘贴：WebView/Compose 混合壳里长按菜单
     * 时常弹不出来（迁移前的已知问题），而房主发来的密码就是一段要粘的文本。
     *
     * 参数是**异步**的：走 Rust 的 `read_clipboard` 命令（它再回调宿主读原生剪贴板），
     * 拿到文本后回调给页面填进输入框；剪贴板为空/失败时回调 null。
     */
    onReadClipboard: (((String?) -> Unit) -> Unit)? = null,
    /** 读失败且原因是「没登录面板」时，给一条直接回 FRP 面板登录的路。 */
    onOpenFrpPanel: (() -> Unit)? = null,
) {
    var showCreate by remember { mutableStateOf(false) }
    // 建房请求已提交、正在等结果（用来决定对话框何时收起）
    var submitted by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        // ── 顶部说明 + 操作 ────────────────────────────────────────────
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = QkSpacing.lg, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.frp_rooms_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = stringResource(R.string.frp_rooms_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            com.zhayi.qookix.compose.ui.QkButton(
                text = stringResource(R.string.frp_rooms_refresh),
                onClick = onRefresh,
                tone = com.zhayi.qookix.compose.ui.QkButtonTone.Tonal,
                icon = Icons.Filled.Refresh,
                enabled = !state.busy,
                compact = true,
            )
            Spacer(Modifier.width(QkSpacing.xs))
            com.zhayi.qookix.compose.ui.QkButton(
                text = stringResource(R.string.frp_rooms_create),
                onClick = { showCreate = true },
                tone = com.zhayi.qookix.compose.ui.QkButtonTone.Filled,
                icon = Icons.Filled.Add,
                enabled = !state.busy,
                compact = true,
            )
        }

        // ── 已加入时显示的连接地址（最关键的信息）──────────────────────
        state.connectAddress?.let { addr ->
            com.zhayi.qookix.compose.ui.QkCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = QkSpacing.lg, vertical = QkSpacing.xxs),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.primaryContainer,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.frp_rooms_connect_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        // 等宽 + 大字：用户要照着敲
                        Text(
                            text = addr,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontFamily = FontFamily.Monospace,
                            ),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                    com.zhayi.qookix.compose.ui.QkButton(
                        text = stringResource(R.string.frp_rooms_copy),
                        onClick = { onOpenConnect(addr) },
                        tone = com.zhayi.qookix.compose.ui.QkButtonTone.Text,
                        compact = true,
                    )
                }
            }
        }

        // 错误条放在列表前面，避免被列表挤出屏幕
        state.error?.let { msg ->
            Text(
                text = msg,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = QkSpacing.lg, vertical = 8.dp),
            )
        }

        // ── 列表 ──────────────────────────────────────────────────────
        val paneState = when {
            state.busy && state.rooms.isEmpty() -> FrpRoomsPaneState.Loading
            state.rooms.isEmpty() && state.error != null -> FrpRoomsPaneState.Error
            state.rooms.isEmpty() -> FrpRoomsPaneState.Empty
            else -> FrpRoomsPaneState.Content
        }
        QkStateCrossfade(
            targetState = paneState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            label = "frpRoomsPane",
        ) { mode ->
            when (mode) {
                FrpRoomsPaneState.Loading -> Column(modifier = Modifier.padding(QkSpacing.lg)) {
                    SkeletonList(rows = 2, rowHeight = 96.dp)
                }

                // 失败态优先于空态，没登录面板时提供直达登录按钮
                FrpRoomsPaneState.Error -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = stringResource(R.string.frp_rooms_load_failed),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.height(QkSpacing.sm))
                        Row(horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs)) {
                            com.zhayi.qookix.compose.ui.QkButton(
                                text = stringResource(R.string.common_retry),
                                onClick = onRefresh,
                                tone = com.zhayi.qookix.compose.ui.QkButtonTone.Filled,
                                compact = true,
                            )
                            if (onOpenFrpPanel != null && state.error.orEmpty().contains("登录")) {
                                com.zhayi.qookix.compose.ui.QkButton(
                                    text = stringResource(R.string.frp_rooms_go_login),
                                    onClick = onOpenFrpPanel,
                                    tone = com.zhayi.qookix.compose.ui.QkButtonTone.Outlined,
                                    compact = true,
                                )
                            }
                        }
                    }
                }

                FrpRoomsPaneState.Empty -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = stringResource(R.string.frp_rooms_empty_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.height(QkSpacing.xs))
                        Text(
                            text = stringResource(R.string.frp_rooms_empty_desc),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                FrpRoomsPaneState.Content -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(20.dp),
                    verticalArrangement = Arrangement.spacedBy(QkSpacing.sm),
                ) {
                    items(state.rooms, key = { it.id }) { r ->
                        FrpRoomCard(
                            room = r,
                            busy = state.busy,
                            note = state.notes[r.id],
                            onEnter = { onEnter(r) },
                            onEnterWithPassword = { pwd -> onEnterWithPassword(r, pwd) },
                            onExit = { onExit(r) },
                            onReadClipboard = onReadClipboard,
                            modifier = Modifier.animateItem(),
                        )
                    }
                }
            }
        }

    }

    if (showCreate) {
        FrpCreateRoomDialog(
            nodes = state.nodes,
            creating = state.busy,
            error = state.error,
            onDismiss = { showCreate = false },
            // ⚠️ 不再「点一下就关」：失败时要把对话框留着，否则原因一闪而过
            // （2026-10-26 审查 P1-15）。成功时才由下面的副作用收起。
            onCreate = { n, node, port, pwd ->
                submitted = true
                onCreate(n, node, port, pwd)
            },
        )
    }

    // 提交结束：成功（无错误）才收起对话框；失败留着，让对话框自己显示原因
    LaunchedEffect(state.busy, state.error, submitted) {
        if (submitted && !state.busy) {
            submitted = false
            if (state.error == null) showCreate = false
        }
    }
}
@Composable
private fun FrpRoomCard(
    room: FrpRoomUi,
    busy: Boolean,
    note: String?,
    onEnter: () -> Unit,
    onExit: () -> Unit,
    onEnterWithPassword: (String) -> Unit = {},
    /** 读系统剪贴板（密码框「粘贴」）；null = 不显示该按钮。 */
    onReadClipboard: (((String?) -> Unit) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    var showPasswordDialog by remember { mutableStateOf(false) }
    var passwordInput by remember { mutableStateOf("") }
    com.zhayi.qookix.compose.ui.QkCard(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = room.name,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (room.hasPassword) {
                Icon(
                    Icons.Filled.Lock,
                    contentDescription = stringResource(R.string.frp_rooms_has_password),
                    tint = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
            }
            RoomStatusBadge(room.status)
        }

        Spacer(Modifier.height(QkSpacing.xxs))
        Text(
            text = buildString {
                if (room.gameName.isNotBlank()) append(room.gameName).append(" · ")
                if (room.hostName.isNotBlank()) append(room.hostName).append(" · ")
                append("${room.playerCount}/${room.maxPlayers}")
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        if (room.reviewStatus == "pending") {
            Spacer(Modifier.height(QkSpacing.xs))
            Text(
                text = if (room.reviewReason.isNotBlank()) {
                    stringResource(R.string.frp_rooms_reviewing_reason, room.reviewReason)
                } else {
                    stringResource(R.string.frp_rooms_reviewing)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.tertiary,
            )
        }

        if (note != null) {
            Spacer(Modifier.height(QkSpacing.xs))
            Text(
                text = note,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        Spacer(Modifier.height(QkSpacing.sm))
        Row(horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs)) {
            com.zhayi.qookix.compose.ui.QkButton(
                text = if (room.isHost) stringResource(R.string.frp_rooms_start)
                else stringResource(R.string.frp_rooms_join),
                onClick = {
                    if (!room.isHost && room.hasPassword) showPasswordDialog = true else onEnter()
                },
                tone = com.zhayi.qookix.compose.ui.QkButtonTone.Tonal,
                enabled = !busy,
                compact = true,
            )
            com.zhayi.qookix.compose.ui.QkButton(
                text = if (room.isHost) stringResource(R.string.frp_rooms_stop)
                else stringResource(R.string.frp_rooms_leave),
                onClick = onExit,
                tone = com.zhayi.qookix.compose.ui.QkButtonTone.Text,
                enabled = !busy,
                compact = true,
            )
        }
    }

    if (showPasswordDialog) {
        QkDialog(
            onDismissRequest = { showPasswordDialog = false; passwordInput = "" },
            title = { Text(stringResource(R.string.frp_rooms_password_required)) },
            text = {
                Column {
                    OutlinedTextField(
                        value = passwordInput,
                        onValueChange = { passwordInput = it },
                        label = { Text(stringResource(R.string.frp_rooms_password)) },
                    )
                    if (onReadClipboard != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            com.zhayi.qookix.compose.ui.QkButton(
                                text = stringResource(R.string.frp_rooms_paste),
                                onClick = {
                                    onReadClipboard { text ->
                                        text?.takeIf { it.isNotBlank() }?.let {
                                            passwordInput = it.trim()
                                        }
                                    }
                                },
                                tone = com.zhayi.qookix.compose.ui.QkButtonTone.Text,
                                compact = true,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                com.zhayi.qookix.compose.ui.QkButton(
                    text = stringResource(R.string.frp_rooms_join),
                    onClick = {
                        onEnterWithPassword(passwordInput)
                        showPasswordDialog = false
                        passwordInput = ""
                    },
                    tone = com.zhayi.qookix.compose.ui.QkButtonTone.Text,
                    compact = true,
                )
            },
            dismissButton = {
                com.zhayi.qookix.compose.ui.QkButton(
                    text = stringResource(R.string.frp_rooms_cancel),
                    onClick = { showPasswordDialog = false; passwordInput = "" },
                    tone = com.zhayi.qookix.compose.ui.QkButtonTone.Text,
                    compact = true,
                )
            },
        )
    }
}
@Composable
private fun RoomStatusBadge(status: String) {
    // 状态色：在线用主题色，离线/关闭用灰，其余用中性
    val (label, color) = when (status.lowercase()) {
        "online", "running", "active" -> stringResource(R.string.frp_rooms_status_online) to
            MaterialTheme.colorScheme.primary
        "offline", "closed", "stopped" -> stringResource(R.string.frp_rooms_status_closed) to
            MaterialTheme.colorScheme.outline
        "pending", "reviewing" -> stringResource(R.string.frp_rooms_reviewing) to
            MaterialTheme.colorScheme.tertiary
        else -> status to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = color.copy(alpha = 0.16f),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            modifier = Modifier.padding(horizontal = QkSpacing.sm, vertical = 3.dp),
        )
    }
}

@Composable
private fun FrpCreateRoomDialog(
    nodes: List<FrpNodeUi>,
    creating: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onCreate: (name: String, nodeId: Int, localPort: Int, password: String?) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var nodeId by remember { mutableStateOf(nodes.firstOrNull()?.id ?: -1) }
    // 默认 25565（Minecraft 默认端口）—— 大多数用户就是开这个
    var port by remember { mutableStateOf("25565") }
    var password by remember { mutableStateOf("") }

    QkDialog(
        onDismissRequest = { if (!creating) onDismiss() },
        title = { Text(stringResource(R.string.frp_rooms_create)) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.frp_rooms_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(QkSpacing.sm))
                OutlinedTextField(
                    value = port,
                    onValueChange = { v -> port = v.filter { it.isDigit() } },
                    label = { Text(stringResource(R.string.frp_rooms_local_port)) },
                    singleLine = true,
                    supportingText = { Text(stringResource(R.string.frp_rooms_port_hint)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(QkSpacing.sm))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text(stringResource(R.string.frp_rooms_password)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(Modifier.height(QkSpacing.md))
                Text(
                    text = stringResource(R.string.frp_rooms_nodes),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(QkSpacing.xs))
                if (nodes.isEmpty()) {
                    Text(
                        text = stringResource(R.string.frp_rooms_no_nodes),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                } else {
                    // 节点可能多个，横向排列可滑
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScrollable(),
                    ) {
                        nodes.forEach { n ->
                            FilterChip(
                                selected = nodeId == n.id,
                                onClick = { nodeId = n.id },
                                label = { Text(n.label.ifBlank { n.id.toString() }) },
                            )
                        }
                    }
                }

                if (error != null) {
                    Spacer(Modifier.height(QkSpacing.sm))
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            com.zhayi.qookix.compose.ui.QkButton(
                text = stringResource(R.string.frp_rooms_confirm_create),
                onClick = {
                    onCreate(name.trim(), nodeId, port.toIntOrNull() ?: 25565, password.ifBlank { null })
                },
                tone = com.zhayi.qookix.compose.ui.QkButtonTone.Filled,
                enabled = name.trim().isNotEmpty() &&
                    nodeId > 0 &&
                    (port.toIntOrNull() ?: 0) in 1..65535 &&
                    !creating,
                loading = creating,
                compact = true,
            )
        },
        dismissButton = {
            com.zhayi.qookix.compose.ui.QkButton(
                text = stringResource(R.string.frp_rooms_cancel),
                onClick = onDismiss,
                tone = com.zhayi.qookix.compose.ui.QkButtonTone.Text,
                enabled = !creating,
                compact = true,
            )
        },
    )
}

/** 横向滚动包装（rememberScrollState 是 @Composable，不能放进普通扩展函数）。 */
@Composable
private fun Modifier.horizontalScrollable(): Modifier =
    this.horizontalScroll(rememberScrollState())

/** FRP 房间（UI 模型）。 */
data class FrpRoomUi(
    val id: Int,
    val name: String,
    val status: String = "",
    val gameName: String = "",
    val hostName: String = "",
    val playerCount: Int = 0,
    val maxPlayers: Int = 0,
    val hasPassword: Boolean = false,
    /** 是否是自己建的房间（决定按钮文案）。 */
    val isHost: Boolean = false,
    val reviewStatus: String = "",
    val reviewReason: String = "",
)

/** FRP 节点。 */
data class FrpNodeUi(
    /**
     * 节点 id。**必须是 Int** —— Rust 的 `RoomNode.id` 是 i64（`frp.rs:982-983`），
     * 而 `frp_room_create` 签名是 `node_id: i64`。
     *
     * 这里曾是 String：读取时 `optString("id")` 把 i64 变成 "3"，
     * 建房时发出去就是 JSON 字符串，Tauri 报
     * `invalid type: string "3", expected i64` → **建房 100% 失败**。
     */
    val id: Int,
    val label: String = "",
)

/** FRP 房间页状态。 */
data class FrpRoomsUiState(
    val rooms: List<FrpRoomUi> = emptyList(),
    val nodes: List<FrpNodeUi> = emptyList(),
    /** 每个房间的备注（房间 id → 用户写的备注）。房间 id 是 Int（见 [FrpRoomUi.id]）。 */
    val notes: Map<Int, String> = emptyMap(),
    val busy: Boolean = false,
    val error: String? = null,
    /** 进房后拿到的连接地址（显示给用户复制给朋友）。 */
    val connectAddress: String? = null,
)

