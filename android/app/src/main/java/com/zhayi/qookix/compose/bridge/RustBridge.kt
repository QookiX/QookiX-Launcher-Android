package com.zhayi.qookix.compose.bridge

import android.app.Activity
import android.util.Log
import android.webkit.WebView
import com.zhayi.qookix.tauri.TauriBridge
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * Compose ↔ Rust 的命令/事件桥（**纯 JNI**）。
 *
 * ## 历史与现状（2026-10-25）
 *
 * 原来这里是「隐藏 WebView + Tauri IPC」的通道：命令要经 `index.html` 里的 JS
 * 送进 Rust，事件要经 wry 的 `emit` 回传。那个网页/渲染进程一挂，整个 App 就
 * 「点了没反应、界面冻住」—— 这是过去几个月最顽固的一类故障 ✗。
 *
 * 现在 WebView 与 tauri 都已从工程里移除：
 *   · 命令 → `TauriBridge.nativeInvoke(cmd, payload)`（JNI 直连 Rust `commands::native_invoke`）
 *   · 事件 → Rust `progress::push` → `TauriBridge.onCoreEvent` → [deliverEvent]
 *
 * 所以本类不再持有任何 WebView 引用，只剩：调用、订阅、就绪探测。
 * 旧的 `findTauriWebView` / `attemptInject` / `IpcProbe` 全部删除
 *（保留 `findTauriWebView` 的空实现，只是为了 `Skin3dHost` 编译通过 ✓）。
 */
/**
 * ⚠️ 构造参数不再存成字段：RustBridge 会被 CoreState（进程级单例）持有，
 * 存 Activity 等于让 Activity 永远无法回收。原来只用 unusedActivityHolder()
 * 假装用到它，实际没有任何调用点读取这个字段。
 */
class RustBridge(@Suppress("UNUSED_PARAMETER") activity: Activity?) {

    /** 是否已确认 JNI 通道可用。 */
    val isReady: Boolean get() = ready

    private var ready = false

    /** 皮肤 3D 帧接收端（3D 预览已随 WebView 一起退场，这里仅保留 API）。 */
    private var skinFrameSink: ((String) -> Unit)? = null

    fun setSkinFrameSink(sink: ((String) -> Unit)?) {
        skinFrameSink = sink
    }

    /**
     * 探测 JNI 通道并回调 [onReady]。
     *
     * `maxAttempts` 保留是为了兼容旧调用点（部分页面按「重试 N 次」写法调用）。
     */
    // ⚠️ 2026-11-09：原来每次 start() 都新起一条 300ms 自轮询链且不保存句柄，
    // 页面重进会叠加多条链、每条都可能回调 onReady；destroy() 也拦不住迟到的回调。
    private var pollHandler: android.os.Handler? = null
    private var pollTask: Runnable? = null

    private fun cancelPoll() {
        pollTask?.let { pollHandler?.removeCallbacks(it) }
        pollHandler = null
        pollTask = null
    }

    fun start(maxAttempts: Int = 60, onReady: () -> Unit) {
        cancelPoll() // 只保留一条链
        if (ready) {
            onReady()
            return
        }
        if (jniPing()) {
            markReady(onReady)
            return
        }
        // Rust 侧初始化可能稍晚（首启装插件等），轮询几次再放弃
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        var tries = 0
        val task = object : Runnable {
            override fun run() {
                if (jniPing()) {
                    cancelPoll()
                    markReady(onReady)
                    return
                }
                if (++tries >= maxAttempts) {
                    Log.w(TAG, "JNI 通道在 $maxAttempts 次尝试后仍不可用")
                    cancelPoll()
                    return
                }
                main.postDelayed(this, 300)
            }
        }
        pollHandler = main
        pollTask = task
        main.postDelayed(task, 300)
    }

    private fun markReady(onReady: () -> Unit) {
        ready = true
        Log.i(TAG, "JNI 直连可用（无需 WebView）→ 桥就绪")
        onReady()
    }

