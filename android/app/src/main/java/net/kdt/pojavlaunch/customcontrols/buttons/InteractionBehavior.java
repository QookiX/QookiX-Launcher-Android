package net.kdt.pojavlaunch.customcontrols.buttons;

import net.kdt.pojavlaunch.customcontrols.ControlData;

/**
 * 控件交互行为模型（对照 ZL2 `InteractionBehavior`）：
 * 把 `isToggle` 与 `isSwipeable` 收敛为三个互斥模式，避免两者同时开启时行为打架。
 */
public enum InteractionBehavior {
    /** 普通按钮：按下保持，松开释放，越界不释放，不参与滑动链。 */
    PRESS(false, false, false),
    /** 可滑动按钮：越界自动释放，可被滑入，不拦滑动链。 */
    SWIPABLE(true, true, false),
    /** 可切换按钮：点击切换开/关，越界不释放，活跃时阻止滑动链传播。 */
    TOGGLE(false, false, true);

    public final boolean releaseOnOutOfBounds;
    public final boolean canBeSwipedTo;
    public final boolean blocksSwipeChain;

    InteractionBehavior(boolean releaseOnOutOfBounds, boolean canBeSwipedTo, boolean blocksSwipeChain) {
        this.releaseOnOutOfBounds = releaseOnOutOfBounds;
        this.canBeSwipedTo = canBeSwipedTo;
        this.blocksSwipeChain = blocksSwipeChain;
    }

    public static InteractionBehavior of(boolean isToggle, boolean isSwipeable) {
        if (isToggle) return TOGGLE;
        if (isSwipeable) return SWIPABLE;
        return PRESS;
    }

    public static InteractionBehavior of(ControlData data) {
        if (data == null) return PRESS;
        return of(data.isToggle, data.isSwipeable);
    }
}
