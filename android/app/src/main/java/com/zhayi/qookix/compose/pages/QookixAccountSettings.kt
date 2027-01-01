package com.zhayi.qookix.compose.pages

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import com.zhayi.qookix.compose.ui.QkDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zhayi.qookix.R
import com.zhayi.qookix.compose.bridge.QookixApi
import com.zhayi.qookix.compose.bridge.RustBridge
import com.zhayi.qookix.compose.bridge.optText
import com.zhayi.qookix.compose.theme.QkSpacing
import com.zhayi.qookix.compose.ui.QkFeedback
import com.zhayi.qookix.compose.ui.QkTabRow
import com.zhayi.qookix.compose.ui.QkTabContent
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine

private enum class ProfileRefresh { Checking, Current, Unavailable }

@Composable
internal fun QookixAccountSettings(
    account: QookixAccount,
    favorites: ContentFavorites,
    bridge: RustBridge? = null,
    onJoinInvite: (String) -> Unit = {},
) {
    val user by account.user.collectAsState()
    val profile = user
    if (profile == null) {
        QookixSignInCard(account, Modifier.padding(QkSpacing.lg))
        return
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val actions = remember(account, context, scope) { QookixActions(context, scope) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var confirmLogout by remember { mutableStateOf(false) }
    var profileRefresh by remember(account, profile.username) { mutableStateOf(ProfileRefresh.Checking) }
    fun refresh() = actions.run {
        profileRefresh = ProfileRefresh.Checking
        try {
            account.refreshProfile()
            profileRefresh = ProfileRefresh.Current
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            profileRefresh = ProfileRefresh.Unavailable
            throw failure
        }
    }
    LaunchedEffect(account, profile.username) {
        refresh()
    }

    BoxWithConstraints(Modifier.fillMaxSize().padding(QkSpacing.md)) {
        val landscape = androidx.compose.ui.platform.LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        val wide = maxWidth >= 700.dp || (landscape && maxWidth >= 450.dp)
        val identity: @Composable () -> Unit = {
            QookixIdentity(
                profile,
                busy = actions.busy,
                onRefresh = ::refresh,
                onLogout = { confirmLogout = true },
            )
        }
        val settings: @Composable () -> Unit = {
            com.zhayi.qookix.compose.ui.QkCard(
                modifier = Modifier.fillMaxSize(),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
            ) {
                Column(Modifier.fillMaxSize()) {
                    val labels = listOf(
                        stringResource(R.string.qookix_tab_profile),
                        stringResource(R.string.qookix_tab_friends),
                        stringResource(R.string.qookix_tab_security),
                        stringResource(R.string.qookix_tab_sync),
                    )
                    val selectedTab = tab.coerceIn(0, labels.lastIndex)
                    val pager = androidx.compose.foundation.pager.rememberPagerState(initialPage = selectedTab) { labels.size }
                    val selectTab: (Int) -> Unit = { actions.message = null; tab = it }
                    QkTabRow(
                        labels = labels,
                        selectedIndex = selectedTab,
                        onSelect = selectTab,
                        minTabWidth = 64,
                        pagerState = pager,
                    )
                    if (actions.busy) {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(vertical = QkSpacing.xs),
                            contentAlignment = Alignment.Center,
                        ) {
                            com.zhayi.qookix.compose.ui.QkShapeLoadingIndicator(size = 24.dp)
                        }
                    }
                    QkTabContent(labels.indices.toList(), selectedTab, selectTab, Modifier.weight(1f), pagerState = pager) { page ->
                        Column(
                            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(QkSpacing.md),
                            verticalArrangement = Arrangement.spacedBy(QkSpacing.sm),
                        ) {
                            when (page) {
                                0 -> QookixProfilePane(account, profile, profileRefresh, actions, bridge)
                                1 -> QookixFriendsPane(account, actions, onJoinInvite)
                                2 -> QookixSecurityPane(account, actions)
                                3 -> QookixSyncPane(account, favorites, actions)
                            }
                        }
                    }
                }
            }
        }
        if (wide) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(QkSpacing.md)) {
                Box(Modifier.weight(0.31f)) { identity() }
                Box(Modifier.weight(0.69f)) { settings() }
            }
        } else {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(QkSpacing.sm)) {
                identity()
                Box(Modifier.weight(1f)) { settings() }
            }
        }
    }
    if (confirmLogout) {
        QookixConfirm(R.string.qookix_account_logout, R.string.qookix_account_logout_confirm, { confirmLogout = false }) {
            confirmLogout = false
            actions.run { account.logout() }
        }
    }
}

