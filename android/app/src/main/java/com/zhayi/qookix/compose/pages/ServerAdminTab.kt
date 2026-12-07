package com.zhayi.qookix.compose.pages

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import com.zhayi.qookix.compose.ui.QkDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zhayi.qookix.R
import com.zhayi.qookix.compose.theme.QkSpacing

/** 管理页签内的三个分区。 */
private enum class AdminSection { Players, Backups, Crash }

/**
 * 服务器「管理」页签：玩家 / 整服备份 / 崩溃报告。
 *
 * 这三件事都是**运维动作**而不是游戏配置，所以单独一页，不塞进「设置」：
 * 出事的时候用户是带着目的来的（谁把自己 OP 了、昨天那份备份在哪、
 * 为什么服起不来），三个入口必须一眼可见。
 */
@Composable
internal fun ServerAdminTab(admin: ServerAdminController) {
    var section by remember { mutableStateOf(AdminSection.Players) }
    LaunchedEffect(admin) {
        admin.loadPlayers()
        admin.loadBackups()
        admin.loadCrashReports()
    }

    Column(modifier = Modifier.fillMaxSize().padding(QkSpacing.lg)) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AdminSection.entries.forEach { s ->
                FilterChip(
                    selected = section == s,
                    onClick = { section = s },
                    label = { Text(stringResource(sectionLabel(s))) },
                )
            }
            Spacer(Modifier.weight(1f))
            (admin.notice ?: admin.error)?.let { msg ->
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (admin.error != null) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable { admin.dismissFeedback() },
                )
            }
        }
        Spacer(Modifier.height(QkSpacing.sm))
        when (section) {
            AdminSection.Players -> PlayersSection(admin)
            AdminSection.Backups -> BackupsSection(admin)
            AdminSection.Crash -> CrashSection(admin)
        }
    }
}

private fun sectionLabel(section: AdminSection): Int = when (section) {
    AdminSection.Players -> R.string.server_admin_sec_players
    AdminSection.Backups -> R.string.server_admin_sec_backups
    AdminSection.Crash -> R.string.server_admin_sec_crash
}

// ── 玩家 ────────────────────────────────────────────────────────────────

