package com.zhayi.qookix.compose.pages.settings

import android.util.Log
import com.zhayi.qookix.compose.bridge.*
import org.json.JSONObject

/**
 * 设置的数据层。
 *
 * 两个命令：
 *   get_settings     → 读全部设置（返回 Settings 结构）
 *   update_settings  → 传 **patch**（只含改动字段），不是全量覆盖
 *
 * ⚠️ 字段名：Rust 的 `Settings` 结构体带 `#[serde(rename_all = "camelCase")]`
 * （见 `settings.rs`），所以**读写都是 camelCase**：
 *   uiScale / themeColor / backgroundImage / showHomeDownloads ...
 */
class SettingsRepo(private val api: QookixApi) {

    companion object {
        private const val TAG = "SettingsRepo"
        private const val SAVE_DEBOUNCE_MS = 300L

        private data class PendingSave(
            val api: QookixApi,
            var patch: SettingsPatch,
            var callback: (Result<String>) -> Unit,
        )

        private val pending = LinkedHashMap<String, PendingSave>()
        private val handler = android.os.Handler(android.os.Looper.getMainLooper())
        private var inFlight = false
        private var lastQueuedAt = 0L

        private val flushRunnable = Runnable { flushNext() }

        private fun flushNext() {
            if (inFlight) return
            val key = pending.keys.firstOrNull() ?: return
            val item = pending.remove(key) ?: return
            inFlight = true
            val (jsonKey, jsonValue) = item.patch.toJson()
            val payload = JSONObject().put(jsonKey, jsonValue)
            item.api.updateSettings(payload) { r ->
                r.onFailure { Log.w(TAG, "更新设置 $jsonKey 失败: ${it.message}") }
                item.callback(r)
                inFlight = false
                if (pending.isNotEmpty()) {
                    val wait = (lastQueuedAt + SAVE_DEBOUNCE_MS - android.os.SystemClock.uptimeMillis()).coerceAtLeast(0L)
                    handler.removeCallbacks(flushRunnable)
                    handler.postDelayed(flushRunnable, wait)
                }
            }
        }
    }

    /** 读取设置。 */
    fun load(onResult: (Result<SettingsUiState>) -> Unit) {
        api.getSettings { r ->
            r.fold(
                onSuccess = { onResult(Result.success(parse(it))) },
                onFailure = { e ->
                    Log.w(TAG, "读设置失败: ${e.message}")
                    onResult(Result.failure(e))
                },
            )
        }
    }

    /**
     * 更新一个设置项（patch 形式）。
     *
     * 滑块拖动/文本输入会高频触发，这里按字段 key 合并 + 300ms 防抖，并且同一时刻
     * 只允许一条 `update_settings` 在飞：否则几十个线程并发写盘，锁顺序不确定会把
     * 较早的值落成最终值。离开设置页后排队项仍由主线程 Handler 冲刷，不丢最后一次修改。
     */
    fun update(patch: SettingsPatch, onResult: (Result<String>) -> Unit = {}) {
        val (key, _) = patch.toJson()
        pending[key] = PendingSave(api, patch, onResult)
        lastQueuedAt = android.os.SystemClock.uptimeMillis()
        handler.removeCallbacks(flushRunnable)
        handler.postDelayed(flushRunnable, SAVE_DEBOUNCE_MS)
    }

