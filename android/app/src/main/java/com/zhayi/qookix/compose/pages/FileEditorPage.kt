package com.zhayi.qookix.compose.pages

import com.zhayi.qookix.compose.theme.QkSpacing

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.stringResource
import com.zhayi.qookix.R

/**
 * 纯文本文件编辑器。
 *
 * ── 设计取舍 ────────────────────────────────────────────────────────────
 * 旧界面用 `CodeEditor.vue`（14 KB，带语法高亮）。这里**故意不做高亮**：
 *   - 启动器里编辑的都是 `server.properties` / `options.txt` / 配置 JSON，
 *     纯文本足够用
 *   - 高亮要引入完整的语法解析器（体积 + 复杂度），收益不抵成本
 *   - 高亮在手机小屏上反而不如等宽字体好读
 *
 * 保留的实用能力：等宽字体、行号不显示（窄屏更省空间）、
 * 未保存提示、Ctrl+S 式的手动保存按钮。
 */
@Composable
fun FileEditorPage(
    state: FileEditorUiState,
    onContentChange: (String) -> Unit,
    onSave: () -> Unit,
    onBack: () -> Unit,
) {
    // ⚠️ 2026-11-05（用户横屏实测：编辑服务器文件时键盘把正文全遮住）：
    // 应用是 edge-to-edge + `adjustResize`，但 Compose 不会自动把 IME 高度
    // 让出来 —— 正文区 `weight(1f)` 仍然铺到屏幕最底下，键盘一弹就盖住整块。
    // 根布局加 `imePadding()`，键盘出现时正文自己缩短，弹走再长回来。
    Column(modifier = Modifier.fillMaxSize().imePadding()) {
        // ── 顶栏 ──────────────────────────────────────────────────────
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = QkSpacing.sm, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // ⚠️ 2026-11-04（审计 UI-03）：这里原来自己又做了一遍「未保存确认」，
            // 而外层 `FileEditorController` 已经有 BackHandler + 同一套弹窗。
            // 顶栏箭头点「放弃修改」会调 onBack() → attemptClose() → dirty 仍为 true
            // → 外层再弹一次，用户得确认两遍；系统返回键却只要一遍。
            // 现在统一交给外层，两条路径都只确认一次。
            com.zhayi.qookix.compose.ui.QkIconButton(
                icon = Icons.Filled.ArrowBack,
                contentDescription = stringResource(R.string.file_back),
                onClick = onBack,
            )

            Column(modifier = Modifier.weight(1f)) {
                val unsavedLabel = stringResource(R.string.file_editor_unsaved)
                Text(
                    text = state.fileName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = buildString {
                        append(fmtBytes(state.size))
                        if (state.dirty) append(" · ").append(unsavedLabel)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (state.dirty) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (state.dirty) {
                // 放弃修改 = 把内容还原成打开时的样子（dirty 由内容比较得出，会自动归零）
                com.zhayi.qookix.compose.ui.QkButton(
                    text = stringResource(R.string.file_editor_modified),
                    onClick = { onContentChange(state.originalContent) },
                    tone = com.zhayi.qookix.compose.ui.QkButtonTone.Text,
                    compact = true,
                )
            }

            com.zhayi.qookix.compose.ui.QkButton(
                text = if (state.saving) stringResource(R.string.file_editor_saving)
                else stringResource(R.string.file_editor_save),
                onClick = onSave,
                tone = com.zhayi.qookix.compose.ui.QkButtonTone.Filled,
                icon = Icons.Filled.Save,
                enabled = state.dirty && !state.saving,
                loading = state.saving,
                compact = true,
            )
        }

        // ── 编辑区 ────────────────────────────────────────────────────
        com.zhayi.qookix.compose.ui.QkCard(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = QkSpacing.sm, vertical = QkSpacing.xs),
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
        ) {
            when {
                state.loading -> Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    com.zhayi.qookix.compose.ui.QkBusy()
                }

                // 只有「根本没读出来」才整页报错。保存失败不能把正在编辑的内容换掉
                //（审查 23 号问题：点保存失败后，用户刚写的东西直接从屏幕上消失）。
                state.error != null && state.content.isEmpty() -> Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(QkSpacing.xl),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = stringResource(R.string.file_editor_open_failed),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(QkSpacing.xs))
                    Text(
                        text = state.error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                else -> Column(modifier = Modifier.fillMaxSize()) {
                    // 保存失败等错误：横幅提示，编辑区保留
                    state.error?.let { msg ->
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(horizontal = QkSpacing.md, vertical = QkSpacing.xxs),
                        )
                    }
                    // 行号槽与正文**共用同一个 ScrollState**，滚动天然同步
                    // （各自 rememberScrollState 会各滚各的，行号立刻对不上）。
                    val scroll = rememberScrollState()
                    val lineCount = remember(state.content) {
                        state.content.count { it == '\n' } + 1
                    }
                    androidx.compose.foundation.layout.Row(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    ) {
                        Text(
                            text = (1..lineCount).joinToString("\n"),
                            style = TextStyle(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 13.sp,
                                lineHeight = 19.sp,
                                color = MaterialTheme.colorScheme.outline,
                                textAlign = androidx.compose.ui.text.style.TextAlign.End,
                            ),
                            modifier = Modifier
                                .verticalScroll(scroll)
                                .padding(start = QkSpacing.xs, top = QkSpacing.md, end = 6.dp),
                        )
                        BasicTextField(
                            value = state.content,
                            onValueChange = onContentChange,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .verticalScroll(scroll)
                                .padding(QkSpacing.md),
                            textStyle = TextStyle(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 13.sp,
                                lineHeight = 19.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        )
                    }
                }
            }
        }
    }
}

/** 编辑器状态。 */
data class FileEditorUiState(
    val rel: String = "",
    val fileName: String = "",
    val content: String = "",
    /**
     * 打开时的原始内容 —— 与 [content] 比较来判断是否「已修改」。
     *
     * 不能只用一个 `dirty: Boolean`：用户改了又改回来时应该恢复成「未修改」，
     * 否则保存按钮会一直亮着，或者用户以为没改却提示未保存。
     */
    val originalContent: String = "",
    val size: Long = 0L,
    val loading: Boolean = false,
    val saving: Boolean = false,
    val dirty: Boolean = false,
    val error: String? = null,
)
