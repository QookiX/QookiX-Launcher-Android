package org.lwjgl.glfw;

import com.zhayi.qookix.nativebridge.PojavShim;
import net.kdt.pojavlaunch.*;
import net.kdt.pojavlaunch.customcontrols.gamepad.direct.DirectGamepadEnableHandler;

import android.content.*;
import android.util.Log;
import android.view.Choreographer;
import android.view.MotionEvent;

import org.libsdl.app.SDLActivity;

import androidx.annotation.Keep;
import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayList;

import dalvik.annotation.optimization.CriticalNative;

public class CallbackBridge {
    public static final Choreographer sChoreographer = Choreographer.getInstance();
    private static boolean isGrabbing = false;
    private static final ArrayList<GrabListener> grabListeners = new ArrayList<>();
    // Use a weak reference here to avoid possibly statically referencing a Context.
    private static @Nullable WeakReference<DirectGamepadEnableHandler> sDirectGamepadEnableHandler;
    
    public static final int CLIPBOARD_COPY = 2000;
    public static final int CLIPBOARD_PASTE = 2001;
    public static final int CLIPBOARD_OPEN = 2002;
    
    public static volatile int windowWidth, windowHeight;
    public static volatile int physicalWidth, physicalHeight;
    // deltaX / deltaY：抓取鼠标时的相对位移（SDL 路径用 delta，GLFW 路径用绝对坐标）。
    // 由 AndroidPointerCapture / InGameEventProcessor 计算后写进来。
    public static float mouseX, mouseY, deltaX, deltaY;
    public volatile static boolean holdingAlt, holdingCapslock, holdingCtrl,
            holdingNumlock, holdingShift;

    public static final ByteBuffer sGamepadButtonBuffer;
    public static final FloatBuffer sGamepadAxisBuffer;
    public static boolean sGamepadDirectInput = false;
    /** SDL 的鼠标事件要的是「按键状态位掩码」，不像 GLFW 那样一次一个键。 */
    private static int sMouseButtonState = 0;
    /** 输入链路诊断日志的限流计数器（见 sendCursorPos）。 */
    private static int sDebugTick = 0;
    /** SDL 状态探针的限流计数器。 */
    private static int sProbeTick = 0;

    /**
     * 打印 SDL 自己的鼠标/焦点状态（native 侧 dlsym SDL_GetMouseState / GetMouseFocus 等）。
     *
     * 用来定位「事件发出去了但游戏没反应」卡在哪一环：SDL 内部光标有没有被推动
     * （推得动 = SDL 收下了事件），鼠标焦点是否落在复用窗口上。
     * 实现在 jni/input_bridge_v3.c → jvm_hooks/lwjgl_dlopen_hook.c，受 input_debug 开关控制。
     */
    private static void sdlProbe(String tag) {
        try {
            nativeSdlProbe(tag);
        } catch (Throwable ignored) {
        }
    }

    /**
     * 把输入链路诊断追加到 `files/logs/input_debug.log`。
     *
     * 这台设备的 logcat 会吞掉我们进程的日志（HyperOS），所以临时用文件：
     * 只在 debugInput 标志文件存在时才写，避免常驻开销。
     */
    /** 正式包与 debug 包包名不同，诊断文件按实际存在的那个包目录写。 */
    private static java.io.File inputDebugDir() {
        java.io.File data = android.os.Environment.getDataDirectory();
        for (String pkg : new String[]{"com.zhayi.qookix", "com.zhayi.qookix.dev"}) {
            java.io.File dir = new java.io.File(data, "/data/" + pkg + "/files/logs");
            if (new java.io.File(dir, "input_debug.enabled").exists()) return dir;
        }
        return null;
    }

    static void inputDebugLog(String line) {
        java.io.File dir = inputDebugDir();
        if (dir == null) return;
        try {
            java.io.File f = new java.io.File(dir, "input_debug.log");
            try (java.io.FileWriter w = new java.io.FileWriter(f, true)) {
                w.write(line + "\n");
            }
        } catch (Throwable ignored) {
        }
    }

    private static boolean inputDebugEnabled() {
        return inputDebugDir() != null;
    }

    /** 给别的包（MinecraftGLSurface 等）用的诊断入口。 */
    public static void inputDebugLogPub(String line) {
        inputDebugLog(line);
    }