    /** 用一条最轻的命令探测 JNI 通道。 */
    private fun jniPing(): Boolean = try {
        TauriBridge.nativeInvoke("get_pins", "{}").contains("\"ok\":true")
    } catch (t: Throwable) {
        Log.w(TAG, "JNI 探测失败", t)
        false
    }

    /**
     * 调用一条 Rust 命令。
     *
     * **必须在后台线程执行**（真机 ANR 事故 2026-10-25）：部分命令要读磁盘/网络，
     * 而很多调用点原本就在主线程。这里统一丢到工作线程，结果回主线程。
     *
     * 返回值的形状与旧 Tauri 通道一致：裸 JSON（字符串结果带引号），
     * 所以上层调用方一行都不用改 ✓。
     */
    fun invoke(
        cmd: String,
        payload: String = "{}",
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
        onResult: (Result<String>) -> Unit,
    ) {
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        // 只交付一次：JNI 调用无法取消，超时后那个线程迟早还会回来，
        // 不能让同一个回调跑两遍（否则界面会收到「先超时失败、又突然成功」）。
        val answered = java.util.concurrent.atomic.AtomicBoolean(false)
        // 提前返回时把这个超时任务从消息队列摘掉，否则每条快速返回的命令都会在
        // 主线程队列里留一个空转 Runnable（默认最长 120 秒），它闭包捕获着
        // onResult —— 翻页/列表类页面上会堆积成一片没人要的回调对象。
        var timeoutTask: Runnable? = null
        fun deliver(result: Result<String>) {
            if (!answered.compareAndSet(false, true)) return
            timeoutTask?.let { main.removeCallbacks(it) }
            timeoutTask = null
            main.post { onResult(result) }
        }
        // ⚠️ 先把超时任务挂进队列、再起工作线程：反过来的话，命令飞快返回时
        // `deliver` 抢在前面执行，它看到的 timeoutTask 还是 null（摘不掉），
        // 随后才被 postDelayed 的任务白留 120 秒 —— 正是这次要消灭的那条泄漏。
        if (timeoutMs > 0) {
            val task = Runnable {
                if (answered.compareAndSet(false, true)) {
                    Log.w(TAG, "$cmd 超时：${timeoutMs}ms 内没有返回")
                    onResult(
                        Result.failure(
                            ApiError(
                                code = ApiError.CODE_TIMEOUT,
                                message = "命令 $cmd 超过 ${timeoutMs / 1000} 秒未返回",
                                retryable = true,
                            ),
                        ),
                    )
                }
            }
            timeoutTask = task
            main.postDelayed(task, timeoutMs)
        }
        invokePool.execute {
            val result = runCatching {
                val raw = TauriBridge.nativeInvoke(cmd, payload)
                val o = JSONObject(raw)
                if (o.optBoolean("ok")) {
                    o.get("data").toString()
                } else {
                    // 解析成结构化错误（见 ApiError）：老命令没有 code 字段，
                    // 此时退化为 "unknown" + 不可重试，与改造前行为一致。
                    throw ApiError(
                        code = o.optString("code", ApiError.CODE_UNKNOWN),
                        message = o.optString("error", "命令执行失败"),
                        retryable = o.optBoolean("retryable", false),
                    )
                }
            }
            if (result.isFailure) {
                Log.w(TAG, "$cmd 失败：${result.exceptionOrNull()?.message}")
            } else {
                // ⚠️ 2026-10-25 诊断：导入卡在「解压整合包内容 0/1」时，
                // 需要区分「命令根本没进 Rust」与「进了 Rust 但卡住」。
                Log.i(TAG, "← $cmd 返回（${payload.length}B 请求）")
            }
            deliver(result)
        }
    }

    /** 一次事件订阅的句柄。见 [listen] / [unlisten]。 */
    class Subscription internal constructor(
        internal val event: String,
        internal val handler: (String) -> Unit,
    )

