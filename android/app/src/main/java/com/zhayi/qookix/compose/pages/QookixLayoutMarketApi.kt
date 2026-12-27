package com.zhayi.qookix.compose.pages

import android.app.Activity
import android.content.Context
import com.zhayi.qookix.compose.bridge.optText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.kdt.pojavlaunch.Tools
import net.kdt.pojavlaunch.customcontrols.LayoutConverter
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

private const val LAYOUTS_CDN_BASE = "https://cdn.jsdelivr.net/gh/QookiX/Qookix-Launcher-Android-Layouts@main"
private const val LAYOUTS_RAW_BASE = "https://raw.githubusercontent.com/QookiX/Qookix-Launcher-Android-Layouts/main"
private const val LAYOUTS_STATS_CDN_URL = "https://cdn.jsdelivr.net/gh/QookiX/Qookix-Launcher-Android-Layouts@stats/stats.json"
private const val LAYOUTS_STATS_RAW_URL = "https://raw.githubusercontent.com/QookiX/Qookix-Launcher-Android-Layouts/stats/stats.json"

private val LAYOUTS_STATIC_BASES = listOf(
    LAYOUTS_CDN_BASE,
    LAYOUTS_RAW_BASE,
)

internal data class LayoutVersionInfo(
    val revision: Int,
    val changelog: String = "",
    val buttons: Int = 0,
    val rawSize: Int = 0,
    val createdAt: Long = 0L,
)

internal data class LayoutStatsEntry(
    val downloads: Long = 0L,
    val favorites: Long = 0L,
)

internal data class ImportedLayoutRecord(
    val localName: String,
    val revision: Int,
)

internal data class SharedControlLayout(
    val id: String,
    val name: String,
    val description: String,
    val author: String,
    val qookixUsername: String = "",
    val githubLogin: String = "",
    val sourceType: String = "original",
    val sourceUrl: String = "",
    val buttons: Int,
    val joysticks: Int,
    val drawers: Int,
    val rawSize: Int,
    val compressedSize: Int = 0,
    val downloads: Long = 0L,
    val favorites: Long = 0L,
    val revision: Int = 1,
    val category: String = "general",
    val deviceModel: String = "",
    val screenRes: String = "",
    val aspectRatio: String = "",
    val changelog: String = "",
    val versions: List<LayoutVersionInfo> = emptyList(),
    val status: String = "published",
    val rejectReason: String = "",
    val aiConfidence: Int = 0,
    val aiRiskLevel: String = "",
    val aiRiskNote: String = "",
    val prNumber: Int = 0,
    val prUrl: String = "",
    val prError: String = "",
    val updatedAt: Long,
) {
    val authorSummary: String
        get() = buildList {
            val primary = author.ifBlank { qookixUsername }
            if (primary.isNotBlank()) add(primary)
            if (githubLogin.isNotBlank()) add("@$githubLogin")
        }.joinToString(" · ").ifBlank { "QookiX" }
}

internal data class StaticLayoutIndex(
    val updatedAt: Long,
    val items: List<SharedControlLayout>,
)

private fun parseLayoutVersions(arr: JSONArray?): List<LayoutVersionInfo> {
    if (arr == null) return emptyList()
    return (0 until arr.length()).mapNotNull { i ->
        val o = arr.optJSONObject(i) ?: return@mapNotNull null
        val rev = o.optInt("revision", 0)
        if (rev <= 0) return@mapNotNull null
        LayoutVersionInfo(
            revision = rev,
            changelog = o.optText("changelog").orEmpty(),
            buttons = o.optInt("buttons", 0),
            rawSize = o.optInt("raw_size", 0),
            createdAt = o.optLong("created_at", 0L),
        )
    }.sortedByDescending { it.revision }
}