    /**
     * 读取一个设置字段，**同时兼容 camelCase 与 snake_case**。
     *
     * ⚠️⚠️ 2026-10-15 修（真机实测发现）：
     *
     * Rust 的 `Settings` 结构体**没有** `#[serde(rename_all = "camelCase")]`
     * （与 `ExportOptions` 等不同），所以 `get_settings` 返回的是
     * **snake_case**：`theme_color` / `ui_scale` / `show_news` …
     *
     * 而这里原来**全部按 camelCase 读** —— 于是每个字段都读不到，
     * 全部落到默认值。表现是：
     *   - 设置页显示的颜色/缩放与实际 settings.json 不符
     *   - 更糟的是「改一项」时会用这些**错的默认值**回传根节点，
     *     把用户真正选过的值覆盖掉（实测：选过绿色，拖一下缩放，
     *     主题被覆盖成默认粉）。
     *
     * 写方向（`update_settings_patch`）用的是 camelCase ——
     * Rust 侧对 patch 做了别名白名单（`["theme_color", "themeColor"]`），
     * 两个都认，所以写方向不用改。
     *
     * 这里两个键都试，避免以后再被命名坑一次。
     */
    /**
     * 取字段的原始字符串。
     *
     * ⚠️ 2026-11-01（用户复现：设置里 Java 路径 / CurseForge API Key 显示 `null`）：
     * `optString` 遇到 **JSON null** 时返回的是字面量字符串 `"null"`（非空！），
     * 后面的 `takeIf { it.isNotBlank() }` 拦不住，于是界面直接把 `null` 显示出来。
     * 这里统一把 `"null"` 和空串都当成「没有值」—— 改这一处，所有字符串设置项一起好。
     */
    private fun pick(json: JSONObject, camel: String, snake: String): String? {
        val raw = when {
            json.has(camel) -> json.optString(camel)
            json.has(snake) -> json.optString(snake)
            else -> return null
        }
        return raw.takeIf { it.isNotBlank() && it != "null" }
    }

    private fun str(json: JSONObject, camel: String, snake: String, def: String): String =
        pick(json, camel, snake)?.takeIf { it.isNotBlank() } ?: def

    private fun bool(json: JSONObject, camel: String, snake: String, def: Boolean): Boolean {
        val v = pick(json, camel, snake) ?: return def
        return v.equals("true", ignoreCase = true) || v == "1"
    }

    private fun int(json: JSONObject, camel: String, snake: String, def: Int): Int =
        (pick(json, camel, snake)?.toIntOrNull()) ?: def