@Composable
private fun QookixIdentity(profile: QookixUser, busy: Boolean, onRefresh: () -> Unit, onLogout: () -> Unit) {
    com.zhayi.qookix.compose.ui.QkCard(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(QkSpacing.sm)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(QkSpacing.sm)) {
                Surface(Modifier.size(40.dp), CircleShape, MaterialTheme.colorScheme.primaryContainer) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(profile.displayName.take(1).uppercase(), style = MaterialTheme.typography.titleMedium)
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(profile.displayName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (profile.nickname.isNotBlank() && profile.nickname != profile.username) {
                        Text("@${profile.username}", style = MaterialTheme.typography.bodySmall, maxLines = 1)
                    } else {
                        Text(stringResource(R.string.qookix_signed_in), style = MaterialTheme.typography.bodySmall)
                    }
                }
                com.zhayi.qookix.compose.ui.QkIconButton(
                    icon = Icons.Filled.Refresh,
                    contentDescription = stringResource(R.string.qookix_account_refresh),
                    onClick = onRefresh,
                    enabled = !busy,
                )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            com.zhayi.qookix.compose.ui.QkButton(
                text = stringResource(R.string.qookix_account_logout),
                onClick = onLogout,
                tone = com.zhayi.qookix.compose.ui.QkButtonTone.Text,
                enabled = !busy,
                compact = true,
            )
        }
    }
}

