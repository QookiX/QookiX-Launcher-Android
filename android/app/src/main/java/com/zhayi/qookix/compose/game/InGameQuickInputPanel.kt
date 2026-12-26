package com.zhayi.qookix.compose.game

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zhayi.qookix.R
import com.zhayi.qookix.compose.theme.QkRadius
import com.zhayi.qookix.compose.theme.QkSpacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.kdt.pojavlaunch.LwjglGlfwKeycode
import org.json.JSONArray
import org.lwjgl.glfw.CallbackBridge

private const val PREFS_NAME = "qookix_quick_input"
private const val KEY_PHRASES = "phrases"
private const val KEY_OPEN_CHAT = "open_chat"
private const val KEY_SEND_ENTER = "send_enter"

private val DEFAULT_PHRASES = listOf(
    "/gamemode creative",
    "/gamemode survival",
    "/time set day",
    "/weather clear",
    "/gamerule keepInventory true",
)

private fun loadPhrases(context: Context): List<String> {
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val raw = prefs.getString(KEY_PHRASES, null) ?: return DEFAULT_PHRASES
    return runCatching {
        val arr = JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                val s = arr.optString(i).trim()
                if (s.isNotEmpty()) add(s)
            }
        }
    }.getOrElse { DEFAULT_PHRASES }
}

private fun savePhrases(context: Context, items: List<String>) {
    val arr = JSONArray()
    items.forEach { arr.put(it) }
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putString(KEY_PHRASES, arr.toString())
        .apply()
}

private suspend fun sendPhraseToGame(
    text: String,
    openChat: Boolean,
    sendEnter: Boolean,
) {
    if (openChat) {
        CallbackBridge.sendKeyPress(LwjglGlfwKeycode.GLFW_KEY_T.toInt())
        delay(120)
    }
    for (ch in text) {
        CallbackBridge.sendChar(ch, 0)
    }
    if (sendEnter) {
        delay(40)
        CallbackBridge.sendKeyPress(LwjglGlfwKeycode.GLFW_KEY_ENTER.toInt())
    }
}

/**
 * 游戏内 Compose MD3 快捷指令 / 常用短语面板。
 */
@Composable
fun InGameQuickInputPanel(
    onBack: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
    val phrases = remember { mutableStateListOf<String>().apply { addAll(loadPhrases(context)) } }
    var draft by remember { mutableStateOf("") }
    var openChat by remember { mutableStateOf(prefs.getBoolean(KEY_OPEN_CHAT, true)) }
    var sendEnter by remember { mutableStateOf(prefs.getBoolean(KEY_SEND_ENTER, true)) }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = QkSpacing.md, vertical = QkSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.ingame_quick_input_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.ingame_quick_input_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            TextButton(onClick = onBack) {
                Text(stringResource(R.string.ingame_quick_input_back))
            }
        }
        HorizontalDivider(
            modifier = Modifier.padding(horizontal = QkSpacing.sm),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = QkSpacing.md, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.ingame_quick_input_open_chat),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Switch(
                checked = openChat,
                onCheckedChange = {
                    openChat = it
                    prefs.edit().putBoolean(KEY_OPEN_CHAT, it).apply()
                },
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = QkSpacing.md, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.ingame_quick_input_send_enter),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Switch(
                checked = sendEnter,
                onCheckedChange = {
                    sendEnter = it
                    prefs.edit().putBoolean(KEY_SEND_ENTER, it).apply()
                },
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = QkSpacing.sm, vertical = QkSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs),
        ) {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it.take(180) },
                placeholder = {
                    Text(
                        stringResource(R.string.ingame_quick_input_hint),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                    )
                },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = {
                    val value = draft.trim()
                    if (value.isNotEmpty() && !phrases.contains(value)) {
                        phrases.add(0, value)
                        savePhrases(context, phrases)
                        draft = ""
                    }
                },
                enabled = draft.isNotBlank(),
            ) {
                Text(stringResource(R.string.ingame_quick_input_add))
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = QkSpacing.sm, vertical = QkSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(QkSpacing.xs),
        ) {
            if (phrases.isEmpty()) {
                Text(
                    text = stringResource(R.string.ingame_quick_input_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(QkSpacing.sm),
                )
            } else {
                phrases.forEach { phrase ->
                    Surface(
                        shape = RoundedCornerShape(QkRadius.small),
                        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.65f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(QkRadius.small))
                            .clickable {
                                onClose()
                                scope.launch(Dispatchers.Default) {
                                    sendPhraseToGame(phrase, openChat, sendEnter)
                                }
                            },
                    ) {
                        Row(
                            modifier = Modifier.padding(start = QkSpacing.sm, end = 2.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = phrase,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(4.dp))
                            IconButton(
                                onClick = {
                                    phrases.remove(phrase)
                                    savePhrases(context, phrases)
                                },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_qk_close),
                                    contentDescription = stringResource(R.string.ingame_quick_input_delete),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(QkSpacing.sm))
        }
    }
}
