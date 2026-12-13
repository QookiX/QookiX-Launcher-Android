//
// Created by maks on 06.01.2025.
//

#include "jvm_hooks.h"

#include <android/api-level.h>

#include "environ/environ.h"
// 帧率计数：SDL_GL_SwapWindow 代理里要调 perf_frame()（26.3 的性能面板数据源）
#include "../perf_counters.h"

#include <dlfcn.h>
#include <stdbool.h>
#include <string.h>
#include <stdlib.h>
#include <stdint.h>
#include <stdio.h>
#include <stdarg.h>

/* 定义在 input_bridge_v3.c：替 SDL3 调 JNI_OnLoad，把它的 JavaVM 绑到指定 VM。 */
extern void qookix_sdl_call_jni_onload(JavaVM *vm);

#define TAG __FILE_NAME__
#include <log.h>

extern void* maybe_load_vulkan();

/* ============ 输入链路诊断（26.3 SDL 路径）============
 *
 * 这台设备（HyperOS）的 logcat 缓冲区只有 256KB，我们进程的 LOGI 几秒就被冲掉，
 * 所以 native 诊断统一写到启动器的 `files/logs/input_debug.log`（与 Java 侧同一个文件，
 * 同一个开关 `files/logs/input_debug.enabled`）。开关不存在时全部静默，零开销。
 *
 * 目的是回答一个问题：**SDL 到底有没有把事件交给游戏**。
 *   - `NAT: SDL_PollEvent ...`  → 游戏有没有在 poll、poll 到了什么（含 windowID/x/y）
 *   - `NAT: EVT ...`            → SDL 内部有没有真的生成事件（事件监视器，早于队列）
 *   - `NAT: probe ...`          → 我们 push 完事件后 SDL 自己的光标/焦点状态
 */
static const char *qk_dbg_path(void) {
    static char s_path[256];
    static int s_inited = 0;
    if (!s_inited) {
        s_inited = 1;
        static const char *pkgs[] = {"com.zhayi.qookix", "com.zhayi.qookix.dev"};
        for (int i = 0; i < 2; ++i) {
            char flag[256];
            snprintf(flag, sizeof flag, "/data/data/%s/files/logs/input_debug.enabled", pkgs[i]);
            FILE *f = fopen(flag, "r");
            if (f != NULL) {
                fclose(f);
                snprintf(s_path, sizeof s_path, "/data/data/%s/files/logs/input_debug.log", pkgs[i]);
                return s_path;
            }
        }
        s_path[0] = '\0';
    }
    return s_path[0] != '\0' ? s_path : NULL;
}

static void qk_dbg(const char *fmt, ...) {
    const char *path = qk_dbg_path();
    if (path == NULL) return;
    FILE *f = fopen(path, "a");
    if (f == NULL) return;
    va_list ap;
    va_start(ap, fmt);
    vfprintf(f, fmt, ap);
    va_end(ap);
    fputc('\n', f);
    fclose(f);
}

/**
 * Basically a verbatim implementation of ndlopen(), found at
 * https://github.com/PojavLauncherTeam/lwjgl3/blob/3.3.1/modules/lwjgl/core/src/generated/c/linux/org_lwjgl_system_linux_DynamicLinkLoader.c#L11
 * but with our own additions for stuff like vulkanmod.
 */
static jlong ndlopen_bugfix(__attribute__((unused)) JNIEnv *env,
                     __attribute__((unused)) jclass class,
                     jlong filename_ptr,
                     jint jmode) {
    const char* filename = (const char*) (intptr_t) filename_ptr;
    if (filename == NULL) {
        return (jlong) (intptr_t) dlopen(NULL, (int)jmode);
    }

    // Oveeride vulkan loading to let us load vulkan ourselves
    if(strstr(filename, "libvulkan.so") == filename) {
        printf("LWJGL linkerhook: replacing load for libvulkan.so with custom driver\n");
        return (jlong) maybe_load_vulkan();
    }

    // This hook also serves the task of mitigating a bug: the idea is that since, on Android 10 and
    // earlier, the linker doesn't really do namespace nesting.
    // It is not a problem as most of the libraries are in the launcher path, but when you try to run
    // VulkanMod which loads shaderc outside of the default jni libs directory through this method,
    // it can't load it because the path is not in the allowed paths for the anonymous namesapce.
    // This method fixes the issue by being in libpojavexec, and thus being in the classloader namespace

    int mode = (int)jmode;
    jlong ret = (jlong) dlopen(filename, mode);
    // 26.3：SDL3 的 JavaVM 只有 System.loadLibrary 才会自动绑（JNI_OnLoad）；
    // LWJGL 走 dlopen 不会触发。这里在它刚加载完立刻绑到 ART，保证 SDL 回 Java
    // 的逻辑（IME / 剪贴板 / 焦点）拿到的都是启动器的 VM，而不是游戏 VM。
    if (strstr(filename, "libSDL3") != NULL) {
        JavaVM *art = (pojav_environ != NULL) ? pojav_environ->dalvikJavaVMPtr : NULL;
        if (art != NULL) qookix_sdl_call_jni_onload(art);
    }
    return ret;
}