private fun parseSharedLayout(o: JSONObject): SharedControlLayout = SharedControlLayout(
    id = o.optText("id").orEmpty(),
    name = o.optText("name").orEmpty(),
    description = o.optText("description").orEmpty(),
    author = o.optText("author").orEmpty(),
    qookixUsername = o.optText("qookix_username") ?: o.optText("qookix_user").orEmpty(),
    githubLogin = o.optText("github_login").orEmpty(),
    sourceType = if (o.optText("source_type") == "repost") "repost" else "original",
    sourceUrl = o.optText("source_url").orEmpty(),
    buttons = o.optInt("buttons", 0),
    joysticks = o.optInt("joysticks", 0),
    drawers = o.optInt("drawers", 0),
    rawSize = o.optInt("raw_size", 0),
    compressedSize = o.optInt("compressed_size", 0),
    downloads = o.optLong("downloads", 0L),
    favorites = o.optLong("favorites", 0L),
    revision = o.optInt("revision", 1).coerceAtLeast(1),
    category = o.optText("category").orEmpty().ifBlank { "general" },
    deviceModel = o.optText("device_model").orEmpty(),
    screenRes = o.optText("screen_res").orEmpty(),
    aspectRatio = o.optText("aspect_ratio").orEmpty(),
    changelog = o.optText("changelog").orEmpty(),
    versions = parseLayoutVersions(o.optJSONArray("versions")),
    status = o.optText("status").orEmpty().ifBlank { "published" },
    rejectReason = o.optText("reject_reason").orEmpty(),
    aiConfidence = o.optInt("ai_confidence", 0),
    aiRiskLevel = o.optText("ai_risk_level").orEmpty(),
    aiRiskNote = o.optText("ai_risk_note").orEmpty(),
    prNumber = o.optInt("pr_number", 0),
    prUrl = o.optText("pr_url").orEmpty(),
    prError = o.optText("pr_error").orEmpty(),
    updatedAt = o.optLong("updated_at", 0L),
)

private fun parseSharedLayoutList(arr: JSONArray?): List<SharedControlLayout> {
    if (arr == null) return emptyList()
    return (0 until arr.length()).mapNotNull { i ->
        arr.optJSONObject(i)?.let(::parseSharedLayout)?.takeIf { it.id.isNotBlank() }
    }
}

private fun httpGetText(url: String, connectTimeoutMs: Int = 5_000, readTimeoutMs: Int = 10_000): String {
    val conn = (URL(url).openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        useCaches = false
        connectTimeout = connectTimeoutMs
        readTimeout = readTimeoutMs
        setRequestProperty("Accept", "application/json")
        setRequestProperty("Cache-Control", "no-cache")
        setRequestProperty("User-Agent", "QookiX-Launcher-Android")
    }
    return try {
        val code = conn.responseCode
        if (code in 200..299) {
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } else {
            throw IOException("HTTP $code")
        }
    } finally {
        conn.disconnect()
    }
}

private fun fetchTextFromStaticMirrors(relativePath: String, readTimeoutMs: Int = 15_000): String {
    var lastError: Exception? = null
    for (base in LAYOUTS_STATIC_BASES) {
        val url = "${base.trimEnd('/')}/${relativePath.trimStart('/')}"
        try {
            return httpGetText(url, connectTimeoutMs = 5_000, readTimeoutMs = readTimeoutMs)
        } catch (e: Exception) {
            lastError = e
        }
    }
    throw lastError ?: QookixServiceError("network_error")
}

/** 读取本地 `<files>/controlmap/` 下的所有按键布局名（去 `.json` 后缀）。 */
internal fun readLocalControlLayoutNames(context: Context): List<String> {
    val dir = File(context.filesDir, "controlmap")
    val files = dir.listFiles { f ->
        f.isFile && f.name.endsWith(".json", ignoreCase = true) &&
            !f.name.startsWith("TMP_IMPORT") && !f.name.startsWith("TMP_PREVIEW")
    } ?: return emptyList()
    return files.map { it.name.removeSuffix(".json") }.sortedBy { it.lowercase() }
}

