package com.zhayi.qookix.compose.pages

import com.zhayi.qookix.R
import android.util.Log
import com.zhayi.qookix.compose.bridge.*
import org.json.JSONArray
import org.json.JSONObject

/**
 * 服务器详情页的数据层。
 *
 * 封装 `hosted_server_*` 这一组命令：
 *   hosted_server_runtime           → 运行状态
 *   hosted_server_address           → 对外地址（**纯字符串**）
 *   hosted_server_core_installed   → 核心是否装好
 *   install_hosted_server_core     → 装核心
 *   read_hosted_server_log         → 读日志（返回字符串数组）
 *   server_console_command         → 发控制台命令
 *   get_hosted_server_properties   → 读 server.properties 白名单项
 *   set_hosted_server_properties   → 写回（返回写入后的完整值）
 *   open_hosted_server_directory   → 用系统文件管理器打开目录
 */
class ServerDetailRepo(private val api: QookixApi, private val context: android.content.Context) {
    /** 页面还在不在：VPN 授权轮询醒来时先检查，别往已销毁的 state 写结果。 */
    var shareAlive = true

    private val retryHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var retryToken = 0
    private var cancelVpnWait: (() -> Unit)? = null

    fun onPageEnter() {
        shareAlive = true
    }

    /** 离开页面：停掉所有延迟重试、取消正在等待的 VPN 授权并清理回调，避免遗留 claim/状态。 */
    fun onPageLeave() {
        shareAlive = false
        retryToken++
        retryHandler.removeCallbacksAndMessages(null)
        val cancel = cancelVpnWait
        cancelVpnWait = null
        cancel?.invoke()
    }

    companion object {
        private const val TAG = "ServerDetailRepo"

        /** 房间码轮询间隔，与旧 Vue 的 `setInterval(…, 1500)` 一致。 */
        const val sharePollDelayMs = 1500L

        /**
         * 房间码最长等待时间。
         *
         * 旧 Vue 是 45000ms（`waited >= 45000`）—— 太短会在 Terracotta
         * 还没扫到广播时就报「没拿到房间码」，用户以为功能坏了。
         */
        const val sharePollTimeoutMs = 45000L

        /** 隧道请求重试间隔（旧 Vue 是 2000ms）。 */
        const val tunnelRetryDelayMs = 2000L

        /** 隧道回 `{"ok":false,"error":"…"}` 时必须检查；返回 null 表示没错误。 */
        fun tunnelError(body: String?, refusedMsg: String = "\u96a7\u9053\u62d2\u7edd\u4e86\u8bf7\u6c42"): String? {
            // ⚠️ 原来硬匹配紧凑 JSON：隧道回 `{"ok": true, "error": "..."}`（带空格）
            // 时成功也被判失败、错误文案也取不到。改用 JSONObject 解析。
            val o = runCatching { JSONObject(body.orEmpty()) }.getOrNull() ?: return refusedMsg
            if (o.optBoolean("ok", false)) return null
            return o.optText("error")?.takeIf { it.isNotBlank() } ?: refusedMsg
        }

        /** URL 编码（隧道接口的 query 参数）。 */
        fun enc(s: String): String = java.net.URLEncoder.encode(s, "UTF-8")

        /** 人读的字节数（插件列表里显示大小）。 */
        fun fmtSize(bytes: Long, unknownMsg: String = "\u672a\u77e5\u5927\u5c0f"): String = when {
            bytes <= 0 -> unknownMsg
            bytes < 1024 -> "$bytes B"
            bytes < 1024 * 1024 -> "%.1f KB".format(bytes / 1024.0)
            else -> "%.1f MB".format(bytes / 1024.0 / 1024.0)
        }
    }

