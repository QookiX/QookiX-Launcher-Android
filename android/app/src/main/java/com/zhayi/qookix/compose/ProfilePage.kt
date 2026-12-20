package com.zhayi.qookix.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Newspaper
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.zhayi.qookix.R
import androidx.compose.foundation.layout.PaddingValues
import com.zhayi.qookix.compose.pages.AccountUi
import com.zhayi.qookix.compose.pages.MoreEntry
import com.zhayi.qookix.compose.theme.QkSpacing
import com.zhayi.qookix.compose.ui.QkButton
import com.zhayi.qookix.compose.ui.QkButtonTone
import com.zhayi.qookix.compose.ui.QkCard
import com.zhayi.qookix.compose.pages.MoreEntryList
import com.zhayi.qookix.compose.pages.TaskCard
import com.zhayi.qookix.compose.pages.TaskUi
import com.zhayi.qookix.compose.shell.NavDestination

/**
 * 「我的」页的三个展示块：身份卡 / 进行中任务 / 入口列表。
 *
 * 拆出来说明见 [ProfileSections] 的调用处（AccountHomeRoutes.kt）。
 */

/**
 * 身份卡：头像（名字首字母）+ 名字 + 账号类型，右侧是账号操作。
 *
 * 2026-10-29（用户要求）：把「添加账号 / 切换账号」收进这张卡里 ——
 * 原来添加账号的按钮在页面底部的账号面板顶部，用户在卡里看到
 * 「还没有账号」却不知道去哪加。现在：
 *   · 没账号 → 卡右侧直接一个「添加账号」按钮
 *   · 有账号 → 「切换账号」下拉菜单：列出全部账号（当前打勾）+ 末尾「添加账号」
 */
@Composable
internal fun ProfileIdentityCard(
    current: AccountUi?,
    accounts: List<AccountUi>,
    loading: Boolean,
    loadFailure: String?,
    onRetry: () -> Unit,
    onSelectAccount: (String) -> Unit = {},
    onAddAccount: () -> Unit = {},
) {
    QkCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = QkSpacing.lg, vertical = QkSpacing.sm),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentPadding = PaddingValues(QkSpacing.md),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (loading || loadFailure != null) {
                // 保持身份卡的高度；只有成功读取空列表后才显示「还没有账号」。
                Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
                    if (loading) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                    }
                }
                if (loadFailure != null) {
                    Text(
                        text = loadFailure,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    QkButton(
                        text = stringResource(R.string.common_retry),
                        onClick = onRetry,
                        tone = QkButtonTone.Text,
                    )
                }
                return@Row
            }

            // 头像：取名字首字母（离线/正版都这么画，正式头像等正版皮肤接口接入后再换）
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    // 名字为空串时 take(1) 得到 ""，`?:` 只在 null 生效 → 头像空白
                    text = current?.name?.trim()?.take(1)?.uppercase()?.takeIf { it.isNotBlank() } ?: "?",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            Spacer(Modifier.width(QkSpacing.md))
            Column(modifier = Modifier.weight(1f)) {
                if (current != null) {
                    Text(
                        text = current.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        // 名字已经在上面一行了，这里只说账号类型，别重复名字
                        text = current.skinServerName ?: if (current.online) {
                            stringResource(R.string.profile_account_online)
                        } else {
                            stringResource(R.string.profile_account_offline)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(
                        text = stringResource(R.string.account_empty_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = stringResource(R.string.profile_add_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // ── 右侧账号操作（2026-10-29 从页面底部挪上来）──────────────
            if (current == null) {
                QkButton(
                    text = stringResource(R.string.profile_add_account),
                    onClick = onAddAccount,
                    tone = QkButtonTone.Tonal,
                    icon = Icons.Filled.Add,
                )
            } else {
                var switchOpen by remember { mutableStateOf(false) }
                Box {
                    QkButton(
                        text = stringResource(R.string.profile_switch_account),
                        onClick = { switchOpen = true },
                        tone = QkButtonTone.Text,
                        icon = Icons.Filled.SwapHoriz,
                    )
                    DropdownMenu(expanded = switchOpen, onDismissRequest = { switchOpen = false }) {
                        accounts.forEach { a ->
                            DropdownMenuItem(
                                text = { Text(a.skinServerName?.let { "${a.name} · $it" } ?: a.name) },
                                onClick = {
                                    switchOpen = false
                                    if (a.uuid != current.uuid) onSelectAccount(a.uuid)
                                },
                                trailingIcon = {
                                    if (a.uuid == current.uuid) {
                                        Icon(
                                            Icons.Filled.Check,
                                            null,
                                            modifier = Modifier.size(18.dp),
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                },
                            )
                        }
                        if (accounts.isNotEmpty()) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.profile_add_account)) },
                            leadingIcon = {
                                Icon(Icons.Filled.Add, null, modifier = Modifier.size(18.dp))
                            },
                            onClick = {
                                switchOpen = false
                                onAddAccount()
                            },
                        )
                    }
                }
            }
        }
    }
}

/** 进行中的任务（下载 / 安装 / 补全），直接复用下载页的 TaskCard。 */
@Composable
internal fun ProfileTasksSection(tasks: List<TaskUi>, onCancelTask: (Long) -> Unit) {
    if (tasks.isEmpty()) return
    Text(
        text = stringResource(R.string.profile_tasks),
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(horizontal = QkSpacing.lg),
    )
    tasks.forEach { t ->
        TaskCard(t, modifier = Modifier.padding(horizontal = QkSpacing.lg), onCancel = { onCancelTask(t.id) })
    }
}

/** 入口列表：下载任务 / 皮肤 / 游戏统计 / 新闻 / 设置。 */
@Composable
internal fun ProfileEntryList(onNavigate: (NavDestination) -> Unit, modifier: Modifier = Modifier) {
    MoreEntryList(
        listOf(
            MoreEntry("qookix-account", R.string.qookix_account_title, Icons.Filled.AccountCircle) {
                onNavigate(NavDestination.QookixAccount)
            },
            MoreEntry("downloads", R.string.profile_downloads, Icons.Filled.Download) {
                onNavigate(NavDestination.Downloads)
            },
            // 局域网同步原来只能靠桌面端二维码 deep link 唤起，
            // 应用里根本找不到入口（NavDestination 的注释写着「或设置页入口」，
            // 但设置页一直没做）。放在「下载任务」旁边最顺手 —— 都是「把东西搬进来」。
            MoreEntry("lan", R.string.nav_lan_sync, Icons.Filled.SwapHoriz) {
                onNavigate(NavDestination.LanSync)
            },
            MoreEntry("skins", R.string.more_skins, Icons.Filled.Person) {
                onNavigate(NavDestination.Skins)
            },
            MoreEntry("playtime", R.string.more_playtime, Icons.Filled.Timeline) {
                onNavigate(NavDestination.Playtime)
            },
            MoreEntry("news", R.string.more_news, Icons.Filled.Newspaper) {
                onNavigate(NavDestination.News)
            },
            MoreEntry("settings", R.string.more_settings, Icons.Filled.Settings) {
                onNavigate(NavDestination.Settings)
            },
        ),
        modifier = modifier,
    )
}
