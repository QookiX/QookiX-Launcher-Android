package com.zhayi.qookix.compose.pages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tune
import com.zhayi.qookix.compose.ui.QkDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zhayi.qookix.R
import com.zhayi.qookix.compose.theme.QkSpacing
import com.zhayi.qookix.compose.ui.QkCompactSearchField
import com.zhayi.qookix.compose.ui.QkFeedback
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val PLAY_TYPES = listOf(
    "" to R.string.qookix_play_type_all,
    "survival" to R.string.qookix_play_type_survival,
    "creative" to R.string.qookix_play_type_creative,
    "modded" to R.string.qookix_play_type_modded,
    "minigame" to R.string.qookix_play_type_minigame,
    "casual" to R.string.qookix_play_type_casual,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QookixFriendRoomsPage(account: QookixAccount, canJoin: Boolean, onJoin: (String) -> Unit) {
    val user by account.user.collectAsState()
    if (user == null) {
        QookixSignInCard(account, Modifier.padding(QkSpacing.lg))
        return
    }

    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()

    var isPublic by remember(user) { mutableStateOf(true) }
    var page by remember(user, isPublic) { mutableIntStateOf(1) }
    var revision by remember(user, isPublic) { mutableIntStateOf(0) }
    var query by remember(user) { mutableStateOf("") }
    var submittedQuery by remember(user) { mutableStateOf("") }
    var versionFilter by remember(user) { mutableStateOf("") }
    var playType by remember(user) { mutableStateOf("") }
    var filterOpen by remember { mutableStateOf(false) }

    var rooms by remember(user, isPublic) { mutableStateOf(emptyList<QookixFriendRoom>()) }
    var invites by remember(user) { mutableStateOf(emptyList<QookixInvite>()) }
    var hasMore by remember(user, isPublic) { mutableStateOf(false) }
    var loading by remember(user, isPublic) { mutableStateOf(true) }
    var error by remember(user, isPublic) { mutableStateOf<String?>(null) }

    var reportTarget by remember { mutableStateOf<QookixFriendRoom?>(null) }
    var reportReason by remember { mutableStateOf("") }
    var reporting by remember { mutableStateOf(false) }

    val activeFilters = (if (versionFilter.isNotBlank()) 1 else 0) + (if (playType.isNotBlank()) 1 else 0)

    LaunchedEffect(user, isPublic, page, revision, submittedQuery, playType, versionFilter) {
        loading = true
        error = null
        try {
            if (!isPublic && page == 1) {
                invites = runCatching { account.invites() }.getOrDefault(emptyList())
            }
            val result = if (isPublic) {
                account.publicRooms(submittedQuery, page, versionFilter, playType)
            } else {
                account.friendRooms(page)
            }
            rooms = if (page == 1) result.rooms else (rooms + result.rooms).distinctBy { it.id }
            hasMore = result.hasMore
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failed: Exception) {
            val msg = qookixErrorText(context, failed)
            error = msg
            QkFeedback.showError(msg)
        } finally {
            loading = false
        }
    }

    Column(Modifier.fillMaxSize()) {
        BoxWithConstraints(
            Modifier.fillMaxWidth().padding(horizontal = QkSpacing.md, vertical = 6.dp),
        ) {
            val wide = maxWidth >= 500.dp
            val scopeChips: @Composable () -> Unit = {
                Row(horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs)) {
                    FilterChip(
                        selected = isPublic,
                        onClick = { isPublic = true },
                        label = { Text(stringResource(R.string.qookix_public_rooms)) },
                    )
                    FilterChip(
                        selected = !isPublic,
                        onClick = { isPublic = false },
                        label = { Text(stringResource(R.string.qookix_friend_rooms)) },
                    )
                }
            }
            val searchField: @Composable (Modifier) -> Unit = { m ->
                QkCompactSearchField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = stringResource(R.string.qookix_public_rooms_search_hint),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        focus.clearFocus()
                        page = 1
                        submittedQuery = query
                    }),
                    modifier = m,
                )
            }
            val actions: @Composable () -> Unit = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isPublic) {
                        com.zhayi.qookix.compose.ui.QkIconButton(
                            icon = Icons.Filled.Tune,
                            contentDescription = stringResource(R.string.browse_filter),
                            onClick = { filterOpen = true },
                            tint = if (activeFilters > 0) MaterialTheme.colorScheme.primary else null,
                        )
                    }
                    com.zhayi.qookix.compose.ui.QkIconButton(
                        icon = Icons.Filled.Refresh,
                        contentDescription = stringResource(R.string.qookix_account_refresh),
                        onClick = { page = 1; revision++ },
                        enabled = !loading,
                    )
                }
            }

            if (wide) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(QkSpacing.sm),
                ) {
                    scopeChips()
                    if (isPublic) searchField(Modifier.weight(1f)) else Spacer(Modifier.weight(1f))
                    actions()
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(QkSpacing.xs)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        scopeChips()
                        Spacer(Modifier.weight(1f))
                        actions()
                    }
                    if (isPublic) searchField(Modifier.fillMaxWidth())
                }
            }
        }

        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())

        val isEmpty = !loading && error == null && rooms.isEmpty() && (isPublic || invites.isEmpty())
        if (isEmpty || (error != null && rooms.isEmpty())) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (error != null) {
                    com.zhayi.qookix.compose.ui.QkButton(
                        text = stringResource(R.string.common_retry),
                        onClick = { revision++ },
                        tone = com.zhayi.qookix.compose.ui.QkButtonTone.Text,
                        compact = true,
                    )
                } else {
                    com.zhayi.qookix.compose.ui.QkEmpty(
                        text = stringResource(if (isPublic) R.string.qookix_public_rooms_empty else R.string.qookix_friend_rooms_empty),
                    )
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 300.dp),
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = QkSpacing.md, vertical = QkSpacing.xs),
                horizontalArrangement = Arrangement.spacedBy(QkSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(QkSpacing.sm),
            ) {
                if (!isPublic && invites.isNotEmpty()) {
                    items(invites, key = { "inv_${it.id}" }, span = { GridItemSpan(maxLineSpan) }) { inv ->
                        com.zhayi.qookix.compose.ui.QkCard(modifier = Modifier.fillMaxWidth().animateItem()) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(QkSpacing.sm),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(stringResource(R.string.qookix_friends_invite_from, inv.fromUser), style = MaterialTheme.typography.titleSmall)
                                    val info = listOf(inv.roomTitle.ifBlank { stringResource(R.string.qookix_friend_room_untitled) }, inv.gameVersion)
                                        .filter { it.isNotBlank() }.joinToString(" · ")
                                    Text(info, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                                }
                                com.zhayi.qookix.compose.ui.QkButton(
                                    text = stringResource(R.string.qookix_friends_reject),
                                    onClick = {
                                        scope.launch {
                                            runCatching { account.declineInvite(inv.id) }
                                            invites = invites.filterNot { it.id == inv.id }
                                        }
                                    },
                                    tone = com.zhayi.qookix.compose.ui.QkButtonTone.Text,
                                    compact = true,
                                )
                                com.zhayi.qookix.compose.ui.QkButton(
                                    text = stringResource(R.string.qookix_friends_invite_accept),
                                    onClick = {
                                        scope.launch {
                                            runCatching { account.acceptInvite(inv.id) }
                                                .onSuccess { code ->
                                                    invites = invites.filterNot { it.id == inv.id }
                                                    onJoin(code)
                                                }
                                                .onFailure { QkFeedback.showError(qookixErrorText(context, it)) }
                                        }
                                    },
                                    tone = com.zhayi.qookix.compose.ui.QkButtonTone.Filled,
                                    enabled = canJoin,
                                    compact = true,
                                )
                            }
                        }
                    }
                }

                items(rooms, key = { it.id }) { room ->
                    com.zhayi.qookix.compose.ui.QkCard(modifier = Modifier.fillMaxWidth().animateItem()) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(QkSpacing.sm),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    room.title.ifBlank { stringResource(R.string.qookix_friend_room_untitled) },
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val info = listOf(
                                    room.owner,
                                    room.version,
                                    room.playType,
                                    if (room.playersCount > 0) "${room.playersCount}人" else "",
                                ).filter { it.isNotBlank() }.joinToString(" · ")
                                if (info.isNotEmpty()) {
                                    Text(info, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            if (isPublic) {
                                com.zhayi.qookix.compose.ui.QkButton(
                                    text = stringResource(R.string.qookix_room_report),
                                    onClick = {
                                        reportTarget = room
                                        reportReason = ""
                                    },
                                    tone = com.zhayi.qookix.compose.ui.QkButtonTone.Text,
                                    compact = true,
                                )
                            }
                            com.zhayi.qookix.compose.ui.QkButton(
                                text = stringResource(R.string.multiplayer_join_room),
                                onClick = { onJoin(room.code) },
                                tone = com.zhayi.qookix.compose.ui.QkButtonTone.Filled,
                                enabled = canJoin,
                                compact = true,
                            )
                        }
                    }
                }

                if (hasMore && error == null) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            com.zhayi.qookix.compose.ui.QkButton(
                                text = stringResource(R.string.qookix_friend_rooms_more),
                                onClick = { page++ },
                                tone = com.zhayi.qookix.compose.ui.QkButtonTone.Text,
                                enabled = !loading,
                                compact = true,
                            )
                        }
                    }
                }
            }
        }
    }

    if (filterOpen) {
        var draftVersion by remember { mutableStateOf(versionFilter) }
        var draftPlayType by remember { mutableStateOf(playType) }
        QkDialog(
            onDismissRequest = { filterOpen = false },
            title = { Text(stringResource(R.string.browse_filter)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(QkSpacing.sm)) {
                    OutlinedTextField(
                        value = draftVersion,
                        onValueChange = { draftVersion = it.take(32) },
                        label = { Text(stringResource(R.string.qookix_public_rooms_version_hint)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs),
                        verticalArrangement = Arrangement.spacedBy(QkSpacing.xxs),
                    ) {
                        PLAY_TYPES.forEach { (key, labelRes) ->
                            FilterChip(
                                selected = draftPlayType == key,
                                onClick = { draftPlayType = key },
                                label = { Text(stringResource(labelRes)) },
                            )
                        }
                    }
                }
            },
            confirmButton = {
                com.zhayi.qookix.compose.ui.QkButton(
                    text = stringResource(R.string.dialog_confirm),
                    onClick = {
                        page = 1
                        versionFilter = draftVersion.trim()
                        playType = draftPlayType
                        filterOpen = false
                    },
                    tone = com.zhayi.qookix.compose.ui.QkButtonTone.Filled,
                    compact = true,
                )
            },
            dismissButton = {
                com.zhayi.qookix.compose.ui.QkButton(
                    text = stringResource(R.string.browse_reset),
                    onClick = {
                        page = 1
                        versionFilter = ""
                        playType = ""
                        filterOpen = false
                    },
                    tone = com.zhayi.qookix.compose.ui.QkButtonTone.Text,
                    compact = true,
                )
            },
        )
    }

    reportTarget?.let { target ->
        QkDialog(
            onDismissRequest = { if (!reporting) reportTarget = null },
            title = { Text(stringResource(R.string.qookix_room_report_title)) },
            text = {
                OutlinedTextField(
                    value = reportReason,
                    onValueChange = { reportReason = it.take(300) },
                    label = { Text(stringResource(R.string.qookix_room_report_hint)) },
                    enabled = !reporting,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                com.zhayi.qookix.compose.ui.QkButton(
                    text = stringResource(R.string.dialog_confirm),
                    onClick = {
                        reporting = true
                        scope.launch {
                            try {
                                account.reportRoom(target.id, reportReason)
                                reportTarget = null
                                QkFeedback.show(context.getString(R.string.qookix_room_reported))
                            } catch (e: Exception) {
                                QkFeedback.showError(qookixErrorText(context, e))
                            } finally {
                                reporting = false
                            }
                        }
                    },
                    tone = com.zhayi.qookix.compose.ui.QkButtonTone.Filled,
                    enabled = !reporting && reportReason.trim().length >= 3,
                    compact = true,
                )
            },
            dismissButton = {
                com.zhayi.qookix.compose.ui.QkButton(
                    text = stringResource(R.string.dialog_cancel),
                    onClick = { reportTarget = null },
                    tone = com.zhayi.qookix.compose.ui.QkButtonTone.Text,
                    enabled = !reporting,
                    compact = true,
                )
            },
        )
    }
}
