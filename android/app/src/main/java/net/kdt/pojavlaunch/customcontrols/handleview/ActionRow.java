package net.kdt.pojavlaunch.customcontrols.handleview;

import static net.kdt.pojavlaunch.Tools.currentDisplayMetrics;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.LinearLayout;

import androidx.annotation.Nullable;
import androidx.core.math.MathUtils;

import com.zhayi.qookix.R;
import net.kdt.pojavlaunch.customcontrols.buttons.ControlInterface;

/**
 * Layout floating around a Control Button, displaying contextual actions
 */
public class ActionRow extends LinearLayout {

    public static final int SIDE_LEFT = 0x0;
    public static final int SIDE_TOP = 0x1;
    public static final int SIDE_RIGHT = 0x2;
    public static final int SIDE_BOTTOM = 0x3;
    public static final int SIDE_AUTO = 0x4;

    public ActionRow(Context context) {
        super(context); init();
    }
    public ActionRow(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs); init();
    }

    public final ViewTreeObserver.OnPreDrawListener mFollowedViewListener = new ViewTreeObserver.OnPreDrawListener() {
        @Override
        public boolean onPreDraw() {
            if(mFollowedView == null || !mFollowedView.isShown()){
                hide();
                return true;
            }

            setNewPosition();
            return true;
        }
    };
    private final ActionButtonInterface[] actionButtons = new ActionButtonInterface[3];
    private View mFollowedView = null;
    private final int mSide = SIDE_AUTO;

    /** Add action buttons and configure them */
    private void init(){
        float d = getResources().getDisplayMetrics().density;
        setTranslationZ(11);
        setVisibility(GONE);
        setOrientation(HORIZONTAL);
        setPadding(Math.round(4 * d), Math.round(3 * d), Math.round(4 * d), Math.round(3 * d));
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(0xE81C1E26);
        bg.setCornerRadius(20 * d);
        bg.setStroke(Math.max(1, Math.round(d)), 0x44E89A4B);
        setBackground(bg);
        setLayoutParams(new LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                getResources().getDimensionPixelOffset(R.dimen._36sdp)
        ));

        actionButtons[0] = new DeleteButton(getContext());
        actionButtons[1] = new CloneButton(getContext());
        actionButtons[2] = new AddSubButton(getContext());

        // This is not pretty code, don't do this.
        for(ActionButtonInterface buttonInterface: actionButtons){
            View button = ((View)(buttonInterface));
            // 这三个按钮（删除 / 复制 / 加子键）都是 `Button`（即 TextView）：
            // 关掉文本选择相关的东西，否则长按它们会冒出系统的文本选择菜单
            // （选中文字 + 选择手柄），跟「游戏内的编辑浮层」完全不搭。
            if (button instanceof android.widget.TextView) {
                android.widget.TextView tv = (android.widget.TextView) button;
                tv.setTextIsSelectable(false);
                tv.setFocusable(false);
                tv.setFocusableInTouchMode(false);
                tv.setBackgroundColor(android.graphics.Color.TRANSPARENT);
                tv.setAllCaps(false);
                tv.setTextSize(12f);
                tv.setPadding(Math.round(12 * d), 0, Math.round(12 * d), 0);
                tv.setTextColor(buttonInterface instanceof DeleteButton ? 0xFFF28B82 : 0xFFF2C079);
            }
            addView(button, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }

        setElevation(5F);
    }

    public void setFollowedButton(ControlInterface controlInterface){
        if(mFollowedView != null)
            mFollowedView.getViewTreeObserver().removeOnPreDrawListener(mFollowedViewListener);
        mFollowedView = null;

        boolean hasFollowedView = controlInterface != null;
        for(ActionButtonInterface buttonInterface: actionButtons){
            buttonInterface.setFollowedView(controlInterface);
            ((View)(buttonInterface)).setVisibility(
                    hasFollowedView && buttonInterface.shouldBeVisible() ? VISIBLE : GONE);
        }

        if(!hasFollowedView) {
            setVisibility(GONE);
            return;
        }

        setVisibility(VISIBLE);
        mFollowedView = (View) controlInterface;
        mFollowedView.getViewTreeObserver().addOnPreDrawListener(mFollowedViewListener);
    }

    private float getXPosition(int side){
        if(side == SIDE_LEFT){
            return mFollowedView.getX() - getWidth();
        }else if(side == SIDE_RIGHT){
            return mFollowedView.getX() + mFollowedView.getWidth();
        }else{
            return mFollowedView.getX() + mFollowedView.getWidth()/2f - getWidth()/2f;
        }
    }

    private float getYPosition(int side){
        float gap = 8f * getResources().getDisplayMetrics().density;
        if(side == SIDE_TOP){
            return mFollowedView.getY() - getHeight() - gap;
        } else if(side == SIDE_BOTTOM){
            return mFollowedView.getY() + mFollowedView.getHeight() + gap;
        }else{
            return mFollowedView.getY() + mFollowedView.getHeight()/2f - getHeight()/2f;
        }
    }

    private void setNewPosition(){
        if(mFollowedView == null) return;
        int side = pickSide();
        float pad = 4f * getResources().getDisplayMetrics().density;
        setX(MathUtils.clamp(getXPosition(side), pad, currentDisplayMetrics.widthPixels - getWidth() - pad));
        setY(Math.max(pad, getYPosition(side)));
    }

    private int pickSide(){
        if(mFollowedView == null) return mSide; //Value should not matter

        if(mSide != SIDE_AUTO) return mSide;
        //TODO improve the "algo"
        ViewGroup parent = ((ViewGroup) mFollowedView.getParent());
        if(parent == null) return mSide;//Value should not matter

        float gap = 8f * getResources().getDisplayMetrics().density;
        float topY = mFollowedView.getY() - getHeight() - gap;
        return topY < 4f * getResources().getDisplayMetrics().density ? SIDE_BOTTOM : SIDE_TOP;
    }

    public void hide(){
        if(mFollowedView != null)
            mFollowedView.getViewTreeObserver().removeOnPreDrawListener(mFollowedViewListener);
        mFollowedView = null;
        setVisibility(GONE);
    }
}