    public static void putMouseEventWithCoords(int button, float x, float y) {
        putMouseEventWithCoords(button, true, x, y);
        sChoreographer.postFrameCallbackDelayed(l -> putMouseEventWithCoords(button, false, x, y), 33);
    }
    
    public static void putMouseEventWithCoords(int button, boolean isDown, float x, float y /* , int dz, long nanos */) {
        sendCursorPos(x, y);
        sendMouseKeycode(button, CallbackBridge.getCurrentMods(), isDown);
    }


    /**
     * 把坐标夹到窗口范围内（P1 加固）。
     *
     * SDL 的绝对 MOVE 只要越界，就会 `SDL_SetMouseFocus(NULL)` 把鼠标焦点丢掉，
     * 之后事件 windowID=0，MC 整条丢弃（且要等下一次落在窗口内的 MOVE 才能恢复）。
     * 触摸/虚拟鼠标偶尔会给出等于或略超宽高的坐标，这里统一夹一下。
     */
    private static float clampX(float x) {
        int w = windowWidth > 0 ? windowWidth : physicalWidth;
        if (w <= 0) return x;
        if (x < 0f) return 0f;
        if (x > w - 1) return w - 1;
        return x;
    }

    private static float clampY(float y) {
        int h = windowHeight > 0 ? windowHeight : physicalHeight;
        if (h <= 0) return y;
        if (y < 0f) return 0f;
        if (y > h - 1) return h - 1;
        return y;
    }

    public static void sendCursorPos(float x, float y) {
        if (!isGrabbing) { x = clampX(x); y = clampY(y); }
        mouseX = x; mouseY = y;
        nativeSendCursorPos(mouseX, mouseY);
        // SDL 路径：抓取鼠标时用的是**相对位移**（delta），没抓取时才是绝对坐标。
        // GLFW/SDL 的 MOVE 与 HOVER_MOVE 在 SDL 里等价。
        if (!MinecraftGLSurface.sdlEnabled) return;
        if (!isGrabbing) {
            if ((sDebugTick++ % 60) == 0)
                inputDebugLog("ART: sendCursorPos ABS(" + (int) x + "," + (int) y + ") grabbing=false sdl=" + MinecraftGLSurface.sdlEnabled);
            SDLActivity.onNativeMouse(0, MotionEvent.ACTION_MOVE, x, y, false);
            if ((sProbeTick++ % 40) == 0) sdlProbe("move");
        }
        else {
            if ((sDebugTick++ % 15) == 0)
                inputDebugLog("ART: sendCursorPos REL d(" + (int) deltaX + "," + (int) deltaY + ")");
            SDLActivity.onNativeMouse(0, MotionEvent.ACTION_MOVE, deltaX, deltaY, true);
        }
    }

    public static void sendKeycode(int keycode, char keychar, int scancode, int modifiers, boolean isDown) {
        // 诊断：绝大多数控件都是普通按键，之前这里没有任何日志，导致「控件没反应」时
        // 无法判断事件有没有走到 CallbackBridge、SDL 兜底有没有开。限频写文件（受开关控制）。
        if ((sDebugTick++ % 20) == 0)
            inputDebugLog("ART: sendKey key=" + keycode + " down=" + isDown
                    + " sdl=" + MinecraftGLSurface.sdlEnabled);
        // TODO CHECK: This may cause input issue, not receive input!
        if(keycode != 0)  nativeSendKey(keycode,scancode,isDown ? 1 : 0, modifiers);
        if(isDown && keychar != '\u0000') {
            nativeSendCharMods(keychar,modifiers);
            nativeSendChar(keychar);
        }
        if (!MinecraftGLSurface.sdlEnabled) return;
        // 键码要换算成 **Android keycode** 才能喂给 SDL（SDL 收的是 evdev/Android 键码）
        if(isDown){
            SDLActivity.onNativeKeyDown(EfficientAndroidLWJGLKeycode.getAndroidKeycode(keycode));
        } else {
            SDLActivity.onNativeKeyUp(EfficientAndroidLWJGLKeycode.getAndroidKeycode(keycode));
        }
    }

