package com.zhayi.qookix.compose.pages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.unit.dp
import com.zhayi.qookix.compose.ui.QkCompactSearchField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import com.zhayi.qookix.R
import com.zhayi.qookix.compose.theme.QkSpacing
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

@Composable
internal fun QookixFriendsPane(
    account: QookixAccount,
    actions: QookixActions,
    onJoinInvite: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val share by account.activeShare.collectAsState()

    var query by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<QookixSearchHit>>(emptyList()) }
    var friends by remember { mutableStateOf<List<QookixFriend>>(emptyList()) }
    var incoming by remember { mutableStateOf<List<QookixFriendRequest>>(emptyList()) }
    var outgoing by remember { mutableStateOf<List<QookixFriendRequest>>(emptyList()) }
    var invites by remember { mutableStateOf<List<QookixInvite>>(emptyList()) }
    var blocks by remember { mutableStateOf<List<QookixBlock>>(emptyList()) }
    var showBlocks by remember { mutableStateOf(false) }
    var removeTarget by remember { mutableStateOf<QookixBriefUser?>(null) }

    suspend fun reloadAll() = coroutineScope {
        val f = async { runCatching { account.friends() }.getOrDefault(emptyList()) }
        val inc = async { runCatching { account.friendRequests("incoming") }.getOrDefault(emptyList()) }
        val out = async { runCatching { account.friendRequests("outgoing") }.getOrDefault(emptyList()) }
        val inv = async { runCatching { account.invites() }.getOrDefault(emptyList()) }
        val blk = async { runCatching { account.blocks() }.getOrDefault(emptyList()) }
        friends = f.await()
        incoming = inc.await()
        outgoing = out.await()
        invites = inv.await()
        blocks = blk.await()
    }

    LaunchedEffect(account) {
        actions.awaitIdle()
        actions.run { reloadAll() }
    }

    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        QkCompactSearchField(
            value = query,
            onValueChange = { query = it },
            placeholder = stringResource(R.string.qookix_friends_search_hint),
            enabled = !actions.busy,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {
                focus.clearFocus()
                actions.run { hits = account.searchUsers(query) }
            }),
            modifier = Modifier.weight(1f),
        )
        Button(
            enabled = !actions.busy && query.isNotBlank(),
            modifier = Modifier.height(40.dp),
            onClick = {
                focus.clearFocus()
                actions.run { hits = account.searchUsers(query) }
            },
        ) { Text(stringResource(R.string.qookix_friends_search)) }
    }

    if (hits.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(QkSpacing.xs)) {
            hits.forEach { hit ->
                Card(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.fillMaxWidth().padding(QkSpacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(QkSpacing.sm),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(hit.user.displayName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("@${hit.user.username}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        when (hit.relation) {
                            "friend" -> Text(stringResource(R.string.qookix_friends_list), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            "requested" -> Text(stringResource(R.string.qookix_friends_requested), style = MaterialTheme.typography.labelMedium)
                            "blocked", "blocked_by" -> Text(stringResource(R.string.qookix_friends_blocks), style = MaterialTheme.typography.labelMedium)
                            else -> TextButton(enabled = !actions.busy, onClick = {
                                actions.run(R.string.qookix_friends_request_sent) {
                                    account.sendFriendRequest(hit.user.uid)
                                    hits = hits.map { if (it.user.uid == hit.user.uid) it.copy(relation = "requested") else it }
                                    reloadAll()
                                }
                            }) { Text(stringResource(R.string.qookix_friends_add)) }
                        }
                    }
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }

    if (invites.isNotEmpty()) {
        Text(stringResource(R.string.qookix_friends_invites), style = MaterialTheme.typography.titleSmall)
        invites.forEach { inv ->
            Card(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().padding(QkSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(QkSpacing.sm),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.qookix_friends_invite_from, inv.fromUser), style = MaterialTheme.typography.titleSmall)
                        val info = listOf(inv.roomTitle.ifBlank { stringResource(R.string.qookix_friend_room_untitled) }, inv.gameVersion)
                            .filter { it.isNotBlank() }.joinToString(" · ")
                        Text(info, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(enabled = !actions.busy, onClick = {
                        actions.run {
                            account.declineInvite(inv.id)
                            invites = invites.filterNot { it.id == inv.id }
                        }
                    }) { Text(stringResource(R.string.qookix_friends_reject)) }
                    Button(enabled = !actions.busy, onClick = {
                        actions.run {
                            val code = account.acceptInvite(inv.id)
                            invites = invites.filterNot { it.id == inv.id }
                            onJoinInvite(code)
                        }
                    }) { Text(stringResource(R.string.qookix_friends_invite_accept)) }
                }
            }
        }
    }

    if (incoming.isNotEmpty()) {
        Text(stringResource(R.string.qookix_friends_incoming), style = MaterialTheme.typography.titleSmall)
        incoming.forEach { req ->
            Card(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().padding(QkSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(req.user.displayName, style = MaterialTheme.typography.titleSmall)
                        if (req.message.isNotBlank()) {
                            Text(req.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    TextButton(enabled = !actions.busy, onClick = {
                        actions.run {
                            account.respondFriendRequest(req.id, "reject")
                            reloadAll()
                        }
                    }) { Text(stringResource(R.string.qookix_friends_reject)) }
                    Button(enabled = !actions.busy, onClick = {
                        actions.run {
                            account.respondFriendRequest(req.id, "accept")
                            reloadAll()
                        }
                    }) { Text(stringResource(R.string.qookix_friends_accept)) }
                }
            }
        }
    }

    if (outgoing.isNotEmpty()) {
        Text(stringResource(R.string.qookix_friends_outgoing), style = MaterialTheme.typography.titleSmall)
        outgoing.forEach { req ->
            Row(
                Modifier.fillMaxWidth().padding(vertical = QkSpacing.xxs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(req.user.displayName, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                TextButton(enabled = !actions.busy, onClick = {
                    actions.run {
                        account.respondFriendRequest(req.id, "cancel")
                        reloadAll()
                    }
                }) { Text(stringResource(R.string.qookix_friends_cancel)) }
            }
        }
    }

    Text(stringResource(R.string.qookix_friends_list), style = MaterialTheme.typography.titleSmall)
    if (friends.isEmpty()) {
        Text(stringResource(R.string.qookix_friends_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    } else {
        friends.forEach { f ->
            Card(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().padding(QkSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(f.user.displayName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val status = if (f.online) stringResource(R.string.qookix_friends_online) else stringResource(R.string.qookix_friends_offline)
                        val sub = listOf(status, f.activityText).filter { it.isNotBlank() }.joinToString(" · ")
                        Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    share?.let { activeShare ->
                        OutlinedButton(enabled = !actions.busy, onClick = {
                            actions.run(R.string.qookix_friends_invited) {
                                account.sendInvite(activeShare.roomId, f.user.uid)
                            }
                        }) { Text(stringResource(R.string.qookix_friends_invite)) }
                    }
                    TextButton(enabled = !actions.busy, onClick = { removeTarget = f.user }) {
                        Text(stringResource(R.string.qookix_friends_remove), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }

    if (blocks.isNotEmpty()) {
        TextButton(onClick = { showBlocks = !showBlocks }) {
            Text("${stringResource(R.string.qookix_friends_blocks)} (${blocks.size})")
        }
        if (showBlocks) {
            blocks.forEach { b ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(b.user.displayName, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    TextButton(enabled = !actions.busy, onClick = {
                        actions.run {
                            account.setBlock(b.user.uid, false)
                            reloadAll()
                        }
                    }) { Text(stringResource(R.string.qookix_friends_unblock)) }
                }
            }
        }
    }

    removeTarget?.let { target ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { removeTarget = null },
            title = { Text(stringResource(R.string.qookix_friends_remove)) },
            text = { Text(context.getString(R.string.qookix_friends_remove_confirm, target.displayName)) },
            confirmButton = {
                TextButton(onClick = {
                    removeTarget = null
                    actions.run {
                        account.removeFriend(target.uid)
                        reloadAll()
                    }
                }) { Text(stringResource(R.string.dialog_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { removeTarget = null }) { Text(stringResource(R.string.dialog_cancel)) }
            },
        )
    }
}