/** 本地筛选与排序（无网络请求，输入即过滤）。 */
internal fun filterAndSortLayouts(
    all: List<SharedControlLayout>,
    query: String,
    sort: String,
    statsMap: Map<String, LayoutStatsEntry> = emptyMap(),
    favoriteIds: Set<String> = emptySet(),
    favoritesOnly: Boolean = false,
    category: String = "all",
    aspectRatio: String = "all",
    deviceQuery: String = "",
    authorFilter: String = "",
): List<SharedControlLayout> {
    val q = query.trim().lowercase()
    val dq = deviceQuery.trim().lowercase()
    val af = authorFilter.trim().lowercase()
    val filtered = all.filter { item ->
        if (favoritesOnly && item.id !in favoriteIds) return@filter false
        if (category != "all" && item.category != category) return@filter false
        if (aspectRatio != "all" && item.aspectRatio != aspectRatio) return@filter false
        if (dq.isNotEmpty() && !item.deviceModel.lowercase().contains(dq) && !item.screenRes.lowercase().contains(dq)) return@filter false
        if (af.isNotEmpty()) {
            val matchAuthor = item.qookixUsername.equals(af, ignoreCase = true) ||
                item.githubLogin.equals(af, ignoreCase = true) ||
                item.author.equals(af, ignoreCase = true)
            if (!matchAuthor) return@filter false
        }
        if (q.isEmpty()) true else {
            item.name.lowercase().contains(q) ||
                item.description.lowercase().contains(q) ||
                item.author.lowercase().contains(q) ||
                item.qookixUsername.lowercase().contains(q) ||
                item.githubLogin.lowercase().contains(q) ||
                item.category.lowercase().contains(q) ||
                item.deviceModel.lowercase().contains(q) ||
                item.aspectRatio.lowercase().contains(q)
        }
    }
    return when (sort) {
        "downloads" -> filtered.sortedWith(
            compareByDescending<SharedControlLayout> { statsMap[it.id]?.downloads ?: it.downloads }
                .thenByDescending { it.updatedAt },
        )
        "favorites" -> filtered.sortedWith(
            compareByDescending<SharedControlLayout> { statsMap[it.id]?.favorites ?: it.favorites }
                .thenByDescending { it.updatedAt },
        )
        "buttons" -> filtered.sortedWith(compareByDescending<SharedControlLayout> { it.buttons }.thenByDescending { it.updatedAt })
        "name" -> filtered.sortedBy { it.name.lowercase() }
        else -> filtered.sortedByDescending { it.updatedAt }
    }
}

/**
 * 上传前瘦身：去掉格式化缩进，并在按钮已绑定 `mStyleDataList` 里的 `styleId` 时
 * 移除重复内联的 `appearance` / `darkAppearance`（加载时 `ControlStyleManager.applyAll` 会自动恢复）。
 */
internal fun compactLayoutJsonForShare(raw: String): String {
    val root = JSONObject(raw.trimStart('\uFEFF'))
    val styleIds = HashSet<String>()
    root.optJSONArray("mStyleDataList")?.let { styles ->
        for (i in 0 until styles.length()) {
            val id = styles.optJSONObject(i)?.optString("id").orEmpty()
            if (id.isNotBlank()) styleIds.add(id)
        }
    }
    if (styleIds.isNotEmpty()) {
        root.optJSONArray("mControlDataList")?.let { buttons ->
            for (i in 0 until buttons.length()) {
                val btn = buttons.optJSONObject(i) ?: continue
                val sid = btn.optString("styleId")
                if (sid.isNotBlank() && sid in styleIds) {
                    btn.remove("appearance")
                    btn.remove("darkAppearance")
                }
            }
        }
    }
    return root.toString()
}

/**
 * 极速拉取社区布局静态索引：优先 `jsDelivr`（国内秒开），失败回退 `GitHub Raw`。
 * 不再用 `awaitAll()` 死等较慢源，彻底避免国内网络卡 6–10 秒。
 */
internal suspend fun fetchStaticCommunityIndex(): StaticLayoutIndex = withContext(Dispatchers.IO) {
    val text = fetchTextFromStaticMirrors("index.json", readTimeoutMs = 10_000)
    val root = JSONObject(text)
    StaticLayoutIndex(
        updatedAt = root.optLong("updated_at", 0L),
        items = parseSharedLayoutList(root.optJSONArray("items")),
    )
}

/**
 * 后台静默探测 `GitHub Raw` 是否有比当前 CDN 更新的索引（短超时 3.5 秒，不影响首屏加载）。
 */
internal suspend fun fetchNewerStaticIndexFromRaw(currentUpdatedAt: Long): StaticLayoutIndex? =
    withContext(Dispatchers.IO) {
        runCatching {
            val text = httpGetText("$LAYOUTS_RAW_BASE/index.json", connectTimeoutMs = 3_500, readTimeoutMs = 5_000)
            val root = JSONObject(text)
            val updated = root.optLong("updated_at", 0L)
            if (updated > currentUpdatedAt) {
                StaticLayoutIndex(updated, parseSharedLayoutList(root.optJSONArray("items")))
            } else {
                null
            }
        }.getOrNull()
    }