    private fun strList(json: JSONObject, camel: String, snake: String): List<String> {
        val arr = when {
            json.has(camel) -> json.optJSONArray(camel)
            json.has(snake) -> json.optJSONArray(snake)
            else -> null
        } ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            arr.optString(i).trim().takeIf { it.isNotEmpty() }
        }
    }

    /** 解析设置。只取本阶段用到的字段，其余保持默认。 */
    fun parse(json: JSONObject): SettingsUiState {
        return SettingsUiState(
            // 外观
            theme = str(json, "theme", "theme", "system"),
            themeColor = str(json, "themeColor", "theme_color", ""),
            // ⚠️ 上限 150（与 AppearancePane 的滑杆一致）：旧配置里若有 200，
            // 读进来会直接把布局撑坏，而且用户很难自己调回去（自锁）。
            uiScale = int(json, "uiScale", "ui_scale", 100).coerceIn(60, 150),
            sidebarWidth = int(json, "sidebarWidth", "sidebar_width", 168).coerceIn(140, 260),
            // 2026-10-29：默认 compose → webview。
            //
            // compose 模式是「渲染 → readPixels → PNG → base64 → Kotlin 解码 → 画图」，
            // 每一环都是固定成本，单帧约 40ms，**天花板 25fps**，再怎么优化语法也到不了 60。
            // webview 模式让 three.js 自己合成，rAF 驱动 → 60fps。
            // 想省电可以在这里切回 "compose"（外观页有开关）。
            previewRenderMode = str(json, "previewRenderMode", "preview_render_mode", "webview"),
            backgroundImage = str(json, "backgroundImage", "background_image", ""),
            showHomeDownloads = bool(json, "showHomeDownloads", "show_home_downloads", true),
            showHomeRecent = bool(json, "showHomeRecent", "show_home_recent", true),
            showHomeStats = bool(json, "showHomeStats", "show_home_stats", true),
            showNews = bool(json, "showNews", "show_news", true),

            // 常规
            closeBehavior = str(json, "closeBehavior", "close_behavior", "minimize"),
            keepOpen = bool(json, "keepOpen", "keep_open", true),
            autoLaunch = bool(json, "autoLaunch", "auto_launch", false),
            orientation = str(json, "orientation", "orientation", "system"),
            mirror = str(json, "mirror", "mirror", "official"),

            // 下载
            // ⚠️ 2026-10-29：默认 4 → 8、上限 16 → 32，和 Rust 侧对齐。
            //
            // 之前这里读不到字段时给 4，而 Rust 的 `settings.rs` / `download.rs`
            // 默认是 8 —— 于是**界面一打开就把 4 写回给 Rust**（乐观更新 + patch），
            // 实际下载并发被压到 4。
            //
            // 用户反馈「导入整合包远慢于 ZL2 / PCL」，这是一个直接原因：
            // 4 路并发下，几百个小文件的包完全吃不满带宽。
            downloadThreads = int(json, "downloadThreads", "download_threads", 8).coerceIn(1, 32),
            downloadChunkThreads = int(json, "downloadChunkThreads", "download_chunk_threads", 4)
                .coerceIn(1, 16),
            autoUpdate = bool(json, "autoUpdate", "auto_update", true),
            // 默认 auto：镜像 → 官方，镜像挂了自动回落官方（见 Rust mirror::GithubSource）
            updateSource = str(json, "updateSource", "update_source", "auto"),
            githubMirrors = strList(json, "githubMirrors", "github_mirrors"),
            nodestoneEnabled = bool(json, "nodestoneEnabled", "nodestone_enabled", true),
            nodestoneAllowUpload = bool(json, "nodestoneAllowUpload", "nodestone_allow_upload", false),

            // 游戏
            memoryMode = str(json, "memoryMode", "memory_mode", "auto"),
            maxMemoryMb = int(json, "maxMemoryMb", "max_memory_mb", 2048).coerceIn(512, 16384),
            minMemoryMb = int(json, "minMemoryMb", "min_memory_mb", 512).coerceIn(128, 8192),
            jvmArgs = str(json, "jvmArgs", "jvm_args", ""),
            gameArgs = str(json, "gameArgs", "game_args", ""),
            javaPath = str(json, "javaPath", "java_path", ""),

            // 存储
            dataDir = str(json, "dataDir", "data_dir", ""),

            // ── 网络代理 ────────────────────────────────────────────────────
            //
            // ⚠️⚠️ 这两项之前**完全没解析**（2026-10-17 修）。
            //
            // 后果：ProxySection 是完整实现的，用户改成「自定义」并填好地址 →
            // patch 落盘成功（Rust 侧确实在用）→ 但重进设置页时 `state.proxyMode`
            // 还是默认的 "system" → UI **跳回「跟随系统」、地址框消失**。
            // 用户看到的是「我填的代理没保存」，实际上值一直在文件里。
            //
            // Rust 字段名：proxy_mode（String）/ proxy（Option<String>，空值时空串）。
            proxyMode = str(json, "proxyMode", "proxy_mode", "system"),
            proxyAddress = str(json, "proxyAddress", "proxy", ""),

            // ── 内容服务 ────────────────────────────────────────────────────
            //
            // ⚠️ 同理：这三项之前只写不读（2026-10-17 修）。
            // 用户填了 CurseForge Key、切了翻译服务、开了自动翻译 →
            // 重进设置页/重启后**全部显示默认值**，看起来像没保存。
            curseforgeKey = str(json, "curseforgeApiKey", "curseforge_api_key", ""),
            translateProvider = str(json, "translateProvider", "translate_provider", "default"),
            autoTranslate = bool(json, "autoTranslate", "body_translate_auto", false),
            // 自定义翻译 API（provider 选「自定义」时用）
            translateApiBase = str(json, "translateApiBase", "translate_api_base", ""),
            translateApiKey = str(json, "translateApiKey", "translate_api_key", ""),
            translateApiModel = str(json, "translateApiModel", "translate_api_model", ""),
        )
    }
}