@Composable
private fun QookixProfilePane(
    account: QookixAccount,
    profile: QookixUser,
    refresh: ProfileRefresh,
    actions: QookixActions,
    bridge: RustBridge? = null,
) {
    var editNickname by remember { mutableStateOf(false) }
    var editEmail by remember { mutableStateOf(false) }
    var confirmUnbind by remember { mutableStateOf(false) }
    val audit = when (profile.nicknameStatus) {
        "pending" -> stringResource(R.string.qookix_review_pending)
        "rejected" -> stringResource(R.string.qookix_review_rejected)
        else -> null
    }
    QookixSettingRow(R.string.qookix_nickname, listOfNotNull(profile.displayName, audit).joinToString(" · ")) {
        com.zhayi.qookix.compose.ui.QkButton(
            text = stringResource(R.string.qookix_edit),
            onClick = { editNickname = true },
            tone = com.zhayi.qookix.compose.ui.QkButtonTone.Text,
            enabled = !actions.busy,
            compact = true,
        )
    }
    val emailStatus = if (profile.emailVerified) R.string.qookix_verified else R.string.qookix_unverified
    QookixSettingRow(
        R.string.qookix_account_email,
        listOf(profile.email, stringResource(emailStatus)).filter { it.isNotBlank() }.joinToString(" · "),
    ) {
        com.zhayi.qookix.compose.ui.QkButton(
            text = stringResource(R.string.qookix_email_change),
            onClick = { editEmail = true },
            tone = com.zhayi.qookix.compose.ui.QkButtonTone.Text,
            enabled = !actions.busy,
            compact = true,
        )
    }
    val isBound = profile.mcVerified == true || (!profile.mcName.isNullOrBlank() && !profile.mcUuid.isNullOrBlank())
    fun bindWithCurrentMc() {
        val b = bridge ?: return
        actions.run(R.string.qookix_mc_bound_ok) {
            val token = suspendCancellableCoroutine<String> { cont ->
                QookixApi(b).getMcAccessToken { r ->
                    r.fold(
                        onSuccess = { obj ->
                            val t = obj.optText("access_token").orEmpty()
                            if (t.isBlank()) cont.resumeWithException(IllegalStateException("mc_token_malformed"))
                            else cont.resume(t)
                        },
                        onFailure = { cont.resumeWithException(it) },
                    )
                }
            }
            account.bindMinecraft(token)
        }
    }
    QookixSettingRow(
        R.string.qookix_minecraft_binding,
        qookixMinecraftBinding(profile, refresh),
    ) {
        if (bridge != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(QkSpacing.xxs)) {
                if (isBound) {
                    com.zhayi.qookix.compose.ui.QkButton(
                        text = stringResource(R.string.qookix_mc_refresh),
                        onClick = ::bindWithCurrentMc,
                        tone = com.zhayi.qookix.compose.ui.QkButtonTone.Text,
                        enabled = !actions.busy,
                        compact = true,
                    )
                    com.zhayi.qookix.compose.ui.QkButton(
                        text = stringResource(R.string.qookix_mc_unbind),
                        onClick = { confirmUnbind = true },
                        tone = com.zhayi.qookix.compose.ui.QkButtonTone.Text,
                        enabled = !actions.busy,
                        compact = true,
                    )
                } else {
                    com.zhayi.qookix.compose.ui.QkButton(
                        text = stringResource(R.string.qookix_mc_bind),
                        onClick = ::bindWithCurrentMc,
                        tone = com.zhayi.qookix.compose.ui.QkButtonTone.Text,
                        enabled = !actions.busy,
                        compact = true,
                    )
                }
            }
        }
    }
    if (confirmUnbind) {
        QookixConfirm(R.string.qookix_mc_unbind, R.string.qookix_mc_unbind_confirm, { confirmUnbind = false }) {
            confirmUnbind = false
            actions.run(R.string.qookix_mc_unbound_ok) { account.unbindMinecraft() }
        }
    }
    QookixGitHubBindRow(account, profile, actions)
    if (editNickname) {
        QookixFormDialog(
            R.string.qookix_nickname,
            listOf(QookixField(R.string.qookix_nickname, initial = profile.nickname)),
            actions, onDismiss = { editNickname = false },
            valid = { it[0].trim().run { codePointCount(0, length) in 1..24 } },
        ) { values ->
            account.changeNickname(values[0])
            editNickname = false
        }
    }
    if (editEmail) {
        QookixFormDialog(
            R.string.qookix_email_change,
            listOf(QookixField(R.string.qookix_new_email, email = true)),
            actions, onDismiss = { editEmail = false },
            hint = R.string.qookix_email_change_hint, success = R.string.qookix_email_sent,
            valid = { android.util.Patterns.EMAIL_ADDRESS.matcher(it[0].trim()).matches() },
        ) { values ->
            account.changeEmail(values[0])
            editEmail = false
        }
    }
}

@Composable
private fun qookixMinecraftBinding(profile: QookixUser, refresh: ProfileRefresh): String {
    val name = profile.mcName.orEmpty().trim()
    val uuid = profile.mcUuid.orEmpty().trim()
    val status = when {
        refresh == ProfileRefresh.Checking -> return stringResource(R.string.qookix_mc_checking)
        refresh == ProfileRefresh.Unavailable && profile.mcVerified == true -> R.string.qookix_mc_cached_verified
        refresh == ProfileRefresh.Unavailable -> return stringResource(R.string.qookix_mc_unknown)
        profile.mcVerified == true -> R.string.qookix_verified
        profile.mcVerified == false && (name.isNotEmpty() || uuid.isNotEmpty()) -> R.string.qookix_unverified
        profile.mcVerified == false && profile.mcName != null && profile.mcUuid != null -> R.string.qookix_mc_unbound
        else -> R.string.qookix_mc_unknown
    }
    return listOf(name, stringResource(status)).filter(String::isNotEmpty).joinToString(" · ")
}