    /** 运行态由独立轮询读取，这里只拉详情配置。 */
    fun load(
        id: String,
        onResult: (Result<ServerDetailUiState>) -> Unit,
    ) {
        var address = ""
        var coreInstalled = true
        var failed: Throwable? = null
        var eula = false
        var pending = 3

        fun done() {
            if (--pending > 0) return
            val e = failed
            if (e != null) {
                onResult(Result.failure(e))
                return
            }
            onResult(
                Result.success(
                    ServerDetailUiState(
                        id = id,
                        address = address,
                        coreInstalled = coreInstalled,
                        eulaAgreed = eula,
                    )
                )
            )
        }

        api.hostedServerAddress(id) { r ->
            r.onSuccess { s ->
                // ⚠️ 2026-10-16：Rust 返回纯字符串（如 "192.168.1.25:25565"），按 JSONObject
                // 解析会让整个 load 失败、coreInstalled 卡默认 true（只显示启动按钮）。
                // 2026-11-09：无 WiFi 时它是 Option<String> → 桥交出字面量 "null"，别当地址显示。
                address = s.trim().takeUnless { it == "null" }.orEmpty()
            }
            r.onFailure { failed = it }
            done()
        }

        api.hostedServerCoreInstalled(id) { r ->
            r.onSuccess { coreInstalled = it }
            r.onFailure { failed = it }
            done()
        }

        // EULA 同意状态：`get_hosted_server` 返回完整 ServerConfig（含 eula 字段）。
        // 之前界面拿不到它 —— Rust 启动前会因未同意而拒绝，用户却找不到地方勾选。
        api.getHostedServer(id) { r ->
            r.onSuccess { o -> eula = o.optBoolean("eula", false) }
            r.onFailure { failed = it }
            done()
        }
    }

    internal fun loadRuntime(id: String, onResult: (Result<ServerDetailRuntime>) -> Unit) =
        api.hostedServerRuntime(id) { r -> onResult(r.mapCatching(::parseDetailRuntime)) }

    fun loadLogs(id: String, onResult: (Result<List<String>>) -> Unit) =
        api.callRaw("read_hosted_server_log", JSONObject().put("id", id)) { r ->
            onResult(r.mapCatching(::parseDetailLogs))
        }

    /** 读配置白名单项。 */
    fun loadProperties(id: String, onResult: (Result<List<PropertyUi>>) -> Unit) {
        api.getHostedServerProperties(id) { r ->
            r.fold(
                onSuccess = { onResult(Result.success(parseProperties(it))) },
                onFailure = { e ->
                    Log.w(TAG, "读配置失败: ${e.message}")
                    onResult(Result.failure(e))
                },
            )
        }
    }

    /** 发一条控制台命令。 */
    fun sendCommand(id: String, command: String, onResult: (Result<String>) -> Unit = {}) {
        api.serverConsoleCommand(id, command, onResult)
    }

    /** 启动 / 停止。 */
    fun start(id: String, onResult: (Result<String>) -> Unit = {}) {
        api.callRaw("start_hosted_server", JSONObject().put("id", id), onResult)
    }

    fun stop(id: String, onResult: (Result<String>) -> Unit = {}) {
        api.callRaw("stop_hosted_server", JSONObject().put("id", id), onResult)
    }

    /** 安装服务端核心。 */
    fun installCore(id: String, onResult: (Result<String>) -> Unit = {}) =
        api.installHostedServerCore(id, onResult)

    /** 打开目录。 */
    fun openDirectory(id: String, onResult: (Result<String>) -> Unit = {}) =
        api.openHostedServerDirectory(id, onResult)

    /**
     * 「用文件管理器打开」某个**子目录**（如 `plugins`）。
     *
     * 与 [openDirectory] 的区别：走的是 `open_hosted_server_folder`
     * （`server_files.rs:75`，签名 `(id: String, sub: Option<String>)`），
     * 它是 Android 上唯一能拿到「服务器目录里的某个子目录」的入口 ——
     * `open_hosted_server_directory` 只给根目录。
     *
     * ⚠️ 它**不弹系统文件管理器**（安卓上没有这个能力），只是把路径字符串
     * 返回给 UI。所以这里不吞返回值，交给调用方展示/复制路径，否则用户
     * 点了「打开插件目录」会以为按钮坏了。
     */
    fun openFolder(id: String, sub: String?, onResult: (Result<String>) -> Unit = {}) =
        api.openHostedServerFolder(id, sub, onResult)

