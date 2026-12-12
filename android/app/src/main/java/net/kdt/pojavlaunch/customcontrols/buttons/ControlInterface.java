package net.kdt.pojavlaunch.customcontrols.buttons;

import static android.view.View.INVISIBLE;
import static android.view.View.VISIBLE;
import static net.kdt.pojavlaunch.prefs.LauncherPreferences.PREF_BUTTONSIZE;

import android.annotation.SuppressLint;
import android.graphics.drawable.GradientDrawable;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.annotation.CallSuper;
import androidx.core.math.MathUtils;

import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.customcontrols.ControlData;
import net.kdt.pojavlaunch.customcontrols.ControlLayout;
import net.kdt.pojavlaunch.customcontrols.handleview.EditControlSideDialog;

import org.lwjgl.glfw.CallbackBridge;

/**
 * Interface injecting custom behavior to a View.
 * Most of the injected behavior is editing behavior,
 * sending keys has to be implemented by sub classes.
 */
public interface ControlInterface extends View.OnLongClickListener {
    View getControlView();

    ControlData getProperties();

    default void setProperties(ControlData properties) {
        setProperties(properties, true);
    }

    /**
     * Remove the button presence from the CustomControl object
     * You need to use {getControlParent()} for this.
     */
    void removeButton();

    /**
     * Duplicate the data of the button and add a view with the duplicated data
     * Relies on the ControlLayout for the implementation.
     */
    void cloneButton();

    default void setVisible(boolean isVisible) {
        if (!isVisible && getControlView().getVisibility() == VISIBLE) cancelControlInput();
        getControlView().setVisibility(isVisible ? VISIBLE : INVISIBLE);
    }

    default void cancelControlInput() {}

    void sendKeyPresses(boolean isDown);

    /**
     * Load the values and hide non useful forms
     */
    void loadEditValues(EditControlSideDialog editControlDialog);

    default ControlLayout getControlLayoutParent() {
        return (ControlLayout) getControlView().getParent();
    }

    /**
     * Apply conversion steps for when the view is created
     */
    default ControlData preProcessProperties(ControlData properties, ControlLayout layout) {
        //Size
        if (properties.widthFraction == 0) {
            properties.setWidth(properties.getWidth() / layout.getLayoutScale() * PREF_BUTTONSIZE);
        }
        if (properties.heightFraction == 0) {
            properties.setHeight(properties.getHeight() / layout.getLayoutScale() * PREF_BUTTONSIZE);
        }

        //Visibility
        properties.isHideable = !properties.containsKeycode(ControlData.SPECIALBTN_TOGGLECTRL) && !properties.containsKeycode(ControlData.SPECIALBTN_VIRTUALMOUSE);

        return properties;
    }

    default void updateProperties() {
        setProperties(getProperties());
    }

    /* This function should be overridden to store the properties */
    @CallSuper
    default void setProperties(ControlData properties, boolean changePos) {
        if (changePos) {
            getControlView().setX(properties.insertDynamicPos(getProperties().dynamicX));
            getControlView().setY(properties.insertDynamicPos(getProperties().dynamicY));
        }

        // Recycle layout params
        ViewGroup.LayoutParams params = getControlView().getLayoutParams();
        if (params == null)
            params = new FrameLayout.LayoutParams((int) properties.getWidth(), (int) properties.getHeight());
        params.width = (int) properties.getWidth();
        params.height = (int) properties.getHeight();
        getControlView().setLayoutParams(params);
    }

    /**
     * Apply the background according to properties
     */
    default void setBackground() {
        GradientDrawable gd = getControlView().getBackground() instanceof GradientDrawable
                ? (GradientDrawable) getControlView().getBackground()
                : new GradientDrawable();
        gd.setColor(getProperties().bgColor);
        gd.setStroke((int) Tools.dpToPx(getProperties().strokeWidth * (getControlLayoutParent().getLayoutScale()/100f)), getProperties().strokeColor);
        gd.setCornerRadius(computeCornerRadius(getProperties().cornerRadius));

        getControlView().setBackground(gd);
    }

    /**
     * Apply the dynamic equation on the x axis.
     *
     * @param dynamicX The equation to compute the position from
     */
    default void setDynamicX(String dynamicX) {
        getProperties().dynamicX = dynamicX;
        getControlView().setX(getProperties().insertDynamicPos(dynamicX));
    }

