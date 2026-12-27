package com.zhayi.qookix.compose

import org.json.JSONObject

import com.zhayi.qookix.nativebridge.PojavShim
import net.kdt.pojavlaunch.prefs.LauncherPreferences
import android.os.Bundle
import android.util.Log
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.Modifier
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.zhayi.qookix.HostCapabilities
import com.zhayi.qookix.PendingLaunch
import com.zhayi.qookix.R
import com.zhayi.qookix.ServerDocsProvider
import com.zhayi.qookix.compose.motion.NavTransitionKind
import com.zhayi.qookix.compose.motion.QkMotionPolicy
import com.zhayi.qookix.compose.motion.classifyNavTransition
// ⚠️ 阶段 4（2026-10-25）：**不再继承 TauriActivity**。
//
// TauriActivity 的意义只有一个：创建一个隐藏 WebView 当 IPC 通道。
// 现在 154 条命令 + 全部事件都走 JNI 直连（`TauriBridge.nativeInvoke` /
// `onCoreEvent`），WebView 已无任何业务用途 ✗ —— 留着它反而带来
// 「渲染进程被杀 → 界面冻住 / 点不动」那一整类问题。
//
// 换成普通的 ComponentActivity：Compose 自己就是全部 UI，
// 不创建 WebView，也就没有"网页没加载好"这个失败模式。
import androidx.activity.ComponentActivity
import com.zhayi.qookix.GameActivity
import com.zhayi.qookix.compose.bridge.*
import com.zhayi.qookix.compose.pages.ContentSelection
import com.zhayi.qookix.compose.pages.FirstRunSetupHost
import com.zhayi.qookix.compose.pages.FirstRunUiState
import com.zhayi.qookix.compose.shell.LauncherShell
import com.zhayi.qookix.compose.shell.NavDestination
import com.zhayi.qookix.compose.theme.QookiXTheme
import com.zhayi.qookix.tauri.TauriBridge
import android.content.Intent
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.kdt.pojavlaunch.CustomControlsActivity
import net.kdt.pojavlaunch.Tools
import net.kdt.pojavlaunch.customcontrols.LayoutConverter

/**
 * 启动器主入口（LAUNCHER）。
 */
class ComposeMainActivity : ComponentActivity() {


    companion object {
        private const val TAG = "ComposeMain"
    }