/** 直连 GitHub stats 分支读取下载量与收藏量快照（优先 jsDelivr CDN，零源站读流量）。 */
internal suspend fun fetchStaticLayoutStats(): Map<String, LayoutStatsEntry> = withContext(Dispatchers.IO) {
    val text = runCatching { httpGetText(LAYOUTS_STATS_CDN_URL, connectTimeoutMs = 4_000, readTimeoutMs = 6_000) }
        .getOrElse { httpGetText(LAYOUTS_STATS_RAW_URL, connectTimeoutMs = 4_000, readTimeoutMs = 6_000) }
    val root = JSONObject(text)
    val items = root.optJSONObject("items") ?: return@withContext emptyMap()
    val out = HashMap<String, LayoutStatsEntry>(items.length())
    val keys = items.keys()
    while (keys.hasNext()) {
        val k = keys.next()
        val o = items.optJSONObject(k) ?: continue
        out[k] = LayoutStatsEntry(
            downloads = o.optLong("d", 0L),
            favorites = o.optLong("f", 0L),
        )
    }
    out
}

/** 直连 GitHub 静态源下载已合并到社区仓库的布局正文（支持指定历史版本号）。 */
internal suspend fun downloadStaticCommunityLayout(
    item: SharedControlLayout,
    revision: Int? = null,
): Pair<String, String> = withContext(Dispatchers.IO) {
    val relPath = if (revision != null && revision > 0) {
        "layouts/${item.id}/versions/v$revision.json"
    } else {
        "layouts/${item.id}.json"
    }
    val rawJson = runCatching { fetchTextFromStaticMirrors(relPath, readTimeoutMs = 15_000) }
        .getOrElse {
            if (revision != null && revision > 0 && revision == item.revision) {
                fetchTextFromStaticMirrors("layouts/${item.id}.json", readTimeoutMs = 15_000)
            } else {
                throw it
            }
        }
    if (rawJson.isBlank()) throw QookixServiceError("invalid_response")
    val baseName = item.name.ifBlank { item.id }
    val label = if (revision != null && revision > 0 && revision != item.revision) "$baseName v$revision" else baseName
    label to rawJson
}

/** 导入成功后静默上报下载量（失败完全忽略，不打扰用户）。 */
internal suspend fun reportCommunityLayoutDownload(account: QookixAccount, id: String) {
    runCatching {
        withContext(Dispatchers.IO) {
            val payload = JSONObject().put("id", id)
            val url = "https://service.qookix.cn/api/v1/layouts/download"
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 5_000
                readTimeout = 5_000
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "QookiX-Launcher-Android")
            }
            try {
                conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                conn.responseCode
            } finally {
                conn.disconnect()
            }
        }
    }
}

/** 切换收藏状态（需登录 QookiX 账号）。 */
internal suspend fun QookixAccount.toggleLayoutFavorite(id: String, favorite: Boolean): Pair<Boolean, Long> =
    withSession {
        val data = authorized(
            "/me/layouts/favorite",
            JSONObject().put("id", id).put("favorite", favorite),
            "POST",
            readTimeoutMs = 10_000,
        )
        data.optBoolean("favorited", favorite) to data.optLong("favorites", 0L)
    }

/** 拉取当前登录账号已收藏的布局 ID 列表。 */
internal suspend fun QookixAccount.listMyLayoutFavoriteIds(): Set<String> = withSession {
    val data = authorized("/me/layouts/favorites", readTimeoutMs = 10_000)
    val arr = data.optJSONArray("ids") ?: return@withSession emptySet()
    (0 until arr.length()).mapNotNull { arr.optString(it).takeIf(String::isNotBlank) }.toSet()
}

private const val LAYOUT_PREFS = "qookix_layout_market"
private const val KEY_FAV_IDS = "favorite_ids"
private const val KEY_IMPORTED = "imported_map"

internal fun readLocalLayoutFavorites(context: Context): Set<String> =
    context.getSharedPreferences(LAYOUT_PREFS, Context.MODE_PRIVATE)
        .getStringSet(KEY_FAV_IDS, emptySet()).orEmpty().toSet()

internal fun saveLocalLayoutFavorites(context: Context, ids: Set<String>) {
    context.getSharedPreferences(LAYOUT_PREFS, Context.MODE_PRIVATE)
        .edit().putStringSet(KEY_FAV_IDS, ids.toSet()).apply()
}

internal fun readImportedLayoutsMap(context: Context): Map<String, ImportedLayoutRecord> {
    val raw = context.getSharedPreferences(LAYOUT_PREFS, Context.MODE_PRIVATE)
        .getString(KEY_IMPORTED, "").orEmpty()
    if (raw.isBlank()) return emptyMap()
    return runCatching {
        val obj = JSONObject(raw)
        val out = HashMap<String, ImportedLayoutRecord>(obj.length())
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = obj.optJSONObject(k) ?: continue
            out[k] = ImportedLayoutRecord(
                localName = v.optString("name"),
                revision = v.optInt("rev", 1).coerceAtLeast(1),
            )
        }
        out
    }.getOrDefault(emptyMap())
}