    public static void sendChar(char keychar, int modifiers){
        // 只有 EditText（软键盘）会走到这里，所以允许 emoji，不做 ISOControl 过滤
        nativeSendCharMods(keychar,modifiers);
        nativeSendChar(keychar);
        if (!MinecraftGLSurface.sdlEnabled) return;
        // 26.3：聊天框/命令框吃的是 SDL 的 TEXT_INPUT（字符），不是 KEYDOWN。
        // 走 SDLInputConnection.nativeCommitText 才会生成 SDL_EVENT_TEXT_INPUT，
        // 用 onNativeKeyDown 只能让 MC 收到按键，聊天框打不出字。
        // 该类是包级私有，只能反射调。
        try {
            java.lang.reflect.Method m = Class.forName("org.libsdl.app.SDLInputConnection")
                    .getDeclaredMethod("nativeCommitText", String.class, int.class);
            m.setAccessible(true);
            m.invoke(null, String.valueOf(keychar), 0);
        } catch (Throwable ignored) {
        }
    }

    public static void sendKeyPress(int keyCode, int modifiers, boolean status) {
        sendKeyPress(keyCode, 0, modifiers, status);
    }

    public static void sendKeyPress(int keyCode, int scancode, int modifiers, boolean status) {
        sendKeyPress(keyCode, '\u0000', scancode, modifiers, status);
    }

    public static void sendKeyPress(int keyCode, char keyChar, int scancode, int modifiers, boolean status) {
        CallbackBridge.sendKeycode(keyCode, keyChar, scancode, modifiers, status);
    }

    public static void sendKeyPress(int keyCode) {
        sendKeyPress(keyCode, CallbackBridge.getCurrentMods(), true);
        sendKeyPress(keyCode, CallbackBridge.getCurrentMods(), false);
    }

    public static void sendMouseButton(int button, boolean status) {
        CallbackBridge.sendMouseKeycode(button, CallbackBridge.getCurrentMods(), status);
    }

    public static void sendMouseKeycode(int button, int modifiers, boolean isDown) {
        // if (isGrabbing()) DEBUG_STRING.append("MouseGrabStrace: " + android.util.Log.getStackTraceString(new Throwable()) + "\n");
        // 排查用：不受限流，记录每次鼠标按键的真实坐标与状态。
        inputDebugLog("ART: sendMouseKeycode btn=" + button + " down=" + isDown
                + " x=" + mouseX + " y=" + mouseY + " grabbing=" + isGrabbing
                + " sdl=" + MinecraftGLSurface.sdlEnabled);
        nativeSendMouseButton(button, isDown ? 1 : 0, modifiers);
        if (!MinecraftGLSurface.sdlEnabled) return;
        int aKey = -1;
        switch (button) {
            case LwjglGlfwKeycode.GLFW_MOUSE_BUTTON_LEFT:
                aKey = MotionEvent.BUTTON_PRIMARY;
                break;
            case LwjglGlfwKeycode.GLFW_MOUSE_BUTTON_RIGHT:
                aKey = MotionEvent.BUTTON_SECONDARY;
                break;
            case LwjglGlfwKeycode.GLFW_MOUSE_BUTTON_MIDDLE:
                aKey = MotionEvent.BUTTON_TERTIARY;
                break;
            // 注意：SDL 那边 4/5 是反的（侧键前进/后退），照上游保持一致
            case LwjglGlfwKeycode.GLFW_MOUSE_BUTTON_5:
                aKey = MotionEvent.BUTTON_BACK;
                break;
            case LwjglGlfwKeycode.GLFW_MOUSE_BUTTON_4:
                aKey = MotionEvent.BUTTON_FORWARD;
                break;
        }
        // SDL 要的是「当前全部按键状态位掩码」，而且这里的语义是**抬起后**的状态，
        // 所以得自己维护一份，不能直接用当前这次事件的 button。
        if (aKey != -1) {
            if (isDown) {
                sMouseButtonState |= aKey;
            } else {
                sMouseButtonState &= ~aKey;
            }
            // MC 26.3 虚拟鼠标按键（左键/右键/中键）走 sendSpecialKey -> sendMouseButton，
            // 不经过任何触摸。SDL 兜底路径的 onNativeMouse 在 DOWN/UP 时忽略传入的 x/y，
            // 而是用「内部光标位置」判定点击落在哪个控件上 —— 这个位置只有 ACTION_MOVE
            // 才会更新。direct touch 每次都先 sendCursorPos() 发一次 MOVE 再按键，所以能用；
            // 虚拟按键从来没有 MOVE，光标停在旧位置/窗口外 (0,0)，游戏收不到有效点击，
            // 表现为「按键显示了但没反应」。
            // 修复：未抓取（GUI 菜单态，用绝对坐标）时，按键前补一次绝对 MOVE 把 SDL
            // 内部光标落到 mouseX/mouseY；若坐标从未被写过（初值 0,0），先兜底到窗口中心。
            // direct touch 的 MOVE 已在 sendCursorPos() 里发过，这里只是同坐标再补一次，
            // 不改变瞄准位置；抓取态走相对位移，不动它，避免影响视角。
            if (!isGrabbing) {
                if (mouseX == 0f && mouseY == 0f) {
                    int w = windowWidth > 0 ? windowWidth : physicalWidth;
                    int h = windowHeight > 0 ? windowHeight : physicalHeight;
                    mouseX = w > 0 ? w * 0.5f : 0f;
                    mouseY = h > 0 ? h * 0.5f : 0f;
                }
                SDLActivity.onNativeMouse(0, MotionEvent.ACTION_MOVE, mouseX, mouseY, false);
            }
            SDLActivity.onNativeMouse(sMouseButtonState, isDown ? MotionEvent.ACTION_DOWN : MotionEvent.ACTION_UP, mouseX, mouseY, false);
            sdlProbe(isDown ? "down" : "up");
        }
    }

