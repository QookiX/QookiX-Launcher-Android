package net.kdt.pojavlaunch;

import static android.os.Build.VERSION.SDK_INT;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.database.Cursor;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.provider.OpenableColumns;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.View;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import com.zhayi.qookix.R;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import net.kdt.pojavlaunch.prefs.LauncherPreferences;

import org.lwjgl.glfw.CallbackBridge;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/**
 * Pojav 的 {@code net.kdt.pojavlaunch.Tools} 的精简替身。
 *
 * <p>原版 Tools.java 有 1600 多行，牵扯整个启动器（下载、整合包、多运行时、文件选择器…）。
 * QookiX 只需要控制层真正用到的那 22 个成员，于是这里按原语义逐个实现，
 * 方法名/签名/行为与原版一致，这样上游的 customcontrols 代码可以原样编译。
 *
 * <p><b>与原版的差异（有意为之）</b>：
 * <ul>
 *   <li>存储根目录用 QookiX 的 {@code <files>/controlmap}（原版是
 *       {@code <storage>/games/PojavLauncher/controlmap}）；SharedPreferences 由 QookiX 管理。</li>
 *   <li>{@link #showError} 不再弹 Pojav 的 FatalErrorActivity，改为 Toast + logcat。</li>
 *   <li>{@link #checkStorageInteractive}/{@link #initStorageConstants} 对 QookiX 是恒真/空操作
 *       —— 应用私有目录不需要存储权限。</li>
 * </ul>
 */
public class Tools {

    public static final String APP_NAME = "QookiX";

