package net.kdt.pojavlaunch.customcontrols.gamepad;

/** 手柄上真实存在的按钮；标记为 toggleable 时按一下切换（潜行这类）。 */
public class GamepadButton extends GamepadEmulatedButton {
    public boolean isToggleable = false;
    private boolean mIsToggled = false;

    @Override
    protected void onDownStateChanged(boolean isDown) {
        if (isToggleable) {
            // 切换式：只认按下的那一下，抬起不动
            if (!isDown) return;
            mIsToggled = !mIsToggled;
            Gamepad.sendInput(keycodes, mIsToggled);
            return;
        }
        super.onDownStateChanged(isDown);
    }

    @Override
    public void resetButtonState() {
        // 复位必须把切换状态一起清掉。原来「按住不放时复位」（mIsDown && mIsToggled）走的是
        // super 分支：键补发了抬起，但 mIsToggled 还是 true，之后第一次按下反而发 key up，
        // 潜行要按两下才生效（换映射表时正按着摇杆就会触发）。
        if (mIsToggled && !mIsDown) Gamepad.sendInput(keycodes, false);
        mIsToggled = false;
        super.resetButtonState();
    }
}
