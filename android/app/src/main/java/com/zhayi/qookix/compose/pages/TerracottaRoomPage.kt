package com.zhayi.qookix.compose.pages

import android.content.ClipboardManager
import android.content.ClipData
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import com.zhayi.qookix.compose.ui.QkDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import com.zhayi.qookix.compose.ui.QkButton
import com.zhayi.qookix.compose.ui.QkButtonTone
import com.zhayi.qookix.compose.ui.QkCard
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.zhayi.qookix.R
import com.zhayi.qookix.compose.theme.QkSpacing
import com.zhayi.qookix.compose.ui.QkFeedback

@Composable
internal fun TerracottaRoomPage(
    controls: TerracottaRoomControls,
    qookixAccount: QookixAccount? = null,
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val clipboard = context.getSystemService(ClipboardManager::class.java)
    val scope = rememberCoroutineScope()
    val room = controls.state
    var roomInput by rememberSaveable { mutableStateOf("") }
    val qookixUser = qookixAccount?.user?.collectAsState()?.value
    val activeShare = qookixAccount?.activeShare?.collectAsState()?.value
    var shareDialogOpen by remember { mutableStateOf(false) }
    var shareTitle by rememberSaveable { mutableStateOf("") }
    var shareVisibility by rememberSaveable { mutableStateOf("friends") }
    var shareVersion by rememberSaveable { mutableStateOf("") }
    var shareBusy by remember { mutableStateOf(false) }

    LaunchedEffect(room.hosting) {
        if (!room.hosting && activeShare != null) {
            qookixAccount?.stopShare()
        }
    }
    val code = roomInput.trim()
    val invalidCode = code.isNotEmpty() && !validTerracottaRoomCode(code)
    val canAct = controls.enabled && !controls.busy
    val canJoin = canAct && !room.hosting && !room.guesting && validTerracottaRoomCode(code)

    fun copy(value: String, label: Int, message: Int) {
        clipboard?.setPrimaryClip(ClipData.newPlainText(context.getString(label), value))
        QkFeedback.show(context.getString(message))
    }

    val host: @Composable () -> Unit = {
        RoomActionCard(R.string.multiplayer_host_title) {
            if (room.hosting && room.code.isNotBlank()) {
                Text(room.code, style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace))
                QkButton(
                    text = stringResource(R.string.multiplayer_copy_room_code),
                    onClick = {
                        copy(room.code, R.string.multiplayer_room_code_label, R.string.frp_room_code_copied)
                    },
                    tone = QkButtonTone.Text,
                    compact = true,
                )
            } else {
                Text(
                    stringResource(if (room.hosting) R.string.multiplayer_host_lan_hint else R.string.multiplayer_host_desc),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            QkButton(
                text = stringResource(if (room.hosting) R.string.multiplayer_tunnel_stop else R.string.multiplayer_tunnel_start),
                onClick = if (room.hosting) controls.onLeave else controls.onHost,
                tone = if (room.hosting) QkButtonTone.Danger else QkButtonTone.Filled,
                enabled = canAct && !room.guesting,
                compact = true,
            )
            if (room.hosting && room.code.isNotBlank() && qookixUser != null) {
                if (activeShare != null) {
                    Text(
                        stringResource(
                            if (activeShare.visibility == "public") R.string.qookix_room_share_active_public
                            else R.string.qookix_room_share_active_friends,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    QkButton(
                        text = stringResource(R.string.qookix_room_share_stop),
                        onClick = {
                            shareBusy = true
                            scope.launch {
                                runCatching { qookixAccount.stopShare() }
                                shareBusy = false
                            }
                        },
                        tone = QkButtonTone.Outlined,
                        enabled = !shareBusy,
                        compact = true,
                    )
                } else {
                    QkButton(
                        text = stringResource(R.string.qookix_room_share_btn),
                        onClick = { shareDialogOpen = true },
                        tone = QkButtonTone.Outlined,
                        enabled = !shareBusy,
                        compact = true,
                    )
                }
            }
        }
    }
    val guest: @Composable () -> Unit = {
        RoomActionCard(R.string.multiplayer_guest_title) {
            when {
                room.connected -> {
                    Text(stringResource(R.string.multiplayer_guest_address_hint), style = MaterialTheme.typography.bodyMedium)
                    Text(room.address, style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace))
                    QkButton(
                        text = stringResource(R.string.multiplayer_copy_address),
                        onClick = {
                            copy(room.address, R.string.multiplayer_address, R.string.multiplayer_address_copied)
                        },
                        tone = QkButtonTone.Text,
                        compact = true,
                    )
                }
                room.guesting -> Text(stringResource(R.string.multiplayer_guest_connecting))
                else -> {
                    OutlinedTextField(
                        value = roomInput,
                        onValueChange = { roomInput = it.take(128) },
                        label = { Text(stringResource(R.string.multiplayer_room_code)) },
                        singleLine = true,
                        isError = invalidCode,
                        supportingText = if (invalidCode) {
                            { Text(stringResource(R.string.multiplayer_room_code_invalid)) }
                        } else {
                            null
                        },
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go, autoCorrectEnabled = false),
                        keyboardActions = KeyboardActions(onGo = {
                            if (canJoin) {
                                focusManager.clearFocus()
                                controls.onJoin(code)
                            }
                        }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    QkButton(
                        text = stringResource(R.string.multiplayer_paste_room_code),
                        onClick = {
                            val pasted = clipboard?.primaryClip?.getItemAt(0)?.coerceToText(context)
                            if (pasted != null) roomInput = pasted.toString().trim().take(128)
                        },
                        tone = QkButtonTone.Text,
                        compact = true,
                    )
                }
            }
            QkButton(
                text = stringResource(if (room.guesting) R.string.multiplayer_leave_room else R.string.multiplayer_join_room),
                onClick = {
                    focusManager.clearFocus()
                    if (room.guesting) controls.onLeave() else controls.onJoin(code)
                },
                tone = QkButtonTone.Filled,
                enabled = if (room.guesting) canAct else canJoin,
                compact = true,
            )
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(QkSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(QkSpacing.sm),
    ) {
        val message = when {
            !controls.supported -> stringResource(R.string.multiplayer_tunnel_unsupported)
            controls.message != null -> controls.message
            room.error.isNotBlank() -> room.error
            room.phase == "exception" -> stringResource(R.string.multiplayer_join_failed)
            else -> null
        }
        LaunchedEffect(message) {
            if (!message.isNullOrBlank()) QkFeedback.showError(message)
        }
        if (controls.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth >= 560.dp) {
                Row(horizontalArrangement = Arrangement.spacedBy(QkSpacing.md)) {
                    Box(Modifier.weight(1f)) { host() }
                    Box(Modifier.weight(1f)) { guest() }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(QkSpacing.md)) {
                    host()
                    guest()
                }
            }
        }
        if (shareDialogOpen && qookixAccount != null) {
        QkDialog(
            onDismissRequest = { if (!shareBusy) shareDialogOpen = false },
            title = { Text(stringResource(R.string.qookix_room_share_btn)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(QkSpacing.sm)) {
                    OutlinedTextField(
                        value = shareTitle,
                        onValueChange = { shareTitle = it.take(60) },
                        label = { Text(stringResource(R.string.qookix_room_share_title_label)) },
                        singleLine = true,
                        enabled = !shareBusy,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = shareVersion,
                        onValueChange = { shareVersion = it.take(32) },
                        label = { Text(stringResource(R.string.qookix_public_rooms_version_hint)) },
                        singleLine = true,
                        enabled = !shareBusy,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs)) {
                        FilterChip(
                            selected = shareVisibility == "friends",
                            onClick = { shareVisibility = "friends" },
                            label = { Text(stringResource(R.string.qookix_room_share_vis_friends)) },
                        )
                        FilterChip(
                            selected = shareVisibility == "public",
                            onClick = { shareVisibility = "public" },
                            label = { Text(stringResource(R.string.qookix_room_share_vis_public)) },
                        )
                    }
                }
            },
            confirmButton = {
                QkButton(
                    text = stringResource(R.string.dialog_confirm),
                    onClick = {
                        shareBusy = true
                        scope.launch {
                            try {
                                qookixAccount.shareRoom(room.code, shareVisibility, shareTitle, shareVersion, "")
                                shareDialogOpen = false
                            } catch (e: Exception) {
                                QkFeedback.showError(qookixErrorText(context, e))
                            } finally {
                                shareBusy = false
                            }
                        }
                    },
                    tone = QkButtonTone.Text,
                    enabled = !shareBusy && room.code.isNotBlank(),
                    compact = true,
                )
            },
            dismissButton = {
                QkButton(
                    text = stringResource(R.string.dialog_cancel),
                    onClick = { shareDialogOpen = false },
                    tone = QkButtonTone.Text,
                    enabled = !shareBusy,
                    compact = true,
                )
            },
        )
    }
    }
}

@Composable
private fun RoomActionCard(title: Int, content: @Composable () -> Unit) {
    QkCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(QkSpacing.xs),
        ) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}
