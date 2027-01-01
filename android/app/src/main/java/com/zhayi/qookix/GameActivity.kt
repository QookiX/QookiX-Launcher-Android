package com.zhayi.qookix

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.AdapterView
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AlertDialog
import androidx.activity.OnBackPressedCallback
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.drawerlayout.widget.DrawerLayout
import androidx.lifecycle.lifecycleScope
import com.kdt.LoggerView
import com.zhayi.qookix.nativebridge.PojavShim
import com.zhayi.qookix.control.MenuEntry
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.zhayi.qookix.compose.game.InGameOverlayHost
import com.zhayi.qookix.compose.game.InGamePanel
import com.zhayi.qookix.compose.game.QuickSettingsSnapshot
import com.zhayi.qookix.compose.theme.QookiXTheme
import com.zhayi.qookix.control.QookixMenuAdapter
import com.zhayi.qookix.services.GameService
import com.zhayi.qookix.tauri.TauriBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.kdt.pojavlaunch.EfficientAndroidLWJGLKeycode
import net.kdt.pojavlaunch.Logger
import net.kdt.pojavlaunch.LwjglGlfwKeycode
import net.kdt.pojavlaunch.MinecraftGLSurface
import net.kdt.pojavlaunch.Tools
import org.libsdl.app.SDLActivity
import net.kdt.pojavlaunch.customcontrols.ControlButtonMenuListener
import net.kdt.pojavlaunch.customcontrols.ControlData
import net.kdt.pojavlaunch.customcontrols.ControlDrawerData
import net.kdt.pojavlaunch.customcontrols.ControlJoystickData
import net.kdt.pojavlaunch.customcontrols.ControlEditorActions
import net.kdt.pojavlaunch.customcontrols.ControlGroupDialog
import net.kdt.pojavlaunch.customcontrols.ControlInputSource
import net.kdt.pojavlaunch.customcontrols.ControlLayout
import net.kdt.pojavlaunch.customcontrols.ControlSceneDialog
import net.kdt.pojavlaunch.customcontrols.ControlStyleDialog
import net.kdt.pojavlaunch.customcontrols.CustomControls
import net.kdt.pojavlaunch.customcontrols.EditorExitable
import net.kdt.pojavlaunch.customcontrols.MouseWheelControls
import net.kdt.pojavlaunch.customcontrols.handleview.DrawerPullButton
import net.kdt.pojavlaunch.customcontrols.keyboard.LwjglCharSender
import net.kdt.pojavlaunch.customcontrols.keyboard.TouchCharInput
import net.kdt.pojavlaunch.customcontrols.mouse.GyroControl
import net.kdt.pojavlaunch.customcontrols.mouse.HotbarView
import net.kdt.pojavlaunch.customcontrols.mouse.MouseSwitchGuard
import net.kdt.pojavlaunch.customcontrols.mouse.Touchpad
import net.kdt.pojavlaunch.prefs.LauncherPreferences
import net.kdt.pojavlaunch.prefs.QuickSettingSideDialog
import net.kdt.pojavlaunch.utils.MCOptionUtils
import org.lwjgl.glfw.CallbackBridge
import java.io.File
import java.io.IOException

/**
 * 游戏运行界面 —— **进入游戏之后的逻辑完全照 PojavLauncher 的 `MainActivity`**。
 *
 * 视图层级、事件分发、抽屉菜单、生命周期处理全部沿用 Pojav 的实现（见
 * `res/layout/activity_basemain.xml` 与上游 `net.kdt.pojavlaunch.MainActivity`），
 * 与 QookiX 自研版本的关键差异：
 *
 * | 环节 | 旧的自研实现 | 现在（= Pojav） |
 * |---|---|---|
 * | 渲染载体 | `TextureView`（`GameSurfaceView`） | `MinecraftGLSurface`：内部自建 `SurfaceView`/`TextureView` 并加进 `ControlLayout` |
 * | 触摸 | 手写手势（点按/长按/双指） | `InGUIEventProcessor` / `InGameEventProcessor` + `Touchpad` + `AndroidPointerCapture` |
 * | 虚拟控件 | `VirtualControlsView` + 自研 JSON | `ControlLayout` + `ControlData`（Pojav 控制布局 v8 格式，支持摇杆/抽屉/导入导出） |
 * | 软键盘 | 无 | `TouchCharInput` + `LwjglCharSender` |
 * | 游戏内菜单 | `MaterialAlertDialog` 列表 | 右侧 `DrawerLayout` + `menu_ingame`（含快速设置侧栏与就地编辑器） |
 * | 窗口尺寸 | 只在 Surface 创建时同步一次 | `refreshSize()`：创建时 + 尺寸变化 + 回前台 500ms 后重算 |
 *
 * 本类同时充当 Pojav 里 `MainActivity` 的静态宿主角色：
 * `touchCharInput` / `switchKeyboardState()` / `toggleMouse()` 由控制层的
 * `ControlButton`、`MinecraftGLSurface` 直接调用。
 */
class GameActivity : AppCompatActivity(), ControlButtonMenuListener, EditorExitable {

    companion object {
        private const val EXTRA_INSTANCE_ID = "instance_id"
        private const val EXTRA_ACCOUNT_UUID = "account_uuid"

        /**
         * SharedPreferences 名，与 Pojav 一致，偏好文件可直接沿用。
         *
         * **必须与 `MainActivity.PREFS_POJAV` 完全一致**（都是 `launcher_preferences`）。
         * 这里曾经写的是 `pojav_prefs`，与启动器设置页写的文件**不是同一个** ——
         * 后果是设置页里「渲染分辨率缩放 / 按钮大小 / 鼠标速度 / 渲染器…」写进去的值
         * 游戏侧完全读不到（`LauncherPreferences` 从本 Activity 指定的文件加载），
         * 表现为「改了不生效」；反过来游戏内快速设置改的值启动器也看不到（不同步）。
         */
        private const val PREF_NAME = "launcher_preferences"

        /** 历史遗留的偏好文件名，仅在迁移时读取，见 [migrateLegacyPrefs]。 */
        private const val LEGACY_PREF_NAME = "pojav_prefs"

        private const val TAG = "QookiXGame"

        // 内置默认布局的写入与「皮肤版本」标记已经抽到 [`ControlLayoutSeed`] ——
        // 启动器（MainActivity）与编辑器（CustomControlsActivity）也要用它，
        // 不能只在游戏启动时才把 default.json 落盘（否则启动器点「编辑布局」会报文件不存在）。

        /** `R.array.menu_ingame` 九项对应的图标（顺序必须与数组一致）。 */
        private val GAME_MENU_ICONS = intArrayOf(
            R.drawable.ic_qk_power,     // 强制关闭
            R.drawable.ic_qk_log,       // 日志输出
            R.drawable.ic_qk_key,       // 发送自定义键码
            R.drawable.ic_qk_sliders,   // 快速设置
            R.drawable.ic_qk_gamepad,   // 自定义控制布局
            R.drawable.ic_qk_camera,    // 截图
            R.drawable.ic_qk_speed,     // 性能面板
            R.drawable.ic_qk_share,     // 联机（陶瓦）
            R.drawable.ic_qk_key,       // 快捷指令
        )

        /** 性能面板的二级菜单：启用/停用、功能设置、返回。 */
        private val PERF_MENU_ICONS = intArrayOf(
            R.drawable.ic_qk_speed,     // 显示/隐藏
            R.drawable.ic_qk_sliders,   // 功能设置
            R.drawable.ic_qk_close,     // 返回
        )

        /** `R.array.menu_customcontrol` 的图标（顺序与数组一致）。 */
        private val EDITOR_MENU_ICONS = intArrayOf(
            R.drawable.ic_qk_plus,      // 添加按键
            R.drawable.ic_qk_plus,      // 添加组合键
            R.drawable.ic_qk_plus,      // 添加摇杆
            R.drawable.ic_qk_plus,      // 添加滚轮按键
            R.drawable.ic_qk_folder,    // 加载
            R.drawable.ic_qk_save,      // 保存
            R.drawable.ic_qk_star,      // 选择默认控制布局
            R.drawable.ic_qk_close,     // 退出编辑器
            R.drawable.ic_qk_sliders,   // 控件场景
            R.drawable.ic_qk_plus,
            R.drawable.ic_qk_plus,
        )

        /** 控制层持有它（`MinecraftGLSurface.processKeyEvent` 转发软键盘事件用）。 */
        @JvmField
        var touchCharInput: TouchCharInput? = null

        /** 控制层持有它（`MainActivity.toggleMouse` 的等价物）。 */
        @JvmField
        var touchpad: Touchpad? = null

        /** Pojav `MainActivity.switchKeyboardState()` 的等价物。 */
        @JvmStatic
        fun switchKeyboardState() {
            // 26.3：文本输入走 SDL 自己的 IME（SDLDummyEdit + SDLInputConnection）。
            // 用启动器的 TouchCharInput 只会走 GLFW 的 sendChar，SDL 那边收不到 TEXT_INPUT。
            if (MinecraftGLSurface.sdlEnabled) {
                runCatching {
                    if (SDLActivity.isUsingSDLTextEdit()) {
                        SDLActivity.enableSDLEditKeyboard()
                    } else {
                        // 还没建过 SDL 文本框：按普通文本类型建一个并弹软键盘
                        SDLActivity.showTextInput(
                            android.text.InputType.TYPE_CLASS_TEXT, 0, 0, 1, 1
                        )
                    }
                }
                return
            }
            touchCharInput?.switchKeyboardState()
        }

        /** Pojav `MainActivity.toggleMouse(Context)` 的等价物。 */
        @JvmStatic
        fun toggleMouse(ctx: Context) {
            // 游戏抓着鼠标时虚拟鼠标没有意义（Pojav 同样直接 return）
            if (CallbackBridge.isGrabbing()) return
            val activeTouchpad = touchpad
            val showing = activeTouchpad?.switchState() ?: false
            // 切换那一下的触摸抬起来不及分辨，先吞掉 33ms 内的单击
            if (activeTouchpad != null) MouseSwitchGuard.markSwitched(SystemClock.uptimeMillis())
            Toast.makeText(
                ctx,
                if (showing) R.string.control_mouseon else R.string.control_mouseoff,
                Toast.LENGTH_SHORT
            ).show()
        }

        fun start(context: Context, instanceId: String, accountUuid: String) {
            markLaunchRequest(context, instanceId)
            val intent = Intent(context, GameActivity::class.java).apply {
                putExtra(EXTRA_INSTANCE_ID, instanceId)
                putExtra(EXTRA_ACCOUNT_UUID, accountUuid)
                // NEW_DOCUMENT + intoRecents：游戏在多任务里占一张**独立卡片**，
                // 启动器自己的卡片仍在 —— 玩家可以随时切回启动器（页面/状态原样保留），
                // 再从多任务切回游戏。之前两张界面挤在同一个任务里，
                // 多任务里只剩游戏一张卡，启动器「消失」了（用户反馈）。
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NEW_DOCUMENT)
            }
            context.startActivity(intent)
        }