    public static void sendMouseKeycode(int keycode) {
        sendMouseKeycode(keycode, CallbackBridge.getCurrentMods(), true);
        sendMouseKeycode(keycode, CallbackBridge.getCurrentMods(), false);
    }

    /**
     * 无条件释放所有鼠标按钮，供窗口/焦点切换时兜底。
     *
     * 真机实测（2026-11-15，26.3）：点「启动游戏」切到 GameActivity 时，
     * 触摸序列的 DOWN 与 UP 可能落在不同窗口，留下一个孤立 DOWN。
     * `LeftClickGesture` 收到 DOWN 就挂 300ms 定时器，没有配对 UP 就会发出
     * `LEFT down` 且永不释放 —— 表现为**无人操作却一直挥手破坏方块**，
     * 直到按 ESC 触发 grab 切换、由 cancelPendingActions() 补发 mouse up 才停。
     *
     * 这里把 GLFW stub 与 SDL 两份按钮状态一并清干净；调用方还应同时取消
     * 手势定时器（见 `MinecraftGLSurface.releaseAllInput()`），否则定时器会再次按下。
     */
    public static void releaseAllMouseButtons() {
        try {
            sendMouseButton(LwjglGlfwKeycode.GLFW_MOUSE_BUTTON_LEFT, false);
            sendMouseButton(LwjglGlfwKeycode.GLFW_MOUSE_BUTTON_RIGHT, false);
            sendMouseButton(LwjglGlfwKeycode.GLFW_MOUSE_BUTTON_MIDDLE, false);
        } catch (Throwable ignored) {
            // JVM 还没起来时 nativeSendMouseButton 可能尚未注册，兜底不能把启动打断
        }
        sMouseButtonState = 0;
    }
    
    public static void sendScroll(double xoffset, double yoffset) {
        nativeSendScroll(xoffset, yoffset);
        if (!MinecraftGLSurface.sdlEnabled) return;
        SDLActivity.onNativeMouse(0, MotionEvent.ACTION_SCROLL, (float) xoffset, (float) yoffset, false);
    }

    public static void sendUpdateWindowSize(int w, int h) {
        nativeSendScreenSize(w, h);
    }

    public static boolean isGrabbing() {
        // Avoid going through the JNI each time.
        return isGrabbing;
    }

    // Called from JRE side
    @SuppressWarnings("unused")
    @Keep
    public static @Nullable String accessAndroidClipboard(int type, String copy) {
        switch (type) {
            case CLIPBOARD_COPY:
                PojavShim.setClipboard(copy);
                return null;

            case CLIPBOARD_PASTE:
                return PojavShim.getClipboard();

            case CLIPBOARD_OPEN:
                PojavShim.openLink(copy);
                return null;
            default: return null;
        }
    }