    /**
     * Apply the dynamic equation on the y axis.
     *
     * @param dynamicY The equation to compute the position from
     */
    default void setDynamicY(String dynamicY) {
        if (getControlLayoutParent() != null && getControlLayoutParent().getModifiable())
            getControlLayoutParent().setModified(true);
        getProperties().dynamicY = dynamicY;
        getControlView().setY(getProperties().insertDynamicPos(dynamicY));
    }

    /**
     * Generate a dynamic equation from an absolute position, used to scale properly across devices
     *
     * @param x The absolute position on the horizontal axis
     * @return The equation as a String
     */
    default String generateDynamicX(float x) {
        if (x + (getProperties().getWidth() / 2f) > CallbackBridge.physicalWidth / 2f) {
            return (x + getProperties().getWidth()) / CallbackBridge.physicalWidth + " * ${screen_width} - ${width}";
        } else {
            return x / CallbackBridge.physicalWidth + " * ${screen_width}";
        }
    }

    /**
     * Generate a dynamic equation from an absolute position, used to scale properly across devices
     *
     * @param y The absolute position on the vertical axis
     * @return The equation as a String
     */
    default String generateDynamicY(float y) {
        if (y + (getProperties().getHeight() / 2f) > CallbackBridge.physicalHeight / 2f) {
            return (y + getProperties().getHeight()) / CallbackBridge.physicalHeight + " * ${screen_height} - ${height}";
        } else {
            return y / CallbackBridge.physicalHeight + " * ${screen_height}";
        }
    }

    /**
     * Regenerate and apply coordinates with supposedly modified properties
     */
    default void regenerateDynamicCoordinates() {
        getProperties().dynamicX = generateDynamicX(getControlView().getX());
        getProperties().dynamicY = generateDynamicY(getControlView().getY());
        updateProperties();
    }

    /**
     * Do a pre-conversion of an equation using values from a button,
     * so the variables can be used for another button
     * <p>
     * Internal use only.
     *
     * @param equation The dynamic position as a String
     * @param button   The button to get the values from.
     * @return The pre-processed equation as a String.
     */
    default String applySize(String equation, ControlInterface button) {
        return equation
                .replace("${right}", "(${screen_width} - ${width})")
                .replace("${bottom}", "(${screen_height} - ${height})")
                .replace("${height}", "(px(" + Tools.pxToDp(button.getProperties().getHeight()) + ") /" + PREF_BUTTONSIZE + " * ${preferred_scale})")
                .replace("${width}", "(px(" + Tools.pxToDp(button.getProperties().getWidth()) + ") / " + PREF_BUTTONSIZE + " * ${preferred_scale})");
    }


    /**
     * Convert a corner radius percentage into a px corner radius
     */
    default float computeCornerRadius(float radiusInPercent) {
        float minSize = Math.min(getProperties().getWidth(), getProperties().getHeight());
        return (minSize / 2) * (radiusInPercent / 100);
    }

    /**
     * Passe a series of checks to determine if the ControlButton isn't available to be snapped on.
     *
     * @param button The button to check
     * @return whether or not the button
     */
    @SuppressWarnings("BooleanMethodIsAlwaysInverted")
    default boolean canSnap(ControlInterface button) {
        float MIN_DISTANCE = getSnapDistance();

        if (button == this) return false;
        return !(net.kdt.pojavlaunch.utils.MathUtils.dist(
                button.getControlView().getX() + button.getControlView().getWidth() / 2f,
                button.getControlView().getY() + button.getControlView().getHeight() / 2f,
                getControlView().getX() + getControlView().getWidth() / 2f,
                getControlView().getY() + getControlView().getHeight() / 2f)
                > Math.max(button.getControlView().getWidth() / 2f + getControlView().getWidth() / 2f,
                button.getControlView().getHeight() / 2f + getControlView().getHeight() / 2f) + MIN_DISTANCE);
    }

