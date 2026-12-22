package com.zhayi.qookix.compose.pages

import android.text.Html
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.zhayi.qookix.R
import com.zhayi.qookix.compose.bridge.QookixApi
import com.zhayi.qookix.compose.bridge.copyFileToInstanceSchematics
import com.zhayi.qookix.compose.bridge.shimuCategories
import com.zhayi.qookix.compose.bridge.shimuDownloadFile
import com.zhayi.qookix.compose.bridge.shimuListPosts
import com.zhayi.qookix.compose.bridge.shimuLogout
import com.zhayi.qookix.compose.bridge.shimuOauthComplete
import com.zhayi.qookix.compose.bridge.shimuOauthStart
import com.zhayi.qookix.compose.bridge.shimuPostDetail
import com.zhayi.qookix.compose.bridge.shimuSetCredentials
import com.zhayi.qookix.compose.bridge.shimuStatus
import com.zhayi.qookix.compose.shimu.ShimuCallback
import com.zhayi.qookix.compose.shimu.ShimuDeepLink
import com.zhayi.qookix.compose.theme.QkSpacing
import com.zhayi.qookix.compose.ui.QkButton
import com.zhayi.qookix.compose.ui.QkButtonTone
import com.zhayi.qookix.compose.ui.QkCompactSearchField
import com.zhayi.qookix.compose.ui.QkDialog
import com.zhayi.qookix.compose.ui.QkIconButton
import org.json.JSONArray
import org.json.JSONObject

/** 桌面端投影工坊固定这四个板块。 */
private val PROJECTION_CATEGORY_IDS = longArrayOf(1, 3, 4, 5)

private data class ShimuPostUi(
    val id: Long,
    val title: String,
    val author: String,
    val cover: String,
    val views: Long,
    val likes: Long,
    val category: String,
    val createTime: String,
)

private data class ShimuAttachment(
    val url: String,
    val name: String,
    val kind: String,
    val fileId: Long,
)

/** 附件按钮的意图：预览只读缓存、安装写入实例、下载只落盘。 */
private enum class AttachAction { Download, Preview, Install }

private data class ShimuDetailUi(
    val id: Long,
    val title: String,
    val author: String,
    val views: Long,
    val likes: Long,
    val contentHtml: String,
    val attachments: List<ShimuAttachment>,
    val locked: Boolean,
    val needComment: Boolean,
)

private data class ShimuCategoryUi(val id: Long, val name: String)

private data class ShimuAccountUi(
    val loggedIn: Boolean,
    val nickname: String,
)

private fun absoluteUrl(path: String?): String {
    val p = path?.trim().orEmpty()
    if (p.isEmpty()) return ""
    if (p.startsWith("http://") || p.startsWith("https://") || p.startsWith("data:")) return p
    if (p.startsWith("//")) return "https:$p"
    return "https://www.mcimg.com" + if (p.startsWith("/")) p else "/$p"
}

private fun parsePosts(arr: JSONArray?): List<ShimuPostUi> {
    if (arr == null) return emptyList()
    return (0 until arr.length()).mapNotNull { i ->
        val o = arr.optJSONObject(i) ?: return@mapNotNull null
        val id = o.optLong("postId", 0)
        if (id <= 0) return@mapNotNull null
        ShimuPostUi(
            id = id,
            title = o.optString("title").ifBlank { "（未命名）" },
            author = o.optString("authorName"),
            cover = absoluteUrl(o.optString("cover").ifBlank { o.optString("images") }),
            views = o.optLong("viewCount"),
            likes = o.optLong("likeCount"),
            category = o.optString("categoryName"),
            createTime = o.optString("createTime"),
        )
    }
}

private val FILE_URL_RE = Regex("data-url=\"([^\"]+)\"")
private val FILE_NAME_RE = Regex("data-name=\"([^\"]+)\"")
private val FILE_ID_RE = Regex("data-(?:file-)?id=\"(\\d+)\"", RegexOption.IGNORE_CASE)