/**
 * glGetString 拦截：把 GL_VENDOR 换成我们自己的串。
 *
 * 为什么在**取值处**拦，而不是改渲染器的二进制：
 * MC 的 F3「Display: WxH (…)」那行取的就是 `glGetString(GL_VENDOR)`
 * （1.18.2 里是 `dsg.a()` → `GlStateManager._getString(7936)`，已用字节码确认），
 * 而实际报出来的是 GL4ES 那套上游署名串；那个字面量在上游二进制里查不到
 * （运行期拼装），改文件改不掉，所以在取值处拦截最确定 —— 与渲染器实现无关。
 *
 * 拦截点选 `org.lwjgl.opengl.GL11C.nglGetString`（`GL11.nglGetString` 只是转调它）：
 * 它是 JNI native，我们直接 RegisterNatives 换实现即可，**完全不动 LWJGL 的
 * 符号解析链路**。之前试过覆盖 `DynamicLinkLoader.ndlsym`，结果把 LWJGL 的函数表
 * 加载弄坏、游戏在 `Setting user` 之后静默退出（教训：能不动加载器就别动）。
 */
#define QOOKIX_GL_VENDOR_ENUM 0x1F00 /* GL_VENDOR */
static const char *const QOOKIX_GL_VENDOR = "QookiX & ptitSeb";

typedef const unsigned char *(*glGetString_fn)(unsigned int);

static glGetString_fn resolve_glGetString(void) {
    static glGetString_fn fn = NULL;
    static int tried = 0;
    if (fn != NULL) return fn;

    /* 1) 全局作用域。渲染器库多半是以 RTLD_GLOBAL 载入的，这里通常就能拿到。 */
    fn = (glGetString_fn) dlsym(RTLD_DEFAULT, "glGetString");
    if (fn != NULL) return fn;

    /* 2) 按 soname 直接认已加载的那份（RTLD_NOLOAD 不会重复加载）。
          这里列了三种渲染器的库名：GL4ES / OSMesa(zink) / MobileGlues。 */
    if (!tried) {
        tried = 1;
        const char *candidates[] = {"libgl4es_114.so", "libOSMesa.so", "libmobileglues.so", NULL};
        for (int i = 0; candidates[i] != NULL && fn == NULL; ++i) {
            void *handle = dlopen(candidates[i], RTLD_LAZY | RTLD_NOLOAD);
            if (handle == NULL) continue;
            fn = (glGetString_fn) dlsym(handle, "glGetString");
            if (fn != NULL) LOGI("已从 %s 解析到真实的 glGetString", candidates[i]);
        }
    }
    if (fn == NULL) LOGE("未能解析真实的 glGetString，本次调用原样返回 0");
    return fn;
}

/* 保留上游署名：MIT 许可要求保留版权声明，所以是「追加」而不是「抹掉」。 */
static jlong nglGetString_bugfix(__attribute__((unused)) JNIEnv *env,
                                 __attribute__((unused)) jclass class,
                                 jint name) {
    if (name == QOOKIX_GL_VENDOR_ENUM) {
        LOGI("glGetString(GL_VENDOR) -> %s", QOOKIX_GL_VENDOR);
        return (jlong) (intptr_t) QOOKIX_GL_VENDOR;
    }
    glGetString_fn fn = resolve_glGetString();
    if (fn == NULL) return 0;
    return (jlong) (intptr_t) fn((unsigned int) name);
}

/** 把 `GL11C.nglGetString` 换成我们的实现（GL_VENDOR 走品牌串，其余透传）。
 *  **不要在 JNI_OnLoad 里调用**：那时线程没有类加载器上下文，FindClass 会把进程搞崩
 *  （实测：游戏在 `Setting user` 处静默退出）。改由 JVM 侧的 `PojavRendererInit`
 *  native 调用 —— 那是 LWJGL 的类调用过来的，同包同加载器，FindClass 正常。 */