    // ════════════════════════════════════════════════════════════════════════
    // SDL 集成（MC 26.3+：窗口层从 GLFW 换成 SDL3）
    //
    // 链路：游戏 JVM 里 LWJGL 的 SDL 绑定初始化 → CallbackBridge.nativeNotifyLauncher
    // （libpojavexec.so，见 jni/input_bridge_v3.c）→ 跨 VM 回调到这里 →
    // 在 dalvik 侧把 SDL3 的 Java 胶水准备好、并把 MinecraftGLSurface.sdlEnabled 置位。
    // 之后所有输入事件都会同时喂给 GLFW 路径和 SDL 路径（见各 send* 方法）。
    // ════════════════════════════════════════════════════════════════════════

    /** 通知类型：SDL 相关。 */
    public static final int NOTIF_TYPE_SDL = 0;
    /** SDL 动作：初始化启动器侧的 SDL 集成。 */
    public static final int ACTION_INIT_LAUNCHER_INTEGRATION = 0;
    /** SDL 动作：把文本框位置交给 SDL（当前未使用，保留与上游一致）。 */
    public static final int ACTION_SEND_TEXTBOX_RECT = 1;

    /** 游戏实际使用的 libSDL3.so 绝对路径（由 GameActivity 在启动时算好并设置）。 */
    public static volatile String sGameSdl3Path = null;

    /** 解析游戏侧 libSDL3 路径：优先环境变量，其次组件插件目录，最后 null。 */
    private static String resolveGameSdl3Path() {
        if (sGameSdl3Path != null && new java.io.File(sGameSdl3Path).exists()) {
            return sGameSdl3Path;
        }
        String env = System.getenv("POJAVEXEC_SDL3");
        if (env != null && !env.isEmpty() && new java.io.File(env).exists()) {
            return env;
        }
        return null;
    }

    /**
     * 把 `/proc/self/maps` 里所有 libSDL3.so 的映射行写进诊断日志。
     *
     * 目的：确认进程里**只有一份** SDL3 映射。若有两份（不同基址），
     * `onNativeMouse` 会把事件塞进 A 份的队列，而游戏 poll 的是 B 份 —— 那是另一种
     * 完全不同的根因（要改成让游戏侧加载我们注入的那份）。
     */
    private static void dumpSdlMappings() {
        if (!inputDebugEnabled()) return;
        try (java.io.BufferedReader r = new java.io.BufferedReader(
                new java.io.FileReader("/proc/self/maps"))) {
            String line;
            int n = 0;
            while ((line = r.readLine()) != null) {
                if (!line.contains("libSDL3.so")) continue;
                if (n++ < 8) inputDebugLog("SDL: maps " + line.trim());
            }
            inputDebugLog("SDL: libSDL3.so 映射行数=" + n + "（>3 说明可能有多份映射）");
        } catch (Throwable t) {
            inputDebugLog("SDL: 读 /proc/self/maps 失败: " + t);
        }
    }