        // ── 「这次是用户主动点的启动」这张凭条 ────────────────────────────────
        //
        // 为什么需要：`GameActivity` 用 `documentLaunchMode="intoExisting"` + 独立
        // taskAffinity，它的**任务记录不随进程消失**。游戏退出后那张卡片仍留在多任务里，
        // 用户点它 → 系统拿**原始 Intent**（里面的 instanceId 还在）把界面恢复出来 →
        // 界面以为「用户要开这一版」，把游戏又启动了一遍（用户反馈：退出后点一下卡片，
        // 游戏自己又开了一次）。
        //
        // 恢复出来的 Intent 与「用户刚点的启动」在参数上完全一样，只能靠**有没有一张刚写的
        // 凭条**区分。所有正常启动都走 `start()`，所以凭条写在这里；读到即清（只生效一次），
        // 再配一个时间窗，免得残留的旧凭条把很久以后的卡片点击也放行。
        private const val GATE_PREF = "qookix_launch_gate"
        private const val GATE_ID = "instance_id"
        private const val GATE_AT = "requested_at"
        private const val GATE_TTL_MS = 2 * 60 * 1000L

        private fun markLaunchRequest(ctx: Context, instanceId: String) {
            runCatching {
                ctx.getSharedPreferences(GATE_PREF, Context.MODE_PRIVATE).edit()
                    .putString(GATE_ID, instanceId)
                    .putLong(GATE_AT, System.currentTimeMillis())
                    .apply()
            }
        }