void installGlGetStringHook(JNIEnv *env) {
    jclass gl11c = (*env)->FindClass(env, "org/lwjgl/opengl/GL11C");
    if (gl11c == NULL) {
        LOGE("找不到 org/lwjgl/opengl/GL11C，跳过 GL_VENDOR 品牌串拦截");
        (*env)->ExceptionClear(env);
        return;
    }
    JNINativeMethod methods[] = {
            {"nglGetString", "(I)J", &nglGetString_bugfix}
    };
    if ((*env)->RegisterNatives(env, gl11c, methods, 1) != 0) {
        LOGE("注册 GL11C.nglGetString 失败");
        (*env)->ExceptionClear(env);
        return;
    }
    LOGI("已接管 GL11C.nglGetString（GL_VENDOR -> %s）", QOOKIX_GL_VENDOR);
}

/* ===================== 26.3：SDL 窗口复用 =====================
 *
 * MC 26.3 的 renderpearl（`GlDevice`）流程是：
 *   1) 建一个窗口 → 2) `SDL_GL_CreateContext(那个窗口)` →
 *   3) 再建一个「Minecraft - RenderPearl OpenGL Hidden Utility Window」。
 * 第 3 步必然失败：这句 `Android only supports one window` 就在 **libSDL3.so** 里
 * （SDL 的安卓后端只允许一个窗口）→ `BackendCreationException: Failed to create window
 * for OpenGL after creating context` → 后端创建失败、游戏崩。
 *
 * FCL 的解法叫「窗口复用」：不让它建第二个，直接把已有的窗口还给它（它们还修过
 * 「复用窗口被提前销毁」）。落点就是这里：LWJGL 的函数地址全部来自
 * `DynamicLinkLoader.ndlsym`，在那个出口把窗口相关的 SDL 函数换成代理，
 * 其余符号原样透传 —— 也就是 FCL 说的「解析出口改用代理」。
 *
 * 注意：代理内部要拿到**真实的** SDL 函数，用 libc 的 `dlsym`（我们的 hook 在 JVM
 * native 方法这一层，不影响 libc 的 dlsym），优先用 `POJAVEXEC_SDL3` 给的绝对路径。
 */
typedef void *(*sdl_create_window_fn)(const char *, int, int, uint64_t);
typedef void *(*sdl_create_window_props_fn)(unsigned);
typedef void (*sdl_destroy_window_fn)(void *);

static void *s_reused_sdl_window = NULL;

static void *resolve_sdl_symbol(const char *name) {
    const char *path = getenv("POJAVEXEC_SDL3");
    void *handle = NULL;
    if (path != NULL && path[0] != '\0') {
        handle = dlopen(path, RTLD_LAZY);
    }
    if (handle == NULL) {
        handle = dlopen("libSDL3.so", RTLD_LAZY | RTLD_NOLOAD);
    }
    if (handle != NULL) {
        void *sym = dlsym(handle, name);
        if (sym != NULL) return sym;
    }
    /* 兜底：进程里可能已经有一份 SDL3（例如启动器侧加载的），直接在全局符号里找。 */
    void *sym = dlsym(RTLD_DEFAULT, name);
    if (sym == NULL) {
        LOGE("SDL 代理：拿不到 %s（libSDL3 既没按路径加载、全局也没有）", name);
    }
    return sym;
}

/* ============ 26.3 输入诊断：SDL 事件是否真的产生/被消费 ============ */

typedef void (*sdl_get_mouse_state_fn)(float *, float *);
typedef void *(*sdl_get_mouse_focus_fn)(void);
typedef void *(*sdl_get_keyboard_focus_fn)(void);
typedef bool (*sdl_get_window_rel_mode_fn)(void *);
typedef uint32_t (*sdl_get_window_flags_fn)(void *);
typedef uint32_t (*sdl_get_window_id_fn)(void *);
typedef const char *(*sdl_get_error_fn)(void);
typedef bool (*sdl_event_filter_fn)(void *, void *);
typedef bool (*sdl_add_event_watch_fn)(sdl_event_filter_fn, void *);
typedef bool (*sdl_poll_event_fn)(void *);
typedef void *(*sdl_get_window_from_event_fn)(const void *);
typedef void *(*sdl_get_window_from_id_fn)(unsigned);
typedef void (*sdl_get_window_size_fn)(void *, int *, int *);
typedef bool (*sdl_set_window_size_fn)(void *, int, int);

static sdl_poll_event_fn s_real_poll_event = NULL;
/** 最近一次成功拿到/建出的 SDL 窗口：`SDL_GetWindowFromEvent` 兜底用（见代理）。 */
static void *s_last_window = NULL;