@Composable
private fun QookixSyncPane(account: QookixAccount, favorites: ContentFavorites, actions: QookixActions) {
    val context = LocalContext.current
    var confirmSync by remember { mutableStateOf(false) }
    var cloudCount by remember { mutableIntStateOf(-1) }
    LaunchedEffect(account) {
        actions.awaitIdle()
        actions.run { cloudCount = account.cloudFavorites().length() }
    }
    Text(stringResource(R.string.qookix_favorite_sync_hint), color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(horizontalArrangement = Arrangement.spacedBy(QkSpacing.md)) {
        Text(stringResource(R.string.qookix_favorite_local_count, favorites.items.size), style = MaterialTheme.typography.titleSmall)
        if (cloudCount >= 0) {
            Text(stringResource(R.string.qookix_favorite_cloud_count, cloudCount), style = MaterialTheme.typography.titleSmall)
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(QkSpacing.sm)) {
        com.zhayi.qookix.compose.ui.QkButton(
            text = stringResource(R.string.qookix_favorite_sync),
            onClick = { confirmSync = true },
            tone = com.zhayi.qookix.compose.ui.QkButtonTone.Filled,
            enabled = !actions.busy,
            compact = true,
        )
        com.zhayi.qookix.compose.ui.QkButton(
            text = stringResource(R.string.qookix_favorite_import),
            onClick = {
                actions.run {
                    val cloud = account.cloudFavorites()
                    cloudCount = cloud.length()
                    val count = favorites.mergeFromCloud(cloud)
                    QkFeedback.show(context.getString(R.string.qookix_favorite_imported, count))
                }
            },
            tone = com.zhayi.qookix.compose.ui.QkButtonTone.Outlined,
            enabled = !actions.busy,
            compact = true,
        )
    }
    if (confirmSync) {
        QookixConfirm(R.string.qookix_favorite_sync, R.string.qookix_favorite_sync_confirm, { confirmSync = false }) {
            confirmSync = false
            actions.run {
                val merged = account.syncFavorites(favorites.cloudSnapshot())
                cloudCount = merged.length()
                val count = favorites.mergeFromCloud(merged)
                QkFeedback.show(context.getString(R.string.qookix_favorite_synced, count))
            }
        }
    }
}

@Composable
internal fun QookixSettingRow(@StringRes title: Int, description: String, action: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = QkSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(QkSpacing.sm),
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
            if (description.isNotBlank()) Text(description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        action()
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
internal fun QookixConfirm(@StringRes title: Int, @StringRes body: Int, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    QkDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = { Text(stringResource(body)) },
        confirmButton = {
            com.zhayi.qookix.compose.ui.QkButton(
                text = stringResource(R.string.dialog_confirm),
                onClick = onConfirm,
                tone = com.zhayi.qookix.compose.ui.QkButtonTone.Filled,
                compact = true,
            )
        },
        dismissButton = {
            com.zhayi.qookix.compose.ui.QkButton(
                text = stringResource(R.string.dialog_cancel),
                onClick = onDismiss,
                tone = com.zhayi.qookix.compose.ui.QkButtonTone.Text,
                compact = true,
            )
        },
    )
}

internal class QookixActions(private val context: Context, private val scope: CoroutineScope) {
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
    var failed by mutableStateOf(false)
        private set

    suspend fun awaitIdle() {
        snapshotFlow { busy }.first { !it }
    }

    fun run(@StringRes success: Int? = null, notify: Boolean = true, action: suspend () -> Unit) {
        if (busy) return
        busy = true
        message = null
        failed = false
        scope.launch {
            try {
                action()
                if (success != null) {
                    val text = context.getString(success)
                    if (notify) QkFeedback.show(text)
                    else message = text
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                failed = true
                val text = qookixErrorText(context, error)
                if (notify) QkFeedback.showError(text)
                else message = text
            } finally {
                busy = false
            }
        }
    }
}