    /**
     * 把未捕获异常写到 `files/crash-last.txt`。
     *
     * ## 为什么需要
     *
     * 用户报「点设置闪退 / 点启动游戏几秒后闪退」，但他们没有 adb，
     * logcat 一重启就没了 —— 结果只能靠猜（2026-10-27 就卡在这一步）。
     * 落盘之后可以走现成的「导出日志」把文件带出来。
     *
     * ## 边界
     *
     * 只做**旁路记录**：记完仍然交给原来的处理器，系统的崩溃表现（弹窗/重启）
     * 完全不变。任何写入失败都吞掉（崩溃处理器里再崩就彻底没日志了）。
     */
    private fun installCrashHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                java.io.File(filesDir, "crash-last.txt").writeText(
                    buildString {
                        appendLine("time=${System.currentTimeMillis()}")
                        appendLine("thread=${thread.name}")
                        appendLine(Log.getStackTraceString(error))
                    },
                )
            }
            // 交回系统：不吞异常，否则表现会从「闪退」变成「无响应」
            if (previous != null) {
                previous.uncaughtException(thread, error)
            } else {
                android.os.Process.killProcess(android.os.Process.myPid())
            }
        }
    }

    /**
     * 游戏退出后自动重启进程。
     *
     * ## 为什么必须有（2026-10-23 真机事故）
     *
     * 同一个应用进程里**只能启动一次游戏** ✗：
     *  - `JNI_CreateJavaVM` 一个进程只能成功一次；
     *  - 更直接的是原生库：第二次启动时 LWJGL 会报
     *    `UnsatisfiedLinkError: Native Library …/natives/liblwjgl.so
     *     already loaded in another classloader`
     *    （新 JVM 的 classloader 想再 dlopen 同一个 .so，被系统拒绝 ✓）。
     *
     * 表现就是：**第一次能进游戏 ✓，退出后再点启动 → 渲染线程初始化即崩 ✗**。
     * 所以游戏一退出就重启进程（先拉起同一个 Activity，再 exit）✓。
     */
    private var exitWatcher: com.zhayi.qookix.compose.bridge.RustBridge? = null

    private fun watchGameExitAndRestart() {
        // ⚠️ 只在第一次挂：Activity 重建（旋转屏幕、从后台被恢复）会再走 onCreate，
        // 而这里每次都 new 一个 RustBridge 并 listen —— 旧订阅既不注销也会一起响应
        // `launch://exit`，同一局游戏退出会被触发多次 restartForNextLaunch。
        if (exitWatcher != null) return
        runCatching {
            val b = com.zhayi.qookix.compose.bridge.RustBridge(this)
            exitWatcher = b // 持有引用，避免被回收导致订阅丢失
            b.listen("launch://exit") { payload ->
                // 正常退出才自动重启进程；异常退出必须把现场留给 GameActivity 的崩溃弹窗
                // （用户点“知道了”后由弹窗触发重启），否则弹窗 100–800ms 就被进程退出带走。
                val code = runCatching { JSONObject(payload).optInt("code", 0) }.getOrDefault(0)
                if (code == 0) {
                    restartForNextLaunch()
                } else {
                    Log.w(TAG, "游戏异常退出（code=$code），保留崩溃弹窗，不自动重启进程")
                }
            }
        }
    }

    private fun restartForNextLaunch() {
        // 细节与「为什么不能在本进程里 startActivity」都在守护服务那侧，见
        // GameGuardService.restartLauncherProcess 的注释。
        com.zhayi.qookix.services.GameGuardService.restartLauncherProcess(this)
    }

    private var composeOverlayAttached = false
    private var composeView: android.view.View? = null
    private val caps by lazy { HostCapabilities(this) }

    /**
     * Rust 侧通过 `android_bridge` 反射调用（单参数 JSON，返回 "ok" / "busy" / "error:…"）。
     *
     * 为什么走 Activity 方法：Rust 拿不到 Context，但 `android_bridge` 一直握着本 Activity
     * （`call_activity_str`），这是既有通道，不用新造一套。
     */
    fun startJvmInstallService(json: String): String {
        return try {
            val o = org.json.JSONObject(json)
            val args = o.optJSONArray("jvmArgs")
            val gargs = o.optJSONArray("gameArgs")
            fun list(a: org.json.JSONArray?): List<String> =
                if (a == null) emptyList() else (0 until a.length()).map { a.optString(it) }
            val ok = com.zhayi.qookix.install.JvmInstallService.start(
                context = this,
                jreHome = o.optString("jre"),
                classpath = o.optString("classpath"),
                mainClass = o.optString("mainClass"),
                jvmArgs = list(args),
                gameArgs = list(gargs),
                workDir = o.optString("workDir"),
                port = o.optInt("port", 0),
            )
            if (ok) "ok" else "busy"
        } catch (t: Throwable) {
            Log.w(TAG, "启动 JVM 安装服务失败", t)
            "error:${t.message}"
        }
    }

    /**
     * Rust 侧事件经 **JNI 直连**进来（阶段 2，2026-10-24）。
     *
     * `progress::push()` 优先调这里（`android_bridge::push_event_to_kotlin`，
     * 方法名/签名必须与那侧一致）；JNI 不可用才回落到 Tauri 的 WebView 通道。
     * 事件进 `RustBridge` 的静态订阅表，再由它切主线程分发。
     */
    fun onCoreEvent(event: String, payload: String) {
        com.zhayi.qookix.compose.pages.BrowseLoadingStatus.onEvent(event, payload); com.zhayi.qookix.compose.bridge.RustBridge.deliverEvent(event, payload)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // 局域网同步 deep link：qookix://lan/pair?host=…&port=…&token=…
        // singleTask 下已在运行时扫码走这里（不重建 Activity）
        intent.data?.let { uri ->
            if (!com.zhayi.qookix.compose.lansync.LanSyncDeepLink.handle(uri)) {
                com.zhayi.qookix.compose.shimu.ShimuDeepLink.handle(uri)
            }
        }
        InstanceShortcutHelper.handleIntent(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // 最先挂上：之后任何未捕获异常都会落盘，用户能通过「导出日志」带出来。
        installCrashHandler()
        super.onCreate(savedInstanceState)
        // 系统关掉动画缩放时，所有语义 spec 走 snap()、无限动画改静态
        com.zhayi.qookix.compose.motion.QkMotionPolicy.syncFrom(this)
        TauriBridge.attach(this)

        // 冷启动由 deep link 唤起时，intent.data 就是 qookix://lan/pair?…
        intent?.data?.let { uri ->
            if (!com.zhayi.qookix.compose.lansync.LanSyncDeepLink.handle(uri)) {
                com.zhayi.qookix.compose.shimu.ShimuDeepLink.handle(uri)
            }
        }
        InstanceShortcutHelper.handleIntent(intent)

        // 游戏退出后重启进程（否则第二次启动必崩，见 watchGameExitAndRestart 的注释）
        watchGameExitAndRestart()

        // ⚠️ 2026-10-23（真机反馈「崩过一次后再点启动游戏没反应」）：
        // `game_running.marker` 是「游戏正在运行」的标记，正常退出时由
        // GameGuardService 清掉。但游戏是**同进程 JNI** 启动的 —— JVM 崩溃时
        // 收尾代码根本没机会跑，标记就留在盘上，于是启动器一直以为游戏还在跑，
        // 「启动游戏」被静默拦掉（用户看到的就是"点了没反应"）。
        //
        // 不变量：本进程是**新建的** ⇒ 不可能有游戏在跑（JVM 就在本进程里）。
        // 所以冷启动时无条件清掉它；真有残留的运行中状态，Rust 侧的
        // `get_game_status().is_running`（内存态）才是判据。
        runCatching {
            val marker = com.zhayi.qookix.services.GameGuardService.markerFile(this)
            if (marker.exists() && marker.delete()) {
                Log.i(TAG, "清理上次异常退出残留的游戏运行标记")
            }
        }.onFailure { Log.w(TAG, "清理运行标记失败", it) }

        // ⚠️⚠️ 必须在这里初始化 Pojav 的平台上下文（2026-10-16 修，游戏启动崩溃的根因）。
        //
        // ── 崩溃现象 ───────────────────────────────────────────────────
        // 点「启动游戏」→ GL 初始化阶段 SIGSEGV，tombstone：
        //     #07 libandroid.so (AHardwareBuffer_getNativeHandle+24)
        //     #08 libpojavexec.so
        //     fault addr 0x28（NULL + 偏移）
        //
        // ── 因果链（每一步都用真机日志证实过）───────────────────────────
        //   ① 桌面入口从 `MainActivity` 改成了本类（2026-10-13）
        //   ② 但 `PojavShim.init(this)` **只在 MainActivity 里调用**，没跟着搬
        //   ③ → `PojavShim.appContext == null`
        //   ④ → `nativeLibDir()` 返回 null → 找不到 `libpojavexec.so`
        //   ⑤ → `ensurePojavLoaded()` 报
        //        「libpojavexec 缺失：natives 未抽取成功，游戏无法启动」
        //   ⑥ → `setupBridgeWindow()` **静默 return**
        //        （它开头是 `if (!ensurePojavLoaded()) return`）
        //   ⑦ → 原生侧 `pojav_environ->pojavWindow` 保持 **NULL**
        //   ⑧ → `egl_bridge.c:218` 的 `ANativeWindow_setBuffersGeometry(NULL, …)`
        //        在 `pojavInit()` 里**没有任何空指针保护** → 解引用 → SIGSEGV
        //
        // 这是 Vue→Compose 迁移时漏掉的一步：入口 Activity 换了，
        // 但它承担的**平台初始化职责**没有一起搬过来。
        //
        // 注：`TauriBridge.attach` 管的是 Rust 回调，`PojavShim.init` 管的是
        // Pojav 输入桥（`CallbackBridge` 的剪贴板 / native 库目录），两者都要有。
        PojavShim.init(this)
        // ⚠️⚠️ 启动时必须应用已保存的「界面方向」（2026-10-17 修，真机实测）。
        //
        // 缺陷：`setOrientation` 只有定义、**启动路径里从来没调用过** ——
        // 只有用户在设置里点一下才生效，重启后又回到清单文件里的横屏锁定。
        // 实测：settings.json 写的是 `"orientation":"system"`（跟随系统），
        // 但 dumpsys 显示 `requestedOrientation=SCREEN_ORIENTATION_SENSOR_LANDSCAPE`，
        // 用户切竖屏后重启又变横屏，看起来像"设置没保存"。
        //
        // MainActivity 里有 `applyStoredOrientation()`（onCreate 调用），
        // 但实际运行的是 ComposeMainActivity，它没搬这个调用。
        applyStoredOrientation()
        // ⚠️⚠️ 加载 Pojav 偏好到 LauncherPreferences 静态字段（2026-10-25 修）。
        //
        // 读端（HostCapabilities.readPojavPrefs → get_pojav_prefs，以及 launch.rs
        // 启动时选渲染器）读的全是 `LauncherPreferences` 的**静态字段**，而原来
        // 只有 GameActivity / CustomControlsActivity 的 onCreate 会从
        // SharedPreferences 加载它们 —— 启动器进程里永远是默认值。后果：
        //   · 设置页「当前渲染器」永远显示 GL4ES（默认值），改了重启又变回去；
        //   · launch.rs 读到的渲染器也永远是默认 —— 全局渲染器设置从未生效过。
        // 这里与 GameActivity.onCreate:367 对齐：指向同一份偏好文件并加载。
        LauncherPreferences.DEFAULT_PREF =
            getSharedPreferences("launcher_preferences", MODE_PRIVATE)
        LauncherPreferences.loadPreferences(this)
        com.zhayi.qookix.ControlLayoutSeed.ensure(this)
        // ── 以下三项在 MainActivity 里就有，迁移时漏了（2026-10-17 系统核对补回）──
        //
        // 1) 通知权限：Android 13+ 不申请就没有通知栏权限 →
        //    「游戏正在运行」的常驻通知、下载进度、服务器状态全都看不到。
        requestNotificationPermission()
        // 2) 清理上次残留的游戏任务：异常退出后系统可能留下一个空的 GameActivity 任务，
        //    下一次启动会先显示空白页（用户以为卡死了）。
        removeStaleGameTask()
        // 3) 预热陶瓦联机隧道服务：提前把 Service 拉起来，
        //    用户点「开启联机」时不用再等冷启动（否则要等好几秒才出房间码）。
        runCatching { ensureTunnelService() }
        PendingLaunch.consume(this)?.let { (instanceId, accountUuid) ->
            Log.i(TAG, "消费待启动记录: $instanceId")
            startGameActivity(instanceId, accountUuid)
        }
        // ⚠️ 2026-10-18 加：整个 App 隐藏状态栏（沉浸式）。
        //
        // 起因：用户反馈「内容中心点开筛选后，系统状态栏会弹出来，
        // 导致它下面所有元素都动一下」。
        //
        // 根因是 `ModalBottomSheet` 在独立 Dialog 窗口里，该窗口默认请求
        // 系统栏 inset —— 于是状态栏被顶出来、内容区高度重算、布局跳动。
        // 当前 Material3 版本的 ModalBottomSheet 没有 `windowInsets` 参数可关。
        //
        // 用户选了「整个 App 都不要状态栏」的方案：状态栏本来就不显示，
        // 弹窗时自然不会「弹出来」，跳动问题从根上消失。
        //
        // 注意：`BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE` 让用户从顶部边缘
        // 下滑时仍能临时看到状态栏（看时间/电量），松手自动隐藏 ——
        // 完全不给看会很别扭。
        enableImmersiveMode()
        window?.decorView?.post { attachComposeOverlay(0) }
        Log.i(TAG, "onCreate 完成")
    }

    override fun onResume() {
        super.onResume()
        QkMotionPolicy.refresh(this)
    }

    /**
     * 隐藏状态栏（沉浸式）。
     *
     * 保留 `BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE`：用户从屏幕顶部边缘
     * 下滑时状态栏会临时浮出来（看时间/电量/通知），几秒后自动隐藏。
     * 完全屏蔽掉会很别扭 —— 用户连现在几点都看不到。
     *
     * 导航栏（底部手势条）**不隐藏**：那是系统手势区，藏了会影响返回手势。
     */
    private fun enableImmersiveMode() {
        runCatching {
            val w = window ?: return
            androidx.core.view.WindowCompat.setDecorFitsSystemWindows(w, false)
            val controller = androidx.core.view.WindowInsetsControllerCompat(
                w,
                w.decorView,
            )
            controller.systemBarsBehavior =
                androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            // 只藏状态栏（顶部），导航栏保留
            controller.hide(androidx.core.view.WindowInsetsCompat.Type.statusBars())
            Log.i(TAG, "沉浸式：状态栏已隐藏")
        }.onFailure { Log.w(TAG, "设置沉浸式失败", it) }
    }

    /**
     * ⚠️ 关键：让 Rust 创建的 WebView **不可见但仍可用**。
     *
     * Tauri/wry 启动时会创建一个 WebView，它承载**全部 IPC**：
     * Rust 的每个 `invoke` 都是通过往这个 WebView 注入脚本、
     * 再读回调实现的。而它是**加在 content view 之上**的 ——
     * 不管它，Compose 界面就被完全盖住（实机验证 2026-10-14：
     * dump 里 2 个 WebView 节点，屏幕全是旧 Vue 界面）。
     *
     * ⚠️⚠️ 但**绝不能用 `visibility = GONE`** ——
     * GONE 的 View 不参与渲染，WebView **不会执行 JavaScript**，
     * 于是注入脚本跑不了、桥永远不就绪：所有命令都报「桥尚未就绪」。
     *（实测踩到：皮肤页「获取皮肤」失败、实例列表拉不到。）
     *
     * 正解：**alpha = 0f**。它仍然参与渲染（JS 照常跑），
     * 只是完全透明看不见 —— Compose 在它上层，用户只看得到 Compose。
     */
    // ⚠️ 阶段 4（2026-10-25）：`onWebViewCreate` 已删除。
    // 不再创建 WebView，所以"把 WebView 设透明 + 装渲染进程看门狗"这套
    // 兜底逻辑一起退场 —— 没有网页，就没有"网页挂了界面冻住"这件事。

    private fun attachComposeOverlay(attempt: Int) {
        if (composeOverlayAttached) return
        runOnUiThread {
            try {
                // ⚠️ 必须把 ComposeView 加到 **wry 放 WebView 的那个容器**里。
                //
                // 踩过的两个坑（实机验证 2026-10-14）：
                //   1. `setContent()` —— wry 稍后自己 setContentView，把 Compose 顶掉；
                //   2. `addContentView()` —— 加的是 Activity 的 content view，
                //      同样被覆盖（视图树里根本找不到 ComposeView）。
                //
                // 正解：遍历 decorView 找到装了 RustWebView 的容器，
                // 直接把 ComposeView addView 进去 —— 与 WebView 同层，
                // 我们后加所以必然在上层。
                // 阶段 4（2026-10-25）：工程里已经没有 wry 容器了 —— 直接 setContentView。
                //
                // 旧写法会先「找容器 → 找不到就每 100ms 重试，最多 10 次」✗，
                // 现在那条路径永远走空，白白让冷启动慢 1 秒 ✗（用户体验上是
                // 「点了图标要愣一下才出界面」）。这里直接走纯原生分支 ✓。
                val host: ViewGroup? = null
                val cv = androidx.compose.ui.platform.ComposeView(this).apply {
                    // 「界面冻住」自愈：WebView 渲染进程死亡/无响应时重建界面（不用强杀）。
        //
        // ⚠️ 钩在 `onWebViewCreate` 上（见下面那个 override），**不要**靠
        // `findTauriWebView` 遍历视图树 —— 实测它在 3/8/15 秒都返回 null
        // （Tauri 的 WebView 不在这个 Activity 的视图树里），于是回调永远装不上。
        // 把持久化的界面偏好读进内存镜像（UiPrefs），供 Compose 即时响应。
        UiPrefs.cutoutInset = cutoutInsetPref(); UiPrefs.ambientGlow = loadAmbientGlowPref(this@ComposeMainActivity); UiPrefs.cardFrosted = loadCardFrostedPref(this@ComposeMainActivity); UiPrefs.cardFrostedStrength = loadCardFrostedStrengthPref(this@ComposeMainActivity); UiPrefs.backgroundBrightness = loadBackgroundBrightnessPref(this@ComposeMainActivity)

        setContent {
                        QookiXTheme {
                            // ⚠️ 必须 remember：RustBridge 内部有 `ready` 状态，
                            // 而 `start()` 只在首次 LaunchedEffect 里跑一次。
                            // 不 remember 的话每次重组都新建实例 —— ready 永远是 false，
                            // 所有命令都报「桥尚未就绪」（实测踩到：皮肤页获取失败、
                            // 实例列表拉不到，但日志里明明写着「注入结果: ok」）。
                            val bridge = androidx.compose.runtime.remember {
                                RustBridge(this@ComposeMainActivity)
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    // 隐藏状态栏后内容会顶到屏幕最上沿，
                                    // 加这层内边距让标题栏不被刘海/挖孔挡住；
                                    // 状态栏临时浮出时也不会压住标题。
                                    .statusBarsPadding(),
                            ) {
                                // 冷启动自动检查更新（受「设置 → 关于」的开关控制，
                                // 24 小时最多一次；没有新版本时完全不打扰）。
                                AutoUpdateCheck(bridge = bridge, activity = this@ComposeMainActivity)
                                LauncherRoot(
                                    bridge = bridge,
                                    activity = this@ComposeMainActivity,
                                )
                                com.zhayi.qookix.compose.ui.ActivityPromptHost(
                                    prompt = activePrompt.value,
                                    onDismiss = { activePrompt.value = null },
                                )
                            }
                        }
                    }
                }
                composeView = cv
                if (host != null) {
                    host.addView(
                        cv,
                        ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        ),
                    )
                    android.util.Log.i(
                        TAG,
                        "Compose 已挂到 wry 容器（${host.javaClass.simpleName}，第 $attempt 次）",
                    )
                    // 记下容器与 WebView，供「3D 预览提层」用（见 setSkinPreviewVisible）
                    overlayHost = host
                    tauriWebView = findWebViewIn(host)
                } else {
                    // 阶段 4：纯原生模式 —— 没有 WebView，Compose 就是唯一 UI
                    setContentView(cv)
                    android.util.Log.i(TAG, "Compose 已 setContentView（纯原生模式，无 WebView）")
                    overlayHost = null
                    tauriWebView = null
                }
                composeOverlayAttached = true
            } catch (e: Exception) {
                android.util.Log.w(TAG, "attachComposeOverlay 失败（attempt=$attempt）", e)
                if (attempt < 20) {
                    window?.decorView?.postDelayed({ attachComposeOverlay(attempt + 1) }, 100)
                }
            }
        }
    }

    // ── 「3D 预览直接渲染」模式的提层控制 ──────────────────────────────
    //
    // ── 背景：为什么需要它 ────────────────────────────────────────────
    // 皮肤页的 3D 预览原本走"离屏渲染 → readPixels → PNG → base64 →
    // 过 binder → Kotlin 解码"这条搬运链，实测只有 22–25fps，
    // 瓶颈 100% 在搬运，不在渲染。
    //
    // 而实测那个 WebView 的 rAF 循环**本来就能跑 90fps**
    //（`WebView 渲染能力: rAF 136 帧 / 1506ms = 90.3fps visibility=visible`）——
    // `alpha = 0f` 并不会让 Chromium 节流。也就是说：
    // **只要让它显示出来，就能拿到 ~60fps 以上，且不用再搬一个像素。**
    //
    // ── 做法 ────────────────────────────────────────────────────────
    // ComposeView 与 WebView 原本是同一个容器里的兄弟节点，ComposeView
    // 后加、所以在上面 —— 这就是 WebView 看不见的原因。
    //
    // 这里把 WebView **removeView 再 addView 回同一容器**，
    // 于是它排到了 ComposeView 之后（= 在上面）。
    // 平时用 1×1 + alpha=0 保持隐形（IPC 照常），
    // 只有皮肤页选了"直接渲染"时才展开到预览区大小、alpha=1。
    //
    // ⚠️ 风险：这个 WebView 承载全部 153 个 Rust 命令的 IPC。
    // wry 的 IPC 是**按 webview id 查表**（binding.rs），
    // 挪动视图树理论上不影响 id，但这是推测 —— 所以我同时保留了
    // "离屏回传"那条路作为默认，用户/我可以随时切回去。
    private var overlayHost: ViewGroup? = null
    private var tauriWebView: android.webkit.WebView? = null
    private var webViewRaisedForPreview = false

    /**
     * 皮肤 3D 预览框在宿主（overlayHost）里的矩形：x / y / w / h。
     *
     * null = 没有提层（webview 模式没开），触摸全部走正常流程。
     */
    private var skinPreviewRect: IntArray? = null

    /**
     * 当前这条手势该给谁：true = 给 WebView（预览框内），false = 给 Compose。
     *
     * ⚠️ 必须按 **DOWN** 决定整条手势的归属 ——
     * 如果按每一帧的落点判断，手指从预览框里划出去的那一刻
     * 手势就换了目标（WebView 收到一半、Compose 收到一半），
     * 两边都会表现为「卡住 / 乱动」。
     */
    private var gestureToWebView = false

    /**
     * 提层期间把「预览框以外」的触摸还回 Compose。
     *
     * ⚠️ 为什么需要（2026-10-22 真机复现）：
     * 修「WebView 突破图层」时把 WebView 改成**铺满整个宿主**，
     * 由 JS 把 canvas 定位到预览框位置 —— 这样画面不会盖住别的控件。
     *
     * 但代价是：铺满的 WebView 会**吃掉全屏的触摸** ——
     * 页面滚不动、侧边导航栏点不动（实测：滑动落在模型上，页面纹丝不动）。
     *
     * Android 没有「View 只接收某块区域的触摸」这种能力
     * （`touchDelegate` 只能扩大、不能缩小命中区）。
     * 所以只能在这里拦：触摸点不在预览框矩形里 → 不让 WebView 收到，
     * 交回 ComposeView 正常处理。
     */
    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        val rect = skinPreviewRect
        val wv = tauriWebView
        if (rect != null && wv != null && wv.visibility == android.view.View.VISIBLE) {
            val host = overlayHost
            val px = ev.x
            val py = ev.y
            if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
                // 按下时决定这条手势的归属
                gestureToWebView = px >= rect[0] && px <= rect[0] + rect[2] &&
                    py >= rect[1] && py <= rect[1] + rect[3]
            }
            if (!gestureToWebView) {
                // 框外的触摸：**绝不能**让 WebView 拿到（它是兄弟里最后添加的，
                // super.dispatchTouchEvent 会优先分发给它）。
                // 所以直接把事件转交给 ComposeView 处理，并**拦截掉**，
                // 不再 fall through 给 super。
                val cv = composeView
                if (cv != null && host != null) {
                    val loc = IntArray(2)
                    cv.getLocationInWindow(loc)
                    val off = IntArray(2)
                    host.getLocationInWindow(off)
                    val moved = android.view.MotionEvent.obtain(ev)
                    moved.setLocation(px - (loc[0] - off[0]), py - (loc[1] - off[1]))
                    cv.dispatchTouchEvent(moved)
                    moved.recycle()
                }
                return true
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    /**
     * 让 wry 的 WebView 在 ComposeView **之上**显示（或收回隐形）。
     *
     * @param visible true = 提到最上层并展开；false = 还原成 1×1 alpha=0
     * @param x/y/w/h 预览区在容器里的位置与大小（仅 visible=true 时用）
     * @return 是否操作成功（失败时调用方应退回离屏模式）
     */
    fun setSkinPreviewVisible(visible: Boolean, x: Int, y: Int, w: Int, h: Int): Boolean {
        val host = overlayHost ?: return false
        val wv = tauriWebView ?: return false
        return try {
            runOnUiThread {
                if (visible) {
                    // ⚠️⚠️ 2026-10-22 重做（真机复现：「WebView 突破图层」）。
                    //
                    // ── 原做法（错在哪）──────────────────────────────────
                    // 原来把 WebView **缩成预览框大小**、再挪到预览框的位置。
                    // 问题：WebView 与 ComposeView 是**同一个父容器里的兄弟**，
                    // 我们后 addView → 它永远画在 Compose **之上**。
                    // 于是页面滚动、预览框露出一部分时，WebView 就把
                    // 标题栏「皮肤」压住了 —— 这正是用户报的「突破图层」。
                    //
                    // Android 只按**父容器**裁剪子 View，不按 Compose 的层级裁剪，
                    // 所以「把 WebView 挪到框的位置」这件事本身就不可能不越界。
                    //
                    // ── 新做法（正确）────────────────────────────────────
                    // WebView **铺满整个 host**、位置恒为 (0,0)，
                    // 由 JS 把 canvas 定位到预览框在 WebView 内的偏移。
                    //
                    // 这样：
                    //   1. WebView 永远是全屏的，不存在「挪到某个位置」→ 不会跑偏；
                    //   2. canvas 只有预览框那么大，其余透明 → 不会盖住标题栏；
                    //   3. 预览框滚出屏幕 → canvas 移出 WebView 边界，
                    //      WebView 自己的裁剪就把画面切掉 → 自然消失。
                    //
                    // 坐标换算：Compose 给的是 window 坐标，WebView 内是
                    // host 坐标 —— 减掉 host 在 window 里的偏移。
                    val off = IntArray(2)
                    host.getLocationInWindow(off)
                    val localX = x - off[0]
                    val localY = y - off[1]
                    val hostW = host.width
                    val hostH = host.height

                    // 铺满 host（尺寸变了才重挂，避免频繁 remove/add 引起闪烁）
                    val needRemount = !webViewRaisedForPreview ||
                        wv.width != hostW || wv.height != hostH
                    if (needRemount) {
                        (wv.parent as? ViewGroup)?.removeView(wv)
                        host.addView(
                            wv,
                            ViewGroup.LayoutParams(
                                if (hostW > 0) hostW else ViewGroup.LayoutParams.MATCH_PARENT,
                                if (hostH > 0) hostH else ViewGroup.LayoutParams.MATCH_PARENT,
                            ),
                        )
                    }
                    wv.x = 0f
                    wv.y = 0f
                    if (wv.alpha != 1f) {
                        wv.alpha = 1f
                        wv.setBackgroundColor(android.graphics.Color.TRANSPARENT)
                    }
                    val first = !webViewRaisedForPreview
                    webViewRaisedForPreview = true
                    if (first || needRemount) {
                        // 通知页面：canvas 移到屏内 + 启动自驱动渲染循环。
                        // 尺寸用**物理像素**传，JS 侧按 devicePixelRatio 换算成 CSS。
                        wv.evaluateJavascript(
                            "window.QkSkin3D && window.QkSkin3D.setDirectDisplay(true, $w, $h, $localX, $localY)"
                        ) { r ->
                            android.util.Log.i(TAG, "3D 预览：setDirectDisplay -> $r")
                        }
                    } else {
                        // 只挪 canvas 的位置（尺寸没变）—— 滚动时每帧都要发。
                        wv.evaluateJavascript(
                            "window.QkSkin3D && window.QkSkin3D.setDirectDisplay(true, $w, $h, $localX, $localY)"
                        ) { r ->
                            android.util.Log.i(TAG, "3D 预览：setDirectDisplay(移动) -> $r")
                        }
                    }
                    android.util.Log.i(
                        TAG,
                        "3D 预览：canvas ${w}x$h @($localX,$localY)（宿主 ${hostW}x$hostH）"
                    )
                    // 记住预览框在宿主里的矩形 —— dispatchTouchEvent 用它
                    // 判断「这次触摸该不该给 WebView」。
                    skinPreviewRect = intArrayOf(localX, localY, w, h)
                } else if (webViewRaisedForPreview) {
                    webViewRaisedForPreview = false
                    // 先让页面停掉渲染循环、把 canvas 挪回屏幕外，
                    // 再收回 WebView —— 否则它会继续以 60fps 白跑（耗电）。
                    wv.evaluateJavascript(
                        "window.QkSkin3D && window.QkSkin3D.setDirectDisplay(false, 0, 0)"
                    ) { }
                    wv.alpha = 0f
                    wv.x = 0f
                    wv.y = 0f
                    skinPreviewRect = null
                    wv.layoutParams = ViewGroup.LayoutParams(1, 1)
                    (wv.parent as? ViewGroup)?.removeView(wv)
                    host.addView(wv, ViewGroup.LayoutParams(1, 1))
                    android.util.Log.i(TAG, "3D 预览：WebView 已收回隐形")
                }
            }
            true
        } catch (e: Exception) {
            android.util.Log.w(TAG, "setSkinPreviewVisible 失败", e)
            false
        }
    }

    /** 在容器里找第一个 WebView。 */
    /** 3D 预览渲染方式在 SharedPreferences 里的键。 */
    private val KEY_PREVIEW_MODE = "preview_render_mode"
    /** 内容中心紧凑模式（布尔）。 */
    private val KEY_BROWSE_COMPACT = "browse_compact"

    // ── 自动检查更新（2026-10-29 补）──────────────────────────────────────
    //
    // ⚠️ 用户反馈：「只有手动点才有检查，即使开了自动检查」—— 属实。
    //
    // 原来 `autoCheck` 只是「关于」页里一个 Composable 的 state：
    //   · 点开关改的是内存里的 state；
    //   · 不持久化（重启回默认 true，但也没人读）；
    //   · 没有任何地方拿它去触发 checkForUpdate —— 那个命令只在用户
    //     手动点「检查更新」时才发。
    //
    // 也就是说那是**一个完全没有接线的开关**。现在补上：
    //   · 开关存进 SharedPreferences；
    //   · 冷启动时读它，为 true 就发一次 checkForUpdate；
    //   · 24 小时节流（存最后检查时间），避免每次启动都打 GitHub API
    //     （未登录的 API 限流是 60 次/小时，频繁请求会被 403）。

    /** 自动检查更新的开关（默认开）。 */
    private val KEY_AUTO_UPDATE = "auto_check_update"

    /** 上次**自动**检查更新的时间戳（毫秒），用于 24 小时节流。 */
    private val KEY_LAST_UPDATE_CHECK = "last_update_check_at"

    fun autoCheckUpdatePref(): Boolean = prefs().getBoolean(KEY_AUTO_UPDATE, true)

    fun setAutoCheckUpdatePref(on: Boolean) {
        prefs().edit().putBoolean(KEY_AUTO_UPDATE, on).apply()
    }

    fun lastUpdateCheckAt(): Long = prefs().getLong(KEY_LAST_UPDATE_CHECK, 0L)

    fun markUpdateChecked() {
        prefs().edit().putLong(KEY_LAST_UPDATE_CHECK, System.currentTimeMillis()).apply()
    }

    // ── 避让挖孔屏（2026-10-29 用户要求给开关）──────────────────────────────

    /** 是否避让 `displayCutout`，默认开。 */
    private val KEY_CUTOUT_INSET = "cutout_inset"

    fun cutoutInsetPref(): Boolean = prefs().getBoolean(KEY_CUTOUT_INSET, true)

    fun setCutoutInsetPref(on: Boolean) {
        prefs().edit().putBoolean(KEY_CUTOUT_INSET, on).apply()
    }

    /** Android 侧自己的小配置（不经过 Rust 的 settings.json）。 */
    internal fun prefs() = getSharedPreferences("qookix_ui", MODE_PRIVATE)

    /**
     * 内容中心的**紧凑模式**开关（2026-10-17 加，用户要求「记住上次选择」）。
     *
     * 为什么存 SharedPreferences 而不是 settings.json：
     * Rust 的 `Settings` 是强类型结构体，没有这个字段 ——
     * 写进去也会被静默丢弃（和 previewRenderMode 同一个坑）。
     */
    fun browseCompactPref(): Boolean = prefs().getBoolean(KEY_BROWSE_COMPACT, false)

    /** 写入内容中心紧凑模式。 */
    fun setBrowseCompactPref(compact: Boolean) {
        prefs().edit().putBoolean(KEY_BROWSE_COMPACT, compact).apply()
    }

    /**
     * 读取 3D 预览渲染方式：compose（省电）/ webview（流畅）。
     *
     * ⚠️ 2026-10-29 默认值 compose → webview。
     *
     * compose 模式是「WebView 渲染 → readPixels → PNG → base64 → Kotlin 解码 →
     * Compose 画图」，每一环都是固定成本，单帧约 40ms，**天花板 25fps**，
     * 再怎么优化语法也到不了 60。
     *
     * webview 模式让 three.js 自己合成（rAF 驱动），画面完全不经过 Kotlin → 60fps。
     * 代价是 WebView 会常驻（铺满整屏但透明），想省电可在设置里切回 compose。
     */
    fun previewRenderModePref(): String =
        prefs().getString(KEY_PREVIEW_MODE, "webview") ?: "webview"

    /** 写入 3D 预览渲染方式（设置页切换时调）。 */
    fun setPreviewRenderModePref(mode: String) {
        prefs().edit().putString(KEY_PREVIEW_MODE, mode).apply()
    }

    private fun findWebViewIn(root: ViewGroup): android.webkit.WebView? {
        for (i in 0 until root.childCount) {
            val c = root.getChildAt(i)
            if (c is android.webkit.WebView) return c
            if (c is ViewGroup) findWebViewIn(c)?.let { return it }
        }
        return null
    }

    /** 找到 wry 用来装 WebView 的 ViewGroup（即 RustWebView 的父容器）。 */
    private fun findWebViewContainer(root: View?): ViewGroup? {
        if (root == null || root !is ViewGroup) return null
        for (i in 0 until root.childCount) {
            val child = root.getChildAt(i)
            if (child is android.webkit.WebView) return root
            findWebViewContainer(child)?.let { return it }
        }
        return null
    }

    // ══ 回调注册 ══
    private var logZoomListener: ((Int) -> Unit)? = null

    fun setLogZoomListener(listener: ((Int) -> Unit)?) { logZoomListener = listener }

    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent?): Boolean {
        // ⚠️ 没有监听者时必须把音量键让回系统（2026-10-26 审查 P1-20）：
        // 原来无条件 `return true`，而 `logZoomListener` 全仓**没有注册点** ——
        // 结果是启动器里音量键彻底失灵（按了没声音也不调节）。
        val listener = logZoomListener
        if (listener != null &&
            (keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP ||
                keyCode == android.view.KeyEvent.KEYCODE_VOLUME_DOWN)
        ) {
            listener(if (keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP) 1 else -1)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == controlEditorRequest) {
            controlEditorReturnTick.value++
            return
        }
        if (requestCode == controlImportPreviewRequest) {
            if (resultCode == RESULT_OK) data?.getStringExtra(CustomControlsActivity.EXTRA_IMPORT_RESULT)?.let(::publishControlImport)
            else java.io.File(filesDir, "controlmap/TMP_IMPORT_FILE.json").delete()
            return
        }
        val isPickerRequest = requestCode == REQ_PICK_IMAGE ||
            requestCode == REQ_PICK_FILE ||
            requestCode == REQ_CREATE_TEXT_DOC ||
            requestCode == HostCapabilities.REQ_PICK_CONTROL_LAYOUT ||
            requestCode == HostCapabilities.REQ_PICK_GAME_DIR
        if (isPickerRequest) caps.clearPickerInFlight()
        if (resultCode != android.app.Activity.RESULT_OK) {
            // 用户取消了选择：所有 pending 回调都要清掉并回传 null，
            // 否则它会一直持有页面的 lambda，5 秒防抖也会挡住紧接着的重试。
            if (isPickerRequest) {
                when (requestCode) {
                    REQ_PICK_IMAGE -> {
                        val cb = pendingImageCallback
                        pendingImageCallback = null
                        cb?.invoke(null)
                    }
                    REQ_PICK_FILE -> {
                        val cb = pendingFileCallback
                        pendingFileCallback = null
                        cb?.invoke(null)
                    }
                    REQ_CREATE_TEXT_DOC -> {
                        val cb = pendingSaveCallback
                        pendingSaveCallback = null
                        cb?.invoke(null)
                    }
                    HostCapabilities.REQ_PICK_GAME_DIR -> caps.onPickGameDirResult(null)
                    HostCapabilities.REQ_PICK_CONTROL_LAYOUT ->
                        publishControlImport(JSONObject().put("ok", false).put("error", "已取消").toString())
                }
            }
            return
        }
        when (requestCode) {
            REQ_PICK_IMAGE -> handlePickedFile(data?.data, isImage = true)
            REQ_PICK_FILE -> handlePickedFile(data?.data, isImage = false)
            REQ_CREATE_TEXT_DOC -> {
                // D5a「另存为」：把 SAF 的 content:// URI 回调给调用方，
                // 内容由调用方经 Rust save_text_file → writeTextToUri 写入。
                // 取消选择（data == null）时回调 null，调用方静默收场。
                val cb = pendingSaveCallback
                pendingSaveCallback = null
                cb?.invoke(data?.data?.toString())
            }
            // ⚠️ 2026-10-29（外部审计 B04 核实成立）：
            // `REQ_PICK_GAME_DIR`（4001）**从来没有分支** —— 选完目录直接落到
            // 下面的 `else -> caps.onPickFileResult(...)`，把目录 URI 塞进了
            // 「文件选择」的槽里。于是 `take_picked_game_dir` 永远拿不到结果：
            // 用户点「选择」→ 选完 → 界面毫无变化。
            // 这就是 issue #2「游戏目录选择形同虚设」的真正根因
            //（之前只修了副标题显示字段，那只是第二层）。
            HostCapabilities.REQ_PICK_GAME_DIR -> {
                caps.onPickGameDirResult(data?.data)
                caps.clearPickerInFlight()
            }
            HostCapabilities.REQ_VPN_PREPARE -> {
                // VPN 授权回来：记下结果（原来复用 4002，结果被当成布局文件解析）
                caps.markVpnConsent(true)
            }
            HostCapabilities.REQ_PICK_CONTROL_LAYOUT -> {
                // ⚠️ 2026-10-18 补（修「按键导入选完文件没反应」）：
                // Compose 迁移时这个分支整个丢了 —— 用户选完文件后结果没人接收，
                // 前端等不到 control-import.json，界面永远停在原地。
                // 旧 MainActivity 的 reqPickControl 流程照搬到这里。
                val json = if (data?.data != null) {
                    importControlLayoutFromUri(data.data!!)
                } else {
                    org.json.JSONObject().put("ok", false).put("error", "已取消").toString()
                }
                if (JSONObject(json).optBoolean("preview")) {
                    startActivityForResult(Intent(this, CustomControlsActivity::class.java)
                        .putExtra(CustomControlsActivity.EXTRA_LAYOUT, "TMP_IMPORT_FILE")
                        .putExtra(CustomControlsActivity.EXTRA_PREVIEW, true)
                        .putExtra(CustomControlsActivity.EXTRA_IMPORT_RESULT, json), controlImportPreviewRequest)
                } else publishControlImport(json)
            }
            else -> caps.onPickFileResult(data?.data)
        }
    }

    // ══ 能力方法 ══
    fun hasAllFilesAccess(): String = caps.hasAllFilesAccess()
    fun requestAllFilesAccess() = caps.requestAllFilesAccess()
    fun isBatteryUnrestricted(): String = caps.isBatteryUnrestricted()
    fun requestIgnoreBatteryOptimizations() = caps.requestIgnoreBatteryOptimizations()
    fun wifiIpv4(): String? = caps.wifiIpv4()
    fun thermalStatus(): String = caps.thermalStatus()
    fun systemProxy(): String? = caps.systemProxy()
    fun readPojavPrefs(): String? = caps.readPojavPrefs()
    fun readClipboardText(): String? = caps.readClipboardText()

    // ── 「另存为」（D5a，2026-10-22 加）──────────────────────────────────
    //
    // Rust 的 save_text_file 对 content:// URI 走 android_bridge::write_text_to_uri，
    // 它 JNI 反射调用的是 **ACTIVITY 指针指向的 Activity** —— 本项目里那是
    // ComposeMainActivity（TauriBridge.attach(this)），不是旧 MainActivity。
    // 所以这个方法必须在这里存在，否则「日志另存为」永远报
    // 「原生桥不可用，无法写入所选位置」。
    //
    // 返回约定（同旧 MainActivity）：成功返回空串；失败返回错误信息。
    fun writeTextToUri(uriOrPath: String, content: String): String {
        return try {
            if (!uriOrPath.startsWith("content://")) {
                val f = java.io.File(uriOrPath)
                f.parentFile?.mkdirs()
                f.writeText(content)
                return ""
            }
            val uri = android.net.Uri.parse(uriOrPath)
            // 模式必须是 "wt"（write + truncate）：只写 "w" 时部分 provider
            // 会在原内容后面追加，导出的日志会变成「旧 + 新」两份。
            val out = contentResolver.openOutputStream(uri, "wt")
                ?: return getString(R.string.app_save_failed_no_stream)
            out.use { os ->
                os.write(content.toByteArray(Charsets.UTF_8))
                os.flush()
            }
            ""
        } catch (e: Throwable) {
            Log.w(TAG, "写入所选位置失败: $uriOrPath", e)
            e.message ?: e.toString()
        }
    }

    /** 「另存为」结果回调（createTextDocument 用）。 */
    private var pendingSaveCallback: ((String?) -> Unit)? = null
    private val REQ_CREATE_TEXT_DOC = 1003

    /**
     * 弹系统的「新建文档」选择器（ACTION_CREATE_DOCUMENT，text/plain）。
     *
     * 为什么不用分享：分享只能存到别的 App；用户要的是「存成 .txt 文件」。
     * 返回的是 SAF 的 content:// URI —— 由 [writeTextToUri]（经 Rust 的
     * save_text_file）写回。
     */
    fun createTextDocument(
        suggestedName: String,
        // ⚠️ 必须和文件后缀对得上：系统「文件」App 会按 MIME 补后缀，
        // 传 text/plain 却给个 `.md` 的名字，最后会存成 `xxx.md.txt`。
        mimeType: String = "text/plain",
        onResult: (String?) -> Unit,
    ) {
        pendingSaveCallback = onResult
        runCatching {
            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = mimeType
                putExtra(Intent.EXTRA_TITLE, suggestedName)
            }
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQ_CREATE_TEXT_DOC)
        }.onFailure {
            Log.w(TAG, "弹另存为选择器失败", it)
            pendingSaveCallback = null
        }
    }
    fun gameDirOptions(): String = caps.gameDirOptions()
    fun pickGameDir() = caps.pickGameDir()
    fun vpnConsentGranted(): String = caps.vpnConsentGranted()
    fun ensureVpnConsent() = caps.ensureVpnConsent()
    fun ensureTunnelService() = caps.ensureTunnelService()
    fun installApk(path: String): String = caps.installApk(path)
    fun setLogZoomCapture(enabled: Boolean) = caps.setLogZoomCapture(enabled)
    fun enableSdlIntegration() = caps.enableSdlIntegration()
    fun openExternalUrl(url: String) = caps.openUrl(url)
    fun copyToClipboard(label: String, text: String) = caps.copyToClipboard(label, text)
    fun consumeGameDirPick(): String? = caps.consumeGameDirPick()

    /**
     * 打开原生控制布局编辑器（Rust `android_bridge::open_control_editor` 经 JNI 调用）。
     *
     * ⚠️ 2026-10-18 修「点铅笔必崩」：Rust 的 JNI 全局引用存的是**实际前台 Activity**
     *（Compose 版是本类），但 `openControlEditor` 一直只写在旧 `MainActivity.kt` 里 ——
     * 方法解析失败 → NoSuchMethodError → SIGABRT 整个进程。
     * 之前用户描述成「连点几次卡死」，实际是点一次就崩。
     */
    fun openControlEditor(layout: String?, preview: Boolean, saveAs: String?) {
        val self = this@ComposeMainActivity
        runOnUiThread {
            // 防连点闸门：1.2 秒内的重复点击直接丢弃
            val now = android.os.SystemClock.elapsedRealtime()
            if (now - lastControlEditorLaunch < 1200L) {
                android.util.Log.i("ComposeMain", "openControlEditor: 忽略重复点击")
                return@runOnUiThread
            }
            lastControlEditorLaunch = now
            runCatching {
                val i = Intent(self, CustomControlsActivity::class.java)
                if (!layout.isNullOrBlank()) i.putExtra("layout", layout)
                i.putExtra("preview", preview)
                if (!saveAs.isNullOrBlank()) i.putExtra("saveAs", saveAs)
                self.startActivityForResult(i, controlEditorRequest)
            }.onFailure { e ->
                android.util.Log.w("ComposeMain", "打开控制布局编辑器失败", e)
                android.widget.Toast.makeText(self, "无法打开编辑器", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }
    private var lastControlEditorLaunch = 0L

    /**
     * 按键布局导入选完文件的信号。
     *
     * `onActivityResult` 把结果写进 `control-import.json` 后 +1；
     * PageHost 监听这个值（collect），一变化就取走结果 ——
     * 替换掉「固定轮询 40 次」的老办法（用户在文件选择器里停留超过
     * 40 秒的话轮询早已结束，选完文件没人处理，界面毫无反应）。
     */
    val controlImportTick = kotlinx.coroutines.flow.MutableStateFlow(0)

    val controlEditorReturnTick = kotlinx.coroutines.flow.MutableStateFlow(0)
    private val controlEditorRequest = 4913
    private val controlImportPreviewRequest = 4912

    private fun publishControlImport(json: String) {
        runCatching { java.io.File(filesDir, "control-import.json").writeText(json) }
            .onFailure { Log.w("ComposeMain", "写 control-import.json 失败", it) }
        controlImportTick.value += 1
    }

    fun importControlLayout(): String? {
        caps.importControlLayout()
        return null
    }

    fun pickImage(onResult: (String?) -> Unit) {
        pendingImageCallback = onResult
        caps.pickFile(HostCapabilities.MIME_IMAGE, REQ_PICK_IMAGE)
    }

    /**
     * 按 MIME 选文件并把**真实路径**回调给调用方。
     *
     * 与 pickImage 同一套两步式机制（HostCapabilities.pickFile +
     * consumePickedFile），只是 MIME 可指定 —— 导入整合包要收
     * `.mrpack` / `.zip`，不能限定成图片。
     */
    fun pickFileByMime(mime: String, onResult: (String?) -> Unit) {
        pendingFileCallback = onResult
        caps.pickFile(mime, REQ_PICK_FILE)
    }

    private var pendingFileCallback: ((String?) -> Unit)? = null
    private val REQ_PICK_FILE = 1002

    /**
     * 文件选择结果在后台线程复制到缓存，再回主线程回调调用方。
     * 以前 `onActivityResult` 里直接 `input.copyTo(output)`，选大整合包时主线程卡死/ANR。
     */
    private fun handlePickedFile(uri: android.net.Uri?, isImage: Boolean) {
        val cb = if (isImage) {
            val c = pendingImageCallback
            pendingImageCallback = null
            c
        } else {
            val c = pendingFileCallback
            pendingFileCallback = null
            c
        }
        if (uri == null) {
            cb?.invoke(null)
            return
        }
        Thread {
            val path = runCatching {
                var p = caps.copyPickedFileToCache(uri)
                // 现代 DocumentsProvider 的 query("_data") 基本返回 null；
                // 复制失败退回到 content:// 时再落地到 cacheDir，Rust std::fs 才读得到。
                if (!isImage && p != null && p.startsWith("content://")) {
                    p = landUriToCache(android.net.Uri.parse(p))
                }
                p
            }.onFailure { Log.w("ComposeMain", "处理所选文件失败", it) }.getOrNull()
            runOnUiThread { cb?.invoke(path) }
        }.start()
    }

    private var pendingImageCallback: ((String?) -> Unit)? = null
    private val REQ_PICK_IMAGE = 1001

    // ══ Rust call_activity 依赖的方法 ══
    fun startGameActivity(instanceId: String, accountUuid: String) {
        runOnUiThread {
            val runningId = runningInstanceId()
            if (runningId != null && runningId != instanceId) {
                confirmSwitchInstance(instanceId, accountUuid)
                return@runOnUiThread
            }
            try {
                GameActivity.start(this, instanceId, accountUuid)
            } catch (e: Exception) {
                Log.e(TAG, "启动游戏界面失败", e)
            }
        }
    }

    private fun runningInstanceId(): String? = try {
        if (!TauriBridge.isGameRunning()) null
        else org.json.JSONObject(TauriBridge.gameStatus()).optString("instance_id").ifEmpty { null }
    } catch (e: Throwable) { null }

    private val activePrompt = androidx.compose.runtime.mutableStateOf<com.zhayi.qookix.compose.ui.ActivityPrompt?>(null)

    private fun confirmSwitchInstance(instanceId: String, accountUuid: String) {
        activePrompt.value = com.zhayi.qookix.compose.ui.ActivityPrompt(
            titleRes = R.string.app_switch_instance_title,
            messageRes = R.string.app_switch_instance_message,
            confirmRes = R.string.app_switch_instance_confirm,
        ) {
            PendingLaunch.save(this, instanceId, accountUuid)
            Thread { runCatching { TauriBridge.killGame() } }.start()
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                runCatching { android.os.Process.killProcess(android.os.Process.myPid()) }
            }, 5000L)
        }
    }

    /**
     * 读取 settings.json 的 `orientation` 并应用。
     * 与 MainActivity.applyStoredOrientation 同逻辑 —— 那边启动时就调了，这里之前漏了。
     */
    private fun applyStoredOrientation() {
        val mode = try {
            val f = java.io.File(filesDir, "settings.json")
            if (f.exists()) org.json.JSONObject(f.readText()).optString("orientation", "landscape") else "landscape"
        } catch (e: Exception) {
            Log.w(TAG, "读 orientation 失败，按横屏处理", e)
            "landscape"
        }
        Log.i(TAG, "applyStoredOrientation: $mode")
        setOrientation(mode)
    }

    /** 申请通知权限（Android 13+）。统一走 Compose [QkDialog]。 */
    private fun requestNotificationPermission() {
        if (android.os.Build.VERSION.SDK_INT < 33 || checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED) return
        val prefs = getSharedPreferences("qookix_notif", android.content.Context.MODE_PRIVATE)
        if (prefs.getBoolean("asked", false)) return else prefs.edit().putBoolean("asked", true).apply()
        activePrompt.value = com.zhayi.qookix.compose.ui.ActivityPrompt(R.string.notif_permission_title, R.string.notif_permission_why, R.string.notif_permission_allow, R.string.dialog_cancel) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1001)
        }
    }

    /** 清理上次残留的 GameActivity 任务（异常退出会留下空白任务）。迁移遗漏。 */
    private fun removeStaleGameTask() {
        try {
            val am = getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager
            am.appTasks?.forEach { task ->
                val cmp = task.taskInfo?.baseIntent?.component
                if (cmp?.className == GameActivity::class.java.name) {
                    Log.i(TAG, "清理残留的游戏任务：taskId=${task.taskInfo?.taskId}")
                    task.finishAndRemoveTask()
                }
            }
        } catch (e: Throwable) {
            Log.w(TAG, "清理残留游戏任务失败（不影响启动）", e)
        }
    }

    fun setOrientation(mode: String) {
        // 不再支持「跟随系统」：启动器界面固定在横屏或竖屏，避免旋转导致
        // Activity 重建/状态丢失。历史配置里的 "system" 一律按横屏处理。
        val requested = when (mode) {
            "portrait" -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            else -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
        runOnUiThread { if (requestedOrientation != requested) requestedOrientation = requested }
    }

    fun writeClipboardText(text: String): String = try {
        val cm = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
            ?: return getString(R.string.app_clipboard_unavailable)
        cm.setPrimaryClip(android.content.ClipData.newPlainText("QookiX", text))
        ""
    } catch (e: Throwable) { e.message ?: e.toString() }

    fun openDirectory(path: String): String {
        val base = java.io.File(filesDir, ServerDocsProvider.DIR_NAME).canonicalFile
        val target = runCatching { java.io.File(path).canonicalFile }.getOrNull() ?: return "-1"
        if (target != base && !target.path.startsWith(base.path + java.io.File.separator)) return "-1"
        if (!target.isDirectory) return "-1"
        val rel = target.toRelativeString(base).trim('/')
        val docId = if (rel.isEmpty() || rel == ".") ServerDocsProvider.ROOT_ID
                    else ServerDocsProvider.DOC_PREFIX + rel
        val uri = android.provider.DocumentsContract.buildDocumentUri("$packageName.serverdocs", docId)
        return runCatching {
            startActivity(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "vnd.android.document/directory")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
            "1"
        }.getOrDefault("0")
    }

    fun shareFile(path: String, mimeType: String) {
        runOnUiThread {
            runCatching {
                val uri = androidx.core.content.FileProvider.getUriForFile(this, "$packageName.fileprovider", java.io.File(path))
                startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                    type = mimeType.ifBlank { "*/*" }
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }, getString(R.string.app_share)))
            }.onFailure { Log.w(TAG, "分享文件失败", it) }
        }
    }

    fun resolvePickedUri(uriOrPath: String): String? {
        if (!uriOrPath.startsWith("content://")) return uriOrPath
        return runCatching {
            val uri = android.net.Uri.parse(uriOrPath)
            contentResolver.openInputStream(uri)?.use { input ->
                val name = queryDisplayName(uri) ?: "picked_${System.currentTimeMillis()}"
                val dst = java.io.File(cacheDir, name)
                dst.outputStream().use { input.copyTo(it) }
                dst.absolutePath
            }
        }.onFailure { Log.w(TAG, "解析选中的文件失败", it) }.getOrNull()
    }

    private fun queryDisplayName(uri: android.net.Uri): String? = runCatching {
        contentResolver.query(uri, null, null, null, null)?.use { c ->
            val i = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (c.moveToFirst() && i >= 0) c.getString(i) else null
        }
    }.getOrNull()

    fun writePojavPrefs(json: String) {
        runCatching {
            val obj = org.json.JSONObject(json)
            // 键类型与 LauncherPreferences.loadPreferences（81-102 行）一一对应：
            // int 档 / bool 档，其余（renderer、defaultCtrl）按字符串。
            val intKeys = setOf(
                "buttonscale", "mousescale", "mousespeed", "timeLongPressTrigger",
                "resolutionRatio", "gyroSensitivity", "gyroSampleRate", "gamepad_deadzone_scale",
            )
            val boolKeys = setOf(
                "ignoreNotch", "force_english", "disableGestures", "disableDoubleTap", "mouse_start",
                "alternate_surface", "enableGyro", "gyroSmoothing",
                "gyroInvertX", "gyroInvertY", "buttonAllCaps", "sustained_performance",
            )
            val prefs = getSharedPreferences("launcher_preferences", MODE_PRIVATE)
            val editor = prefs.edit()
            for (key in obj.keys()) {
                val v = obj.get(key)
                if (v == org.json.JSONObject.NULL) continue
                try {
                    when {
                        key in intKeys -> {
                            val n = v.toString().toIntOrNull()
                            if (n != null) editor.putInt(key, n)
                        }
                        key in boolKeys -> editor.putBoolean(
                            key,
                            when (v) {
                                is Boolean -> v
                                is Number -> v.toInt() != 0
                                else -> v.toString() == "true" || v.toString() == "1"
                            },
                        )
                        else -> editor.putString(key, v.toString())
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "写 Pojav 偏好 $key 失败", e)
                }
            }
            // commit（同步）而非 apply：必须先落盘，下面的静态字段重载才有意义。
            if (!editor.commit()) Log.w(TAG, "Pojav 偏好 commit 失败")
            // ⚠️ 关键一步：此前这里写的是 filesDir/pojav_prefs.json —— 一个全仓库
            // 没有任何读者的死文件；读端（readPojavPrefs / launch.rs 渲染器选择）
            // 读的是 LauncherPreferences 的静态字段，而那只在 GameActivity 等
            // 界面 onCreate 时才从 SharedPreferences 加载。于是「设置页改渲染器
            // → 显示保存成功 → 重启又变回去」，正是用户报的「某些设置每次开启
            // 就被重置」。这里写完立即重载静态字段：当场生效，重启后也从真存储读回。
            // 重载前必须先把 DEFAULT_PREF 指到同一份偏好文件（GameActivity.onCreate
            // 也这么做，见 GameActivity.kt:367）：loadPreferences 本体不负责赋值，
            // 它只读已就位的 DEFAULT_PREF，为 null 时会直接放弃。
            LauncherPreferences.DEFAULT_PREF =
                getSharedPreferences("launcher_preferences", MODE_PRIVATE)
            LauncherPreferences.loadPreferences(this)
        }.onFailure { Log.w(TAG, "写 Pojav 偏好失败", it) }
    }

    private fun stageControlLayout(text: String, filename: String?): String {
        if (Tools.currentDisplayMetrics == null) Tools.getDisplayMetrics(this)
        val source = JSONObject(text.trimStart('\uFEFF'))
        val converted = if (source.has("version") && source.optJSONArray("mControlDataList") != null) null
            else com.zhayi.qookix.control.ForeignControlLayout(resources.displayMetrics).convert(source)
                ?: throw java.io.IOException(getString(R.string.app_import_layout_invalid))
        val layout = converted?.layout ?: source
        if (LayoutConverter.parseLayout(layout.toString()) == null) {
            throw java.io.IOException(getString(R.string.app_import_layout_invalid))
        }
        val buttons = layout.optJSONArray("mControlDataList")?.length() ?: 0
        val joysticks = layout.optJSONArray("mJoystickDataList")?.length() ?: 0
        if (converted != null && buttons == 0 && joysticks == 0) {
            throw java.io.IOException(getString(R.string.app_import_layout_no_supported_buttons))
        }
        val tmp = java.io.File(filesDir, "controlmap/TMP_IMPORT_FILE.json")
        tmp.parentFile?.mkdirs()
        tmp.parentFile?.listFiles()?.forEach { old ->
            if (old.isFile && old.name.startsWith("TMP_IMPORT_FILE") &&
                old.name.endsWith(".json") && old.absolutePath != tmp.absolutePath) old.delete()
        }
        tmp.writeText(converted?.layout?.toString() ?: text.trimStart('\uFEFF'))
        if (converted != null && converted.changed > 0) runOnUiThread {
            android.widget.Toast.makeText(this, getString(R.string.app_import_layout_adjusted, converted.format, converted.changed),
                android.widget.Toast.LENGTH_LONG).show()
        }
        return JSONObject().put("ok", true).put("name", importLayoutName(filename))
            .put("preview", converted != null)
            .put("buttons", buttons)
            .put("joysticks", joysticks)
            .put("drawers", layout.optJSONArray("mDrawerDataList")?.length() ?: 0).toString()
    }

    fun importControlLayoutFromPath(path: String): String {
        val p = path.trim()
        if (p.isEmpty()) return org.json.JSONObject()
            .put("ok", false).put("error", getString(R.string.app_import_layout_empty_path)).toString()
        return runCatching {
            val f = java.io.File(p)
            if (!f.isFile) throw java.io.IOException(getString(R.string.app_import_layout_not_found))
            if (f.length() > 8 * 1024 * 1024) throw java.io.IOException(getString(R.string.app_import_layout_too_large))
            val text = f.readText(Charsets.UTF_8)
            stageControlLayout(text, f.name)
        }.getOrElse {
            Log.w(TAG, "从路径导入按键布局失败", it)
            org.json.JSONObject().put("ok", false)
                .put("error", it.message ?: getString(R.string.app_import_layout_failed)).toString()
        }
    }

    /**
     * 从 SAF URI 读取按键布局并校验（结果 JSON 直接返回给 onActivityResult 写盘）。
     *
     * 路径与系统文件选择器共用同一套布局识别和转换。
     */
    fun importControlLayoutFromUri(uri: android.net.Uri): String {
        return runCatching {
            val text = contentResolver.openInputStream(uri)?.use { input ->
                val bytes = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val count = input.read(buffer)
                    if (count == -1) break
                    if (bytes.size() + count > 8 * 1024 * 1024) throw java.io.IOException(getString(R.string.app_import_layout_too_large))
                    bytes.write(buffer, 0, count)
                }
                bytes.toString("UTF-8")
            } ?: throw java.io.IOException(getString(R.string.app_import_layout_failed))
            stageControlLayout(text, queryDisplayName(uri))
        }.getOrElse {
            Log.w(TAG, "从 URI 导入按键布局失败", it)
            org.json.JSONObject().put("ok", false)
                .put("error", it.message ?: getString(R.string.app_import_layout_failed)).toString()
        }
    }
    /**
     * 把 SAF 的 content:// URI 落地为 cacheDir 下的真实文件，返回路径。
     *
     * 为什么需要（2026-10-18）：Rust 侧 import_modpack 等命令用 `std::fs` 读文件，
     * 对 content:// URI 必然失败；而 `query("_data")` 在现代 DocumentsProvider 上
     * 基本拿不到真实路径。唯一稳妥的办法是应用自己把流拷出来。
     *
     * 文件名优先用 DISPLAY_NAME（保留扩展名，Rust 侧可能按扩展名判断格式）。
     */
    fun landUriToCache(uri: android.net.Uri): String? {
        return runCatching {
            val name = queryDisplayName(uri) ?: "picked_file"
            val safe = name.replace(Regex("[^A-Za-z0-9._\\-\\u4e00-\\u9fa5]"), "_")
            val dst = java.io.File(cacheDir, "import_$safe")
            contentResolver.openInputStream(uri)?.use { input ->
                dst.outputStream().use { output -> input.copyTo(output) }
            } ?: return null
            Log.i("ComposeMain", "已落地所选文件: ${dst.absolutePath} (${dst.length()} bytes)")
            dst.absolutePath
        }.onFailure { Log.w("ComposeMain", "落地所选文件失败", it) }.getOrNull()
    }
    fun exportControlLayout(layout: String) {
        val f = java.io.File(filesDir, "controlmap/$layout.json")
        if (!f.isFile) { Log.w(TAG, "导出控制布局失败：布局不存在 $layout"); return }
        shareFile(f.absolutePath, "application/json")
    }
}