/** `SDL_GetWindowFromEvent` 代理：拿不到就退回最近一次已知窗口。
 *
 * 为什么需要：MC 26.3 的 `MouseHandler.onMove/onButton`、`KeyboardHandler` 都以
 * `SDL_GetWindowFromEvent(event)` 的返回值当窗口句柄，且要求
 * `handle != 0 && handle == window.handle()`，否则整条事件丢弃。
 * SDL 的鼠标/按键事件 windowID 取 `mouse->focus ? focus->id : 0`，一旦鼠标焦点丢失
 * （绝对坐标越界就会丢）→ windowID=0 → 这里返回 NULL → MC 全部丢弃。
 * 返回「最近一次已知窗口」等价于 FCL 的 sdl_hook.c 处理。
 */
static void *qookix_SDL_GetWindowFromEvent(const void *event) {
    static sdl_get_window_from_event_fn real = NULL;
    static int s_logged = 0;
    if (real == NULL) real = (sdl_get_window_from_event_fn) resolve_sdl_symbol("SDL_GetWindowFromEvent");
    void *win = real != NULL ? real(event) : NULL;
    if (win == NULL && s_last_window != NULL) win = s_last_window;
    if (!s_logged) {
        s_logged = 1;
        qk_dbg("NAT: SDL_GetWindowFromEvent 首次调用 -> %p（reuse=%p）", win, s_last_window);
    }
    return win;
}

static void *qookix_SDL_GetWindowFromID(unsigned id) {
    static sdl_get_window_from_id_fn real = NULL;
    if (real == NULL) real = (sdl_get_window_from_id_fn) resolve_sdl_symbol("SDL_GetWindowFromID");
    void *win = real != NULL ? real(id) : NULL;
    if (win == NULL && s_last_window != NULL) win = s_last_window;
    return win;
}

/**
 * 把 MC 的窗口逻辑尺寸校正到真实像素尺寸（**26.3 触屏/鼠标失效的根因修复**）。
 *
 * 实测（2026-12-13，真机 2400x1080）：
 *   - MC 建主窗口时请求的是 **854x480**（`--width/--height` 缺省值），
 *     我们的窗口复用返回的却是 SDL 里那个 320x480 的 Hidden Utility Window；
 *   - 安卓上 SDL 窗口的**逻辑尺寸**最终由 Surface 决定（logical=2400x1080），
 *     但因为窗口一创建就是这个尺寸，SDL **从没发过 SDL_EVENT_WINDOW_RESIZED**；
 *   - 于是 MC 的 `Window.width/height` 一直停在 854x480，而 framebuffer/GUI 是
 *     2400x1080（guiScale=4 → 600x270）。鼠标换算
 *     `getScaledXPos = x * guiScaledWidth / screenWidth` 用的是 600/854、270/480，
 *     坐标整体偏大 1.4~1.8 倍 → **悬停不亮、点击全部落在 GUI 之外**，
 *     但事件本身（windowID、坐标、焦点）全都正常 —— 这正是排查中最迷惑的地方。
 *
 * 真机上这条 RESIZED 事件由 SDL 在 surfaceChanged 时发出；我们的启动器在
 * **窗口创建之前**就把 Surface 交给了 SDL，那次事件被丢掉。这里补发一条即可，
 * 只改 MC 的认知，不动真实 Surface（所以用 SDL_PushEvent 而不是 SDL_SetWindowSize）。
 */
static void qk_push_resize_event(void *window, int w, int h) {
    static void (*push_event)(const void *) = NULL;
    static sdl_get_window_id_fn get_id = NULL;
    if (push_event == NULL) push_event = (void (*)(const void *)) resolve_sdl_symbol("SDL_PushEvent");
    if (get_id == NULL) get_id = (sdl_get_window_id_fn) resolve_sdl_symbol("SDL_GetWindowID");
    if (push_event == NULL || window == NULL || w <= 0 || h <= 0) return;
    /* SDL_Event 是联合体：前 16 字节是公共头（type/reserved/timestamp），
     * SDL_WindowEvent 随后是 windowID(16) data1(20) data2(24)。留足 128 字节。 */
    unsigned char ev[128];
    memset(ev, 0, sizeof ev);
    *(uint32_t *) (ev + 0) = 0x206u;                                   /* SDL_EVENT_WINDOW_RESIZED */
    *(uint32_t *) (ev + 16) = get_id != NULL ? (uint32_t) get_id(window) : 0u;
    *(int32_t *) (ev + 20) = w;
    *(int32_t *) (ev + 24) = h;
    push_event(ev);
    qk_dbg("NAT: 补发 SDL_EVENT_WINDOW_RESIZED(%dx%d) win=%p（校正 MC 的鼠标坐标缩放）",
           w, h, window);
}

