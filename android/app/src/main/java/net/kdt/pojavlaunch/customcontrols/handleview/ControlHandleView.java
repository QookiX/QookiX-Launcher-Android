package net.kdt.pojavlaunch.customcontrols.handleview;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;

import androidx.annotation.Nullable;
import androidx.core.content.res.ResourcesCompat;

import com.zhayi.qookix.R;
import net.kdt.pojavlaunch.customcontrols.ControlLayout;
import net.kdt.pojavlaunch.customcontrols.buttons.ControlInterface;

public class ControlHandleView extends View {
    public ControlHandleView(Context context) {
        super(context);
        init();
    }

    public ControlHandleView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private final Drawable mDrawable = ResourcesCompat.getDrawable(getResources(), R.drawable.ic_view_handle, getContext().getTheme());
    private ControlInterface mView;
    private View mSelectionRing;
    private float mXOffset, mYOffset;
    private final ViewTreeObserver.OnPreDrawListener mPositionListener = new ViewTreeObserver.OnPreDrawListener() {
        @Override
        public boolean onPreDraw() {
            if(mView == null || !mView.getControlView().isShown()){
                hide();
                return true;
            }

            setX(mView.getControlView().getX() + mView.getControlView().getWidth());
            setY(mView.getControlView().getY() + mView.getControlView().getHeight());
            updateSelectionRing();
            return true;
        }
    };

    private void init(){
        int size = getResources().getDimensionPixelOffset(R.dimen._22sdp);
        mDrawable.setBounds(0,0,size,size);
        ViewGroup.LayoutParams params = new ViewGroup.LayoutParams(size, size);
        setLayoutParams(params);
        setBackground(mDrawable);
        setTranslationZ(10.5F);
    }

    public void setControlButton(ControlInterface controlInterface){
        if(mView != null) mView.getControlView().getViewTreeObserver().removeOnPreDrawListener(mPositionListener);

        setVisibility(VISIBLE);
        mView = controlInterface;
        mView.getControlView().getViewTreeObserver().addOnPreDrawListener(mPositionListener);

        setX(controlInterface.getControlView().getX() + controlInterface.getControlView().getWidth());
        setY(controlInterface.getControlView().getY() + controlInterface.getControlView().getHeight());
        ensureSelectionRing();
        updateSelectionRing();
    }

    private void ensureSelectionRing() {
        if (mSelectionRing != null || !(getParent() instanceof ViewGroup)) return;
        View ring = new View(getContext());
        float d = getResources().getDisplayMetrics().density;
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(0x00000000);
        bg.setCornerRadius(8 * d);
        bg.setStroke(Math.max(2, Math.round(2 * d)), 0xFFE89A4B);
        ring.setBackground(bg);
        ring.setClickable(false);
        ring.setFocusable(false);
        ring.setTranslationZ(10.2F);
        ((ViewGroup) getParent()).addView(ring);
        mSelectionRing = ring;
    }

    private void updateSelectionRing() {
        if (mSelectionRing == null || mView == null) return;
        View target = mView.getControlView();
        int pad = Math.round(3 * getResources().getDisplayMetrics().density);
        ViewGroup.LayoutParams lp = mSelectionRing.getLayoutParams();
        int w = target.getWidth() + pad * 2, h = target.getHeight() + pad * 2;
        if (lp.width != w || lp.height != h) { lp.width = w; lp.height = h; mSelectionRing.setLayoutParams(lp); }
        mSelectionRing.setX(target.getX() - pad);
        mSelectionRing.setY(target.getY() - pad);
        mSelectionRing.setVisibility(VISIBLE);
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()){
            case MotionEvent.ACTION_DOWN:
                // 用屏幕坐标：本 View 自己会跟着手指 setX/setY，
                // 局部坐标 getX() 会随位移一起变，增量互相抵消（拖一下就不跟手了）。
                mXOffset = event.getRawX();
                mYOffset = event.getRawY();
                break;
            case MotionEvent.ACTION_MOVE:
                float rawX = event.getRawX();
                float rawY = event.getRawY();
                setX(getX() + rawX - mXOffset);
                setY(getY() + rawY - mYOffset);
                mXOffset = rawX;
                mYOffset = rawY;
                if (mView == null) break;

                mView.getProperties().setWidth(Math.max(1f, getX() - mView.getControlView().getX()));
                mView.getProperties().setHeight(Math.max(1f, getY() - mView.getControlView().getY()));
                mView.regenerateDynamicCoordinates();
                // 改尺寸也是修改，不标脏的话退出编辑器时不提示保存（同 ControlInterface 拖动分支）
                ControlLayout parent = mView.getControlLayoutParent();
                if (parent != null) parent.setModified(true);
                break;
        }

        return true;
    }

    public void hide(){
        if(mView != null)
            mView.getControlView().getViewTreeObserver().removeOnPreDrawListener(mPositionListener);
        mView = null;
        if (mSelectionRing != null) mSelectionRing.setVisibility(GONE);
        setVisibility(GONE);
    }
}