    /**
     * Try to snap, then align to neighboring buttons, given the provided coordinates.
     * The new position is automatically applied to the View,
     * regardless of if the View snapped or not.
     * <p>
     * The new position is always dynamic, thus replacing previous dynamic positions
     *
     * @param x Coordinate on the x axis
     * @param y Coordinate on the y axis
     */
    default void snapAndAlign(float x, float y) {
        ControlLayout parent = (ControlLayout) getControlView().getParent();
        String movingGroupId = parent == null ? null : parent.getMovingGroupId();
        if (movingGroupId != null && movingGroupId.equals(getProperties().groupId)) {
            // 整组拖动模式：整组一起位移，不吸附、不画辅助线、不弹属性面板
            moveGroupBy(parent, movingGroupId,
                    x - getControlView().getX(), y - getControlView().getY());
            return;
        }

        final float MIN_DISTANCE = getSnapDistance();
        String dynamicX = generateDynamicX(x);
        String dynamicY = generateDynamicY(y);
        float guideX = -1, guideY = -1;

        getControlView().setX(x);
        getControlView().setY(y);

        for (ControlInterface button : ((ControlLayout) getControlView().getParent()).getButtonChildren()) {
            //Step 1: Filter unwanted buttons
            if (!canSnap(button)) continue;

            //Step 2: Get Coordinates
            float button_top = button.getControlView().getY();
            float button_bottom = button_top + button.getControlView().getHeight();
            float button_left = button.getControlView().getX();
            float button_right = button_left + button.getControlView().getWidth();

            float top = getControlView().getY();
            float bottom = getControlView().getY() + getControlView().getHeight();
            float left = getControlView().getX();
            float right = getControlView().getX() + getControlView().getWidth();

            //Step 3: For each axis, we try to snap to the nearest
            if (Math.abs(top - button_bottom) < MIN_DISTANCE) { // Bottom snap
                dynamicY = applySize(button.getProperties().dynamicY, button) + applySize(" + ${height}", button) + " + ${margin}";
                guideY = button_bottom;
            } else if (Math.abs(button_top - bottom) < MIN_DISTANCE) { //Top snap
                dynamicY = applySize(button.getProperties().dynamicY, button) + " - ${height} - ${margin}";
                guideY = button_top;
            }
            if (!dynamicY.equals(generateDynamicY(getControlView().getY()))) { //If we snapped
                if (Math.abs(button_left - left) < MIN_DISTANCE) { //Left align snap
                    dynamicX = applySize(button.getProperties().dynamicX, button);
                    guideX = button_left;
                } else if (Math.abs(button_right - right) < MIN_DISTANCE) { //Right align snap
                    dynamicX = applySize(button.getProperties().dynamicX, button) + applySize(" + ${width}", button) + " - ${width}";
                    guideX = button_right;
                }
            }

            if (Math.abs(button_left - right) < MIN_DISTANCE) { //Left snap
                dynamicX = applySize(button.getProperties().dynamicX, button) + " - ${width} - ${margin}";
                guideX = button_left;
            } else if (Math.abs(left - button_right) < MIN_DISTANCE) { //Right snap
                dynamicX = applySize(button.getProperties().dynamicX, button) + applySize(" + ${width}", button) + " + ${margin}";
                guideX = button_right;
            }
            if (!dynamicX.equals(generateDynamicX(getControlView().getX()))) { //If we snapped
                if (Math.abs(button_top - top) < MIN_DISTANCE) { //Top align snap
                    dynamicY = applySize(button.getProperties().dynamicY, button);
                    guideY = button_top;
                } else if (Math.abs(button_bottom - bottom) < MIN_DISTANCE) { //Bottom align snap
                    dynamicY = applySize(button.getProperties().dynamicY, button) + applySize(" + ${height}", button) + " - ${height}";
                    guideY = button_bottom;
                }
            }

        }

        setDynamicX(dynamicX);
        setDynamicY(dynamicY);
        if (guideX >= 0 || guideY >= 0) parent.showSnapGuides(guideX, guideY);
        else parent.hideSnapGuides();
    }

    /**
     * 整组平移：同一 groupId 的所有按钮一起移动相同的 dx/dy。
     * 坐标仍走 {@link #generateDynamicX(float)} / {@link #generateDynamicY(float)}
     * 写回 dynamicX/dynamicY，不引入新的存储格式。
     */
    default void moveGroupBy(ControlLayout parent, String groupId, float dx, float dy) {
        boolean hasMember = false;
        float minDx = -Float.MAX_VALUE, maxDx = Float.MAX_VALUE;
        float minDy = -Float.MAX_VALUE, maxDy = Float.MAX_VALUE;
        // 先按整组算可移动范围，避免单个按钮越界时把组的相对位置挤变形
        for (ControlInterface button : parent.getButtonChildren()) {
            if (button instanceof ControlSubButton) continue; // 抽屉子按钮由抽屉位置决定
            if (!groupId.equals(button.getProperties().groupId)) continue;
            hasMember = true;
            View view = button.getControlView();
            minDx = Math.max(minDx, -view.getX());
            maxDx = Math.min(maxDx, CallbackBridge.physicalWidth - view.getWidth() - view.getX());
            minDy = Math.max(minDy, -view.getY());
            maxDy = Math.min(maxDy, CallbackBridge.physicalHeight - view.getHeight() - view.getY());
        }
        if (!hasMember) return;
        dx = MathUtils.clamp(dx, minDx, maxDx);
        dy = MathUtils.clamp(dy, minDy, maxDy);
        for (ControlInterface button : parent.getButtonChildren()) {
            if (button instanceof ControlSubButton) continue;
            if (!groupId.equals(button.getProperties().groupId)) continue;
            View view = button.getControlView();
            view.setX(view.getX() + dx);
            view.setY(view.getY() + dy);
            button.regenerateDynamicCoordinates();
        }
        parent.hideSnapGuides();
        parent.setModified(true);
    }