@Composable
private fun PlayersSection(admin: ServerAdminController) {
    val snap = admin.players
    if (admin.playersLoading && snap == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { com.zhayi.qookix.compose.ui.QkBusy() }
        return
    }
    if (snap == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            com.zhayi.qookix.compose.ui.QkEmpty(text = admin.playersError ?: stringResource(R.string.server_admin_empty_players))
        }
        return
    }

    // 添加对话框：kind = op / whitelist / ban
    var askKind by remember { mutableStateOf<String?>(null) }
    var nameInput by remember { mutableStateOf("") }
    var levelInput by remember { mutableStateOf("4") }

    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.server_admin_whitelist),
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.width(QkSpacing.xs))
            // ⚠️ 停服时也要能改：后端 `server_players::set_whitelist` 明确支持
            // 「运行中走控制台命令、停服直接写 server.properties」——
            // 原来这里按 `snap.running` 禁用，导致「开服前想先把白名单打开」
            // 这个最正常的动作做不到（下面的加人按钮禁用是对的：那是控制台命令）。
            Switch(
                checked = snap.whitelistOn,
                onCheckedChange = { admin.setWhitelist(it) },
            )
            Spacer(Modifier.weight(1f))
            if (!snap.running) {
                Text(
                    text = stringResource(R.string.server_admin_not_running),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
        Spacer(Modifier.height(QkSpacing.xs))
        Row(horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs)) {
            com.zhayi.qookix.compose.ui.QkButton(
                text = stringResource(R.string.server_admin_add_op),
                onClick = { askKind = "op"; nameInput = "" },
                tone = com.zhayi.qookix.compose.ui.QkButtonTone.Text,
                enabled = snap.running,
                compact = true,
            )
            com.zhayi.qookix.compose.ui.QkButton(
                text = stringResource(R.string.server_admin_add_whitelist),
                onClick = { askKind = "whitelist_add"; nameInput = "" },
                tone = com.zhayi.qookix.compose.ui.QkButtonTone.Text,
                enabled = snap.running,
                compact = true,
            )
            com.zhayi.qookix.compose.ui.QkButton(
                text = stringResource(R.string.server_admin_add_ban),
                onClick = { askKind = "ban"; nameInput = "" },
                tone = com.zhayi.qookix.compose.ui.QkButtonTone.Text,
                enabled = snap.running,
                compact = true,
            )
        }
        Spacer(Modifier.height(QkSpacing.xs))

        LazyColumn(verticalArrangement = Arrangement.spacedBy(QkSpacing.xs)) {
            item { GroupTitle(stringResource(R.string.server_admin_ops)) }
            if (snap.ops.isEmpty()) {
                item { EmptyRow(stringResource(R.string.server_admin_empty_ops)) }
            }
            items(snap.ops, key = { "op-${it.name}" }) { op ->
                PlayerRow(
                    title = op.name,
                    subtitle = "Lv.${op.level}",
                    onRemove = { admin.playerAction("deop", op.name) },
                    enabled = admin.busyAction == null && snap.running,
                )
            }

            item { GroupTitle(stringResource(R.string.server_admin_whitelist_list)) }
            if (snap.whitelist.isEmpty()) {
                item { EmptyRow(stringResource(R.string.server_admin_empty_whitelist)) }
            }
            items(snap.whitelist, key = { "wl-${it.name}" }) { entry ->
                PlayerRow(
                    title = entry.name,
                    subtitle = null,
                    onRemove = { admin.playerAction("whitelist_remove", entry.name) },
                    enabled = admin.busyAction == null && snap.running,
                )
            }

            item { GroupTitle(stringResource(R.string.server_admin_banned)) }
            if (snap.banned.isEmpty()) {
                item { EmptyRow(stringResource(R.string.server_admin_empty_banned)) }
            }
            items(snap.banned, key = { "ban-${it.name}" }) { entry ->
                PlayerRow(
                    title = entry.name,
                    subtitle = entry.reason.ifBlank { entry.expires },
                    onRemove = { admin.playerAction("pardon", entry.name) },
                    enabled = admin.busyAction == null && snap.running,
                )
            }
        }
    }

    askKind?.let { kind ->
        QkDialog(
            onDismissRequest = { askKind = null },
            title = { Text(stringResource(R.string.server_admin_player_name)) },
            text = {
                Column {
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { nameInput = it.trim() },
                        singleLine = true,
                        label = { Text(stringResource(R.string.server_admin_player_name)) },
                        supportingText = { Text(stringResource(R.string.server_admin_player_name_hint)) },
                    )
                    if (kind == "op") {
                        Spacer(Modifier.height(QkSpacing.sm))
                        OutlinedTextField(
                            value = levelInput,
                            onValueChange = { v -> levelInput = v.filter(Char::isDigit).take(1) },
                            singleLine = true,
                            label = { Text(stringResource(R.string.server_admin_op_level)) },
                        )
                    }
                }
            },
            confirmButton = {
                com.zhayi.qookix.compose.ui.QkButton(
                    text = stringResource(android.R.string.ok),
                    onClick = {
                        val lv = levelInput.toIntOrNull()?.coerceIn(1, 4)
                        admin.playerAction(kind, nameInput, lv)
                        askKind = null
                    },
                    tone = com.zhayi.qookix.compose.ui.QkButtonTone.Filled,
                    enabled = nameInput.isNotBlank(),
                    compact = true,
                )
            },
            dismissButton = {
                com.zhayi.qookix.compose.ui.QkButton(
                    text = stringResource(R.string.server_detail_cancel),
                    onClick = { askKind = null },
                    tone = com.zhayi.qookix.compose.ui.QkButtonTone.Text,
                    compact = true,
                )
            },
        )
    }
}

