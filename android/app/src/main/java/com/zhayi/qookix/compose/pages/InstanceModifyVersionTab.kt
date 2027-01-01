package com.zhayi.qookix.compose.pages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.zhayi.qookix.compose.ui.QkShapeLoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.zhayi.qookix.compose.bridge.QookixApi
import com.zhayi.qookix.compose.theme.QkSpacing
import com.zhayi.qookix.compose.ui.QkButton
import com.zhayi.qookix.compose.ui.QkButtonTone
import com.zhayi.qookix.compose.ui.QkCard
import com.zhayi.qookix.compose.ui.QkDialog
import com.zhayi.qookix.compose.ui.QkFeedback
import org.json.JSONObject

private data class LoaderSpec(val id: String, val label: String)

private val SUPPORTED_LOADERS = listOf(
    LoaderSpec("fabric", "Fabric"),
    LoaderSpec("quilt", "Quilt"),
    LoaderSpec("forge", "Forge"),
    LoaderSpec("neoforge", "NeoForge"),
    LoaderSpec("optifine", "OptiFine"),
)

private data class PendingModify(
    val mcVersion: String,
    val loader: String,
    val loaderVersion: String,
    val summary: String,
)

/**
 * 实例「修改版本」页（参考 ZL2 管理版本 - 修改版本）：
 * 支持修改 Minecraft 版本以及增删/切换 Fabric / Quilt / Forge / NeoForge。
 */
