package com.zhayi.qookix.compose.pages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.zhayi.qookix.compose.ui.QkShapeLoadingIndicator
import com.zhayi.qookix.compose.ui.SkeletonList
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject

/** 接收 Rust `browse://status` 实时事件，给发现页加载骨架显示当前步骤。 */
internal object BrowseLoadingStatus {
    val message = MutableStateFlow<String?>(null)

    fun onEvent(event: String, payload: String) {
        if (event != "browse://status") return
        val msg = runCatching { JSONObject(payload).optString("message") }.getOrNull()
        if (!msg.isNullOrBlank()) message.value = msg
    }

    fun reset() {
        message.value = null
    }
}

@Composable
internal fun BrowseLoadingView(provider: String) {
    val liveMsg by BrowseLoadingStatus.message.collectAsState()
    var elapsedSec by remember(provider) { mutableIntStateOf(0) }

    DisposableEffect(provider) {
        BrowseLoadingStatus.reset()
        onDispose { BrowseLoadingStatus.reset() }
    }
    LaunchedEffect(provider) {
        while (true) {
            delay(1000)
            elapsedSec++
        }
    }

    val defaultText = when (provider) {
        "curseforge" -> "正在连接 CurseForge…"
        "modrinth" -> "正在连接 Modrinth…"
        else -> "正在加载资源列表…"
    }
    val statusText = liveMsg ?: defaultText
    val suffix = if (elapsedSec >= 1) "（${elapsedSec}s）" else ""

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Start,
        ) {
            QkShapeLoadingIndicator(
                size = 26.dp,
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "$statusText$suffix",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        SkeletonList(rows = 3, rowHeight = 160.dp)
    }
}