static void qk_sync_window_size(void *window, const char *why) {
    if (window == NULL) return;
    static sdl_get_window_size_fn get_size = NULL;
    static sdl_get_window_size_fn get_size_px = NULL;
    static sdl_set_window_size_fn set_size = NULL;
    static int s_logged = 0;
    if (get_size == NULL) get_size = (sdl_get_window_size_fn) resolve_sdl_symbol("SDL_GetWindowSize");
    if (get_size_px == NULL) get_size_px = (sdl_get_window_size_fn) resolve_sdl_symbol("SDL_GetWindowSizeInPixels");
    if (set_size == NULL) set_size = (sdl_set_window_size_fn) resolve_sdl_symbol("SDL_SetWindowSize");
    if (get_size == NULL || get_size_px == NULL) return;
    int lw = 0, lh = 0, pw = 0, ph = 0;
    get_size(window, &lw, &lh);
    get_size_px(window, &pw, &ph);
    if (!s_logged) {
        s_logged = 1;
        qk_dbg("NAT: 窗口尺寸(%s) logical=%dx%d pixel=%dx%d", why, lw, lh, pw, ph);
    }
    if (pw > 0 && ph > 0 && (pw != lw || ph != lh) && set_size != NULL) {
        set_size(window, pw, ph);
        get_size(window, &lw, &lh);
        qk_dbg("NAT: 已把逻辑窗口尺寸同步为 %dx%d（%s）", lw, lh, why);
    }
    /* 关键修复：把真实像素尺寸以 RESIZED 事件补给游戏（MC 的 Window.width/height 由此更新）。 */
    qk_push_resize_event(window, pw, ph);
}

/** SDL 事件监视器：早于事件队列，事件一产生就会被调用。 */
static bool qk_sdl_event_filter(void *userdata, void *event) {
    (void) userdata;
    static int s_events = 0;
    if (event == NULL) return true;
    uint32_t type = *(const uint32_t *) event;
    ++s_events;
    if (s_events <= 40 || (s_events % 200) == 0) {
        if (type == 0x400u) { /* SDL_EVENT_MOUSE_MOTION */
            const uint32_t *p = (const uint32_t *) event;
            const float *f = (const float *) ((const char *) event + 28);
            qk_dbg("NAT: EVT motion win=%u x=%.1f y=%.1f (#%d)",
                   p[4], f[0], f[1], s_events);
        } else {
            qk_dbg("NAT: EVT type=0x%x (#%d)", type, s_events);
        }
    }
    return true;
}

/** 打印 SDL 自己的鼠标/焦点状态。tag 用来区分调用点。 */
void qookix_sdl_probe(const char *tag) {
    if (qk_dbg_path() == NULL) return; /* 诊断开关没开：一次 dlsym 都不做 */
    static sdl_get_mouse_state_fn get_state = NULL;
    static sdl_get_mouse_focus_fn get_focus = NULL;
    static sdl_get_keyboard_focus_fn get_kb_focus = NULL;
    static sdl_get_window_rel_mode_fn get_rel = NULL;
    static sdl_get_window_flags_fn get_flags = NULL;
    static sdl_get_window_id_fn get_id = NULL;
    static sdl_get_error_fn get_err = NULL;
    static int s_resolved = 0;
    if (!s_resolved) {
        s_resolved = 1;
        get_state = (sdl_get_mouse_state_fn) resolve_sdl_symbol("SDL_GetMouseState");
        get_focus = (sdl_get_mouse_focus_fn) resolve_sdl_symbol("SDL_GetMouseFocus");
        get_kb_focus = (sdl_get_keyboard_focus_fn) resolve_sdl_symbol("SDL_GetKeyboardFocus");
        get_rel = (sdl_get_window_rel_mode_fn) resolve_sdl_symbol("SDL_GetWindowRelativeMouseMode");
        get_flags = (sdl_get_window_flags_fn) resolve_sdl_symbol("SDL_GetWindowFlags");
        get_id = (sdl_get_window_id_fn) resolve_sdl_symbol("SDL_GetWindowID");
        get_err = (sdl_get_error_fn) resolve_sdl_symbol("SDL_GetError");
        qk_dbg("NAT: probe 函数解析 state=%p focus=%p kb=%p rel=%p flags=%p id=%p",
               (void *) get_state, (void *) get_focus, (void *) get_kb_focus,
               (void *) get_rel, (void *) get_flags, (void *) get_id);
    }
    if (get_state == NULL) return;
    float x = -1.0f, y = -1.0f;
    get_state(&x, &y);
    void *mouse_focus = get_focus != NULL ? get_focus() : NULL;
    void *kb_focus = get_kb_focus != NULL ? get_kb_focus() : NULL;
    int rel = 0;
    unsigned flags = 0;
    unsigned win_id = 0;
    if (mouse_focus != NULL) {
        if (get_rel != NULL) rel = get_rel(mouse_focus) ? 1 : 0;
        if (get_flags != NULL) flags = (unsigned) get_flags(mouse_focus);
        if (get_id != NULL) win_id = (unsigned) get_id(mouse_focus);
    }
    int lw = 0, lh = 0, pw = 0, ph = 0;
    {
        sdl_get_window_size_fn get_size = (sdl_get_window_size_fn) resolve_sdl_symbol("SDL_GetWindowSize");
        sdl_get_window_size_fn get_size_px = (sdl_get_window_size_fn) resolve_sdl_symbol("SDL_GetWindowSizeInPixels");
        if (get_size != NULL && mouse_focus != NULL) get_size(mouse_focus, &lw, &lh);
        if (get_size_px != NULL && mouse_focus != NULL) get_size_px(mouse_focus, &pw, &ph);
    }
    qk_dbg("NAT: probe(%s) mouse=(%.1f,%.1f) focus=%p(id=%u flags=0x%x rel=%d size=%dx%d px=%dx%d) kb=%p reuse=%p err=%s",
           tag != NULL ? tag : "?", x, y, mouse_focus, win_id, flags, rel, lw, lh, pw, ph, kb_focus,
           s_reused_sdl_window, (get_err != NULL && get_err() != NULL) ? get_err() : "-");
}

