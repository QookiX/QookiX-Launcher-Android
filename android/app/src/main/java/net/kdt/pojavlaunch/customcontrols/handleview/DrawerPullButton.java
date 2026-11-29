package net.kdt.pojavlaunch.customcontrols.handleview;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.vectordrawable.graphics.drawable.VectorDrawableCompat;

import com.zhayi.qookix.R;

/**
 * 抽屉拉手（Pojav 的「顶部半圆 + 齿轮」）。
 *
 * <p>改成圆形悬浮球，支持按住拖动并记住相对位置。
 */
public class DrawerPullButton extends View {

    private static final String PREFS_NAME = "qookix_overlay_prefs";
    private static final String KEY_X_FRAC = "drawer_btn_x_frac";
    private static final String KEY_Y_FRAC = "drawer_btn_y_frac";

    private final Paint mBackgroundPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private VectorDrawableCompat mDrawable;
    private int mTouchSlop;
    private float mDownRawX;
    private float mDownRawY;
    private float mStartX;
    private float mStartY;
    private boolean mDragging;

    public DrawerPullButton(Context context) {super(context); init();}
    public DrawerPullButton(Context context, @Nullable AttributeSet attrs) {super(context, attrs); init();}

    private void init(){
        mTouchSlop = ViewConfiguration.get(getContext()).getScaledTouchSlop();
        mDrawable = VectorDrawableCompat.create(getContext().getResources(), R.drawable.ic_sharp_settings_24, null);
        if (mDrawable != null) {
            mDrawable.setTint(ContextCompat.getColor(getContext(), R.color.qk_accent_light));
        }
        mBackgroundPaint.setStyle(Paint.Style.FILL);
        mBackgroundPaint.setColor(ContextCompat.getColor(getContext(), R.color.qk_surface_float));
        mStrokePaint.setStyle(Paint.Style.STROKE);
        mStrokePaint.setStrokeWidth(getResources().getDisplayMetrics().density);
        mStrokePaint.setColor(ContextCompat.getColor(getContext(), R.color.qk_accent_border));
        setAlpha(1f);
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        if (!mDragging && getParent() instanceof View) {
            View parent = (View) getParent();
            int maxX = Math.max(0, parent.getWidth() - getWidth());
            int maxY = Math.max(0, parent.getHeight() - getHeight());
            SharedPreferences prefs = getContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            float xFrac = prefs.getFloat(KEY_X_FRAC, -1f);
            float yFrac = prefs.getFloat(KEY_Y_FRAC, -1f);
            if (xFrac >= 0f && yFrac >= 0f) {
                setX(clamp(xFrac * maxX, 0f, maxX));
                setY(clamp(yFrac * maxY, 0f, maxY));
            }
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                mDownRawX = event.getRawX();
                mDownRawY = event.getRawY();
                mStartX = getX();
                mStartY = getY();
                mDragging = false;
                return true;
            case MotionEvent.ACTION_MOVE: {
                float dx = event.getRawX() - mDownRawX;
                float dy = event.getRawY() - mDownRawY;
                if (!mDragging && Math.hypot(dx, dy) > mTouchSlop) {
                    mDragging = true;
                }
                if (mDragging && getParent() instanceof View) {
                    View parent = (View) getParent();
                    float maxX = Math.max(0, parent.getWidth() - getWidth());
                    float maxY = Math.max(0, parent.getHeight() - getHeight());
                    setX(clamp(mStartX + dx, 0f, maxX));
                    setY(clamp(mStartY + dy, 0f, maxY));
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
                if (mDragging) {
                    if (getParent() instanceof View) {
                        View parent = (View) getParent();
                        float maxX = Math.max(0, parent.getWidth() - getWidth());
                        float maxY = Math.max(0, parent.getHeight() - getHeight());
                        float xFrac = maxX > 0f ? clamp(getX() / maxX, 0f, 1f) : 0f;
                        float yFrac = maxY > 0f ? clamp(getY() / maxY, 0f, 1f) : 0f;
                        getContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                                .edit()
                                .putFloat(KEY_X_FRAC, xFrac)
                                .putFloat(KEY_Y_FRAC, yFrac)
                                .apply();
                    }
                    mDragging = false;
                } else {
                    performClick();
                }
                return true;
            case MotionEvent.ACTION_CANCEL:
                mDragging = false;
                return true;
            default:
                return super.onTouchEvent(event);
        }
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    private static float clamp(float val, float min, float max) {
        return Math.max(min, Math.min(max, val));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);

        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;
        float radius = Math.min(cx, cy) - mStrokePaint.getStrokeWidth() / 2f;
        if (radius <= 0f) return;
        canvas.drawCircle(cx, cy, radius, mBackgroundPaint);
        canvas.drawCircle(cx, cy, radius, mStrokePaint);

        if (mDrawable == null) return;

        int size = Math.round(Math.min(getWidth(), getHeight()) * 0.56f);
        int centerX = getWidth() / 2;
        int centerY = getHeight() / 2;
        mDrawable.setBounds(
                centerX - size / 2,
                centerY - size / 2,
                centerX + size / 2,
                centerY + size / 2);
        mDrawable.draw(canvas);
    }
}