internal fun saveImportedLayoutRecord(context: Context, layoutId: String, localName: String, revision: Int) {
    val prefs = context.getSharedPreferences(LAYOUT_PREFS, Context.MODE_PRIVATE)
    val obj = runCatching { JSONObject(prefs.getString(KEY_IMPORTED, "{}").orEmpty()) }.getOrDefault(JSONObject())
    obj.put(layoutId, JSONObject().put("name", localName).put("rev", revision.coerceAtLeast(1)))
    prefs.edit().putString(KEY_IMPORTED, obj.toString()).apply()
}

/** 下载当前登录账号自己投稿的布局正文（含待审 / PR 中记录）。 */
internal suspend fun QookixAccount.downloadMyControlLayout(id: String): Pair<String, String> {
    val enc = URLEncoder.encode(id, "UTF-8")
    val data = withSession { authorized("/layouts/download?id=$enc", readTimeoutMs = 20_000) }
    val name = data.optText("name").orEmpty().ifBlank { "layout" }
    val json = data.optText("layout_json").orEmpty()
    if (json.isBlank()) throw QookixServiceError("invalid_response")
    return name to json
}

/** 列出当前登录账号的投稿记录。 */
internal suspend fun QookixAccount.listMyControlLayouts(): List<SharedControlLayout> = withSession {
    val data = authorized("/me/layouts")
    parseSharedLayoutList(data.optJSONArray("items"))
}

/** 向社区投稿本地布局或发布已有布局的新版本（须已绑定 GitHub，并声明原创/转载）。 */
internal suspend fun QookixAccount.uploadControlLayout(
    name: String,
    description: String,
    sourceType: String,
    sourceUrl: String,
    rawJson: String,
    existingId: String? = null,
    changelog: String = "",
    category: String = "general",
    deviceInfo: LayoutDeviceInfo? = null,
): SharedControlLayout = withSession {
    val compact = compactLayoutJsonForShare(rawJson)
    val payload = JSONObject()
        .put("name", name.trim())
        .put("description", description.trim())
        .put("source_type", sourceType)
        .put("source_url", sourceUrl.trim())
        .put("category", category)
        .put("changelog", changelog.trim())
        .put("layout_json", compact)
    if (deviceInfo != null) {
        payload.put("device_model", deviceInfo.model)
            .put("screen_res", deviceInfo.screenRes)
            .put("aspect_ratio", deviceInfo.aspectRatio)
    }
    if (!existingId.isNullOrBlank()) payload.put("id", existingId)
    val data = authorized("/me/layouts", payload, "POST", readTimeoutMs = 35_000)
    val item = data.optJSONObject("item") ?: throw QookixServiceError("invalid_response")
    parseSharedLayout(item)
}

/** 删除自己提交的投稿记录。 */
internal suspend fun QookixAccount.deleteCloudControlLayout(id: String) = withSession {
    val enc = URLEncoder.encode(id, "UTF-8")
    authorized("/me/layouts?id=$enc", null, "DELETE")
    Unit
}

/** 校验并把下载到的布局保存到本地 `<files>/controlmap/`，自动避重命名。 */
internal fun saveDownloadedControlLayout(
    context: Context,
    preferredName: String,
    rawJson: String,
    overwriteName: String? = null,
): String {
    if (Tools.currentDisplayMetrics == null && context is Activity) {
        Tools.getDisplayMetrics(context)
    }
    if (LayoutConverter.parseLayout(rawJson) == null) {
        throw IOException("布局格式不受支持")
    }
    val dir = File(context.filesDir, "controlmap").apply { mkdirs() }
    if (!overwriteName.isNullOrBlank()) {
        val safeTarget = overwriteName.removeSuffix(".json")
        File(dir, "$safeTarget.json").writeText(rawJson, Charsets.UTF_8)
        return safeTarget
    }
    val cleaned = preferredName
        .removeSuffix(".json")
        .trim()
        .map { if (it in "/\\:*?\"<>|") '_' else it }
        .joinToString("")
        .trim('.', ' ')
        .take(28)
        .ifBlank { "导入的布局" }
    var candidate = cleaned
    var seq = 2
    while (File(dir, "$candidate.json").exists() && seq <= 99) {
        candidate = "${cleaned.take(23)} ($seq)"
        seq++
    }
    val dst = File(dir, "$candidate.json")
    dst.writeText(rawJson, Charsets.UTF_8)
    return candidate
}