/**
 * Compose 壳的根。
 */
@androidx.compose.runtime.Composable
private fun LauncherRoot(bridge: RustBridge, activity: ComposeMainActivity) {
    // ── 外观设置（主题 / 主题色）────────────────────────────────────────
    //
    // ⚠️⚠️ 2026-10-15 修：用户反馈「点色块没变化 + 改深浅模式没反应」。
    //
    // 根因：原来 `QookiXTheme { }` 是**裸调用**，既没传 darkTheme 也没传
    // themeColor；而且全局设置状态只存在于 `SettingsRoute` 内部
    // （进设置页才加载），主题在外面根本感知不到。
    //
    // 修法：在根节点**单独拉一次外观相关的设置**（只有两个字段，
    // 走同一个 get_settings），把它喂给 QookiXTheme。
    // 不去复用 SettingsRoute 的 state —— 那会把"进设置页才加载"
    // 变成"必须进过设置页主题才生效"。
    var themeMode by remember { mutableStateOf("system") }
    var themeColor by remember { mutableStateOf("") }
    var backgroundImage by remember { mutableStateOf("") }
    // ⚠️ 界面缩放同样"存了但没用"（2026-10-15 一起修）：
    // 原来 `uiScale` 只在设置页显示数字，没有任何地方把它变成实际尺寸。
    var uiScale by remember { mutableStateOf(100) }
    // 侧边栏宽度（dp）。设置页拖动滑杆时回传到这里，驱动 LauncherShell。
    var sidebarWidth by remember { mutableStateOf(168) }
    // 3D 预览渲染方式：compose（省电，默认）/ webview（流畅）
    // 顶栏自定义内容（内容中心的搜索工具栏）。null = 用普通标题。
    var toolbarContent by remember { mutableStateOf<(@Composable () -> Unit)?>(null) }
    var previewRenderMode by remember { mutableStateOf("compose") }

    LaunchedEffect(bridge) {
        // 桥就绪前 get_settings 会失败，用重试等到可用为止
        repeat(60) {
            val ok = kotlinx.coroutines.suspendCancellableCoroutine<Boolean> { cont ->
                bridge.invoke("get_settings", "{}") { r ->
                    r.fold(
                        onSuccess = { raw ->
                            runCatching {
                                val o = org.json.JSONObject(raw)
                                themeMode = o.optString("theme", "system").ifBlank { "system" }
                                // ⚠️ Rust 的 Settings 没有 rename_all，实际键是
                                // **snake_case**（theme_color / ui_scale）。
                                // 两个都试，避免以后被命名坑。
                                themeColor = o.optString("theme_color", "")
                                    .ifBlank { o.optString("themeColor", "") }
                                backgroundImage = if (o.has("background_image")) {
                                    o.optText("background_image").orEmpty()
                                } else {
                                    o.optText("backgroundImage").orEmpty()
                                }
                                uiScale = o.optString("ui_scale", "")
                                    .ifBlank { o.optString("uiScale", "") }
                                    .toIntOrNull() ?: 100
                                uiScale = uiScale.coerceIn(60, 150)

                                // 侧边栏宽度（2026-10-17 用户可调）
                                sidebarWidth = o.optString("sidebar_width", "")
                                    .ifBlank { o.optString("sidebarWidth", "") }
                                    .toIntOrNull() ?: 168
                                sidebarWidth = sidebarWidth.coerceIn(140, 260)

                                // ── 启动时套用已保存的 3D 预览渲染方式 ──────
                                //
                                // ⚠️⚠️ 2026-10-16 关键：**不能存在 Rust 的 settings 里**。
                                //
                                // 踩过的坑：把 previewRenderMode 写进 settings.json 后，
                                // 文件里确实有 `"previewRenderMode": "webview"`，但重启后读不回来 ——
                                // 因为 `get_settings()` 反序列化到**强类型的 `Settings` 结构体**
                                //（models.rs L355），里面没有这个字段，于是被静默丢弃。
                                // 而改 Rust 是硬约束（0 改动）。
                                //
                                // 改用 SharedPreferences：这是**纯 Android 前端的渲染策略**，
                                // 本来就不该混进跨端共享的 settings.json。
                                previewRenderMode = activity.previewRenderModePref()

                                // ── 启动时套用已保存的屏幕方向 ──────────────
                                //
                                // ⚠️ 2026-10-15 补：只在设置页改方向时下发是不够的 ——
                                // 应用重启后 Android 会回到 manifest 的默认方向
                                //（fullSensor），用户存的 `orientation` 就白设了。
                                // 实测：设成竖屏 → 重启 → 又变回横屏。
                                //
                                // 这里在读到设置后立即下发一次，保证"重启也保持"。
                                val o2 = o.optString("orientation", "system")
                                    .ifBlank { "system" }
                                if (o2.isNotBlank() && o2 != "system") {
                                    bridge.invoke(
                                        "set_orientation",
                                        org.json.JSONObject().put("mode", o2).toString(),
                                    ) { }
                                }
                            }
                            cont.resumeWith(Result.success(true))
                        },
                        onFailure = { cont.resumeWith(Result.success(false)) },
                    )
                }
            }
            if (ok) return@LaunchedEffect
            kotlinx.coroutines.delay(500)
        }
    }

    // 三态换算：system 跟随系统，其余强制
    val darkTheme = when (themeMode) {
        "dark" -> true
        "light" -> false
        else -> androidx.compose.foundation.isSystemInDarkTheme()
    }

    // ── 界面缩放：改写 LocalDensity ──────────────────────────────────
    //
    // 只改 density（不改 fontScale）：density 影响 dp→px 的换算，
    // 于是 padding / 尺寸 / 圆角一起缩放，是"整体密度"该有的行为。
    // 如果同时放大 fontScale，字会比控件涨得更快，比例会失真。
    val baseDensity = androidx.compose.ui.platform.LocalDensity.current
    val scaledDensity = androidx.compose.runtime.remember(baseDensity, uiScale) {
        androidx.compose.ui.unit.Density(
            density = baseDensity.density * (uiScale / 100f),
            fontScale = baseDensity.fontScale,
        )
    }

    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.ui.platform.LocalDensity provides scaledDensity,
    ) {
        QookiXTheme(
            darkTheme = darkTheme,
            themeColor = themeColor,
            // 用户显式选了主题色时，静态派生色板优先（见 QookiXTheme 的注释）
            dynamicColor = themeColor.isBlank(),
        ) {
        androidx.compose.material3.Surface(
            modifier = androidx.compose.ui.Modifier.fillMaxSize(),
            color = androidx.compose.material3.MaterialTheme.colorScheme.background,
        ) {
            var current by remember { mutableStateOf(NavDestination.Home) }
    // 选中的实例 / 服务器 id —— **必须放在这一层**（2026-10-17）。
    // LauncherShell 在横屏用侧栏、竖屏用底部导航，是两个不同的组合分支；
    // 旋转时 PageHost 子树会被销毁重建，放在里面的 remember 全丢 ——
    // 结果就是「详情页转竖屏自动退回列表」。放到 Activity 层才能跨形态存活。
    var selectedServerId by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedInstanceId by rememberSaveable { mutableStateOf<String?>(null) }
    // 内容中心正在看的那一项（内容详情页）。同样是「会话状态」，
    // 放在这里才能跨横竖屏重建存活；ProjectUi 不可 Parcelable，用自定义 Saver。
    var selectedContent by rememberSaveable(stateSaver = ContentSelection.Saver) {
        mutableStateOf<ContentSelection?>(null)
    }
    // 投影预览的入参：实例 + 实例内相对路径。同 selectedContent，
    // 是带参数的会话状态，必须放这一层才能跨横竖屏重建存活。
    var schematicInstanceId by rememberSaveable { mutableStateOf<String?>(null) }
    var schematicRelativePath by rememberSaveable { mutableStateOf<String?>(null) }
    // 拾木附件缓存预览：绝对路径，与上面两个互斥。
    var schematicAbsolutePath by rememberSaveable { mutableStateOf<String?>(null) }
        // 顶栏标题覆盖（文件浏览这类「非 NavDestination 的下钻层」用）
        var titleOverride by remember { mutableStateOf<String?>(null) }
        // PageHost 注册的「内部返回处理器」（文件浏览这类栈外下钻层用）
        var innerBack by remember { mutableStateOf<(() -> Boolean)?>(null) }
        // ⚠️ 换页时**同步**清掉上一页注册到顶栏/返回链上的三样东西。
        // 页面注册它们是在组合期，注销却要等 DisposableEffect 的 onDispose（本次
        // 组合之后）—— 中间那一帧里旧状态还挂着：
        //   · toolbarContent：旧按钮（校验/换图标/启动）和新页的「新建实例」挤一行
        //   · titleOverride：进过文件浏览后标题永远停在「文件」，返回也不恢复
        //   · innerBack：栈外下钻层的返回处理器残留，按返回会先被它吃掉
        // 必须在 `titleOverride` / `innerBack` 声明之后才能引用，所以守卫放在这里。
        var lastDest by remember { mutableStateOf(NavDestination.Home) }
        if (lastDest != current) {
            lastDest = current
            toolbarContent = null
            titleOverride = null
            innerBack = null
        }
            var bridgeReady by remember { mutableStateOf(false) }; LaunchedEffect(current) { com.zhayi.qookix.compose.ui.QkDownloadFloating.setOnDownloadsPage(current == NavDestination.Downloads); com.zhayi.qookix.compose.ui.QkDownloadFloating.onOpenDownloads = { if (current != NavDestination.Downloads) { current = NavDestination.Downloads } } }
            val backStack = remember { androidx.compose.runtime.mutableStateListOf<NavDestination>() }
            var transitionKind by remember { mutableStateOf(NavTransitionKind.TopLevel) }

            fun parentOf(dest: NavDestination): NavDestination? = when (dest) {
                NavDestination.CreateInstance, NavDestination.InstanceDetail -> NavDestination.Instances
                // 投影预览与按键布局市场都是从实例详情点进来的，返回就回实例详情
                NavDestination.SchematicPreview, NavDestination.LayoutMarket -> NavDestination.InstanceDetail
                NavDestination.ServerDetail, NavDestination.ServerCreate,
                NavDestination.Frp, NavDestination.FrpRooms -> NavDestination.Multiplayer
                NavDestination.Skins, NavDestination.News,
                NavDestination.Playtime, NavDestination.Settings,
                NavDestination.Downloads, NavDestination.QookixAccount -> NavDestination.Account
                NavDestination.Account -> NavDestination.Home
                NavDestination.ContentDetail -> NavDestination.Browse
                NavDestination.LanSync -> NavDestination.Account
                else -> null
            }

            fun goUp(): Boolean {
                val parent = parentOf(current) ?: return false
                // 系统返回 / 顶栏返回都走这里：从实例详情或内容详情回列表时启动反向共享元素。
                if (current == NavDestination.InstanceDetail ||
                    current == NavDestination.ContentDetail
                ) {
                    com.zhayi.qookix.compose.motion.SharedHero.startReturn()
                }
                transitionKind = NavTransitionKind.Back
                current = parent
                backStack.clear()
                return true
            }

            androidx.activity.compose.BackHandler(
                enabled = innerBack != null || backStack.isNotEmpty() || parentOf(current) != null,
            ) {
                if (innerBack?.invoke() == true) return@BackHandler
                if (backStack.isNotEmpty()) {
                    transitionKind = NavTransitionKind.Back
                    current = backStack.removeAt(backStack.lastIndex)
                } else {
                    goUp()
                }
            }

            LaunchedEffect(Unit) { bridge.start { bridgeReady = true } }

            fun navigate(dest: NavDestination) {
                transitionKind = classifyNavTransition(dest, wentBack = false)
                if (dest in NavDestination.bottomBar) { current = dest; backStack.clear() }
                else {
                    val createdServer = current == NavDestination.ServerCreate && dest == NavDestination.ServerDetail
                    if (!createdServer && current !in NavDestination.bottomBar) backStack.add(current)
                    current = dest
                }
            }

            // Deep link qookix://lan/pair?… → 跳同步页（参数在 LanSyncDeepLink.pending）
            val lanSyncPending by com.zhayi.qookix.compose.lansync.LanSyncDeepLink.pending
                .collectAsStateWithLifecycle()
            LaunchedEffect(lanSyncPending) {
                if (lanSyncPending != null && current != NavDestination.LanSync) {
                    navigate(NavDestination.LanSync)
                }
            }
            // 自动检查更新弹窗点「去「关于」页」：切到设置页，tab 由 SettingsRoute 自己切
            val updateNavTarget by UpdateNavRequest.target.collectAsStateWithLifecycle()
            LaunchedEffect(updateNavTarget) {
                if (updateNavTarget == "about" && current != NavDestination.Settings) {
                    navigate(NavDestination.Settings)
                }
            }

            LauncherShell(
                current = current,
                onNavigate = { navigate(it) },
                onOpenAccount = { navigate(NavDestination.Account) },
                onCreateInstance = { navigate(NavDestination.CreateInstance) },
                title = titleOverride,
                titleContent = toolbarContent,
                sidebarWidthDp = sidebarWidth,
                backgroundImage = backgroundImage,
                onBack = ({
                    when {
                        innerBack?.invoke() == true -> {}
                        backStack.isNotEmpty() -> {
                            transitionKind = NavTransitionKind.Back
                            current = backStack.removeAt(backStack.lastIndex)
                        }
                        else -> {
                            goUp()
                        }
                    }
                    Unit
                }).takeIf {
                    innerBack != null ||
                        (current !in NavDestination.bottomBar && (backStack.isNotEmpty() || parentOf(current) != null))
                },
            ) {
                PageHost(
                    dest = current,
                    bridge = bridge,
                    bridgeReady = bridgeReady,
                    onNavigate = { navigate(it) },
                    transitionKind = transitionKind,
                    onTitleChange = { titleOverride = it },
                    onBackHandlerChanged = { innerBack = it },
                    onSidebarWidthChanged = { sidebarWidth = it },
                    onBackgroundImageChanged = { backgroundImage = it },
                    onRegisterToolbar = { toolbarContent = it },
                    selectedServerId = selectedServerId,
                    onSelectedServerIdChange = { selectedServerId = it },
                    selectedInstanceId = selectedInstanceId,
                    onSelectedInstanceIdChange = { selectedInstanceId = it },
                    selectedContent = selectedContent,
                    onSelectedContentChange = { selectedContent = it },
                    schematicInstanceId = schematicInstanceId,
                    schematicRelativePath = schematicRelativePath,
                    schematicAbsolutePath = schematicAbsolutePath,
                    onOpenSchematic = { id, rel ->
                        schematicInstanceId = id
                        schematicRelativePath = rel
                        schematicAbsolutePath = null
                        navigate(NavDestination.SchematicPreview)
                    },
                    onOpenSchematicFile = { path ->
                        schematicAbsolutePath = path
                        schematicInstanceId = null
                        schematicRelativePath = null
                        navigate(NavDestination.SchematicPreview)
                    },
                    onCloseSchematic = {
                        schematicInstanceId = null
                        schematicRelativePath = null
                        schematicAbsolutePath = null
                    },
                    activity = activity,
                    previewRenderMode = previewRenderMode,
                    onAppearanceChanged = { mode, color, scale, preview ->
                        themeMode = mode
                        themeColor = color
                        uiScale = scale
                        previewRenderMode = preview
                    },
                )
            }

            // Keep overlay hosts AFTER LauncherShell so they always draw above navigation/content.
            com.zhayi.qookix.compose.motion.SharedHeroOverlay(origin = androidx.compose.ui.geometry.Offset.Zero)
            FirstRunSetupHost(bridge = bridge, bridgeReady = bridgeReady)
            LaunchFailureNoticeHost()
            // 崩溃诊断结果弹窗（`launch://crash`）：桌面端 CrashDialog.vue 的等价物。
            // 放在 LauncherShell 之后，保证它盖在导航与内容之上。
            CrashReportHost(
                bridge = bridge,
                bridgeReady = bridgeReady,
                onOpenInstance = { id ->
                    selectedInstanceId = id
                    navigate(NavDestination.InstanceDetail)
                },
            )
        }
        }
    }
}