    /**
     * JVM 侧（LWJGL/SDL）→ 启动器（dalvik 侧）的通知入口。
     * 由 `libpojavexec.so` 通过 JNI 调用（对应 nativeNotifyLauncher）。
     */
    @SuppressWarnings("unused")
    @Keep
    public static boolean notifyLauncher(int type, int... action) {
        inputDebugLog("SDL: notifyLauncher enter type=" + type
                + " action=" + (action.length > 0 ? action[0] : -1));
        switch (type) {
            case NOTIF_TYPE_SDL:
                if (action.length > 0 && action[0] == ACTION_INIT_LAUNCHER_INTEGRATION) {
                    try {
                        // 有一部分模组会跳过加载，这里自己 load 一次（幂等）。
                        //
                        // ⚠️ 必须加载「游戏真正用的那一份」libSDL3：SDL 的全局状态按
                        // 加载映射隔离，ART 侧 loadLibrary("SDL3")（APK 里那份）和游戏 VM
                        // 里 LWJGL 从组件目录加载的是两份不同映射。若这里用 APK 那份，
                        // SDLActivity.onNativeMouse/onNativeKeyDown 会把事件塞进 APK 那份
                        // 的队列，而游戏 poll 的是自己那份 → 事件永远收不到，表现为
                        // 26.3 触屏/键盘全部失灵。POJAVEXEC_SDL3 是游戏会加载的绝对路径，
                        // System.load 同一文件时 dlopen 复用同一映射。
                        String sdlPath = resolveGameSdl3Path();
                        if (sdlPath != null) {
                            System.load(sdlPath);
                            inputDebugLog("SDL: System.load(" + sdlPath + ") OK");
                        } else {
                            System.loadLibrary("SDL3");
                            inputDebugLog("SDL: loadLibrary(SDL3) OK (未找到游戏侧路径)");
                        }
                        org.libsdl.app.SDL.setupJNI();
                        inputDebugLog("SDL: setupJNI OK cls=" + SDLActivity.class.hashCode()
                                + " loader=" + SDLActivity.class.getClassLoader());
                        dumpSdlMappings();
                        // 必须在游戏调用 SDL_Init 之前：我们不走 SDL_main，
                        // 少了这步 SDL_Init 会直接失败（26.3 实测）。
                        nativeSDLSetMainReady();
                        inputDebugLog("SDL: nativeSDLSetMainReady OK");
                        onDirectInputEnable();
                        MinecraftGLSurface.sdlEnabled = true;
                        inputDebugLog("SDL: sdlEnabled=TRUE (输入 SDL 兜底路径已打开)");
                        // 关键：Surface 在游戏启动时就已经创建，而 SDL 直到现在才启用 ——
                        // 把已有 Surface 补给 SDL，否则它内部拿到空 surface 直接 SIGSEGV
                        // （实测 tombstone 栈全在 libSDL3.so 里，fault addr 0x0）。
                        MinecraftGLSurface.pushSurfaceToSDL();
                        inputDebugLog("SDL: pushSurfaceToSDL OK");
                        if (SDLActivity.getSDLSurface() != null) {
                            SDLActivity.getSDLSurface().nativeResize(windowWidth, windowHeight);
                        }
                        // P2：SDL 就绪后主动发一次窗口中心的绝对 MOVE。
                        // 目的不是「移动鼠标」，而是让 SDL 立刻把鼠标焦点落到这个窗口上
                        // （没有焦点时事件 windowID=0，MC 会整条丢弃）。
                        int w = windowWidth > 0 ? windowWidth : physicalWidth;
                        int h = windowHeight > 0 ? windowHeight : physicalHeight;
                        if (w > 0 && h > 0) {
                            mouseX = w * 0.5f;
                            mouseY = h * 0.5f;
                            SDLActivity.onNativeMouse(0, MotionEvent.ACTION_MOVE, mouseX, mouseY, false);
                            inputDebugLog("SDL: 初始 MOVE 到窗口中心 " + (int) mouseX + "," + (int) mouseY);
                        }
                        Log.i("CallbackBridge", "SDL 支持已启用");
                        inputDebugLog("SDL: notifyLauncher SUCCESS");
                        return true;
                    } catch (Throwable t) {
                        Log.e("CallbackBridge", "SDL 初始化失败", t);
                        inputDebugLog("SDL: notifyLauncher FAILED: " + t);
                        return false;
                    }
                }
                break;
            default:
                break;
        }
        return false;
    }

    /** 供 fork 的 GLFW 实现 glfwGetWindowContentScale 使用（imgui-java 等会调）。 */
    @SuppressWarnings("unused")
    @Keep
    private static float getAndroidDPI() {
        android.util.DisplayMetrics metrics = new android.util.DisplayMetrics();
        metrics.setToDefaults();
        // 分辨率被按 scale 缩放过，密度也要同比缩放
        return metrics.density * net.kdt.pojavlaunch.prefs.LauncherPreferences.PREF_SCALE_FACTOR;
    }

    public static int getCurrentMods() {
        int currMods = 0;
        if (holdingAlt) {
            currMods |= LwjglGlfwKeycode.GLFW_MOD_ALT;
        } if (holdingCapslock) {
            currMods |= LwjglGlfwKeycode.GLFW_MOD_CAPS_LOCK;
        } if (holdingCtrl) {
            currMods |= LwjglGlfwKeycode.GLFW_MOD_CONTROL;
        } if (holdingNumlock) {
            currMods |= LwjglGlfwKeycode.GLFW_MOD_NUM_LOCK;
        } if (holdingShift) {
            currMods |= LwjglGlfwKeycode.GLFW_MOD_SHIFT;
        }
        return currMods;
    }