static void qk_install_event_watch(void) {
    static int s_installed = 0;
    if (s_installed) return;
    s_installed = 1;
    sdl_add_event_watch_fn add = (sdl_add_event_watch_fn) resolve_sdl_symbol("SDL_AddEventWatch");
    if (add == NULL) {
        qk_dbg("NAT: SDL_AddEventWatch 拿不到，事件监视器未装");
        return;
    }
    add(qk_sdl_event_filter, NULL);
    qk_dbg("NAT: SDL 事件监视器已安装");
}

/** `SDL_PollEvent` 代理：记录游戏是否在消费事件、拿到什么。 */
static bool qookix_SDL_PollEvent(void *event) {
    if (s_real_poll_event == NULL) {
        s_real_poll_event = (sdl_poll_event_fn) resolve_sdl_symbol("SDL_PollEvent");
        if (s_real_poll_event == NULL) return false;
    }
    bool got = s_real_poll_event(event);
    static int s_calls = 0, s_hits = 0;
    if (got) {
        ++s_hits;
        if (s_hits <= 30 || (s_hits % 100) == 0) {
            uint32_t type = event != NULL ? *(const uint32_t *) event : 0;
            if (type == 0x400u) {
                const uint32_t *p = (const uint32_t *) event;
                const float *f = (const float *) ((const char *) event + 28);
                qk_dbg("NAT: SDL_PollEvent motion win=%u x=%.1f y=%.1f (hits=%d calls=%d)",
                       p[4], f[0], f[1], s_hits, s_calls);
            } else {
                qk_dbg("NAT: SDL_PollEvent type=0x%x (hits=%d calls=%d)", type, s_hits, s_calls);
            }
        }
    } else {
        ++s_calls;
        if ((s_calls % 600) == 0) {
            qk_dbg("NAT: SDL_PollEvent 空转 calls=%d hits=%d", s_calls, s_hits);
        }
    }
    return got;
}

static void *qookix_SDL_CreateWindow(const char *title, int w, int h, uint64_t flags) {
    if (s_reused_sdl_window != NULL) {
        LOGI("SDL 窗口复用：跳过建第二个窗口（\"%s\"），返回已有窗口 %p",
             title != NULL ? title : "?", s_reused_sdl_window);
        qk_dbg("NAT: 窗口复用（跳过第二个窗口 \"%s\" %dx%d）reuse=%p", title != NULL ? title : "?",
               w, h, s_reused_sdl_window);
        s_last_window = s_reused_sdl_window;
        qk_sync_window_size(s_reused_sdl_window, "复用后");
        return s_reused_sdl_window;
    }
    sdl_create_window_fn real = (sdl_create_window_fn) resolve_sdl_symbol("SDL_CreateWindow");
    if (real == NULL) {
        LOGE("SDL 代理：找不到真正的 SDL_CreateWindow");
        return NULL;
    }
    s_reused_sdl_window = real(title, w, h, flags);
    s_last_window = s_reused_sdl_window;
    LOGI("SDL 建窗（第一个，%dx%d）：%p", w, h, s_reused_sdl_window);
    {
        sdl_get_window_id_fn get_id = (sdl_get_window_id_fn) resolve_sdl_symbol("SDL_GetWindowID");
        sdl_get_window_flags_fn get_flags = (sdl_get_window_flags_fn) resolve_sdl_symbol("SDL_GetWindowFlags");
        qk_dbg("NAT: 建窗(第一个) \"%s\" %dx%d win=%p id=%u flags=0x%x",
               title != NULL ? title : "?", w, h, s_reused_sdl_window,
               (get_id != NULL && s_reused_sdl_window != NULL) ? (unsigned) get_id(s_reused_sdl_window) : 0u,
               (get_flags != NULL && s_reused_sdl_window != NULL) ? (unsigned) get_flags(s_reused_sdl_window) : 0u);
    }
    qk_install_event_watch();
    qk_sync_window_size(s_reused_sdl_window, "建窗后");
    return s_reused_sdl_window;
}