    /** 主线程 Handler（原版同名同义）。 */
    public static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());

    /** Gson 实例：控制布局 JSON 的序列化/反序列化（字段名即磁盘格式，绝不能改）。 */
    public static final Gson GLOBAL_GSON = new GsonBuilder()
            .setPrettyPrinting()
            .disableHtmlEscaping()
            .create();

    /** 当前显示度量。控制层在<b>字段初始化</b>里就读它，所以必须在构造任何控件前赋值。 */
    public static DisplayMetrics currentDisplayMetrics = null;

    /** 当前实例的游戏目录（Pojav 的 Tools.DIR_GAME_NEW）。由 GameActivity 在 onCreate 里赋值。 */
    public static String DIR_GAME_NEW = null;

    /** 控制布局目录。 */
    public static String CTRLMAP_PATH = null;
    /** 默认控制布局文件（{@code CTRLMAP_PATH/default.json}）。 */
    public static String CTRLDEF_FILE = null;

    private Tools() {
    }

    // ---------------------------------------------------------------- 存储

    /**
     * 初始化存储常量。原版会去申请外部存储；QookiX 用应用私有目录，无需权限。
     */
    public static void initStorageConstants(Context context) {
        if (context == null) return;
        File dir = new File(context.getFilesDir(), "controlmap");
        if (!dir.exists() && !dir.mkdirs()) {
            Log.w(APP_NAME, "无法创建控制布局目录: " + dir);
        }
        CTRLMAP_PATH = dir.getAbsolutePath();
        CTRLDEF_FILE = CTRLMAP_PATH + "/default.json";
    }

    /** QookiX 使用应用私有目录，存储永远可用。 */
    public static boolean checkStorageInteractive(Activity activity) {
        return true;
    }

    // ---------------------------------------------------------------- 单位换算

    public static float dpToPx(float dp) {
        DisplayMetrics metrics = currentDisplayMetrics;
        if (metrics == null) {
            // 极早期的调用（布局 inflate 之前）兜底：按 1x 处理，避免 NPE 直接崩。
            return dp;
        }
        return dp * metrics.density;
    }

    public static float pxToDp(float px) {
        DisplayMetrics metrics = currentDisplayMetrics;
        if (metrics == null) return px;
        return px / metrics.density;
    }

    /** 原版语义：非空且非空白字符串。 */
    public static boolean isValidString(String string) {
        return string != null && !string.trim().isEmpty();
    }

    // ---------------------------------------------------------------- 文件读写

    public static String read(String path) throws IOException {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }

    public static void write(String path, String content) throws IOException {
        File file = new File(path);
        File parent = file.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("无法创建目录: " + parent);
        }
        try (OutputStreamWriter writer = new OutputStreamWriter(
                new FileOutputStream(file), StandardCharsets.UTF_8)) {
            writer.write(content);
        }
    }

    // ---------------------------------------------------------------- UI 线程

    public static void runOnUiThread(Runnable runnable) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runnable.run();
        } else {
            MAIN_HANDLER.post(runnable);
        }
    }

    // ---------------------------------------------------------------- 平台判断

    public static boolean isAndroid8OrHigher() {
        return SDK_INT >= Build.VERSION_CODES.O;
    }

    public static boolean deviceSupportsGyro(Context context) {
        if (context == null) return false;
        try {
            SensorManager manager =
                    (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
            return manager != null
                    && manager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    // ---------------------------------------------------------------- 显示

    /**
     * 读取并缓存当前显示度量（照 Pojav 原实现）。
     *
     * 必须用 {@code getRealMetrics}（真实屏幕尺寸，含系统栏区域），而不是
     * {@code getResources().getDisplayMetrics()}：后者会扣掉系统栏，算出来的
     * ${screen_width} / ${screen_height} 偏小，用 ${right} / ${bottom} 定位的控制按钮会整体偏移。
     * 多窗口 / 画中画下才退回窗口尺寸（此时「全屏」没有意义）。
     *
     * ⚠️ 这里仍保留了 Pojav 上游的「不忽略刘海就把刘海宽度从可用区里扣掉」。这会让
     * 返回值**比真实视口窄一截**，所以只适合布局前的临时基线：真正写控制布局基线
     * （{@link #updateWindowSize(Activity)}）和要求与触摸坐标对齐的 SDL 窗口尺寸，
     * 都不能用它的宽度。需要不扣的数值请用 {@link #getRawDisplayMetrics(Activity)}。
     */
    public static DisplayMetrics getDisplayMetrics(Activity activity) {
        DisplayMetrics displayMetrics = new DisplayMetrics();

        if (SDK_INT >= Build.VERSION_CODES.N
                && (activity.isInMultiWindowMode() || activity.isInPictureInPictureMode())) {
            // 自由窗口/分屏下要的是窗口尺寸，不是屏幕尺寸
            displayMetrics = activity.getResources().getDisplayMetrics();
        } else {
            if (SDK_INT >= Build.VERSION_CODES.R) {
                activity.getDisplay().getRealMetrics(displayMetrics);
            } else {
                activity.getWindowManager().getDefaultDisplay().getRealMetrics(displayMetrics);
            }
            if (!LauncherPreferences.PREF_IGNORE_NOTCH) {
                // 不忽略刘海时，把刘海占掉的那一边从可用区域里扣掉
                if (activity.getResources().getConfiguration().orientation
                        == Configuration.ORIENTATION_PORTRAIT) {
                    displayMetrics.heightPixels -= LauncherPreferences.PREF_NOTCH_SIZE;
                } else {
                    displayMetrics.widthPixels -= LauncherPreferences.PREF_NOTCH_SIZE;
                }
            }
        }
        currentDisplayMetrics = displayMetrics;
        return displayMetrics;
    }

    /**
     * 真实屏幕像素尺寸，**不扣刘海、不扣系统栏**。
     *
     * 与 {@link #getDisplayMetrics(Activity)} 的唯一区别就是它不做上面那一步
     * 「按 Pojav 语义扣掉刘海宽度」：凡是要和**触摸/鼠标坐标对齐**的地方都不能扣 ——
     * 触摸事件的坐标是 0..真实屏宽，窗口若按「屏宽 − 刘海」当坐标系，右侧那一截
     * 就永远点不到。本机（OnePlus8，横屏 2400×1080）挖孔在屏幕左侧、宽 123px，
     * 扣完就是 2277，正好是 SDL 日志里那个偏小的窗口宽度。
     */
    public static DisplayMetrics getRawDisplayMetrics(Activity activity) {
        DisplayMetrics displayMetrics = new DisplayMetrics();
        if (SDK_INT >= Build.VERSION_CODES.N
                && (activity.isInMultiWindowMode() || activity.isInPictureInPictureMode())) {
            // 自由窗口/分屏下要的是窗口尺寸，不是屏幕尺寸
            displayMetrics.setTo(activity.getResources().getDisplayMetrics());
            return displayMetrics;
        }
        if (SDK_INT >= Build.VERSION_CODES.R) {
            activity.getDisplay().getRealMetrics(displayMetrics);
        } else {
            activity.getWindowManager().getDefaultDisplay().getRealMetrics(displayMetrics);
        }
        return displayMetrics;
    }

    /**
     * 把「屏幕边长 × 缩放系数」取整成偶数。
     * 奇数宽度会让部分 GPU 的 EGL 配置选择失败，原版同样强制偶数。
     */
    public static int getDisplayFriendlyRes(int displaySideRes, float scaling) {
        displaySideRes *= scaling;
        if (displaySideRes % 2 != 0) displaySideRes--;
        return displaySideRes;
    }

    /**
     * 把「显示区域的完整尺寸」写进 {@link CallbackBridge#physicalWidth}/{@link CallbackBridge#physicalHeight}。
     *
     * 这两个值决定控制按钮动态表达式里的 ${screen_width} / ${screen_height} / ${right} / ${bottom}，
     * **必须在加载控制布局之前**调用；否则 ${bottom} / ${right} / ${screen_height} 会算出负数，
     * 按钮被摆到屏幕外 —— 表现为「只有靠 ${margin} 定位的左上角几个按钮可见，WASD 全都不见」。
     *
     * ⚠️ 这里必须用**当前窗口视口的完整像素尺寸**，不能是「真实屏幕减去刘海宽度」：
     * 触摸 / 虚拟鼠标的坐标是相对窗口发的（0..视口宽），控制按钮的 ${screen_width} /
     * ${right} 必须落在同一套坐标里。本机（OnePlus8，横屏 2400×1080，挖孔在左侧 123px）
     * 以前用 getRealMetrics() 再扣刘海 → 基线 2277、视口 2400，靠右定位的按钮被摆进来
     * 123px，表现就是用户报的「控件整体左挤、右侧空一块」（问题清单里那条一直没根治）。
     * 游戏侧 SDL 也拿这个数当窗口宽度（见 MinecraftGLSurface），于是排版坐标系更小、
     * 鼠标命中判定与触摸坐标错位 —— 26.3 主菜单点不中。
     *
     * 视口尺寸取 decorView 的实测宽高：沉浸式下等于整块屏（本机 getWidth() = 2400），
     * 编辑器里导航栏常驻时就是减去导航栏后的可见宽度，两边都自洽；尚未布局时
     * （decor 宽高为 0）退回 {@link #getRawDisplayMetrics(Activity)} 的真实屏幕尺寸。
     */
    public static void updateWindowSize(Activity activity) {
        if (activity == null) return;
        DisplayMetrics metrics = getRawDisplayMetrics(activity);
        View decor = activity.getWindow() == null ? null : activity.getWindow().getDecorView();
        if (decor != null && decor.getWidth() > 0 && decor.getHeight() > 0) {
            metrics.widthPixels = decor.getWidth();
            metrics.heightPixels = decor.getHeight();
        }
        currentDisplayMetrics = metrics;

        CallbackBridge.physicalWidth = metrics.widthPixels;
        CallbackBridge.physicalHeight = metrics.heightPixels;
    }

    // ---------------------------------------------------------------- 错误提示

    public static void showError(Context context, Throwable throwable) {
        showError(context, throwable, false);
    }

    public static void showError(Context context, Throwable throwable, boolean exit) {
        Log.e(APP_NAME, "控制层异常", throwable);
        if (context == null) return;
        final String message = throwable == null
                ? "未知错误"
                : throwable.getClass().getSimpleName() + ": " + throwable.getMessage();
        runOnUiThread(() -> {
            try {
                Toast.makeText(context.getApplicationContext(), message, Toast.LENGTH_LONG).show();
            } catch (Throwable ignored) {
            }
        });
    }

    // ---------------------------------------------------------------- 文件选择

    /** 从 {@code content://} Uri 解析出显示用文件名（导入控制布局时用）。 */
    public static String getFileName(Context context, Uri uri) {
        if (uri == null) return null;
        String result = null;
        if ("content".equals(uri.getScheme())) {
            try (Cursor cursor = context.getContentResolver()
                    .query(uri, null, null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    int index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                    if (index >= 0) result = cursor.getString(index);
                }
            } catch (Throwable ignored) {
            }
        }
        if (result == null) {
            String path = uri.getPath();
            if (path != null) {
                int cut = path.lastIndexOf('/');
                result = cut >= 0 ? path.substring(cut + 1) : path;
            }
        }
        return result;
    }

    // ---------------------------------------------------------------- 退出

    /**
     * Pojav 的「强制关闭游戏」对话框。
     *
     * 注意与上游的差异：原版直接 {@code Process.killProcess} 杀掉整个进程；
     * QookiX 的游戏 JVM 需要优雅退出（Rust 侧要落存档/日志），所以由调用方
     * （{@code GameActivity}）先走 {@code TauriBridge.killGame()}，这里只保留
     * 极端情况下的兜底杀进程。
     */
    public static void dialogForceClose(Context ctx) {
        new AlertDialog.Builder(ctx)
                .setMessage(R.string.mcn_exit_confirm)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                    try {
                        fullyExit();
                    } catch (Throwable th) {
                        Log.w(APP_NAME, "Could not enable System.exit() method!", th);
                    }
                })
                .show();
    }

    public static void fullyExit() {
        Process.killProcess(Process.myPid());
    }
}