    private val ownedSubscriptions =
        java.util.Collections.synchronizedList(mutableListOf<Subscription>())

    /** 订阅 Rust 事件（走 JNI 静态表，见 companion 的 [deliverEvent]）。 */
    fun listen(event: String, onPayload: (String) -> Unit): Subscription {
        globalHandlers
            .getOrPut(event) { java.util.Collections.synchronizedList(mutableListOf()) }
            .add(onPayload)
        return Subscription(event, onPayload).also { ownedSubscriptions.add(it) }
    }

    /**
     * 退订**这一次**订阅。
     *
     * ⚠️ 原来的 `unlisten(event)` 会把该事件的**所有**订阅一次删光：页面退出时
     * 顺手带走 TasksRepo 的 `install://progress` 订阅，下载进度条从此不再更新
     * （2026-10-25 审查发现）。现在只按句柄移除自己那一个。
     */
    fun unlisten(sub: Subscription) {
        ownedSubscriptions.remove(sub)
        val list = globalHandlers[sub.event] ?: return
        list.removeAll { it === sub.handler }
        if (list.isEmpty()) globalHandlers.remove(sub.event)
    }

    /** 兼容旧调用点：做一次最轻的往返，用于诊断。 */
    fun selfTest(onResult: (Result<String>) -> Unit) {
        invoke("get_settings", "{}", onResult = onResult)
    }

    fun destroy() {
        cancelPoll()
        ready = false
        val snapshot = synchronized(ownedSubscriptions) {
            ownedSubscriptions.toList().also { ownedSubscriptions.clear() }
        }
        snapshot.forEach { unlisten(it) }
    }

    companion object {
        private const val TAG = "RustBridge"
        private val workerSeq = java.util.concurrent.atomic.AtomicInteger(1)
        private val invokePool: java.util.concurrent.ExecutorService =
            java.util.concurrent.Executors.newCachedThreadPool { r ->
                Thread(r, "qk-rust-${workerSeq.getAndIncrement()}").apply { isDaemon = true }
            }

        /**
         * 普通命令的超时上限。
         *
         * 为什么要有：JNI 调用是**同步阻塞**的，Rust 一旦死锁或卡在 IO 上，
         * 这个线程永远不回来，界面就永久转圈、连「取消」都没有（导入卡在
         * 「解压整合包内容 0/1」那次就是这样）。
         *
         * 2 分钟：本地读盘/写文件的命令正常都在毫秒级，2 分钟足够宽。
         * **长任务（安装/下载/导入/启动）不走这个上限**，见 `QookixApi.call`
         * 里的长任务判定 —— 它们本来就要几分钟，靠事件报进度。
         */
        const val DEFAULT_TIMEOUT_MS = 120_000L

        /**
         * 事件订阅表（静态）：Rust 经 JNI 调 `TauriBridge.onCoreEvent`，
         * 那条路没有 Kotlin 实例上下文，所以订阅必须落在全局表里。
         */
        private val globalHandlers =
            ConcurrentHashMap<String, MutableList<(String) -> Unit>>()

        /**
         * 兼容旧调用点（`Skin3dHost` 在**类名**上调用）：WebView 已经不存在，
         * 永远返回 null —— 3D 皮肤预览据此降级为 2D 提示 ✓。
         */
        @JvmStatic
        @Suppress("UNUSED_PARAMETER")
        fun findTauriWebView(activity: Activity): WebView? = null

        /** Rust 经 JNI 推事件进来 → 切主线程分发给所有订阅者。 */
        @JvmStatic
        fun deliverEvent(event: String, payload: String) {
            val list = globalHandlers[event]?.toList() ?: return
            val main = android.os.Handler(android.os.Looper.getMainLooper())
            for (handler in list) {
                main.post { runCatching { handler(payload) } }
            }
        }
    }
}