@Composable
private fun PlayerRow(
    title: String,
    subtitle: String?,
    onRemove: () -> Unit,
    enabled: Boolean,
) {
    com.zhayi.qookix.compose.ui.QkCard(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = QkSpacing.md, vertical = QkSpacing.xs),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            subtitle?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.outline,
                )
                Spacer(Modifier.width(QkSpacing.sm))
            }
            com.zhayi.qookix.compose.ui.QkButton(
                text = stringResource(R.string.server_admin_remove),
                onClick = onRemove,
                tone = com.zhayi.qookix.compose.ui.QkButtonTone.Text,
                enabled = enabled,
                compact = true,
            )
        }
    }
}

// ── 备份 ────────────────────────────────────────────────────────────────

@Composable
private fun BackupsSection(admin: ServerAdminController) {
    var askRestore by remember { mutableStateOf<ServerBackupItem?>(null) }
    var askDelete by remember { mutableStateOf<ServerBackupItem?>(null) }

    Column(Modifier.fillMaxSize()) {
        Text(
            text = stringResource(R.string.server_admin_backups_intro),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(QkSpacing.xs))
        Row(verticalAlignment = Alignment.CenterVertically) {
            com.zhayi.qookix.compose.ui.QkButton(
                text = stringResource(R.string.server_admin_backup_now),
                onClick = { admin.createBackup() },
                tone = com.zhayi.qookix.compose.ui.QkButtonTone.Text,
                enabled = !admin.backupsBusy,
                compact = true,
            )
            Spacer(Modifier.width(QkSpacing.md))
            Text(
                text = stringResource(R.string.server_admin_backup_keep),
                style = MaterialTheme.typography.bodySmall,
            )
            com.zhayi.qookix.compose.ui.QkButton(
                text = "−",
                onClick = { admin.backupKeep = (admin.backupKeep - 1).coerceAtLeast(0) },
                tone = com.zhayi.qookix.compose.ui.QkButtonTone.Text,
                compact = true,
            )
            Text("${admin.backupKeep}", style = MaterialTheme.typography.bodyMedium)
            com.zhayi.qookix.compose.ui.QkButton(
                text = "+",
                onClick = { admin.backupKeep = (admin.backupKeep + 1).coerceAtMost(20) },
                tone = com.zhayi.qookix.compose.ui.QkButtonTone.Text,
                compact = true,
            )
            Spacer(Modifier.weight(1f))
            if (admin.backupsBusy) {
                CircularProgressIndicator(modifier = Modifier.width(18.dp).height(18.dp))
                Spacer(Modifier.width(QkSpacing.xs))
                Text(stringResource(R.string.server_admin_busy), style = MaterialTheme.typography.bodySmall)
            }
        }

        if (admin.backupsLoading && admin.backups.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { com.zhayi.qookix.compose.ui.QkBusy() }
            return@Column
        }
        if (admin.backups.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                com.zhayi.qookix.compose.ui.QkEmpty(text = stringResource(R.string.server_admin_backups_empty))
            }
            return@Column
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(QkSpacing.xs)) {
            items(admin.backups, key = { it.fileName }) { item ->
                com.zhayi.qookix.compose.ui.QkCard(
                    modifier = Modifier.fillMaxWidth().animateItem(),
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = QkSpacing.md, vertical = QkSpacing.xs),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = item.fileName,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = ServerDetailRepo.fmtSize(item.sizeBytes),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.outline,
                            )
                        }
                        com.zhayi.qookix.compose.ui.QkButton(
                            text = stringResource(R.string.server_admin_backup_restore),
                            onClick = { askRestore = item },
                            tone = com.zhayi.qookix.compose.ui.QkButtonTone.Text,
                            enabled = !admin.backupsBusy,
                            compact = true,
                        )
                        com.zhayi.qookix.compose.ui.QkButton(
                            text = stringResource(R.string.server_detail_delete),
                            onClick = { askDelete = item },
                            tone = com.zhayi.qookix.compose.ui.QkButtonTone.Text,
                            enabled = !admin.backupsBusy,
                            compact = true,
                        )
                    }
                }
            }
        }
    }

    askRestore?.let { item ->
        QkDialog(
            onDismissRequest = { askRestore = null },
            title = { Text(stringResource(R.string.server_admin_restore_title)) },
            text = { Text(stringResource(R.string.server_admin_restore_message, item.fileName)) },
            confirmButton = {
                com.zhayi.qookix.compose.ui.QkButton(
                    text = stringResource(R.string.server_admin_backup_restore),
                    onClick = { admin.restoreBackup(item.fileName); askRestore = null },
                    tone = com.zhayi.qookix.compose.ui.QkButtonTone.Filled,
                    compact = true,
                )
            },
            dismissButton = {
                com.zhayi.qookix.compose.ui.QkButton(
                    text = stringResource(R.string.server_detail_cancel),
                    onClick = { askRestore = null },
                    tone = com.zhayi.qookix.compose.ui.QkButtonTone.Text,
                    compact = true,
                )
            },
        )
    }
    askDelete?.let { item ->
        QkDialog(
            onDismissRequest = { askDelete = null },
            title = { Text(stringResource(R.string.server_admin_delete_title)) },
            text = { Text(stringResource(R.string.server_admin_delete_message, item.fileName)) },
            confirmButton = {
                com.zhayi.qookix.compose.ui.QkButton(
                    text = stringResource(R.string.server_detail_delete),
                    onClick = { admin.deleteBackup(item.fileName); askDelete = null },
                    tone = com.zhayi.qookix.compose.ui.QkButtonTone.Danger,
                    compact = true,
                )
            },
            dismissButton = {
                com.zhayi.qookix.compose.ui.QkButton(
                    text = stringResource(R.string.server_detail_cancel),
                    onClick = { askDelete = null },
                    tone = com.zhayi.qookix.compose.ui.QkButtonTone.Text,
                    compact = true,
                )
            },
        )
    }
}

