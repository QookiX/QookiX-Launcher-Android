package com.zhayi.qookix.compose.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zhayi.qookix.R
import com.zhayi.qookix.compose.pages.TaskUi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 复用右上角全局浮层槽位展示当前下载/安装进度，点按可跳转「我的 → 下载」，完成时自动弹提示。 */
object QkDownloadFloating {
    data class Snapshot(
        val key: String,
        val title: String,
        val stage: String,
        val detail: String,
        val progress: Float,
        val activeCount: Int,
    )

    private val _current = MutableStateFlow<Snapshot?>(null)
    val current: StateFlow<Snapshot?> = _current.asStateFlow()

    private val _suppressed = MutableStateFlow(false)
    internal val suppressed: StateFlow<Boolean> = _suppressed.asStateFlow()

    @Volatile
    private var hiddenKey: String? = null

    private var trackedActive = emptyMap<Long, String>()

    @Volatile
    var onOpenDownloads: (() -> Unit)? = null

    fun setOnDownloadsPage(onPage: Boolean) {
        _suppressed.value = onPage
    }

    fun dismissCurrent() {
        hiddenKey = _current.value?.key
        _current.value = null
    }

    private fun stageLabel(stage: String): String = when (stage.lowercase()) {
        "manifest" -> "解析版本清单"
        "download", "downloads" -> "下载文件"
        "libraries", "libs" -> "下载依赖库"
        "assets" -> "下载资源文件"
        "natives" -> "解压原生库"
        "extract" -> "解压文件中"
        "verify" -> "校验完整性"
        "resolve" -> "解析模组清单"
        "modpack-install" -> "安装整合包"
        "done" -> "已完成"
        else -> ""
    }

    fun update(active: List<TaskUi>, finished: List<TaskUi> = emptyList()) {
        if (trackedActive.isNotEmpty()) {
            val activeIds = active.map { it.id }.toSet()
            for ((id, prevTitle) in trackedActive) {
                if (id !in activeIds) {
                    val done = finished.firstOrNull { it.id == id }
                    if (done != null) {
                        val failed = done.progressText.contains("失败")
                        if (failed) QkFeedback.showError("下载失败：$prevTitle")
                        else QkFeedback.show("下载完成：$prevTitle")
                    }
                }
            }
        }
        trackedActive = active.associate { it.id to it.title }

        val first = active.firstOrNull()
        if (first == null) {
            hiddenKey = null
            _current.value = null
            return
        }
        val key = first.id.toString()
        if (hiddenKey == key) {
            _current.value = null
            return
        }
        val stageText = first.message.ifBlank { stageLabel(first.stage) }
        val pct = if (first.fraction in 0f..1f) "${(first.fraction * 100).toInt()}%" else ""
        val detail = listOf(pct, first.progressText, first.speedText)
            .filter { it.isNotBlank() }
            .joinToString(" · ")
        val title = if (active.size > 1) "${first.title}（+${active.size - 1}）" else first.title
        _current.value = Snapshot(key, title, stageText, detail, first.fraction, active.size)
    }
}

@Composable
internal fun QkDownloadFloatingCard(modifier: Modifier = Modifier) {
    val snap by QkDownloadFloating.current.collectAsState()
    val suppressed by QkDownloadFloating.suppressed.collectAsState()
    val visible = snap != null && !suppressed
    AnimatedVisibility(
        visible = visible,
        modifier = modifier.padding(top = 6.dp, end = 12.dp, start = 12.dp).widthIn(max = 320.dp),
        enter = fadeIn(tween(150)) + slideInHorizontally(tween(180)) { it / 7 },
        exit = fadeOut(tween(120)) + slideOutHorizontally(tween(140)) { it / 8 },
    ) {
        val item = snap ?: return@AnimatedVisibility
        val colors = MaterialTheme.colorScheme
        val animatedProgress by animateFloatAsState(
            targetValue = if (item.progress in 0f..1f) item.progress else 0f,
            animationSpec = tween(durationMillis = 320),
            label = "qkDlProgress",
        )
        val pulse by rememberInfiniteTransition(label = "qkDlPulse").animateFloat(
            initialValue = 0.35f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(750, easing = LinearEasing), RepeatMode.Reverse),
            label = "qkDlDot",
        )
        Surface(
            shape = MaterialTheme.shapes.medium,
            color = colors.inverseSurface,
            contentColor = colors.inverseOnSurface,
            shadowElevation = 4.dp,
        ) {
            Row(
                modifier = Modifier.clickable { QkDownloadFloating.onOpenDownloads?.invoke() },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f).padding(start = 12.dp, top = 8.dp, bottom = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .alpha(pulse)
                                .clip(CircleShape)
                                .background(colors.inversePrimary),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (item.stage.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = item.stage,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.inverseOnSurface.copy(alpha = 0.85f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(5.dp))
                    if (item.progress in 0f..1f) {
                        LinearProgressIndicator(
                            progress = { animatedProgress },
                            modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                            strokeCap = StrokeCap.Round,
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                            strokeCap = StrokeCap.Round,
                        )
                    }
                    if (item.detail.isNotBlank()) {
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = item.detail,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.inverseOnSurface.copy(alpha = 0.78f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                IconButton(onClick = { QkDownloadFloating.dismissCurrent() }) {
                    Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.common_close))
                }
            }
        }
    }
}
