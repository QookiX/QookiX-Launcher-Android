package net.kdt.pojavlaunch.customcontrols;

import java.util.Iterator;
import java.util.List;

public class LayoutSanitizer {

    // Maybe add more conditions here later?
    private static boolean isInvalidFormula(String formula) {
        return formula.contains("Infinity");
    }

    /**
     * GLFW 定义的最大键码（`GLFW_KEY_LAST` = 348）。
     *
     * 2026-10-29 加（外部审计 B26）：布局 JSON 是**用户可导入**的，
     * keycode 字段以前完全不校验，一路带到 native 的
     * `pojav_environ->keyDownBuffer[max(0, key-31)]` 直接下标写 ——
     * 那是 317 字节的堆缓冲，一个 999 就是堆越界写。
     * native 侧已加真实容量校验（越界跳过写入），这里再做一道。
     */
    private static final int MAX_KEYCODE = 348;

    /**
     * 允许的最小键码。
     *
     * ⚠️ 2026-11-02（用户反馈「鼠标 / 左右键 / 控件 / 键盘 这几个按键失灵」）：
     * 这是我自己在 B26 修复里引入的回归 —— 当时写的是 `codes[i] < 0 → 归零`，
     * 但 `ControlData` 里 -1 ~ -9 **正是**这些特殊按钮的键码：
     *   -1 键盘 / -2 控件 / -3 鼠标左键 / -4 鼠标右键 / -5 虚拟鼠标
     *   -6 中键 / -7 滚轮上 / -8 滚轮下 / -9 菜单
     * 一钳就全变成 0（= 未知键），用户看到的就是「这几个键全失灵」。
     * 最小合法值跟随特殊按钮的编号。
     */
    private static final int MIN_KEYCODE = ControlData.SPECIALBTN_FORCE_MENU;

    /** 把越界的键码钉回合法范围（原地修改），返回是否改动过。 */
    private static boolean clampKeycodes(ControlData controlData) {
        boolean changed = clampKeycodes(controlData.keycodes, MIN_KEYCODE);
        for (ControlData.Action action : new ControlData.Action[]{controlData.pressAction, controlData.clickAction,
                controlData.longPressAction, controlData.doubleClickAction}) {
            if (action != null) changed |= clampKeycodes(action.keys, MIN_KEYCODE);
        }
        if (controlData instanceof ControlJoystickData) {
            ControlJoystickData joystick = (ControlJoystickData) controlData;
            for (int[] keys : new int[][]{joystick.forwardKeys, joystick.backwardKeys, joystick.leftKeys,
                    joystick.rightKeys, joystick.forwardLockKeys}) {
                changed |= clampKeycodes(keys, 0);
            }
            if (joystick.directionKeys != null) {
                for (int[] keys : joystick.directionKeys) changed |= clampKeycodes(keys, 0);
            }
        }
        return changed;
    }

    private static boolean clampKeycodes(int[] codes, int min) {
        if (codes == null) return false;
        boolean changed = false;
        for (int i = 0; i < codes.length; i++) {
            // 负数是启动器的特殊按键（见 MIN_KEYCODE 注释）。
            if (codes[i] < min || codes[i] > MAX_KEYCODE) {
                codes[i] = 0;
                changed = true;
            }
        }
        return changed;
    }

    /** 主键码槽位数（编辑器固定 4 个 spinner，见 EditControlSideDialog）。 */
    private static final int KEYCODE_SLOTS = 4;

    /**
     * 把主键码字段规整成固定的 4 槽。
     *
     * 布局 JSON 是用户可以导入/手改的，`keycodes` 长度不受 gson 约束：5 个以上会让
     * `ControlData(ControlData)` 的深拷贝（克隆按键）与属性面板的 spinner 循环直接越界崩掉，
     * 少于 4 个则让面板漏填。这里统一补齐/截断，值域校验交给 {@link #clampKeycodes}。
     */
    private static boolean normalizeKeycodes(ControlData controlData) {
        int[] codes = controlData.keycodes;
        if (codes != null && codes.length == KEYCODE_SLOTS) return false;
        int[] normalized = new int[KEYCODE_SLOTS];
        if (codes != null) System.arraycopy(codes, 0, normalized, 0, Math.min(codes.length, KEYCODE_SLOTS));
        controlData.keycodes = normalized;
        return true;
    }

    private static boolean isSaneData(ControlData controlData) {
        if(controlData.getWidth() == 0 || controlData.getHeight() == 0) return false;
        if(isInvalidFormula(controlData.dynamicX) || isInvalidFormula(controlData.dynamicY)) return false;
        return true;
    }

    private static ControlData getControlData(Object dataEntry) {
        if(dataEntry instanceof ControlData) {
            return (ControlData) dataEntry;
        }else if(dataEntry instanceof ControlDrawerData) {
            return ((ControlDrawerData) dataEntry).properties;
        }else return null; // JSON 里可能是 null 或类型不对的条目，按「不可用」丢掉
    }

    private static boolean sanitizeList(List<?> controlDataList) {
        if (controlDataList == null) return false;
        boolean madeChanges = false;
        Iterator<?> iterator = controlDataList.iterator();
        while(iterator.hasNext()) {
            ControlData controlData = getControlData(iterator.next());
            if(controlData == null || !isSaneData(controlData)) {
                madeChanges = true;
                iterator.remove();
                continue;
            }
            if (normalizeKeycodes(controlData)) madeChanges = true;
            // 键码越界不是「删掉这个按键」，而是钉回 0（保住用户画好的按钮）
            if (clampKeycodes(controlData)) madeChanges = true;
        }
        return madeChanges;
    }

    /**
     * Check all buttons in a control layout and ensure they're sane (contain values valid enough
     * to be displayed properly). Removes any buttons deemed not sane.
     * @param controls the original control layout.
     * @return whether the sanitization process made any changes to the layout
     */
    public static boolean sanitizeLayout(CustomControls controls) {
        if (controls == null) return false;
        boolean madeChanges = sanitizeList(controls.mControlDataList);
        if(sanitizeList(controls.mDrawerDataList)) madeChanges = true;
        if (controls.mDrawerDataList != null) {
            // 抽屉本体已经过 sanitizeList，但子按钮列表是独立的，可能为 null 或含 null 条目
            for (ControlDrawerData drawer : controls.mDrawerDataList) {
                if (drawer == null || drawer.buttonProperties == null) continue;
                for (ControlData button : drawer.buttonProperties) {
                    if (button == null) continue;
                    if (normalizeKeycodes(button)) madeChanges = true;
                    if (clampKeycodes(button)) madeChanges = true;
                }
            }
        }
        if(sanitizeList(controls.mJoystickDataList)) madeChanges = true;
        return madeChanges;
    }
}