        /** 有凭条 = 用户刚点了启动；**读到就清**，所以只有第一次 onCreate 能拿到它。 */
        private fun consumeLaunchRequest(ctx: Context, instanceId: String): Boolean {
            val sp = ctx.getSharedPreferences(GATE_PREF, Context.MODE_PRIVATE)
            val id = sp.getString(GATE_ID, null)
            val at = sp.getLong(GATE_AT, 0L)
            sp.edit().clear().apply()
            return id == instanceId && at > 0L &&
                System.currentTimeMillis() - at < GATE_TTL_MS
        }
    }

    private var instanceId: String = ""
    private var accountUuid: String = ""

    private lateinit var mControlLayout: ControlLayout
    private lateinit var minecraftGLView: MinecraftGLSurface
    private lateinit var loggerView: LoggerView
    private lateinit var drawerLayout: DrawerLayout
    private lateinit var mDrawerPullButton: DrawerPullButton
    private lateinit var mHotbarView: HotbarView
    private var mGyroControl: GyroControl? = null
    private var mPerfOverlay: PerfOverlayView? = null
    /** 启动阶段（黑屏那几十秒）的日志浮层，见 [StartupOverlay]。 */
    private var startupOverlay: StartupOverlay? = null
    private val activeOverlayPanel = mutableStateOf(InGamePanel.None)
    private val quickSettingsSnapshot = mutableStateOf(QuickSettingsSnapshot())
    private val perfMenuItems = mutableStateOf<List<MenuEntry>>(emptyList())
    private var gameMenuItems: List<MenuEntry> = emptyList()
    private var editorMenuItems: List<MenuEntry> = emptyList()
    private val pickMenuIconLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri != null && DrawerPullButton.saveCustomIcon(this, uri)) {
            mDrawerPullButton.applyStyle()
        }
    }

    private var isInEditor = false
    private var gameStarted = false

    // ------------------------------------------------------------------ 生命周期

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // ⚠️ 排查「-6 双启动」：每次 onCreate 必须在 logcat 留痕（带 identityHashCode），
        // 若一次点击出现两条 onCreate，说明 Activity 被创建了两次（documentLaunchMode 坑）。
        android.util.Log.i("QookixLaunch", "GameActivity onCreate this=${System.identityHashCode(this)} intent=$intent")

        instanceId = intent.getStringExtra(EXTRA_INSTANCE_ID) ?: ""
        accountUuid = intent.getStringExtra(EXTRA_ACCOUNT_UUID) ?: ""

        // 从多任务里点回来的旧卡片**不是**「用户要开这一版」：JVM 早就没了，照常走下去
        // 就会把游戏再启动一遍（见 companion 里的说明）。这里只认「刚点的启动」那张凭条，
        // 没有凭条且确实没有在跑的游戏 → 收掉这个界面并把启动器带回来。
        val fromUserTap = consumeLaunchRequest(this, instanceId)
        val gameAlive = try {
            TauriBridge.isGameRunning()
        } catch (e: Throwable) {
            android.util.Log.w(TAG, "查询游戏状态失败，按未运行处理", e)
            false
        }
        if (!fromUserTap && !gameAlive) {
            android.util.Log.i(TAG, "从多任务恢复的旧卡片（实例 $instanceId）→ 不再启动游戏，收掉界面")
            startActivity(
                // 指向当前 LAUNCHER
                Intent().apply {
                    setClassName(packageName, "com.zhayi.qookix.compose.ComposeMainActivity")
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
                    )
                }
            )
            finishAndRemoveTask()
            return
        }

        // 偏好：控制层（ControlData / Touchpad / QuickSettingSideDialog）直接读这些静态字段
        migrateLegacyPrefs()
        LauncherPreferences.DEFAULT_PREF = getSharedPreferences(PREF_NAME, MODE_PRIVATE)
        LauncherPreferences.loadPreferences(this)

        // ⚠️ 2026-10-25：这里原来还有一段「把 wry 的 WebView 移出渲染管线」的
        // 兜底逻辑（removeView + alpha=0 + pauseTimers）。WebView 已随纯 JNI
        // 改造整体移除，那段代码永远找不到 WebView、只留一行日志，已删除。
        //
        // GameActivity 可能成为进程内的**首个** Activity（例如从多任务直接切回游戏），
        // 此时必须补上 Pojav 的平台上下文，否则 nativeLibDir() 返回 null →
        // libpojavexec 加载失败 → pojavWindow 为 NULL →
        // egl_bridge.c 的 ANativeWindow_setBuffersGeometry 崩溃。
        PojavShim.init(this)

        // 沉浸式全屏必须在 setContentView 之前：View 尺寸在这里定下来，
        // 而游戏窗口尺寸随后由 MinecraftGLSurface.refreshSize() 取 View 尺寸算出。
        applyImmersiveMode()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        // 告诉 CallbackBridge 游戏实际加载的那份 libSDL3.so。
        // SDL 全局状态按加载映射隔离：ART 侧 loadLibrary("SDL3")（APK 那份）和游戏 VM
        // 从组件目录加载的是两份，若不同源，SDLActivity 的输入事件进不了游戏的事件队列
        // （26.3 触屏/键盘全部失灵的根因）。这里把组件目录里的绝对路径交给它，
        // System.load 同一文件时 dlopen 复用同一映射。
        run {
            val comp = java.io.File(filesDir, "plugins/qookix-components-lwjgl341")
            val sdl = comp.listFiles { f -> f.isDirectory }
                ?.asSequence()
                ?.map { java.io.File(java.io.File(it, "libs"), "libSDL3.so") }
                ?.firstOrNull { it.exists() }
            if (sdl != null) {
                // 反射设置：CallbackBridge 在 org.lwjgl 包（Java 源集），Kotlin 编译期
                // 直接引用会 Unresolved，用反射避开编译顺序依赖。
                runCatching {
                    Class.forName("org.lwjgl.glfw.CallbackBridge")
                        .getField("sGameSdl3Path")
                        .set(null, sdl.absolutePath)
                }
                android.util.Log.i(TAG, "游戏侧 libSDL3 路径: ${sdl.absolutePath}")
            }
        }

        // 游戏目录（options.txt 读写用）。⚠️ 必须走 DataDirs（2026-10-17 目录改名）：
        // 原来硬编码 instances/ —— 用户把游戏目录改到外部、或目录改名后会指向不存在的路径。
        val gameDir = DataDirs.gameDir(filesDir, instanceId)
        TouchControllerBridge.logStatus(gameDir, instanceId)
        Tools.DIR_GAME_NEW = gameDir.absolutePath
        MCOptionUtils.load(gameDir.absolutePath)

        // 尽早拉起前台服务，避免切后台被 lowmemorykiller 杀掉
        GameService.start(this)

        setContentView(R.layout.activity_basemain)
        bindValues()

        // 布局完成后打一行「视口诊断」：SDL 的 Window size 必须等于这里的 decor/GL 视图宽度。
        // 26.3 曾出现 Window size 2277 / Device size 2400 —— 123 正是横屏左侧挖孔的宽度，
        // 说明宽度是被 Tools.getDisplayMetrics 扣刘海扣掉的（不是导航栏挤的）。这行日志
        // 让真机上「视口 / 系统栏 insets / 控制基线」三者一眼对上，别再靠猜。
        mControlLayout.post { logViewportDiagnostics() }

        // ── 控制层接线（照 Pojav MainActivity.onCreate）──────────────────────
        CallbackBridge.addGrabListener(touchpad)
        CallbackBridge.addGrabListener(minecraftGLView)

        mGyroControl = GyroControl(this)

        // TextureView 上设置透明窗口背景会渲染成一片白，Pojav 同款判断
        if (LauncherPreferences.PREF_USE_ALTERNATE_SURFACE) {
            window.setBackgroundDrawable(null)
        } else {
            window.setBackgroundDrawable(ColorDrawable(android.graphics.Color.BLACK))
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            window.setSustainedPerformanceMode(LauncherPreferences.PREF_SUSTAINED_PERFORMANCE)
        }

        // 性能与控制编辑器菜单项（交由 Compose MD3 InGameOverlayHost 渲染）
        perfMenuItems.value = perfMenuEntries()
        editorMenuItems = buildSyncedEditorMenu()

        // 快捷栏缩放跟随游戏内 GUI Scale 选项
        MCOptionUtils.addMCOptionListener { MCOptionUtils.getMcScale() }
        mControlLayout.setModifiable(false)

        // ── 启动日志浮层 ────────────────────────────────────────────────────
        // 加在 content_frame 上：和 ControlLayout 同级但绘制在其上方，
        // 抽屉是 DrawerLayout 的直接子级，仍然盖得住它。
        // 存在的意义：从点启动到 Mojang 图标出现之间画面全黑，用户分不清
        // 「在加载」还是「卡死了」—— 这个浮层把启动日志实时显示出来。
        try {
            val contentFrame = findViewById<FrameLayout>(R.id.content_frame)
            startupOverlay = StartupOverlay(this).also { overlay ->
                overlay.visibility = View.GONE
                overlay.onDismiss = { startupOverlay = null }
                contentFrame.addView(
                    overlay,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    )
                )
            }
        } catch (e: Throwable) {
            android.util.Log.w(TAG, "启动日志浮层创建失败（不影响游戏）", e)
            startupOverlay = null
        }

        // 上次退出时开着性能面板就自动恢复
        if (getSharedPreferences(PerfOverlayView.PREFS_NAME, MODE_PRIVATE)
                .getBoolean(PerfOverlayView.KEY_ENABLED, false)
        ) {
            mControlLayout.post { togglePerfPanel() }
        }

        // ── 游戏放大镜（2026-11-02，对齐 ZL2 / FCL）────────────────────
        // 输入法弹出时自动在上方显示一块放大画面：键盘会盖住下半屏，
        // 而聊天栏 / 物品栏就在底部，打字看不到自己打的内容。
        findViewById<FrameLayout?>(R.id.content_frame)?.let { setupGameMagnifier(it) }

        mControlLayout.setMenuListener(this)
        mDrawerPullButton.setOnClickListener { onClickedMenu() }
        // 只允许通过「下拉按钮 / 菜单键」打开 Compose 覆盖层；原生 DrawerLayout 保持锁定关闭
        drawerLayout.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED)

        // 返回键兜底：**绝不 finish 这个界面**。
        //
        // Pojav 只在 dispatchKeyEvent 里把返回键映射成 GLFW_KEY_ESCAPE；如果那条路径
        // 因为任何原因没消费掉事件（软键盘 enabled 状态、预测式返回手势、对话框刚关闭…），
        // AppCompatActivity 的默认实现就会 finish 掉本 Activity ——
        // 留下「游戏 JVM 还在跑、界面却没了」的进程，多任务里看不到它，
        // 再点启动又会被判成「已在运行」。这里显式接管，行为与 Pojav 一致（发 Esc）。
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (isInEditor) {
                    // **逐层退出**：颜色选择器 → 属性面板 → 才问「要不要退出编辑器」。
                    //
                    // 原来这里直接 `askToExit()`，于是用户在属性面板里点进「背景颜色 /
                    // 边框颜色」那层颜色选择器后，按返回键看到的是「您确定要离开？」，
                    // 一按就把整个编辑器退掉 —— 主观感受就是「点进去退不出来了」
                    // （2026-10-08 用户反馈）。
                    // 游戏内这条和 `CustomControlsActivity` 那条是**两处独立代码**，
                    // 两处都要逐层关（同一个 `ControlLayout.collapseEditLayers()`）。
                    if (mControlLayout.collapseEditLayers()) return
                    mControlLayout.askToExit(this@GameActivity)
                    return
                }
                CallbackBridge.sendKeyPress(LwjglGlfwKeycode.GLFW_KEY_ESCAPE.toInt())
            }
        })

        // latestlog.txt 只留给 Logger.appendToLog（未找到调用方，但保留以免上游代码初始化失败）。
        // 注意：**这里不再重定向 fd1/2** —— 那种做法会与 Rust 的 redirect_output 争抢 fd，
        // 结果两边都不完整（游戏内日志面板恒空）。fd 重定向统一由 Rust 负责，
        // 写进 files/logs/launch-<实例>.log，游戏内面板直接跟随该文件。
        try {
            val logFile = File(filesDir, "logs/latestlog.txt")
            logFile.parentFile?.mkdirs()
            if (!logFile.exists() && !logFile.createNewFile()) {
                throw IOException("Failed to create a new log file")
            }
            Logger.begin(logFile.absolutePath)
        } catch (e: Throwable) {
            android.util.Log.w("GameActivity", "日志文件初始化失败，游戏内日志面板将为空", e)
        }
        touchCharInput?.setCharacterSender(LwjglCharSender())

        // 1.13+ 必须开输入队列模式，且要在游戏启动前（Pojav: isInputStackCall = versionInfo.arguments != null）
        try {
            CallbackBridge.nativeSetUseInputStackQueue(true)
        } catch (e: Throwable) {
            android.util.Log.w("GameActivity", "nativeSetUseInputStackQueue 失败", e)
        }

        // ── 游戏内 Compose MD3 覆盖层（菜单 / 快捷设置 / 性能 / 联机）────────
        gameMenuItems = entriesOf(R.array.menu_ingame, GAME_MENU_ICONS)
        findViewById<FrameLayout?>(R.id.content_frame)?.let { host ->
            val overlayView = ComposeView(this).apply {
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
                setContent {
                    QookiXTheme {
                        InGameOverlayHost(
                            panel = activeOverlayPanel.value,
                            gameEntries = gameMenuItems,
                            perfEntries = perfMenuItems.value,
                            editorEntries = editorMenuItems,
                            quickSnapshot = quickSettingsSnapshot.value,
                            filesDir = filesDir,
                            onDismiss = { activeOverlayPanel.value = InGamePanel.None },
                            onGameEntryClick = ::handleGameMenuClick,
                            onPerfEntryClick = ::handlePerfMenuClick,
                            onEditorEntryClick = ::handleEditorMenuClick,
                            onResolutionChanged = {
                                minecraftGLView.refreshSize()
                                mHotbarView.onResolutionChanged()
                            },
                            onGyroStateChanged = {
                                mGyroControl?.updateOrientation()
                                if (LauncherPreferences.PREF_ENABLE_GYRO) mGyroControl?.enable()
                                else mGyroControl?.disable()
                            },
                            onPerfChanged = { mPerfOverlay?.applyStyle() },
                            onDrawerStyleChanged = { mDrawerPullButton.applyStyle() },
                            onPickMenuIcon = { pickMenuIconLauncher.launch("image/*") },
                            onResetMenuIcon = { DrawerPullButton.resetCustomIcon(this@GameActivity); mDrawerPullButton.applyStyle() },
                        )
                    }
                }
            }
            host.addView(
                overlayView,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                ),
            )
        }
        mControlLayout.setVisibilityListener {
            if (!isInEditor) syncControlMenuHandle()
        }
        minecraftGLView.setCapturedPointerInputListener {
            mControlLayout.setExternalInput(ControlInputSource.SOURCE_MOUSE)
        }
        drawerLayout.closeDrawers()

        // ── Surface 就绪 → 启动 JVM ─────────────────────────────────────────
        // ⚠️ 这个回调**不在主线程**：`MinecraftGLSurface.realStart()` 专门新起了一条
        // "JVM Main thread" 去调 `isReady()`（MinecraftGLSurface.java:652-663）。
        // 而回调里要改 StartupOverlay 的 visibility / setText —— 在非 UI 线程碰 View 会走
        // `ViewRootImpl.checkThread()`：父容器当时恰好有待处理布局时被跳过、否则直接
        // `CalledFromWrongThreadException`。异常还会打断整个回调，后面的
        // `startGameOnce()` 根本执行不到（表现就是「点了启动没反应」）。
        // 所以这里只登记「回到主线程再干活」，实际动作见 [onGameSurfaceReady]。
        minecraftGLView.setSurfaceReadyListener {
            minecraftGLView.post { onGameSurfaceReady() }
        }

        // isAlreadyRunning：JVM 可能还在后台跑（用户之前退到启动器但没杀进程），
        // 这时只重绑 Surface，不再启动一次。Pojav 用 GameService.LocalBinder.isActive 判断，
        // QookiX 直接问 Rust 侧的游戏状态。
        val alreadyRunning = TauriBridge.isGameRunning()
        touchpad?.let { minecraftGLView.start(alreadyRunning, it) }
            ?: run {
                android.util.Log.e("GameActivity", "touchpad 未绑定，无法启动渲染面")
                finishAndRemoveTask()
            }
    }

    /**
     * Surface 就绪之后的启动动作（**必须在主线程**，由 [onCreate] 里的
     * `setSurfaceReadyListener` 转发过来 —— 原始回调跑在 "JVM Main thread" 上）。
     */
    private fun onGameSurfaceReady() {
        // 虚拟鼠标按偏好预开启（Pojav: 启动前 setup virtual mouse）
        if (LauncherPreferences.PREF_VIRTUAL_MOUSE_START) {
            touchpad?.switchState()
        }
        // 只有「这次真的要起一个新的游戏进程」才显示启动浮层；
        // 复用后台还在跑的 JVM 时（alreadyRunning）直接不显示。
        val freshStart = try {
            !TauriBridge.isGameRunning()
        } catch (e: Throwable) {
            android.util.Log.w(TAG, "查询游戏状态失败，按新启动处理", e)
            true
        }
        startupOverlay?.let { overlay ->
            if (freshStart) {
                overlay.start(File(filesDir, "logs/launch-$instanceId.log"))
            } else {
                overlay.hideNow()
            }
        }
        startGameOnce()
    }

    /** 视图绑定（Pojav `MainActivity.bindValues` 的等价物，id 完全沿用上游布局）。 */
    private fun bindValues() {
        mControlLayout = findViewById(R.id.main_control_layout)
        minecraftGLView = findViewById(R.id.main_game_render_view)
        touchpad = findViewById(R.id.main_touchpad)
        drawerLayout = findViewById(R.id.main_drawer_options)
        loggerView = findViewById(R.id.mainLoggerView)
        // 游戏内「日志输出」面板跟随 **Rust** 写的启动日志。
        // 不要再改回 `Logger.setLogListener` —— 那套走 fd1/2 自建管道，会被 Rust 的
        // redirect_output 顶掉写端，回调永远不触发（面板恒空）。详见 LoggerView 的类注释。
        loggerView.setLogFile(File(filesDir, "logs/launch-$instanceId.log"))
        touchCharInput = findViewById(R.id.mainTouchCharInput)
        mDrawerPullButton = findViewById(R.id.drawer_button)
        mHotbarView = findViewById(R.id.hotbar_view)
    }

    /**
     * 把 Pojav 的字符串数组与 QookiX 的图标一一配对。
     *
     * 文案仍取上游数组（`menu_ingame` / `menu_customcontrol`，含 zh-rCN 翻译），
     * 这样点击回调的 position 语义与 Pojav 完全一致。
     */
    private fun entriesOf(arrayRes: Int, icons: IntArray): List<MenuEntry> =
        QookixMenuAdapter.entriesOf(this, arrayRes, icons)

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // 布局完成后再取显示度量，否则刘海/窗口尺寸都是错的
        LauncherPreferences.computeNotchSize(this)
        mControlLayout.post {
            // 用 updateWindowSize 而不是 getDisplayMetrics：前者把**当前视口**尺寸
            // （沉浸式下就是整块屏 2400）写进 CallbackBridge.physicalWidth/Height，
            // 控制按钮的 ${screen_width}/${right} 由它算出来。getDisplayMetrics 只更新
            // 缓存、不写基线，而且按 Pojav 语义扣了刘海宽度（2400 → 2277），
            // 靠右的按钮会整体左移 123px（「右侧空一块」）。
            Tools.updateWindowSize(this)
            loadControls()
        }
    }

    /**
     * 加载控制布局。默认走 `LauncherPreferences.PREF_DEFAULTCTRL_PATH`
     * （首次运行 / 皮肤版本升级时由 [ControlLayoutSeed.ensure] 写入内置布局）；
     * 失败则回落默认布局，绝不因为一个坏 JSON 就起不来游戏。
     */
    private fun loadControls() {
        ControlLayoutSeed.ensure(this)
        try {
            mControlLayout.loadLayout(LauncherPreferences.PREF_DEFAULTCTRL_PATH)
        } catch (e: IOException) {
            android.util.Log.w("GameActivity", "控制布局加载失败，改用默认布局", e)
            try {
                mControlLayout.loadLayout(Tools.CTRLDEF_FILE)
            } catch (io: Throwable) {
                Tools.showError(this, io)
            }
        } catch (th: Throwable) {
            Tools.showError(this, th)
        }
        mControlLayout.setControlVisible(true)
        syncControlMenuHandle()
    }

    // ------------------------------------------------------------------ 游戏启动

    private fun startGameOnce() {
        if (gameStarted) return
        gameStarted = true

        if (TauriBridge.isGameRunning()) {
            android.util.Log.i("GameActivity", "JVM 已在运行，仅重新绑定 Surface")
            return
        }

        // Ensure non-zero dimensions reach glfwstub even if surface callback hasn't fired yet.
        val dm = resources.displayMetrics
        val surfW = if (CallbackBridge.windowWidth > 0) CallbackBridge.windowWidth else (minecraftGLView.width.takeIf { it > 0 } ?: dm.widthPixels.coerceAtLeast(1))
        val surfH = if (CallbackBridge.windowHeight > 0) CallbackBridge.windowHeight else (minecraftGLView.height.takeIf { it > 0 } ?: dm.heightPixels.coerceAtLeast(1))
        TauriBridge.setSurfaceSize(surfW, surfH)

        lifecycleScope.launch {
            val exitCode = withContext(Dispatchers.IO) {
                TauriBridge.launchGame(instanceId, accountUuid)
            }
            if (exitCode != 0) showCrashDialog(exitCode) else finishAndRemoveTask()
        }
    }

    // ------------------------------------------------------------------ 游戏内菜单

    /** 抽屉入口：弹出 Compose MD3 游戏内覆盖菜单。 */
    override fun onClickedMenu() {
        activeOverlayPanel.value = if (isInEditor) InGamePanel.EditorMenu else InGamePanel.Menu
    }

    private fun handleGameMenuClick(position: Int) {
        if (position == -1) {
            backToGameMenu()
            return
        }
        activeOverlayPanel.value = InGamePanel.None
        when (position) {
            0 -> dialogForceClose()
            1 -> openLogOutput()
            2 -> dialogSendCustomKey()
            3 -> openQuickSettings()
            4 -> openCustomControls()
            5 -> takeScreenshot()
            6 -> openPerfMenu()
            7 -> openTerracottaPanel()
            8 -> activeOverlayPanel.value = InGamePanel.QuickInput
        }
    }

    private fun handlePerfMenuClick(position: Int) {
        when (position) {
            0 -> {
                togglePerfPanel()
                perfMenuItems.value = perfMenuEntries()
            }
            1 -> openPerfSettings()
            2 -> backToGameMenu()
        }
    }

    private fun buildSyncedEditorMenu(): List<MenuEntry> = listOf(
        MenuEntry(getString(R.string.qk_menu_section_edit), 0, true, -1),
        MenuEntry(getString(R.string.qk_control_add_widget), R.drawable.ic_qk_plus, false, 1),
        MenuEntry(getString(R.string.qk_control_scene), R.drawable.ic_qk_sliders, false, 2),
        MenuEntry(getString(R.string.qk_control_groups), R.drawable.ic_qk_gamepad, false, 3),
        MenuEntry(getString(R.string.qk_control_styles), R.drawable.ic_qk_star, false, 4),
        MenuEntry(getString(R.string.qk_menu_section_layout), 0, true, -1),
        MenuEntry(getString(R.string.qk_control_save), R.drawable.ic_qk_save, false, 5),
        MenuEntry(getString(R.string.qk_control_load), R.drawable.ic_qk_folder, false, 6),
        MenuEntry(getString(R.string.qk_control_select_default), R.drawable.ic_qk_star, false, 7),
        MenuEntry(getString(R.string.qk_control_export), R.drawable.ic_qk_share, false, 8),
        MenuEntry(getString(R.string.qk_control_exit_editor), R.drawable.ic_qk_close, false, 9),
    )

    private fun handleEditorMenuClick(position: Int) {
        val entry = editorMenuItems.getOrNull(position) ?: return
        if (entry.isHeader) return
        when (entry.id) {
            1 -> { activeOverlayPanel.value = InGamePanel.None; ControlEditorActions.showAddWidgetDialog(mControlLayout) }
            2 -> { activeOverlayPanel.value = InGamePanel.None; ControlSceneDialog.show(mControlLayout) }
            3 -> { activeOverlayPanel.value = InGamePanel.None; ControlGroupDialog.show(mControlLayout) }
            4 -> { activeOverlayPanel.value = InGamePanel.None; ControlStyleDialog.show(mControlLayout) }
            5 -> mControlLayout.openSaveDialog()
            6 -> mControlLayout.openLoadDialog()
            7 -> mControlLayout.openSetDefaultDialog()
            8 -> ControlEditorActions.exportLayout(this, mControlLayout)
            9 -> mControlLayout.askToExit(this)
        }
    }

    /**
     * 游戏内截图。
     *
     * 为什么需要：手机上没有 F2，抽屉里也没有入口 —— 于是 `<实例目录>/screenshots/`
     * 永远是空的，实例详情里的「截图」tab 永远没东西看。
     * 这里等价于按一下 F2：Minecraft 自己的截图逻辑会把图写进 screenshots/。
     *
     * 走 `CallbackBridge.sendKeyPress` 而不是自己去抓帧/写文件，是为了复用游戏内
     * 已经绑定的截图键位（玩家改过键位也照样有效），也不用关心渲染后端是 GL4ES 还是 Vulkan。
     */
    private fun takeScreenshot() {
        try {
            // GLFW_KEY_F2 在 LwjglGlfwKeycode 里是 short，sendKeyPress 收 int
            CallbackBridge.sendKeyPress(LwjglGlfwKeycode.GLFW_KEY_F2.toInt())
            Toast.makeText(
                this,
                "已触发截图（保存在实例目录的 screenshots 文件夹）",
                Toast.LENGTH_SHORT
            ).show()
        } catch (e: Throwable) {
            android.util.Log.w("GameActivity", "触发截图失败", e)
            Toast.makeText(this, "截图失败：${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openLogOutput() {
        loggerView.visibility = View.VISIBLE
    }

    /** Pojav `MainActivity.dialogSendCustomKey()`：把按键表列出来直接发。 */
    private fun dialogSendCustomKey() {
        AlertDialog.Builder(this, R.style.QookixAlertDialog)
            .setTitle(R.string.control_customkey)
            .setItems(EfficientAndroidLWJGLKeycode.generateKeyName()) { _, position ->
                EfficientAndroidLWJGLKeycode.execKeyIndex(position)
            }
            .show()
    }

    /** 打开 Compose MD3 快捷设置面板（记录快照用于取消回滚）。 */
    private fun openQuickSettings() {
        quickSettingsSnapshot.value = QuickSettingsSnapshot()
        activeOverlayPanel.value = InGamePanel.QuickSettings
    }

    /** 性能小窗：可拖动、可收起，只占自己那一小块。 */
    private fun togglePerfPanel() {
        val overlay = mPerfOverlay ?: PerfOverlayView(this).also { mPerfOverlay = it }
        if (overlay.parent != null) {
            mControlLayout.removeView(overlay)
        } else {
            // 必须显式给 WRAP_CONTENT：默认布局参数会把小窗撑满整个
            // ControlLayout，背景的半透明黑就成了全屏遮罩，触摸也全被它吃掉
            mControlLayout.addView(
                overlay,
                android.widget.FrameLayout.LayoutParams(
                    android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                    android.widget.FrameLayout.LayoutParams.WRAP_CONTENT
                )
            )
            overlay.bringToFront()
            overlay.applyStyle()
        }
        // 记住开关状态，下次进游戏自动恢复
        getSharedPreferences(PerfOverlayView.PREFS_NAME, MODE_PRIVATE).edit()
            .putBoolean(PerfOverlayView.KEY_ENABLED, overlay.parent != null)
            .apply()
    }

    private fun perfMenuEntries(): List<MenuEntry> {
        val showing = mPerfOverlay?.parent != null
        return listOf(
            MenuEntry(
                getString(if (showing) R.string.perf_hide else R.string.perf_show),
                R.drawable.ic_qk_speed
            ),
            MenuEntry(getString(R.string.perf_settings), R.drawable.ic_qk_sliders),
            MenuEntry(getString(R.string.perf_back), R.drawable.ic_qk_close)
        )
    }

    private fun openPerfMenu() {
        perfMenuItems.value = perfMenuEntries()
        mDrawerPullButton.visibility = View.VISIBLE
        activeOverlayPanel.value = InGamePanel.PerfMenu
    }

    private fun backToGameMenu() {
        syncControlMenuHandle()
        activeOverlayPanel.value = InGamePanel.Menu
    }

    private fun openTerracottaPanel() {
        activeOverlayPanel.value = InGamePanel.Terracotta
    }

    private fun openPerfSettings() {
        activeOverlayPanel.value = InGamePanel.PerfSettings
    }

    /** 打开布局编辑器 Compose 菜单。 */
    private fun openCustomControls() {
        mControlLayout.setModifiable(true)
        mDrawerPullButton.visibility = View.VISIBLE
        isInEditor = true
        activeOverlayPanel.value = InGamePanel.EditorMenu
    }

    /** Pojav `MainActivity.exitEditor()`：丢弃编辑内容并重新加载布局。 */
    override fun exitEditor() {
        try {
            mControlLayout.loadLayout(null as CustomControls?)
            mControlLayout.setModifiable(false)
            System.gc()
            // 那份布局可能已经不在了（用户在启动器里删过 / 改过名）→ 退回内置默认，
            // 别在游戏里弹一个「文件不存在」的报错框挡住界面。
            val want = LauncherPreferences.PREF_DEFAULTCTRL_PATH
            mControlLayout.loadLayout(
                if (want != null && File(want).isFile) want else Tools.CTRLDEF_FILE
            )
        } catch (e: Throwable) {
            Tools.showError(this, e)
        }
        activeOverlayPanel.value = InGamePanel.None
        syncControlMenuHandle()
        isInEditor = false
    }

    private fun syncControlMenuHandle() {
        mDrawerPullButton.visibility = if (mControlLayout.hasMenuButton()) View.GONE else View.VISIBLE
    }

    /** 「强制关闭游戏」：先让 Rust 优雅结束 JVM（要落存档），再退界面。 */
    private fun dialogForceClose() {
        AlertDialog.Builder(this, R.style.QookixAlertDialog)
            .setMessage(R.string.mcn_exit_confirm)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) { TauriBridge.killGame() }
                    // 同 startGameOnce：退出就收掉任务卡片，别让它变成「点一下又开一局」
                    finishAndRemoveTask()
                }
            }
            .show()
    }

    // ------------------------------------------------------------------ 按键

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (this::mControlLayout.isInitialized && ControlInputSource.beginsTouch(event)) mControlLayout.setExternalInput(false)
        else trackExternalMotion(event)
        return super.dispatchTouchEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        trackExternalMotion(event)
        return super.dispatchGenericMotionEvent(event)
    }

    private fun trackExternalMotion(event: MotionEvent) {
        if (this::mControlLayout.isInitialized) {
            // 区分鼠标与手柄：手柄可以选择「不隐藏触控键」（ZL2 的 hideWhenGamepad）
            val kind = ControlInputSource.motionKind(event)
            if (kind != ControlInputSource.SOURCE_NONE) mControlLayout.setExternalInput(kind)
        }
    }

    /**
     * 照 Pojav `MainActivity.dispatchKeyEvent`：
     * 编辑模式下返回键 = 询问是否退出编辑；否则交给 [MinecraftGLSurface.processKeyEvent]，
     * 未被消费的返回键映射成 `GLFW_KEY_ESCAPE` 送给游戏（游戏内表现为打开暂停菜单）。
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (isInEditor) {
            if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                if (event.action == KeyEvent.ACTION_DOWN) {
                    // **逐层退出**，与上面 `onBackPressedDispatcher` 回调同一套逻辑。
                    //
                    // 这条是**物理返回键**的通路：它会 `return true` 把事件吃掉，
                    // 根本走不到 dispatcher —— 所以两处必须都改，否则「手势返回能逐层退、
                    // 按返回键却直接弹『确定要离开』并退掉整个编辑器」。
                    // （2026-10-08 用户反馈：在颜色面板里按返回键退不出来。）
                    if (!mControlLayout.collapseEditLayers()) mControlLayout.askToExit(this)
                }
                return true
            }
            return super.dispatchKeyEvent(event)
        }
        if (ControlInputSource.isExternalKey(event))
            mControlLayout.setExternalInput(ControlInputSource.SOURCE_MOUSE)
        val handleEvent = minecraftGLView.processKeyEvent(event)
        if (!handleEvent) {
            if (event.keyCode == KeyEvent.KEYCODE_BACK && touchCharInput?.isEnabled != true) {
                if (event.action != KeyEvent.ACTION_UP) return true
                CallbackBridge.sendKeyPress(LwjglGlfwKeycode.GLFW_KEY_ESCAPE.toInt())
                return true
            }
        }
        return handleEvent
    }

    // ------------------------------------------------------------------ 生命周期（GLFW 窗口属性）

    /**
     * 切后台 / 锁屏 / 切应用时把 GLFW 窗口标记为「不可见」。
     *
     * 注意：这与 Pojav 完全一致 —— Pojav 在 `onStop` 里**同样**置 `GLFW_VISIBLE=0`。
     * 黑屏的真正原因不在这个 flag，而在渲染面：
     * 回前台时必须拿到**新的** Android Surface 并重新 `setupBridgeWindow`，
     * 原生侧才会做 `eglMakeCurrent` 切换（`gl_bridge.c` 的 `gl_swap_surface`）。
     * QookiX 旧实现用 TextureView 且回前台从不重绑，于是 EGLSurface 一直指向死掉的窗口。
     * 现在由 [MinecraftGLSurface] 的 SurfaceView 路径覆盖（`surfaceCreated` 里重绑）。
     */
    override fun onStart() {
        super.onStart()
        setWindowAttrib(LwjglGlfwKeycode.GLFW_VISIBLE, 1)
    }

    override fun onStop() {
        setWindowAttrib(LwjglGlfwKeycode.GLFW_VISIBLE, 0)
        super.onStop()
    }

    /**
     * 复用实例时系统把新 Intent 交到这里。
     *
     * 场景：启动器「换版本」后进程重启，系统可能把旧任务恢复出来 → 新 Intent 落在这个
     * 被复用的实例上（本类原先没有重写这个方法，于是目标实例被悄悄忽略 ✗，实测踩过）。
     * 这里采信新的目标实例：本进程**还没起 JVM** 就按新实例重来；已经在跑则只记日志
     * （一个进程只能有一个游戏 JVM，换版本由启动器侧的「先结束再启动」负责）。
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val newId = intent.getStringExtra(EXTRA_INSTANCE_ID) ?: return
        if (newId == instanceId) return
        android.util.Log.i("GameActivity", "复用实例上收到新目标实例：$instanceId → $newId")
        setIntent(intent)
        instanceId = newId
        accountUuid = intent.getStringExtra(EXTRA_ACCOUNT_UUID).orEmpty()
        val running = try {
            TauriBridge.isGameRunning()
        } catch (e: Throwable) {
            android.util.Log.w("GameActivity", "查询游戏状态失败，按在运行处理", e)
            true
        }
        if (!running) {
            gameStarted = false   // 让 startGameOnce() 用新实例再跑一遍
            // recreate() 会重走 onCreate，那里要凭条才肯启动 —— 这是用户明确点的换版本，
            // 所以补一张新凭条（否则会被当成「多任务里点回来的旧卡片」直接收掉）。
            markLaunchRequest(this, newId)
            recreate()
        }
    }

    override fun onResume() {
        super.onResume()
        if (LauncherPreferences.PREF_ENABLE_GYRO) mGyroControl?.enable()
        // SDL（26.3+）是嵌入使用的：surface 销毁时它把渲染线程暂停了（PAUSED），
        // 回到前台必须显式恢复，否则就是"进程活着但画面全黑"（锁屏/切任务回来的黑屏）。
        if (MinecraftGLSurface.sdlEnabled) SDLActivity.notifyAppResume()
        // 自愈看门狗：SDL 有时会继续往已死的渲染目标上画（表现=切回来全黑且不自恢复）。
        // 它盯着原生侧的出帧快照，发现"曾经出过帧但现在 1.2 秒没动静"就重绑一次 Surface。
        MinecraftGLSurface.startRenderWatchdog(this)
        setWindowAttrib(LwjglGlfwKeycode.GLFW_HOVERED, 1)
        // 启动游戏时触摸序列可能跨 Activity 断裂，留下孤立 DOWN → 300ms 后
        // 长按手势发出一个永不释放的左键（无人操作却一直挖方块）。
        // 窗口拿到焦点时统一清一次，见 MinecraftGLSurface.releaseAllInput()。
        if (this::minecraftGLView.isInitialized) minecraftGLView.releaseAllInput()
        if (this::mHotbarView.isInitialized) mHotbarView.onResolutionChanged()
    }

    // ── 游戏放大镜 ──────────────────────────────────────────────────
    //
    // 监听 IME insets：弹出就显示、收起就隐藏。面板挂在 content_frame 上
    //（和 StartupOverlay / ControlLayout 同级），所以盖在游戏画面之上。

    private var magnifier: GameMagnifierView? = null
    private var magnifierRoot: FrameLayout? = null

    private fun setupGameMagnifier(root: FrameLayout) {
        magnifierRoot = root
        val prefs = getSharedPreferences(GameMagnifierView.PREFS, MODE_PRIVATE)
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            val wantIt = ime > 0 && prefs.getBoolean(GameMagnifierView.KEY_ON_IME, true)
            if (wantIt) showMagnifier(root, ime) else hideMagnifier()
            insets
        }
    }

    private fun showMagnifier(root: FrameLayout, imeBottomPx: Int) {
        if (!this::minecraftGLView.isInitialized) return
        val dm = resources.displayMetrics
        val w = (dm.widthPixels - dp(16)).coerceAtLeast(dp(120))
        val h = (dm.heightPixels * 0.24f).toInt()
        val view = magnifier ?: GameMagnifierView(this).also {
            it.visibility = View.GONE
            // 用户在 ⋮ 菜单里关掉「输入时自动显示」→ 立刻收起，别等到下次弹键盘
            it.onAutoShowDisabled = { hideMagnifier() }
            // 菜单关掉后输入法可能已经退了 —— 重新看一眼再决定收不收
            it.onMenuDismissed = { recheckMagnifierIme() }
            root.addView(
                it,
                FrameLayout.LayoutParams(w, h).apply {
                    gravity = android.view.Gravity.BOTTOM or android.view.Gravity.START
                    marginStart = dp(8)
                },
            )
            magnifier = it
        }
        (view.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
            lp.width = w
            lp.height = h
            lp.bottomMargin = imeBottomPx + dp(8)
            view.layoutParams = lp
        }
        view.bind(minecraftGLView.getRenderView())
        if (view.visibility != View.VISIBLE) {
            view.visibility = View.VISIBLE
            view.start()
        }
    }

    /**
     * ⋮ 菜单期间 `PopupMenu` 会抢焦点、输入法随之后退（IME insets 归零），
     * 菜单关掉后要重新看一眼：真退了就收面板，没退就保持显示。
     */
    private fun recheckMagnifierIme() {
        val root = magnifierRoot ?: return
        val insets = androidx.core.view.ViewCompat.getRootWindowInsets(root) ?: return
        val ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
        if (ime <= 0) hideMagnifier() else showMagnifier(root, ime)
    }

    private fun hideMagnifier() {
        val v = magnifier ?: return
        // 菜单开着时不能收：会连菜单一起消失（见 isMenuOpen 的注释）
        if (v.isMenuOpen) return
        v.stop()
        if (v.visibility != View.GONE) v.visibility = View.GONE
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    override fun onPause() {
        // 放大镜别在后台继续抓帧（PixelCopy 每 110ms 一次，纯浪费）
        magnifier?.stop()
        mGyroControl?.disable()
        if (this::mControlLayout.isInitialized) mControlLayout.releaseHeldControls()
        // 切后台必然不该继续按住鼠标键（否则回来时玩家还在自动挥手/挖方块）
        if (this::minecraftGLView.isInitialized) minecraftGLView.releaseAllInput()
        // 游戏还抓着鼠标时先发一个 Esc：让它释放鼠标并进入暂停菜单，
        // 同时单机存档顺带自动暂停。缺了这一步，回来时游戏状态是乱的。
        if (CallbackBridge.isGrabbing()) {
            CallbackBridge.sendKeyPress(LwjglGlfwKeycode.GLFW_KEY_ESCAPE.toInt())
        }
        if (activeOverlayPanel.value == InGamePanel.QuickSettings) {
            quickSettingsSnapshot.value.restore(
                onResolutionChanged = {
                    minecraftGLView.refreshSize()
                    mHotbarView.onResolutionChanged()
                },
                onGyroStateChanged = {
                    mGyroControl?.updateOrientation()
                    if (LauncherPreferences.PREF_ENABLE_GYRO) mGyroControl?.enable()
                    else mGyroControl?.disable()
                },
            )
            activeOverlayPanel.value = InGamePanel.None
        }
        // 同步把 SDL 渲染线程暂停（surface 马上要销毁，别让它继续画）。
        if (MinecraftGLSurface.sdlEnabled) SDLActivity.notifyAppPause()
        MinecraftGLSurface.stopRenderWatchdog()
        setWindowAttrib(LwjglGlfwKeycode.GLFW_HOVERED, 0)
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus && this::mControlLayout.isInitialized) mControlLayout.releaseHeldControls()
        // 从别的窗口（对话框/分屏切回）拿回焦点时，SDL 状态机也要恢复——
        // 它的暂停条件里包含失去焦点。
        if (hasFocus && MinecraftGLSurface.sdlEnabled) SDLActivity.notifyAppResume()
        // 26.3：SDL 是嵌入使用的，GameActivity 不是 SDLActivity，焦点变化不会自动转发。
        // 不转发的话，切后台/被对话框抢焦点后 SDL 收不到 FOCUS_GAINED，
        // 游戏会认为窗口失活（hover 失效、部分点击被吞）。
        if (MinecraftGLSurface.sdlEnabled) runCatching { SDLActivity.nativeFocusChanged(hasFocus) }
        // 焦点变化（含 Activity 刚创建拿到焦点）同样清一次残留输入：
        // 对话框、分屏、通知栏下拉都可能让 ACTION_UP 送不到游戏窗口。
        if (this::minecraftGLView.isInitialized) minecraftGLView.releaseAllInput()
        if (hasFocus && this::mHotbarView.isInitialized) mHotbarView.onResolutionChanged()
    }

    override fun onPostResume() {
        super.onPostResume()
        // 从后台/其他界面回来时系统栏可能已被恢复，重新应用沉浸式
        applyImmersiveMode()
        // Pojav 同款：延迟重算一次窗口尺寸。切前台后 View 尺寸可能刚变化，
        // 不重算的话画面会被拉伸或者停在旧分辨率（表现为「回来一片黑」）。
        mControlLayout.postDelayed({ minecraftGLView.refreshSize() }, 500)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        mGyroControl?.updateOrientation()
        mControlLayout.requestLayout()
        mControlLayout.post {
            minecraftGLView.refreshSize()
            Tools.updateWindowSize(this)
            mControlLayout.refreshControlButtonPositions()
        }
    }

    override fun onDestroy() {
        android.util.Log.i("QookixLaunch", "GameActivity onDestroy this=${System.identityHashCode(this)}")

        super.onDestroy()
        // 浮层里的 Handler 必须停掉，否则泄漏 Activity
        try {
            startupOverlay?.stop()
        } catch (_: Throwable) {
        }
        startupOverlay = null
        try {
            CallbackBridge.removeGrabListener(touchpad)
            CallbackBridge.removeGrabListener(minecraftGLView)
        } catch (_: Throwable) {
        }
        GameService.stop(this)
        touchCharInput = null
        touchpad = null
    }

    private fun setWindowAttrib(attrib: Int, value: Int) {
        try {
            // 原生实现在 libpojavexec.so：把属性写进 JVM 侧 GLFW 的 windowAttribs。
            // 游戏还没显示窗口时它是空操作（pojav_environ->showingWindow == 0）。
            CallbackBridge.nativeSetWindowAttrib(attrib, value)
        } catch (_: Throwable) {
            // 原生库还没加载时忽略（比如游戏还没启动）
        }
    }

    // ------------------------------------------------------------------ 沉浸式全屏

    private val immersiveFlags = (
        View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            or View.SYSTEM_UI_FLAG_FULLSCREEN
            or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
        )

    /**
     * 把历史遗留的 [LEGACY_PREF_NAME] 偏好合并进 [PREF_NAME]。
     *
     * 早期版本游戏侧读的是 `pojav_prefs`、启动器设置页写的是 `launcher_preferences`，
     * 两个文件互不相见（见 [PREF_NAME] 的说明）。统一文件名后，首次运行把老文件里
     * **新文件还没有** 的键搬过来 —— 只补缺、不覆盖，用户之前在设置页里的选择优先。
     */
    private fun migrateLegacyPrefs() {
        val legacy = getSharedPreferences(LEGACY_PREF_NAME, MODE_PRIVATE)
        if (legacy.all.isEmpty()) return
        val target = getSharedPreferences(PREF_NAME, MODE_PRIVATE)
        val editor = target.edit()
        var moved = 0
        for ((key, value) in legacy.all) {
            if (target.contains(key)) continue
            when (value) {
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
                is Long -> editor.putLong(key, value)
                is Float -> editor.putFloat(key, value)
                is String -> editor.putString(key, value)
                else -> {}
            }
            moved++
        }
        if (moved > 0) {
            editor.apply()
            Log.i(TAG, "已从 $LEGACY_PREF_NAME 合并 $moved 项偏好到 $PREF_NAME")
        }
    }

    /**
     * 进入沉浸式全屏，与 PojavLauncher 的 `Tools.setFullscreen` 一致。
     *
     * 为什么要注册 `OnSystemUiVisibilityChangeListener` 反复设置：用户从底部/顶部边缘
     * 滑出系统栏后，系统会**清掉**这些 flag，不重新设置就永久退回「有导航条」状态。
     * Pojav 正是靠这个监听器恢复的（API 30+ 改由 `WindowInsetsControllerCompat` 负责）。
     *
     * 刘海/挖孔照抄 Pojav 的 `Tools.ignoreNotch`：`SHORT_EDGES` 让内容铺满挖孔区域，
     * 否则横屏时那一条会被裁掉（表现为屏幕一侧的黑边）。
     */
    private fun applyImmersiveMode() {
        // 刘海按用户的「忽略刘海」开关**双向分派**（问题清单 P0-13）：
        // 开 → SHORT_EDGES（内容铺满挖孔区）；关 → NEVER（不与挖孔区重叠）。
        // 之前无论开关都写死 SHORT_EDGES，而窗口尺寸那边又按「刘海不算」扣宽，
        // 导致坐标系与可视区不一致。
        // 键名与设置页写入的 `ignoreNotch` 一致（历史上这里写的是 `ignore_notch`，
        // 与启动器设置页的驼峰键对不上 → 开关一直无效）。同时兼容读取老键名。
        val prefs = getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val ignoreNotch = prefs.getBoolean(
            "ignoreNotch",
            prefs.getBoolean("ignore_notch", false)
        )

        // API 30+ 用 WindowInsetsControllerCompat：`systemUiVisibility` 自 API 30 起废弃，
        // Android 15+ 强制 edge-to-edge 后不再可靠（问题清单 P1-26）。
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val attrs = window.attributes
            attrs.layoutInDisplayCutoutMode = if (ignoreNotch) {
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            } else {
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_NEVER
            }
            window.attributes = attrs
        }

        // Android 10+ 的「系统栏对比度保护」：手势导航时系统会在底部导航条区域
        // 叠一层半透明黑，游戏里就表现为「底部一条黑的把画面盖住」。关掉它。
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
            window.isStatusBarContrastEnforced = false
        }
        // API 30 以下由旧的 flag 体系兜底（30+ 已交给上面的 controller）
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            val decor = window.decorView
            decor.setOnSystemUiVisibilityChangeListener { visibility ->
                if (visibility and View.SYSTEM_UI_FLAG_FULLSCREEN == 0) {
                    decor.systemUiVisibility = immersiveFlags
                }
            }
            decor.systemUiVisibility = immersiveFlags
        }
        window.setFlags(
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        )
    }

    /**
     * 一次性视口诊断（真机排查用，`adb logcat -s QookiXGame`）。
     *
     * 需要它是因为 `SDL: Window size: 2277x1080` 与 `Device size: 2400x1080` 的差额
     * 有两种可能：导航栏把 Surface 挤窄了，或者有人把「真实屏宽 − 刘海宽度」当成了窗口宽度。
     * 这里把 decor / content_frame / GL 视图 / systemBars insets / 控制基线一次性打全，
     * 差 123px 到底是哪一种当场就能判出来（本机实测 decor=2400、insets 全 0，
     * 2277 = 2400 − 123 是挖孔宽度，跟导航栏无关）。
     */
    private fun logViewportDiagnostics() {
        try {
            val decor = window.decorView
            val bars = decor.rootWindowInsets?.let { raw ->
                WindowInsetsCompat.toWindowInsetsCompat(raw, decor)
                    .getInsets(WindowInsetsCompat.Type.systemBars())
            }
            val content = findViewById<FrameLayout>(R.id.content_frame)
            Log.i(
                TAG,
                "视口诊断: decor=${decor.width}x${decor.height}" +
                    " content=${content.width}x${content.height}" +
                    " gl=${minecraftGLView.width}x${minecraftGLView.height}" +
                    " systemBars=" + (
                        bars?.let { "${it.left}/${it.top}/${it.right}/${it.bottom}" } ?: "n/a"
                        ) +
                    " controlBase=${CallbackBridge.physicalWidth}x${CallbackBridge.physicalHeight}"
            )
        } catch (t: Throwable) {
            Log.w(TAG, "视口诊断失败", t)
        }
    }

    // ------------------------------------------------------------------ 崩溃诊断

    private fun showCrashDialog(exitCode: Int) {
        val saved = dumpDiagnostics()
        AlertDialog.Builder(this, R.style.QookixAlertDialog)
            .setTitle("游戏异常退出（退出码 $exitCode）")
            .setMessage(
                saved
                    ?: "无法读取日志，可用 adb logcat 查看（游戏崩溃时会保存崩溃报告到实例目录 crash-reports/）"
            )
            .setCancelable(false)
            .setPositiveButton("知道了") { _, _ ->
                // 游戏 JVM 在同一进程里只能启动一次：确认看完崩溃信息后再重启进程回到启动器。
                com.zhayi.qookix.services.GameGuardService.restartLauncherProcess(this)
            }
            .show()
    }

    /**
     * 把游戏日志 / 崩溃报告 / 启动失败原因复制到外部私有目录
     * （`Android/data/com.zhayi.qookix/files/diagnostics/`），
     * 这样不用 adb 也能用文件管理器取出来发给开发者。
     *
     * 具体实现在 [dumpGameDiagnostics]（这个类已经太长，体量闸门会拦）。
     */
    private fun dumpDiagnostics(): String? = dumpGameDiagnostics(this, instanceId)

    /** SDL 消息框桥接（必须在 GameActivity 类作用域内，供 SDL JNI 查实例方法）。 */
    fun messageboxShowMessageBox(
        flags: Int,
        title: String?,
        message: String?,
        buttonFlags: IntArray?,
        buttonIds: IntArray?,
        buttonTexts: Array<String>?,
        colors: IntArray?,
    ): Int {
        android.util.Log.i(
            "GameActivity",
            "SDL messagebox: title=$title message=$message " +
                "buttons=${buttonTexts?.joinToString("/")}",
        )
        return buttonIds?.firstOrNull() ?: -1
    }
}