@Composable
internal fun InstanceModifyVersionTab(
    instanceId: String,
    api: QookixApi?,
    onModified: () -> Unit = {},
) {
    var mcVersion by remember(instanceId) { mutableStateOf("") }
    var loader by remember(instanceId) { mutableStateOf("vanilla") }
    var loaderVersion by remember(instanceId) { mutableStateOf("") }
    var loading by remember(instanceId) { mutableStateOf(true) }
    var applying by remember { mutableStateOf(false) }

    var pickMcDialog by remember { mutableStateOf(false) }
    var mcCandidates by remember { mutableStateOf<List<String>>(emptyList()) }
    var mcFilter by remember { mutableStateOf("") }
    var mcLoading by remember { mutableStateOf(false) }

    var pickLoaderFor by remember { mutableStateOf<LoaderSpec?>(null) }
    var loaderCandidates by remember { mutableStateOf<List<String>>(emptyList()) }
    var loaderLoading by remember { mutableStateOf(false) }

    var pending by remember { mutableStateOf<PendingModify?>(null) }

    fun loadInstance() {
        val a = api ?: return
        loading = true
        a.callObj("get_instance", JSONObject().put("id", instanceId)) { r ->
            loading = false
            r.onSuccess { o ->
                mcVersion = o.optString("mc_version").ifBlank { o.optString("mcVersion") }
                loader = o.optString("loader").ifBlank { "vanilla" }.lowercase()
                loaderVersion = o.optString("loader_version").ifBlank { o.optString("loaderVersion") }
            }
        }
    }

    LaunchedEffect(instanceId, api) {
        if (api != null) loadInstance()
    }

    fun openMcPicker() {
        val a = api ?: return
        pickMcDialog = true
        if (mcCandidates.isNotEmpty()) return
        mcLoading = true
        a.callObj("get_version_list", JSONObject()) { r ->
            mcLoading = false
            r.fold(
                onSuccess = { o ->
                    val arr = o.optJSONArray("versions")
                    mcCandidates = if (arr != null) {
                        (0 until arr.length()).mapNotNull { i ->
                            val item = arr.optJSONObject(i)
                            if (item != null && item.optString("type") == "release") item.optString("id") else null
                        }
                    } else {
                        emptyList()
                    }
                },
                onFailure = { e -> QkFeedback.showError("获取 MC 版本失败：${e.message.orEmpty()}") },
            )
        }
    }

    fun openLoaderPicker(spec: LoaderSpec) {
        val a = api ?: return
        pickLoaderFor = spec
        loaderCandidates = emptyList()
        loaderLoading = true
        a.callArr(
            "get_loader_versions",
            JSONObject().put("loader", spec.id).put("mcVersion", mcVersion),
        ) { r ->
            loaderLoading = false
            r.fold(
                onSuccess = { arr ->
                    loaderCandidates = (0 until arr.length()).mapNotNull { arr.optString(it).takeIf(String::isNotBlank) }
                },
                onFailure = { e -> QkFeedback.showError("获取 ${spec.label} 版本失败：${e.message.orEmpty()}") },
            )
        }
    }

    fun applyModify(req: PendingModify) {
        val a = api ?: return
        applying = true
        val payload = JSONObject()
            .put("instanceId", instanceId)
            .put("mcVersion", req.mcVersion)
            .put("loader", req.loader)
            .put("loaderVersion", req.loaderVersion)
        a.callObj("modify_instance_version", payload) { r ->
            applying = false
            r.fold(
                onSuccess = {
                    QkFeedback.show("版本修改完成：${req.summary}")
                    loadInstance()
                    onModified()
                },
                onFailure = { e -> QkFeedback.showError("修改版本失败：${e.message.orEmpty()}") },
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(QkSpacing.md),
        verticalArrangement = Arrangement.spacedBy(QkSpacing.sm),
    ) {
        if (loading) {
            QkShapeLoadingIndicator(modifier = Modifier.align(Alignment.CenterHorizontally), size = 36.dp)
            return@Column
        }
        if (applying) {
            QkCard(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentPadding = PaddingValues(QkSpacing.sm),
            ) {
                Text(
                    text = "正在更新版本并安装核心/加载器，请稍候…（右上角悬浮胶囊可查看下载进度）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }
        val activeLabel = SUPPORTED_LOADERS.firstOrNull { it.id == loader }?.label

        QkCard(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            contentPadding = PaddingValues(QkSpacing.md),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Minecraft", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = mcVersion.ifBlank { "未知版本" },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                QkButton(
                    text = if (applying) "处理中…" else "更换",
                    enabled = !applying && api != null,
                    tone = QkButtonTone.Text,
                    compact = true,
                    onClick = { openMcPicker() },
                )
            }
        }

        SUPPORTED_LOADERS.forEach { spec ->
            val isCurrent = loader == spec.id
            val incompatible = activeLabel != null && !isCurrent
            QkCard(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                contentPadding = PaddingValues(QkSpacing.md),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(spec.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        val desc = when {
                            isCurrent -> "已安装 ${loaderVersion.ifBlank { "默认版本" }}"
                            incompatible -> "与 $activeLabel 不兼容"
                            else -> "未安装"
                        }
                        Text(
                            text = desc,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (incompatible) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    when {
                        isCurrent -> {
                            Row(horizontalArrangement = Arrangement.spacedBy(QkSpacing.xs)) {
                                QkButton(
                                    text = "更换",
                                    enabled = !applying,
                                    tone = QkButtonTone.Text,
                                    compact = true,
                                    onClick = { openLoaderPicker(spec) },
                                )
                                QkButton(
                                    text = "移除",
                                    enabled = !applying,
                                    tone = QkButtonTone.Text,
                                    compact = true,
                                    onClick = {
                                        pending = PendingModify(
                                            mcVersion = mcVersion,
                                            loader = "vanilla",
                                            loaderVersion = "",
                                            summary = "移除 ${spec.label}，切回原版 $mcVersion",
                                        )
                                    },
                                )
                            }
                        }
                        incompatible -> Unit
                        else -> {
                            QkButton(
                                text = "安装",
                                enabled = !applying && mcVersion.isNotBlank(),
                                tone = QkButtonTone.Text,
                                compact = true,
                                onClick = { openLoaderPicker(spec) },
                            )
                        }
                    }
                }
            }
        }
    }

    if (pickMcDialog) {
        val filtered = remember(mcCandidates, mcFilter) {
            if (mcFilter.isBlank()) mcCandidates.take(60)
            else mcCandidates.filter { it.contains(mcFilter.trim(), ignoreCase = true) }.take(60)
        }
        QkDialog(
            onDismissRequest = { pickMcDialog = false },
            title = { Text("选择 Minecraft 版本") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(QkSpacing.xs)) {
                    OutlinedTextField(
                        value = mcFilter,
                        onValueChange = { mcFilter = it },
                        singleLine = true,
                        label = { Text("搜索版本（如 1.21.4）") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (mcLoading) {
                        QkShapeLoadingIndicator(size = 36.dp)
                    } else {
                        LazyColumn(modifier = Modifier.height(220.dp)) {
                            items(filtered) { ver ->
                                TextButton(
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = {
                                        pickMcDialog = false
                                        pending = PendingModify(
                                            mcVersion = ver,
                                            loader = if (loader == "vanilla") "vanilla" else loader,
                                            loaderVersion = "",
                                            summary = "Minecraft → $ver" + if (loader != "vanilla") "（并重新匹配 $loader）" else "",
                                        )
                                    },
                                ) {
                                    Text(ver, modifier = Modifier.fillMaxWidth())
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { pickMcDialog = false }) { Text("取消") }
            },
        )
    }

    val lp = pickLoaderFor
    if (lp != null) {
        QkDialog(
            onDismissRequest = { pickLoaderFor = null },
            title = { Text("选择 ${lp.label} 版本（$mcVersion）") },
            text = {
                if (loaderLoading) {
                    QkShapeLoadingIndicator(size = 36.dp)
                } else if (loaderCandidates.isEmpty()) {
                    Text("没有找到适配 $mcVersion 的 ${lp.label} 版本")
                } else {
                    LazyColumn(modifier = Modifier.height(240.dp)) {
                        items(loaderCandidates.take(80)) { ver ->
                            TextButton(
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    pickLoaderFor = null
                                    pending = PendingModify(
                                        mcVersion = mcVersion,
                                        loader = lp.id,
                                        loaderVersion = ver,
                                        summary = "${lp.label} → $ver",
                                    )
                                },
                            ) {
                                Text(ver, modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { pickLoaderFor = null }) { Text("取消") }
            },
        )
    }

    val req = pending
    if (req != null) {
        QkDialog(
            onDismissRequest = { pending = null },
            title = { Text("确认修改版本") },
            text = {
                Text("即将执行：${req.summary}\n\n存档、配置与光影会保留；但切换 MC 版本或加载器后，原有模组可能不兼容，请留意。")
            },
            confirmButton = {
                TextButton(onClick = {
                    pending = null
                    applyModify(req)
                }) { Text("确认并应用") }
            },
            dismissButton = {
                TextButton(onClick = { pending = null }) { Text("取消") }
            },
        )
    }
}