    public static void setModifiers(int keyCode, boolean isDown){
        switch (keyCode){
            case LwjglGlfwKeycode.GLFW_KEY_LEFT_SHIFT:
                CallbackBridge.holdingShift = isDown;
                return;

            case LwjglGlfwKeycode.GLFW_KEY_LEFT_CONTROL:
                CallbackBridge.holdingCtrl = isDown;
                return;

            case LwjglGlfwKeycode.GLFW_KEY_LEFT_ALT:
                CallbackBridge.holdingAlt = isDown;
                return;

            case LwjglGlfwKeycode.GLFW_KEY_CAPS_LOCK:
                CallbackBridge.holdingCapslock = isDown;
                return;

            case LwjglGlfwKeycode.GLFW_KEY_NUM_LOCK:
                CallbackBridge.holdingNumlock = isDown;
        }
    }

    //Called from JRE side
    @SuppressWarnings("unused")
    @Keep
    private static void onDirectInputEnable() {
        Log.i("CallbackBridge", "onDirectInputEnable()");
        DirectGamepadEnableHandler enableHandler = PojavShim.weakRef(sDirectGamepadEnableHandler);
        if(enableHandler != null) enableHandler.onDirectGamepadEnabled();
        sGamepadDirectInput = true;
    }

    //Called from JRE side
    @SuppressWarnings("unused")
    @Keep
    private static void onGrabStateChanged(final boolean grabbing) {
        isGrabbing = grabbing;
        inputDebugLog("ART: onGrabStateChanged(" + grabbing + ")");
        sChoreographer.postFrameCallbackDelayed((time) -> {
            // If the grab re-changed, skip notify process
            if(isGrabbing != grabbing) return;

            System.out.println("Grab changed : " + grabbing);
            synchronized (grabListeners) {
                for (GrabListener g : grabListeners) g.onGrabState(grabbing);
            }

        }, 16);

    }
    public static void addGrabListener(GrabListener listener) {
        synchronized (grabListeners) {
            listener.onGrabState(isGrabbing);
            grabListeners.add(listener);
        }
    }
    public static void removeGrabListener(GrabListener listener) {
        synchronized (grabListeners) {
            grabListeners.remove(listener);
        }
    }

    public static FloatBuffer createGamepadAxisBuffer() {
        ByteBuffer axisByteBuffer = nativeCreateGamepadAxisBuffer();
        // NOTE: hardcoded order (also in jre_lwjgl3glfw CallbackBridge)
        return axisByteBuffer.order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer();
    }

    public static void setDirectGamepadEnableHandler(DirectGamepadEnableHandler h) {
        sDirectGamepadEnableHandler = new WeakReference<>(h);
    }

    @Keep @CriticalNative public static native void nativeSetUseInputStackQueue(boolean useInputStackQueue);

    @Keep @CriticalNative private static native boolean nativeSendChar(char codepoint);
    // GLFW: GLFWCharModsCallback deprecated, but is Minecraft still use?
    @Keep @CriticalNative private static native boolean nativeSendCharMods(char codepoint, int mods);
    @Keep @CriticalNative private static native void nativeSendKey(int key, int scancode, int action, int mods);
    // private static native void nativeSendCursorEnter(int entered);
    @Keep @CriticalNative private static native void nativeSendCursorPos(float x, float y);
    @Keep @CriticalNative private static native void nativeSendMouseButton(int button, int action, int mods);
    @Keep @CriticalNative private static native void nativeSendScroll(double xoffset, double yoffset);
    @Keep @CriticalNative private static native void nativeSendScreenSize(int width, int height);
    /** 诊断探针：打印 SDL 的鼠标/焦点状态（见 sdlProbe）。 */
    @Keep private static native void nativeSdlProbe(String tag);
    public static native void nativeSetWindowAttrib(int attrib, int value);
    /**
     * 调 SDL3 的 `SDL_SetMainReady()`（实现在 libpojavexec.so）。
     * 我们不用 SDL_main，所以必须在游戏 `SDL_Init` 之前调用，否则 SDL 初始化必失败。
     */
    public static native void nativeSDLSetMainReady();
    private static native ByteBuffer nativeCreateGamepadButtonBuffer();
    private static native ByteBuffer nativeCreateGamepadAxisBuffer();
    static {
        System.loadLibrary("pojavexec");
        sGamepadButtonBuffer = nativeCreateGamepadButtonBuffer();
        sGamepadAxisBuffer = createGamepadAxisBuffer();
    }
}