// ── 崩溃报告 ────────────────────────────────────────────────────────────

@Composable
private fun CrashSection(admin: ServerAdminController) {
    Column(Modifier.fillMaxSize()) {
        Text(
            text = stringResource(R.string.server_admin_crash_intro),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(QkSpacing.xs))
        if (admin.crashLoading && admin.crashReports.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { com.zhayi.qookix.compose.ui.QkBusy() }
            return@Column
        }
        if (admin.crashReports.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                com.zhayi.qookix.compose.ui.QkEmpty(text = stringResource(R.string.server_admin_crash_empty))
            }
            return@Column
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(QkSpacing.xs)) {
            items(admin.crashReports, key = { it.fileName }) { item ->
                com.zhayi.qookix.compose.ui.QkCard(
                    modifier = Modifier.fillMaxWidth().animateItem(),
                    onClick = { admin.openCrashReport(item.fileName) },
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = QkSpacing.md, vertical = QkSpacing.xs),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = item.fileName,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${sourceLabel(item.source)} · ${ServerDetailRepo.fmtSize(item.sizeBytes)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.outline,
                            )
                        }
                        Text("›", style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }

    val title = admin.crashTitle
    val text = admin.crashText
    if (title != null && text != null) {
        QkDialog(
            onDismissRequest = { admin.closeCrashReport() },
            title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = {
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .height(360.dp)
                        .verticalScroll(rememberScrollState())
                        .horizontalScroll(rememberScrollState()),
                )
            },
            confirmButton = {
                com.zhayi.qookix.compose.ui.QkButton(
                    text = stringResource(R.string.server_admin_close),
                    onClick = { admin.closeCrashReport() },
                    tone = com.zhayi.qookix.compose.ui.QkButtonTone.Text,
                    compact = true,
                )
            },
        )
    }
}

private fun sourceLabel(source: String): String =
    if (source == "jvm") "JVM" else "Minecraft"

// ── 小组件 ──────────────────────────────────────────────────────────────

@Composable
private fun GroupTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onBackground,
        modifier = Modifier.padding(top = QkSpacing.xs),
    )
}

@Composable
private fun EmptyRow(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.outline,
    )
}