    /**
     * Wrapper for multiple injections at once
     */
    default void injectBehaviors() {
        injectProperties();
        injectTouchEventBehavior();
        injectLayoutParamBehavior();
    }

    default void injectProperties() {
        getControlView().post(() -> getControlView().setTranslationZ(10));
    }

    /**
     * Inject a touch listener on the view to make editing controls straight forward
     */
    default void injectTouchEventBehavior() {
        getControlView().setOnTouchListener(new View.OnTouchListener() {
            private boolean mCanTriggerLongClick = true;
            private float downX, downY;
            private float downRawX, downRawY;

            @SuppressLint("ClickableViewAccessibility")
            @Override
            public boolean onTouch(View view, MotionEvent event) {
                if (getControlLayoutParent().isReadOnlyPreview()) return true;
                if (!getControlLayoutParent().getModifiable()) {
                    // Basically, editing behavior is forced while in game behavior is specific
                    view.onTouchEvent(event);
                    return true;
                }
                String movingGroupId = getControlLayoutParent().getMovingGroupId();
                if (movingGroupId != null && !movingGroupId.equals(getProperties().groupId)) {
                    // 整组拖动时组外控件不响应，避免误触其它按钮
                    return true;
                }

                /* If the button can be modified/moved */
                //Instantiate the gesture detector only when needed

                if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                    // 抬手就撤掉对齐辅助线，别让它留在画面上
                    getControlLayoutParent().hideSnapGuides();
                }
                if (event.getActionMasked() == MotionEvent.ACTION_UP && mCanTriggerLongClick) {
                    onLongClick(view);
                }

                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        // 整组拖动模式按下去就不打算弹属性面板
                        mCanTriggerLongClick = movingGroupId == null;
                        downRawX = event.getRawX();
                        downRawY = event.getRawY();
                        downX = downRawX - view.getX();
                        downY = downRawY - view.getY();
                        break;

                    case MotionEvent.ACTION_MOVE:
                        if (Math.abs(event.getRawX() - downRawX) > 8 || Math.abs(event.getRawY() - downRawY) > 8)
                            mCanTriggerLongClick = false;
                        getControlLayoutParent().adaptPanelPosition();
                        snapAndAlign(
                                MathUtils.clamp(event.getRawX() - downX, 0, CallbackBridge.physicalWidth - view.getWidth()),
                                MathUtils.clamp(event.getRawY() - downY, 0, CallbackBridge.physicalHeight - view.getHeight())
                        );
                        // 2026-10-31（外部审计 B36）：拖动 = 修改布局。原来移动完不标脏，
                        // 退出编辑时不会提示保存，用户拖好的位置下次进游戏又跑回原处。
                        // 只有本分支（可编辑模式下按下拖动）会走到这里，加载/刷新路径不受影响。
                        getControlLayoutParent().setModified(true);
                        break;
                }

                return true;
            }
        });
    }

    default void injectLayoutParamBehavior() {
        getControlView().addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            // 百分比尺寸的控件由 fraction 决定大小：`setWidth` 会把 fraction 清零，
            // 一 layout 就把导入的百分比固化成当时的像素，保存后再开窗口就不缩放了。
            if (getProperties().widthFraction == 0) getProperties().setWidth(right - left);
            if (getProperties().heightFraction == 0) getProperties().setHeight(bottom - top);
            setBackground();

            // Re-calculate position
            getControlView().setX(getControlView().getX());
            getControlView().setY(getControlView().getY());
        });
    }

    @Override
    default boolean onLongClick(View v) {
        // 整组拖动期间只做平移，不弹面板/缩放手柄/ActionRow
        if (getControlLayoutParent().getModifiable()
                && getControlLayoutParent().getMovingGroupId() == null) {
            getControlLayoutParent().editControlButton(this);
            getControlLayoutParent().mActionRow.setFollowedButton(this);
        }

        return true;
    }

    static float getSnapDistance() {
        return Tools.dpToPx(6);
    }

    static float getMarginDistance() {
        return Tools.dpToPx(2);
    }
}