    // ── 插件（PaperMC Hangar）──────────────────────────────────────────────

    /**
     * 列出已装插件。
     *
     * 对应 `commands.rs:434` 的 `list_server_plugins(server_id: String) -> Vec<Value>`，
     * 包装层（[QookixApi.listServerPlugins]）已把 `serverId` 映射好。
     * 每项形如 `{ "fileName": "EssentialsX.jar", "size": 1234567 }`（见 hangar.rs:92）。
     */
    fun loadPlugins(id: String, onResult: (Result<List<InstalledPlugin>>) -> Unit) {
        api.listServerPlugins(id) { r ->
            r.fold(
                onSuccess = { onResult(Result.success(parsePlugins(it))) },
                onFailure = { e ->
                    Log.w(TAG, "读插件列表失败: ${e.message}")
                    onResult(Result.failure(e))
                },
            )
        }
    }

    /** 删除一个插件。`fileName` 必须是 [InstalledPlugin.fileName] 的原值。 */
    fun deletePlugin(id: String, fileName: String, onResult: (Result<String>) -> Unit = {}) =
        api.deleteServerPlugin(id, fileName, onResult)

    /**
     * 启用 / 禁用插件（`xxx.jar` ↔ `xxx.jar.disabled`）。返回改名后的文件名。
     *
     * ⚠️ 失败原因一定要展示：`hangar::toggle_plugin` 在「目标文件已存在」时直接报错
     * （用户升级插件时常会同时留下 `X.jar` 和 `X.jar.disabled`），
     * 静默忽略的话按钮看起来就是「点了没反应」。
     */
    fun togglePlugin(id: String, fileName: String, onResult: (Result<String>) -> Unit = {}) =
        api.toggleServerPlugin(id, fileName, onResult)