static void *qookix_SDL_CreateWindowWithProperties(unsigned props) {
    if (s_reused_sdl_window != NULL) {
        LOGI("SDL 窗口复用：跳过建第二个窗口（带属性版），返回已有窗口 %p", s_reused_sdl_window);
        s_last_window = s_reused_sdl_window;
        qk_sync_window_size(s_reused_sdl_window, "复用后(属性版)");
        return s_reused_sdl_window;
    }
    sdl_create_window_props_fn real =
            (sdl_create_window_props_fn) resolve_sdl_symbol("SDL_CreateWindowWithProperties");
    if (real == NULL) {
        /* 老一点的 SDL3 没有这个入口，退回普通版（能拿到属性差异也不大） */
        return qookix_SDL_CreateWindow("Minecraft", 320, 480, 0);
    }
    s_reused_sdl_window = real(props);
    s_last_window = s_reused_sdl_window;
    LOGI("SDL 建窗（第一个，属性版）：%p", s_reused_sdl_window);
    qk_install_event_watch();
    qk_sync_window_size(s_reused_sdl_window, "建窗后(属性版)");
    return s_reused_sdl_window;
}

static void qookix_SDL_DestroyWindow(void *window) {
    if (window != NULL && window == s_reused_sdl_window) {
        LOGI("SDL 窗口复用：忽略对复用窗口的销毁请求（销毁它会把启动器的窗口一起带走）");
        return;
    }
    sdl_destroy_window_fn real = (sdl_destroy_window_fn) resolve_sdl_symbol("SDL_DestroyWindow");
    if (real != NULL) {
        real(window);
    }
}

/* ===================== 26.3：帧率计数点 =====================
 *
 * 性能面板的帧率来自 `perf_counters.c`，而它只在两个地方被喂数据：
 *   - `gl_bridge.c`：EGL swap 之后（GL4ES / MobileGlues 路径）
 *   - `osm_bridge.c`：`ANativeWindow_unlockAndPost` 之后（Zink 路径）
 * **26.3 都不走** —— 它用 SDL3 自建窗口自绘，换帧发生在 libSDL3 内部，
 * 于是 `perf.txt` 里 fps 恒为 0，面板上「帧率」勾了也只显示 `--`，
 * 而 CPU/内存/分辨率（Java 侧自己读的）一切正常 —— 用户看到的就是
 * 「只有 CPU、内存和分辨率能显示」。
 *
 * 修法：MC 26.3 的 SDL 符号也是从 `DynamicLinkLoader.ndlsym` 拿的（LWJGL 的 SDL 绑定），
 * 就在下面那个已经存在的出口把 **`SDL_GL_SwapWindow`** 换成代理 ——
 * 它是 SDL 的换帧函数，每帧必经，位置正好等于 gl_bridge 里的 EGL swap。
 * 其余符号照旧透传，不影响窗口复用那套。
 */
typedef bool (*sdl_gl_swap_window_fn)(void *);

