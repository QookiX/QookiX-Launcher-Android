package org.lwjgl.openal;

import java.nio.IntBuffer;
import org.lwjgl.system.Checks;
import org.lwjgl.system.JNI;
import org.lwjgl.system.MemoryUtil;

/**
 * 26.1 兼容性补丁：部分安卓随包的 `libopenal.so` 未导出 `ALC_SOFT_system_events`
 * （`alcEventIsSupportedSOFT == 0L`）。原版 LWJGL 会直接 `Checks.check(0L)` 抛
 * `NullPointerException` 导致 MC 26.1 启动崩在 `SoundEngine.<init>`。
 *
 * 这里在函数指针为 0 时优雅降级为 `ALC_EVENT_NOT_SUPPORTED_SOFT`（6618），
 * 存在时仍原样调用原生实现。
 */
public class SOFTSystemEvents {
    public static final int ALC_EVENT_TYPE_DEFAULT_DEVICE_CHANGED_SOFT = 6614;
    public static final int ALC_EVENT_TYPE_DEVICE_ADDED_SOFT = 6615;
    public static final int ALC_EVENT_TYPE_DEVICE_REMOVED_SOFT = 6616;
    public static final int ALC_PLAYBACK_DEVICE_SOFT = 6612;
    public static final int ALC_CAPTURE_DEVICE_SOFT = 6613;
    public static final int ALC_EVENT_SUPPORTED_SOFT = 6617;
    public static final int ALC_EVENT_NOT_SUPPORTED_SOFT = 6618;

    protected SOFTSystemEvents() {
        throw new UnsupportedOperationException();
    }

    public static int alcEventIsSupportedSOFT(int eventType, int deviceType) {
        long fn = ALC.getICD().alcEventIsSupportedSOFT;
        if (fn == 0L) {
            return ALC_EVENT_NOT_SUPPORTED_SOFT;
        }
        return JNI.invokeI(eventType, deviceType, fn);
    }

    public static boolean nalcEventControlSOFT(int count, long events, boolean enable) {
        long fn = ALC.getICD().alcEventControlSOFT;
        if (fn == 0L) {
            return false;
        }
        return JNI.invokePZ(count, events, enable, fn);
    }

    public static boolean alcEventControlSOFT(IntBuffer events, boolean enable) {
        return nalcEventControlSOFT(Checks.remainingSafe(events), MemoryUtil.memAddressSafe(events), enable);
    }

    public static void nalcEventCallbackSOFT(long callback, long userParam) {
        long fn = ALC.getICD().alcEventCallbackSOFT;
        if (fn == 0L) {
            return;
        }
        JNI.invokePPV(callback, userParam, fn);
    }

    public static void alcEventCallbackSOFT(SOFTSystemEventProcI callback, long userParam) {
        nalcEventCallbackSOFT(MemoryUtil.memAddressSafe(callback), userParam);
    }

    public static boolean alcEventControlSOFT(int[] events, boolean enable) {
        long fn = ALC.getICD().alcEventControlSOFT;
        if (fn == 0L) {
            return false;
        }
        return JNI.invokePZ(Checks.lengthSafe(events), events, enable, fn);
    }
}