    /**
     * 解析插件列表。
     *
     * `size` 在 Rust 侧是 `u64`，`JSONObject.optLong` 直接取即可；
     * 万一后端只给了字符串也兜住（同 [parseProperties] 的思路，
     * 这个仓库已经踩过好几次 i64/string 的坑）。
     */
    fun parsePlugins(arr: JSONArray): List<InstalledPlugin> {
        val out = mutableListOf<InstalledPlugin>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val name = o.optString("fileName").takeIf { it.isNotBlank() } ?: continue
            val size = if (o.opt("size") is Number) o.optLong("size")
                       else o.optString("size").toLongOrNull() ?: 0L
            // ⚠️ `enabled` 必须读后端字段（`hangar.rs::list_plugins` 每条都带）。
            // 以前这里忽略它、让 data class 默认 true，于是 `.jar.disabled` 的插件
            // 在「插件」页显示成「禁用」按钮 —— 点下去反而把它**启用**了，
            // 用户以为在关插件，实际打开了。后端缺字段时退回按文件名判断。
            val enabled = if (o.has("enabled")) {
                o.optBoolean("enabled", true)
            } else {
                !name.endsWith(".disabled")
            }
            out.add(InstalledPlugin(fileName = name, sizeBytes = size, enabled = enabled))
        }
        return out.sortedBy { it.fileName.lowercase() }
    }

    // ── 内存 / 删除 ────────────────────────────────────────────────────────

    /**
     * 改服务器内存（`update_hosted_server`，`servers.rs:186`）。
     *
     * ⚠️ 参数名是 **snake_case**：Rust 读的是 `patch["max_memory_mb"]` /
     * `patch["min_memory_mb"]`（**不是** `maxMemoryMb`）—— 这是**命令内部字段名**，
     * 不走 Tauri 的 camelCase 参数转换（整个 patch 是一个 `serde_json::Value`）。
     * 传错名字不会报错，只会**静默不生效**，所以这里写死 snake_case。
     *
     * 值与 [ServerConfig] 的类型对齐：`u64`（`as_u64()` 读取），
     * 所以用 [Int]/[Long] 而不是 String —— 传 `"2048"` 会被 `as_u64()` 读成 None。
     *
     * 后端会 clamp（max 256–8192 / min 128–8192），以返回值刷新界面。
     */
    fun setMemory(
        id: String,
        maxMb: Int,
        minMb: Int,
        onResult: (Result<JSONObject>) -> Unit,
    ) = api.updateHostedServer(
        JSONObject()
            .put("id", id)
            .put("max_memory_mb", maxMb)
            // 最小内存 > 最大内存是 JVM 直接拒绝启动的经典错误，这里先纠正
            .put("min_memory_mb", minMb.coerceAtMost(maxMb)),
    ) { r -> onResult(r) }

    /** 删除服务器。 */
    fun deleteServer(id: String, onResult: (Result<String>) -> Unit = {}) =
        api.deleteHostedServer(id, onResult)

    // ── 分享给朋友（陶瓦联机）──────────────────────────────────────────────
    //
    // 对应旧 Vue `ServerDetailView.vue:548-609` 的 `toggleShare`。
    //
    // 为什么独立服务端不能直接点「开启房间」：
    //   Terracotta 发现「本机有台 MC 服务器」的方式**不是扫端口，而是被动收组播包**
    //   （官方 scanning.rs：bind 4445 + join_multicast 224.0.2.60，
    //    解析 `[MOTD]…[/AD]<端口>[/AD]`）。那个包只有**游戏客户端开局域网世界**
    //   时才会发，独立服务端不发 —— 所以必须由我们**主动发这个包**把端口报出去
    //   （`/advertise?port=…`），Terracotta 收到后才会建房、生成房间码，
    //   并把该端口加进转发白名单。
    //
    //   ⚠️ 顺序有讲究：**先广播、再 /host**。反了的话这次扫描就白扫了。

    /**
     * 开始分享。
     *
     * 顺序（照抄旧 Vue，每一步都不能少）：
     *   1. 探活隧道（`terracotta_ping`）—— 冷启动时隧道还没起来，
     *      直接发请求只会撞上「连接被拒」这种看不懂的错
     *   2. 确保 VPN 授权（`terracotta_request_vpn` + 轮询
     *      `terracotta_vpn_granted`）—— 没有 TUN 的症状很隐蔽：
     *      **房间码能开出来，但客人永远连不上**（房主侧日志里只有自己）
     *   3. `/advertise?port=<port>&name=<名>` —— 主动广播「本机有这个端口」
     *   4. `/host?player=<名>` —— 让 Terracotta 开房
     *   5. 轮询 `/state` 拿房间码 —— 要等 Terracotta 扫到广播才出现（几秒）
     *
     * 房间码的轮询不在这里做 —— 由 UI 层用协程轮询（[sharePollDelayMs] 间隔），
     * 这样离开页面时能随 composition 一起取消，不会像旧 Vue 那样漏掉 `clearInterval`。
     */
    fun startShare(
        id: String,
        port: Int,
        name: String,
        onProgress: (String) -> Unit = {},
        onResult: (Result<String>) -> Unit,
    ) {
        val label = name.ifBlank { context.getString(R.string.server_default_name) }
        onProgress(context.getString(R.string.stage_preparing_tunnel))

        fun advertise() {
            // ⚠️ 端口/名字都要 URL 编码：名字里带空格或中文时，
            // 不编码会让隧道侧解析 query 出错（旧 Vue 用 encodeURIComponent）
            val path = "/advertise?port=$port&name=" + enc(label)
            tunnelCall(path) { r1 ->
                r1.fold(
                    onSuccess = { body ->
                        // /advertise 也会回 `{"ok":false,...}`，不看就继续 /host，最终白等房间码
                        tunnelError(body)?.let {
                            onResult(Result.failure(IllegalStateException(it)))
                            return@fold
                        }
                        onProgress(context.getString(R.string.stage_opening_room))
                        // /host?player=… 与旧 Vue 一致（QookixApi.terracottaHost 里也编码了）
                        api.terracottaHost(label) { r2 ->
                            r2.fold(
                                onSuccess = { body ->
                                    val err = tunnelError(body, context.getString(R.string.tunnel_refused))
                                    if (err != null) {
                                        onResult(Result.failure(IllegalStateException(err)))
                                    } else {
                                        onProgress(context.getString(R.string.stage_waiting_code))
                                        onResult(Result.success(""))
                                    }
                                },
                                onFailure = { onResult(Result.failure(it)) },
                            )
                        }
                    },
                    onFailure = { onResult(Result.failure(it)) },
                )
            }
        }

        // 1 + 2：探活，然后要 VPN 授权
        api.terracottaTunnelReady { ready ->
            if (!ready) {
                onResult(Result.failure(IllegalStateException(
                    context.getString(R.string.tunnel_not_ready_detail)
                )))
                return@terracottaTunnelReady
            }
            ensureVpnConsent(
                onProgress = onProgress,
                onResult = { granted ->
                    if (!granted) {
                        onResult(Result.failure(IllegalStateException(
                            context.getString(R.string.vpn_not_authorized)
                        )))
                    } else {
                        advertise()
                    }
                },
            )
        }
    }

    /** 停止分享：先 /no-advertise 立刻停广播，再 /waiting 收尾。 */
    fun stopShare(onResult: (Result<String>) -> Unit = {}) {
        tunnelCall("/no-advertise") { r1 ->
            val appError = r1.getOrNull()?.let { tunnelError(it) }
            if (r1.isFailure || appError != null) {
                onResult(Result.failure(r1.exceptionOrNull() ?: IllegalStateException(appError)))
                return@tunnelCall
            }
            tunnelCall("/waiting") { r ->
                val stopError = r.getOrNull()?.let { tunnelError(it) }
                if (r.isFailure || stopError != null) {
                    onResult(Result.failure(r.exceptionOrNull() ?: IllegalStateException(stopError)))
                } else {
                    onResult(r)
                }
            }
        }
    }

    /**
     * 拉一次隧道状态（房间码）。
     *
     * 用 [QookixApi.terracottaTunnelState]，它内部用正则从隧道原始 JSON 里
     * 掏 `"state"` / `"room"` / `"error"` —— 与旧 Vue `pickRoomCode` 等价
     * （旧 Vue 还兼容 `code` / `room_code` / `roomCode`，这里由包装层统一处理）。
     */
    fun pollRoom(onResult: (room: String, error: String) -> Unit) {
        api.terracottaTunnelState { st -> onResult(st.room, st.error) }
    }

    /** 读一次隧道状态：进页面时恢复「分享中」（隧道在别的进程里，离开页面不会停）。 */
    fun tunnelState(onResult: (state: String, room: String, error: String) -> Unit) {
        api.terracottaTunnelState { st -> onResult(st.state, st.room, st.error) }
    }

    /**
     * 确保 VPN 授权。
     *
     * 照抄旧 Vue `ensureVpnConsent`（ServerDetailView.vue:532-546）：
     * 已授权直接返回；否则弹授权框并**最多等 30 秒**让用户去点「允许」。
     *
     * 为什么必须等：Terracotta 的 VpnService 请求只有 30 秒答复窗口，
     * 系统授权对话框要用户点一下，所以必须提前问、不能塞在那个窗口里。
     *
     * 用 [android.os.Handler] 而不是协程：这个函数会被 [startShare] 的
     * 回调链反复调用，回调链本身是主线程 Handler 驱动的，混用两套调度
     * 只会让「谁在主线程」变模糊。间隔 1 秒 × 30 次 = 30 秒，与旧 Vue 一致。
     */
    private fun ensureVpnConsent(
        onProgress: (String) -> Unit,
        onResult: (Boolean) -> Unit,
    ) {
        api.terracottaVpnGranted { r ->
            // ⚠️ Rust 返回 bool，包装层用 call() 收到的是字符串 "true"/"false"
            if (r.getOrNull()?.trim() == "true") {
                onResult(true)
                return@terracottaVpnGranted
            }
            onProgress(context.getString(R.string.vpn_permission_hint))
            api.terracottaRequestVpn { _ ->
                if (!shareAlive) {
                    onResult(false)
                    return@terracottaRequestVpn
                }
                var settled = false
                fun settle(ok: Boolean) {
                    if (settled) return
                    settled = true
                    cancelVpnWait = null
                    onResult(ok)
                }
                // 页面离开时主动结束等待：否则 startShare 永不返回、TunnelSharing 归属残留。
                cancelVpnWait = { settle(false) }
                val token = retryToken
                var waited = 0
                fun tick() {
                    if (!shareAlive || token != retryToken) {
                        settle(false)
                        return
                    }
                    api.terracottaVpnGranted { vr ->
                        if (!shareAlive || token != retryToken) {
                            settle(false)
                            return@terracottaVpnGranted
                        }
                        when {
                            vr.getOrNull()?.trim() == "true" -> settle(true)
                            waited >= 30 -> settle(false)
                            else -> {
                                waited += 1
                                retryHandler.postDelayed({ tick() }, 1000)
                            }
                        }
                    }
                }
                retryHandler.postDelayed({ tick() }, 1000)
            }
        }
    }

    /**
     * 调隧道接口，失败自动重试几次。
     *
     * 照抄旧 Vue `tunnelCall`（ServerDetailView.vue:509-520）：
     * 冷启动时隧道要 `loadLibrary` + 初始化 EasyTier（手机上还跑着服务器 JVM 时更慢），
     * 头几秒必然连不上。直接把这句错弹给用户（"隧道还在启动中"）只能干等，
     * 这里自己重试 **3 次（间隔 [tunnelRetryDelayMs]）**，多数情况点一下就成。
     */
    fun tunnelCall(
        path: String,
        tries: Int = 3,
        onResult: (Result<String>) -> Unit,
    ) {
        val token = retryToken
        fun attempt(remaining: Int) {
            api.terracottaTunnelRequest(path) { r ->
                if (!shareAlive || token != retryToken) return@terracottaTunnelRequest
                if (r.isSuccess || remaining <= 1) {
                    onResult(r)
                    return@terracottaTunnelRequest
                }
                retryHandler.postDelayed({
                    if (shareAlive && token == retryToken) attempt(remaining - 1)
                }, tunnelRetryDelayMs)
            }
        }
        attempt(tries)
    }

    // ── 解析 ──────────────────────────────────────────────────────────────

    /**
     * 一条属性的类型规格（类型 / 候选值 / 最小值 / 最大值）。
     *
     * Kotlin 标准库只有 `Pair`/`Triple`，四项就得自己定义 ——
     * 用 data class 也比嵌套 Pair 可读。
     */
    private data class PropSpec(
        val kind: PropKind,
        val choices: List<String> = emptyList(),
        val min: Int = 0,
        val max: Int = 0,
    )

    /**
     * 解析 server.properties 白名单项。
     *
     * Rust 侧返回 `{ "<field>": <值> }` 的扁平对象（见 `get_hosted_server_properties`），
     * 值是字符串/数字/布尔混合，统一转成字符串展示。
     */
    fun parseProperties(json: JSONObject): List<PropertyUi> {
        val out = mutableListOf<PropertyUi>()
        val keys = json.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = json.opt(k)?.toString() ?: continue
            val spec = specOf(k)
            out.add(
                PropertyUi(
                    key = k,
                    value = v.replace("\"", ""),
                    description = descOf(k),
                    kind = spec.kind,
                    choices = spec.choices,
                    min = spec.min,
                    max = spec.max,
                ),
            )
        }
        // 按字母序，保证每次进页面顺序一致（对象 key 顺序不保证）
        return out.sortedBy { it.key }
    }

    /**
     * 可编辑属性的类型规格 —— **逐条照抄后端 `editable_props()`**。
     *
     * 为什么前端要复刻一份：后端是**整批校验、越界整体拒绝**的
     *（`viewDistance` 只收 3–32、`maxPlayers` 只收 1–100）。
     * 前端按同样范围出控件，用户就点不到非法值，不必"填了才被拒"。
     *
     * 不在白名单里的项一律 `ReadOnly`（只展示）—— 与后端一致：
     * patch 里出现未列出的键会被忽略。
     *
     * 返回 (类型, 候选值, 最小值, 最大值)。
     */
    private fun specOf(key: String): PropSpec = when (key) {
        "onlineMode" -> PropSpec(PropKind.Bool, emptyList(), 0, 0)
        "whiteList" -> PropSpec(PropKind.Bool, emptyList(), 0, 0)
        "pvp" -> PropSpec(PropKind.Bool, emptyList(), 0, 0)
        "viewDistance" -> PropSpec(PropKind.Int, emptyList(), 3, 32)
        "simulationDistance" -> PropSpec(PropKind.Int, emptyList(), 3, 32)
        "maxPlayers" -> PropSpec(PropKind.Int, emptyList(), 1, 100)
        "difficulty" -> PropSpec(
            PropKind.Choice,
            listOf("peaceful", "easy", "normal", "hard"),
            0, 0,
        )
        "gamemode", "gameMode" -> PropSpec(
            PropKind.Choice,
            listOf("survival", "creative", "adventure", "spectator"),
            0, 0,
        )
        else -> PropSpec(PropKind.ReadOnly, emptyList(), 0, 0)
    }

    /**
     * 写回服务器属性（`set_hosted_server_properties`）。
     *
     * 传**单键** patch：后端整批校验后返回**完整的最新属性**，
     * 界面以返回值刷新 —— 这样越界被钳制时，用户能看到真正落盘的值。
     */
    fun setProperty(
        id: String,
        key: String,
        value: Any,
        onResult: (Result<List<PropertyUi>>) -> Unit,
    ) {
        api.setHostedServerProperties(id, JSONObject().put(key, value)) { r ->
            r.fold(
                onSuccess = { onResult(Result.success(parseProperties(it))) },
                onFailure = { e ->
                    Log.w(TAG, "写配置 $key 失败: ${e.message}")
                    onResult(Result.failure(e))
                },
            )
        }
    }

    /** 给常见配置项配中文说明（旧界面也有类似的提示）。 */
    private fun descOf(key: String): String = when (key) {
        "motd" -> context.getString(R.string.prop_motd)
        "difficulty" -> context.getString(R.string.prop_difficulty)
        "gamemode", "gameMode" -> context.getString(R.string.prop_gamemode)
        "maxPlayers", "max_players" -> context.getString(R.string.prop_max_players)
        "pvp" -> context.getString(R.string.prop_pvp)
        "onlineMode", "online_mode" -> context.getString(R.string.prop_online_mode)
        "viewDistance", "view_distance" -> context.getString(R.string.prop_view_distance)
        "simulationDistance", "simulation_distance" -> context.getString(R.string.prop_simulation_distance)
        "spawnProtection", "spawn_protection" -> context.getString(R.string.prop_spawn_protection)
        "whiteList", "white_list" -> context.getString(R.string.prop_white_list)
        "levelSeed", "level_seed" -> context.getString(R.string.prop_level_seed)
        "serverPort", "server_port" -> context.getString(R.string.prop_server_port)
        "levelName", "level_name" -> context.getString(R.string.prop_level_name)
        else -> ""
    }
}