static bool qookix_SDL_GL_SwapWindow(void *window) {
    static sdl_gl_swap_window_fn real = NULL;
    static int logged = 0;
    if (real == NULL) {
        real = (sdl_gl_swap_window_fn) resolve_sdl_symbol("SDL_GL_SwapWindow");
        if (real == NULL) {
            /* 拿不到真函数就别拦：宁可没有帧率，也不能让游戏画不出来 */
            LOGE("SDL 代理：找不到真正的 SDL_GL_SwapWindow，帧率计数点未生效");
            return false;
        }
    }
    if (!logged) {
        logged = 1;
        LOGI("SDL 代理：SDL_GL_SwapWindow 已接管（26.3 帧率计数点生效）");
    }
    bool ret = real(window);
    perf_frame(); /* 性能面板的帧计数（26.3 / SDL 路径） */
    /* 转屏 / 分屏 / 窗口重建后 Surface 尺寸会变，MC 的 Window.width/height 得跟着更新，
     * 否则鼠标坐标又会错位（与建窗时那次 RESIZED 是同一个道理）。约每 60 帧查一次。 */
    static int s_size_check = 0;
    if ((++s_size_check % 60) == 0 && window != NULL) {
        static sdl_get_window_size_fn get_px = NULL;
        if (get_px == NULL) get_px = (sdl_get_window_size_fn) resolve_sdl_symbol("SDL_GetWindowSizeInPixels");
        static int s_last_w = 0, s_last_h = 0;
        int w = 0, h = 0;
        if (get_px != NULL) get_px(window, &w, &h);
        if (w > 0 && h > 0 && (w != s_last_w || h != s_last_h)) {
            s_last_w = w;
            s_last_h = h;
            qk_push_resize_event(window, w, h);
        }
    }
    return ret;
}

/** `DynamicLinkLoader.ndlsym` 的替身：只换 SDL 窗口相关的那几个，其余透传。 */
static jlong ndlsym_bugfix(__attribute__((unused)) JNIEnv *env,
                           __attribute__((unused)) jclass class,
                           jlong handle,
                           jlong name_ptr) {
    const char *name = (const char *) (intptr_t) name_ptr;
    if (name != NULL) {
        if (strcmp(name, "SDL_CreateWindow") == 0) {
            LOGI("SDL 代理：SDL_CreateWindow 换成窗口复用版");
            return (jlong) (intptr_t) qookix_SDL_CreateWindow;
        }
        if (strcmp(name, "SDL_CreateWindowWithProperties") == 0) {
            LOGI("SDL 代理：SDL_CreateWindowWithProperties 换成窗口复用版");
            return (jlong) (intptr_t) qookix_SDL_CreateWindowWithProperties;
        }
        if (strcmp(name, "SDL_DestroyWindow") == 0) {
            LOGI("SDL 代理：SDL_DestroyWindow 换成忽略销毁版");
            return (jlong) (intptr_t) qookix_SDL_DestroyWindow;
        }
        // 帧率计数点：SDL 每帧换帧的必经函数（26.3 的性能面板靠它拿 FPS）
        if (strcmp(name, "SDL_GL_SwapWindow") == 0) {
            return (jlong) (intptr_t) qookix_SDL_GL_SwapWindow;
        }
        // 诊断：游戏到底有没有在消费事件（26.3 输入失效排查）
        if (strcmp(name, "SDL_PollEvent") == 0) {
            qk_dbg("NAT: 游戏解析了 SDL_PollEvent（已换成诊断代理）");
            return (jlong) (intptr_t) qookix_SDL_PollEvent;
        }
        // MC 用这两个把事件换算成窗口句柄；焦点丢失时它们会返回 NULL，
        // 那样 MC 会把整条事件丢掉（见 qookix_SDL_GetWindowFromEvent 的说明）。
        if (strcmp(name, "SDL_GetWindowFromEvent") == 0) {
            return (jlong) (intptr_t) qookix_SDL_GetWindowFromEvent;
        }
        if (strcmp(name, "SDL_GetWindowFromID") == 0) {
            return (jlong) (intptr_t) qookix_SDL_GetWindowFromID;
        }
    }
    return (jlong) (intptr_t) dlsym((void *) (intptr_t) handle, name);
}

/**
 * Install the LWJGL dlopen hook. This allows us to mitigate linker bugs and add custom library overrides.
 */
void installLwjglDlopenHook(JNIEnv *env) {
    LOGI("Installing LWJGL dlopen() hook");
    jclass dynamicLinkLoader = (*env)->FindClass(env, "org/lwjgl/system/linux/DynamicLinkLoader");
    if(dynamicLinkLoader == NULL) {
        LOGE("Failed to find the target class");
        (*env)->ExceptionClear(env);
        return;
    }
    // ndlsym 也一起接管：只在出口给 SDL 窗口相关函数换代理，别的照原样解析（26.3 需要）。
    JNINativeMethod ndlopenMethod[] = {
            {"ndlopen", "(JI)J", &ndlopen_bugfix},
            {"ndlsym",  "(JJ)J", &ndlsym_bugfix}
    };
    if((*env)->RegisterNatives(env, dynamicLinkLoader, ndlopenMethod, 2) != 0) {
        LOGE("Failed to register the hooked method");
        (*env)->ExceptionClear(env);
    }
}