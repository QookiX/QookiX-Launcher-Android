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

import org.lwjgl.glfw.CallbackBridge;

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

    /**
     * 位置比例的基准用「显示区域完整宽度」，不用 parent 的实测宽度。
     *
     * <p>编辑器里三段式导航栏常驻、游戏沉浸模式下缩回，parent（ControlLayout）的
     * 实测宽高会随 insets 变化；若用它做归一化基准，同一个 xFrac 在两边会落到
     * 不同位置。CallbackBridge.physicalWidth/Height 由 Tools.updateWindowSize 写入，
     * 是全屏物理尺寸（不受 insets 影响），与控件 dynamicX/dynamicY 的基线一致。
     * 未初始化时回退到 parent 尺寸。
     */
    private float referenceMaxX(float parentMaxX) {
        int fullWidth = CallbackBridge.physicalWidth;
        return fullWidth > 0 ? Math.max(0f, fullWidth - getWidth()) : parentMaxX;
    }

    private float referenceMaxY(float parentMaxY) {
        int fullHeight = CallbackBridge.physicalHeight;
        return fullHeight > 0 ? Math.max(0f, fullHeight - getHeight()) : parentMaxY;
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        if (!mDragging && getParent() instanceof View) {
            View parent = (View) getParent();
            float maxX = Math.max(0f, parent.getWidth() - getWidth());
            float maxY = Math.max(0f, parent.getHeight() - getHeight());
            float refMaxX = referenceMaxX(maxX);
            float refMaxY = referenceMaxY(maxY);
            SharedPreferences prefs = getContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            float xFrac = prefs.getFloat(KEY_X_FRAC, -1f);
            float yFrac = prefs.getFloat(KEY_Y_FRAC, -1f);
            if (xFrac >= 0f && yFrac >= 0f) {
                setX(clamp(xFrac * refMaxX, 0f, maxX));
                setY(clamp(yFrac * refMaxY, 0f, maxY));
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
                        float maxX = Math.max(0f, parent.getWidth() - getWidth());
                        float maxY = Math.max(0f, parent.getHeight() - getHeight());
                        float refMaxX = referenceMaxX(maxX);
                        float refMaxY = referenceMaxY(maxY);
                        float xFrac = refMaxX > 0f ? clamp(getX() / refMaxX, 0f, 1f) : 0f;
                        float yFrac = refMaxY > 0f ? clamp(getY() / refMaxY, 0f, 1f) : 0f;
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