/// 附件卡片整块：`<div class="re-file" data-url=…>…</div>`。
/// 直接 `Html.fromHtml` 会把里面的文件名、大小、「投影」标签全当正文文本。
private val FILE_CARD_RE =
    Regex("""<div[^>]*class="[^"]*\bre-file\b[^"]*"[^>]*>.*?</div>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))

/// `<img>` 在 `Html.fromHtml` 里没有 alt 时会被替换成 `[obj]` 占位符，正文里必须剔除，
/// 图片单独用 AsyncImage 直接加载显示（不需要先下载到本地）。
private val IMG_TAG_RE = Regex("""<img[^>]*>""", RegexOption.IGNORE_CASE)
private val IMG_SRC_RE = Regex("""<img[^>]+src="([^"]+)"""", RegexOption.IGNORE_CASE)

/// 帖子正文纯文本：去掉附件卡片与图片标签后解析 HTML。
private fun postBodyText(html: String): String {
    val stripped = IMG_TAG_RE.replace(FILE_CARD_RE.replace(html, ""), "")
    return Html.fromHtml(stripped, Html.FROM_HTML_MODE_COMPACT).toString().trim()
}

/// 正文里的图片地址（已转绝对 URL，去重）。
private fun postBodyImages(html: String): List<String> =
    IMG_SRC_RE.findAll(html)
        .map { absoluteUrl(it.groupValues[1]) }
        .filter { it.isNotEmpty() }
        .distinct()
        .toList()

private fun parseAttachments(html: String): List<ShimuAttachment> {
    val out = mutableListOf<ShimuAttachment>()
    val seen = HashSet<String>()
    for (m in FILE_URL_RE.findAll(html)) {
        val url = absoluteUrl(m.groupValues[1])
        if (url.isEmpty() || !seen.add(url)) continue
        val around = html.substring(
            maxOf(0, m.range.first - 400),
            minOf(html.length, m.range.last + 200),
        )
        val name = FILE_NAME_RE.find(around)?.groupValues?.get(1).orEmpty().ifBlank {
            url.substringAfterLast('/').substringBefore('?')
        }
        val fileId = FILE_ID_RE.find(around)?.groupValues?.get(1)?.toLongOrNull() ?: 0
        val lower = name.lowercase()
        val kind = when {
            lower.endsWith(".litematic") || lower.endsWith(".schem") || lower.endsWith(".schematic") -> "schematic"
            lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".webp") || lower.endsWith(".gif") -> "image"
            lower.endsWith(".zip") || lower.endsWith(".rar") || lower.endsWith(".7z") || lower.endsWith(".mrpack") -> "archive"
            else -> "file"
        }
        out += ShimuAttachment(url, name, kind, fileId)
    }
    return out
}

private fun parseAccount(status: JSONObject?): ShimuAccountUi {
    if (status == null) return ShimuAccountUi(false, "")
    val user = status.optJSONObject("user")
    return ShimuAccountUi(
        loggedIn = status.optBoolean("loggedIn"),
        nickname = user?.optString("nickName").orEmpty().ifBlank { user?.optString("userName").orEmpty() },
    )
}

private fun parseCallbackUrl(input: String): Pair<String?, String?>? {
    val raw = input.trim()
    if (!raw.startsWith("qookix://")) return null
    return try {
        val uri = android.net.Uri.parse(raw)
        Pair(uri.getQueryParameter("code"), uri.getQueryParameter("state"))
    } catch (_: Exception) {
        null
    }
}

/** 发现页「投影」tab 的整页内容。 */
@Composable
fun ShimuRoute(
    api: QookixApi,
    bridgeReady: Boolean,
    instances: List<InstanceUi>,
    onOpenSchematic: (instanceId: String, relativePath: String) -> Unit,
    openUrl: (String) -> Unit,
    onRegisterToolbar: (@Composable () -> Unit) -> Unit,
    /** 直接预览已下载到缓存的投影文件（不写入实例）。 */
    onOpenSchematicFile: (absolutePath: String) -> Unit = {},
    /**
     * 当前页签是否真的可见。
     *
     * pager 会保留相邻页的组合，投影页在「发现 / 收藏」被选中时仍然存活；
     * 若它无条件注册工具栏，就会把 BrowseToolbar 覆盖掉（表现为顶栏空白）。
     */
    visible: Boolean = true,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var query by remember { mutableStateOf("") }
    var appliedQuery by remember { mutableStateOf("") }
    var sort by remember { mutableStateOf("hot") }
    var sortMenu by remember { mutableStateOf(false) }
    var page by remember { mutableStateOf(1) }
    var total by remember { mutableStateOf(0L) }
    var posts by remember { mutableStateOf<List<ShimuPostUi>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var listError by remember { mutableStateOf<String?>(null) }
    var detail by remember { mutableStateOf<ShimuDetailUi?>(null) }
    // 正文图片的全屏预览（点缩略图放大，双指缩放/拖动）。
    var previewImage by remember { mutableStateOf<String?>(null) }
    var detailLoading by remember { mutableStateOf(false) }
    var detailError by remember { mutableStateOf<String?>(null) }
    var categories by remember { mutableStateOf<List<ShimuCategoryUi>>(emptyList()) }
    var account by remember { mutableStateOf(ShimuAccountUi(false, "")) }
    var loginOpen by remember { mutableStateOf(false) }
    var loginBusy by remember { mutableStateOf(false) }
    var loginMessage by remember { mutableStateOf("") }
    var manualCallback by remember { mutableStateOf("") }
    var configOpen by remember { mutableStateOf(false) }
    var clientId by remember { mutableStateOf("") }
    var clientSecret by remember { mutableStateOf("") }
    var installSource by remember { mutableStateOf<Pair<Long, String>?>(null) } // postId -> downloaded local path
    var toast by remember { mutableStateOf<String?>(null) }

    fun refreshStatus() {
        api.shimuStatus { r ->
            r.fold(
                onSuccess = { account = parseAccount(it) },
                onFailure = { },
            )
        }
    }

    fun loadList(targetPage: Int) {
        if (!bridgeReady) return
        loading = true
        val q = JSONObject()
            .put("categoryIds", JSONArray().apply { PROJECTION_CATEGORY_IDS.forEach { put(it) } })
            .put("sort", sort)
            .put("pageNum", targetPage)
            .put("pageSize", 20)
        if (appliedQuery.isNotBlank()) {
            q.put("keyword", appliedQuery)
            q.put("searchType", "title")
        }
        api.shimuListPosts(q) { r ->
            loading = false
            r.fold(
                onSuccess = { v ->
                    posts = parsePosts(v.optJSONArray("rows") ?: v.optJSONArray("data"))
                    total = v.optLong("total")
                    listError = null
                },
                onFailure = { listError = it.message },
            )
        }
    }

    fun openPost(post: ShimuPostUi) {
        detail = ShimuDetailUi(post.id, post.title, post.author, post.views, post.likes, "", emptyList(), false, false)
        detailLoading = true
        detailError = null
        api.shimuPostDetail(post.id) { r ->
            detailLoading = false
            r.fold(
                onSuccess = { v ->
                    val d = v.optJSONObject("data") ?: v
                    val html = d.optString("content")
                    detail = ShimuDetailUi(
                        id = post.id,
                        title = d.optString("title").ifBlank { post.title },
                        author = d.optString("authorName").ifBlank { post.author },
                        views = d.optLong("viewCount", post.views),
                        likes = d.optLong("likeCount", post.likes),
                        contentHtml = html,
                        attachments = parseAttachments(html),
                        locked = d.optString("isPaid") == "1" && d.optString("payTarget") == "0" && html.isBlank(),
                        needComment = html.contains("hidecontent", true),
                    )
                },
                onFailure = { detailError = it.message },
            )
        }
    }

    fun completeLogin(code: String, state: String) {
        loginBusy = true
        api.shimuOauthComplete(code, state) { r ->
            loginBusy = false
            r.fold(
                onSuccess = {
                    loginOpen = false
                    loginMessage = ""
                    toast = context.getString(R.string.shimu_login_success)
                    refreshStatus()
                },
                onFailure = { loginMessage = it.message ?: "授权失败" },
            )
        }
    }

    /**
     * 下载附件。
     *
     * 下载位置固定是应用缓存 `<data>/shimu/`，区别只在下载完成后做什么：
     * - [AttachAction.Preview] 直接用绝对路径打开预览页，**不写入实例**；
     * - [AttachAction.Install] 走「选择实例 → 复制到 schematics」流程；
     * - [AttachAction.Download] 只落盘并提示。
     */
    fun downloadAttachment(att: ShimuAttachment, action: AttachAction) {
        if (!account.loggedIn) {
            toast = context.getString(R.string.shimu_need_login_download)
            loginOpen = true
            return
        }
        api.shimuDownloadFile(att.url, att.name.ifBlank { null }, att.fileId.takeIf { it > 0 }) { r ->
            r.fold(
                onSuccess = { v ->
                    val path = v.optString("path")
                    toast = context.getString(R.string.shimu_downloaded, v.optString("name").ifBlank { att.name })
                    when {
                        action == AttachAction.Preview && path.isNotBlank() -> onOpenSchematicFile(path)
                        action == AttachAction.Install && att.kind == "schematic" && path.isNotBlank() ->
                            installSource = detail?.id?.let { it to path }
                    }
                },
                onFailure = { toast = it.message ?: "下载失败" },
            )
        }
    }

    fun installToInstance(sourcePath: String, instanceId: String) {
        api.copyFileToInstanceSchematics(sourcePath, instanceId, null) { r ->
            r.fold(
                onSuccess = { destPath ->
                    toast = context.getString(
                        R.string.shimu_installed,
                        instances.firstOrNull { it.id == instanceId }?.name ?: instanceId,
                    )
                    if (destPath.isNotBlank()) {
                        // 后端把文件复制到 <data>/instances/<id>/schematics/，
                        // 预览页要的是相对实例根的路径，因此要带 schematics/ 前缀。
                        onOpenSchematic(instanceId, "schematics/" + destPath.substringAfterLast('/'))
                    }
                },
                onFailure = { toast = it.message ?: "安装失败" },
            )
        }
    }

    // 顶栏复用内容中心那条注册通道。
    //
    // ⚠️ 用 SideEffect 而非 DisposableEffect：pager 切走投影页时会 dispose，
    // DisposableEffect 的 onDispose 会把顶栏注册清空，切回「发现 / 收藏」就
    // 变成空白（搜索框、翻译、紧凑切换全没了）。SideEffect 每次重组都重新
    // 注册，切走时由 BrowseRoute 的 SideEffect 接管，两边不会互相清空。
    SideEffect {
        // 不可见时不注册：把顶栏让给「发现 / 收藏」那一侧。
        if (!visible) return@SideEffect
        onRegisterToolbar {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(QkSpacing.xxs),
            ) {
                // 与「发现 / 收藏」共用同一种紧凑搜索框（40dp 高、extraLarge 圆角）。
                QkCompactSearchField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = stringResource(R.string.shimu_search_hint),
                    modifier = Modifier.weight(1f),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        imeAction = androidx.compose.ui.text.input.ImeAction.Search,
                    ),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                        onSearch = {
                            appliedQuery = query
                            page = 1
                            loadList(1)
                        },
                    ),
                )
                Box {
                    QkIconButton(
                        icon = Icons.Filled.Sort,
                        contentDescription = stringResource(R.string.browse_sort),
                        onClick = { sortMenu = true },
                    )
                    DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                        listOf("hot" to R.string.shimu_sort_hot, "new" to R.string.shimu_sort_new, "featured" to R.string.shimu_sort_featured).forEach { (id, label) ->
                            DropdownMenuItem(
                                text = { Text(stringResource(label)) },
                                onClick = {
                                    sortMenu = false
                                    if (sort != id) { sort = id; page = 1; loadList(1) }
                                },
                            )
                        }
                    }
                }
                QkIconButton(
                    icon = Icons.Filled.Refresh,
                    contentDescription = stringResource(R.string.browse_filter),
                    onClick = { loadList(page) },
                )
                QkButton(
                    text = if (account.loggedIn) account.nickname else stringResource(R.string.shimu_login),
                    onClick = { loginOpen = true },
                    tone = QkButtonTone.Outlined,
                    compact = true,
                )
            }
        }
    }

    LaunchedEffect(bridgeReady) {
        refreshStatus()
        api.shimuCategories { r -> r.fold(onSuccess = { arr ->
            categories = (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                ShimuCategoryUi(o.optLong("categoryId"), o.optString("name"))
            }
        }, onFailure = { android.util.Log.w("ShimuPage", "加载分类失败", it) }) }
        loadList(1)
    }

    // OAuth 深链回调：浏览器回到 App 后在此换 token。
    val callback: ShimuCallback? by ShimuDeepLink.pending.collectAsState(initial = null)
    LaunchedEffect(callback) {
        val cb = callback ?: return@LaunchedEffect
        ShimuDeepLink.consume()
        if (!cb.error.isNullOrEmpty()) {
            loginMessage = context.getString(R.string.shimu_err_denied)
            loginOpen = true
        } else if (!cb.code.isNullOrEmpty() && !cb.state.isNullOrEmpty()) {
            completeLogin(cb.code!!, cb.state!!)
        }
    }

    LaunchedEffect(toast) {
        if (toast == null) return@LaunchedEffect
        kotlinx.coroutines.delay(2500)
        toast = null
    }

    Row(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).fillMaxHeight()) {
            if (total > 0) {
                Text(
                    text = stringResource(R.string.shimu_post_count, total.toInt()),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = QkSpacing.md, vertical = QkSpacing.xs),
                )
            }
            when {
                loading && posts.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { com.zhayi.qookix.compose.ui.QkShapeLoadingIndicator(size = 48.dp, containerColor = MaterialTheme.colorScheme.secondaryContainer, color = MaterialTheme.colorScheme.onSecondaryContainer) }
                // 加载失败且没有旧数据：居中给错误原因和重试入口。
                // 原来错误文案排在列表下方，列表空时被挤出屏幕，用户只看到「共 0 个帖子」。
                posts.isEmpty() && listError != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = listError.orEmpty(),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Spacer(Modifier.height(QkSpacing.sm))
                        QkButton(
                            text = stringResource(R.string.common_retry),
                            onClick = { loadList(page) },
                            tone = QkButtonTone.Outlined,
                            compact = true,
                        )
                    }
                }
                posts.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.shimu_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(QkSpacing.md),
                    verticalArrangement = Arrangement.spacedBy(QkSpacing.sm),
                ) {
                    items(posts, key = { it.id }) { post ->
                        ShimuPostCard(post = post, selected = detail?.id == post.id, onClick = { openPost(post) })
                    }
                    if (posts.size < total) {
                        item {
                            QkButton(
                                text = stringResource(R.string.browse_load_more),
                                onClick = { page + 1; loadList(page + 1) },
                                tone = QkButtonTone.Outlined,
                                modifier = Modifier.fillMaxWidth(),
                                loading = loading,
                            )
                        }
                    }
                }
            }
        }

        if (detail != null) {
            HorizontalDivider(Modifier.width(1.dp).fillMaxHeight())
            ShimuDetailPane(
                detail = detail,
                loading = detailLoading,
                error = detailError,
                onBack = { detail = null },
                onOpenUrl = openUrl,
                onPreviewImage = { previewImage = it },
                onDownload = { att -> downloadAttachment(att, AttachAction.Download) },
                onPreview = { att -> downloadAttachment(att, AttachAction.Preview) },
                onInstall = { att -> downloadAttachment(att, AttachAction.Install) },
                modifier = Modifier.weight(1.2f).fillMaxHeight(),
            )
        }
    }

    previewImage?.let { url ->
        ShimuImagePreview(url = url, onDismiss = { previewImage = null })
    }

    if (loginOpen) {
        ShimuLoginDialog(
            busy = loginBusy,
            message = loginMessage,
            account = account,
            manualCallback = manualCallback,
            onManualCallbackChange = { manualCallback = it },
            onStart = {
                loginMessage = context.getString(R.string.shimu_login_waiting)
                api.shimuOauthStart { r ->
                    r.fold(
                        onSuccess = { info ->
                            val url = info.optString("url")
                            if (url.isNotBlank()) openUrl(url) else loginMessage = "授权地址为空"
                        },
                        onFailure = { loginMessage = it.message ?: "发起授权失败" },
                    )
                }
            },
            onManual = {
                val parsed = parseCallbackUrl(manualCallback)
                if (parsed == null) loginMessage = context.getString(R.string.shimu_err_bad_callback)
                else if (parsed.first.isNullOrEmpty()) loginMessage = context.getString(R.string.shimu_err_no_code)
                else completeLogin(parsed.first!!, parsed.second ?: "")
            },
            onConfig = { configOpen = true },
            onLogout = {
                api.shimuLogout { r ->
                    r.fold(
                        onSuccess = {
                            toast = context.getString(R.string.shimu_logged_out)
                            refreshStatus()
                            loginOpen = false
                        },
                        onFailure = { loginMessage = it.message ?: "退出失败" },
                    )
                }
            },
            onDismiss = { loginOpen = false; loginMessage = "" },
        )
    }

    if (configOpen) {
        ShimuConfigDialog(
            clientId = clientId,
            clientSecret = clientSecret,
            onClientIdChange = { clientId = it },
            onClientSecretChange = { clientSecret = it },
            onSave = {
                api.shimuSetCredentials(clientId, clientSecret.ifBlank { null }) { r ->
                    r.fold(
                        onSuccess = { configOpen = false; toast = context.getString(R.string.shimu_creds_saved) },
                        onFailure = { loginMessage = it.message ?: "保存失败" },
                    )
                }
            },
            onDismiss = { configOpen = false },
        )
    }

    // 下载完成后选实例 → 复制进 schematics → 打开预览。
    installSource?.let { (_, sourcePath) ->
        ShimuInstancePicker(
            instances = instances,
            onDismiss = { installSource = null },
            onPick = { id -> installSource = null; installToInstance(sourcePath, id) },
        )
    }

    if (toast != null) {
        Box(
            Modifier.fillMaxSize().padding(bottom = 80.dp),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Text(
                text = toast.orEmpty(),
                color = MaterialTheme.colorScheme.inverseSurface,
                modifier = Modifier
                    .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(8.dp))
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }
}

private fun Int?.orZero(): Int = this ?: 0

@Composable
private fun ShimuPostCard(post: ShimuPostUi, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                else MaterialTheme.colorScheme.surfaceContainerLow,
                RoundedCornerShape(12.dp),
            )
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (post.cover.isNotBlank()) {
            AsyncImage(
                model = post.cover,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(width = 76.dp, height = 56.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp)),
            )
            Spacer(Modifier.width(10.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(post.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(2.dp))
            Text(
                stringResource(R.string.shimu_stats, post.views, post.likes),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                listOf(post.author, post.category, post.createTime).filter { it.isNotBlank() }.joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/// 正文图片的全屏预览：双指缩放（1~6x）、放大后拖动、右上角关闭。
@Composable
private fun ShimuImagePreview(url: String, onDismiss: () -> Unit) {
    var scale by remember { mutableStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        scale = (scale * zoom).coerceIn(1f, 6f)
                        // 未放大时不跟手，避免整张图被拖出屏幕。
                        offset = if (scale <= 1f) Offset.Zero else offset + pan
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    },
            )
            QkButton(
                text = "关闭",
                onClick = onDismiss,
                tone = QkButtonTone.Text,
                compact = true,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(QkSpacing.md),
            )
        }
    }
}

@Composable
private fun ShimuDetailPane(
    detail: ShimuDetailUi?,
    loading: Boolean,
    error: String?,
    onBack: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onPreviewImage: (String) -> Unit,
    onDownload: (ShimuAttachment) -> Unit,
    onPreview: (ShimuAttachment) -> Unit,
    onInstall: (ShimuAttachment) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (detail == null) return
    val scroll = rememberScrollState()
    Column(modifier.verticalScroll(scroll).padding(horizontal = QkSpacing.lg, vertical = QkSpacing.md)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            QkIconButton(icon = Icons.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back), onClick = onBack)
            Spacer(Modifier.width(8.dp))
            Text(
                detail.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            QkButton(
                text = stringResource(R.string.shimu_open_post),
                // 站点路由是 path:"/" 下的 post/:postId（见前端 router），
                // 不是 /forum/post/:id —— 写错会落到 SPA 的 404 兜底再重定向首页。
                onClick = { onOpenUrl("https://www.mcimg.com/post/${detail.id}") },
                tone = QkButtonTone.Text,
                compact = true,
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(R.string.shimu_stats, detail.views, detail.likes) + " · " + detail.author,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        HorizontalDivider(Modifier.padding(vertical = 8.dp))

        when {
            loading -> CircularProgressIndicator(Modifier.size(24.dp))
            error != null -> Text(error, color = MaterialTheme.colorScheme.error)
            detail.locked -> Text(stringResource(R.string.shimu_locked_pay), color = MaterialTheme.colorScheme.onSurfaceVariant)
            detail.needComment && detail.attachments.isEmpty() -> Text(stringResource(R.string.shimu_locked_reply), color = MaterialTheme.colorScheme.onSurfaceVariant)
            else -> {
                val bodyText = postBodyText(detail.contentHtml)
                val bodyImages = postBodyImages(detail.contentHtml)
                if (bodyText.isNotBlank()) {
                    Text(bodyText, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(12.dp))
                }
                if (bodyImages.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        bodyImages.forEach { img ->
                            AsyncImage(
                                model = img,
                                contentDescription = null,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 260.dp)
                                    .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp))
                                    .clickable { onPreviewImage(img) },
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
                Text(stringResource(R.string.shimu_attachments), style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(4.dp))
                if (detail.attachments.isEmpty()) {
                    Text(stringResource(R.string.shimu_no_schematic), color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        detail.attachments.forEach { att ->
                            ShimuAttachmentRow(
                                att = att,
                                onDownload = { onDownload(att) },
                                onPreview = { onPreview(att) },
                                onInstall = { onInstall(att) },
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            stringResource(R.string.shimu_disclaimer),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ShimuAttachmentRow(
    att: ShimuAttachment,
    onDownload: () -> Unit,
    onPreview: () -> Unit,
    onInstall: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLow, RoundedCornerShape(10.dp))
            .padding(10.dp),
    ) {
        Text(
            when (att.kind) {
                "schematic" -> stringResource(R.string.shimu_kind_schematic)
                "image" -> stringResource(R.string.shimu_kind_image)
                "archive" -> stringResource(R.string.shimu_kind_archive)
                else -> stringResource(R.string.shimu_kind_file)
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(att.name, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(8.dp))
        Row {
            QkButton(text = stringResource(R.string.shimu_download), onClick = onDownload, tone = QkButtonTone.Outlined, compact = true)
            if (att.kind == "schematic") {
                Spacer(Modifier.width(6.dp))
                // 预览只下载到缓存直接渲染，不写实例；安装才复制进 schematics。
                QkButton(text = stringResource(R.string.shimu_preview), onClick = onPreview, tone = QkButtonTone.Tonal, compact = true)
                Spacer(Modifier.width(6.dp))
                QkButton(text = stringResource(R.string.shimu_install), onClick = onInstall, tone = QkButtonTone.Text, compact = true)
            }
        }
    }
}

@Composable
private fun ShimuLoginDialog(
    busy: Boolean,
    message: String,
    account: ShimuAccountUi,
    manualCallback: String,
    onManualCallbackChange: (String) -> Unit,
    onStart: () -> Unit,
    onManual: () -> Unit,
    onConfig: () -> Unit,
    onLogout: () -> Unit,
    onDismiss: () -> Unit,
) {
    QkDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (account.loggedIn) stringResource(R.string.shimu_account_title)
                else stringResource(R.string.shimu_login),
            )
        },
        text = {
            Column {
                if (account.loggedIn) {
                    // 已登录：只展示身份和有效期，不再显示「手动粘贴回调地址」。
                    Text(
                        account.nickname.ifBlank { stringResource(R.string.shimu_account_title) },
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(R.string.shimu_logged_in_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(
                        stringResource(R.string.shimu_login_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (message.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (!account.loggedIn) {
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = manualCallback,
                        onValueChange = onManualCallbackChange,
                        singleLine = true,
                        placeholder = { Text(stringResource(R.string.shimu_manual_callback)) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Spacer(Modifier.height(6.dp))
                QkButton(text = stringResource(R.string.shimu_advanced), onClick = onConfig, tone = QkButtonTone.Text, compact = true)
            }
        },
        confirmButton = {
            if (account.loggedIn) {
                QkButton(
                    text = stringResource(R.string.shimu_reauth),
                    onClick = onStart,
                    loading = busy,
                )
            } else {
                QkButton(
                    text = stringResource(R.string.shimu_login),
                    onClick = onStart,
                    loading = busy,
                )
            }
        },
        dismissButton = {
            if (account.loggedIn) {
                QkButton(text = stringResource(R.string.shimu_logout), onClick = onLogout, tone = QkButtonTone.Text)
            } else {
                QkButton(
                    text = stringResource(R.string.shimu_manual_done),
                    onClick = onManual,
                    tone = QkButtonTone.Outlined,
                    enabled = !busy,
                )
            }
        },
    )
}

@Composable
private fun ShimuConfigDialog(
    clientId: String,
    clientSecret: String,
    onClientIdChange: (String) -> Unit,
    onClientSecretChange: (String) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    QkDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.shimu_advanced)) },
        text = {
            Column {
                Text(stringResource(R.string.shimu_creds_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(value = clientId, onValueChange = onClientIdChange, singleLine = true, label = { Text(stringResource(R.string.shimu_client_id)) }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(value = clientSecret, onValueChange = onClientSecretChange, singleLine = true, label = { Text(stringResource(R.string.shimu_client_secret)) }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { QkButton(text = stringResource(R.string.shimu_creds_save), onClick = onSave) },
        dismissButton = { QkButton(text = stringResource(R.string.common_cancel), onClick = onDismiss, tone = QkButtonTone.Text) },
    )
}

@Composable
private fun ShimuInstancePicker(
    instances: List<InstanceUi>,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit,
) {
    QkDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.shimu_select_instance)) },
        text = {
            if (instances.isEmpty()) {
                Text(stringResource(R.string.shimu_no_instance))
            } else {
                LazyColumn(Modifier.height(240.dp)) {
                    items(instances, key = { it.id }) { inst ->
                        Text(
                            inst.name,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPick(inst.id) }
                                .padding(12.dp),
                        )
                    }
                }
            }
        },
        confirmButton = { QkButton(text = stringResource(R.string.common_cancel), onClick = onDismiss, tone = QkButtonTone.Text) },
    )
}
