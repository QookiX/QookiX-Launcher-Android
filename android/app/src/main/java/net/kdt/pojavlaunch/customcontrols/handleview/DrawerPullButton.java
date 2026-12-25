package net.kdt.pojavlaunch.customcontrols.handleview;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.zhayi.qookix.R;

import org.lwjgl.glfw.CallbackBridge;

import java.io.File;

/**
 * 抽屉拉手（Pojav 的「顶部半圆 + 齿轮」）。
 *
 * <p>改成圆形悬浮球，支持按住拖动并记住相对位置。
 */
public class DrawerPullButton extends View {

    public static final String PREFS_NAME = "qookix_overlay_prefs";
    private static final String KEY_X_FRAC = "drawer_btn_x_frac";
    private static final String KEY_Y_FRAC = "drawer_btn_y_frac";
    public static final String KEY_SIZE_DP = "drawer_btn_size_dp";
    public static final String KEY_BG_ALPHA = "drawer_btn_bg_alpha";
    public static final String KEY_BORDER_ALPHA = "drawer_btn_border_alpha";
    public static final String CUSTOM_ICON_FILE = "overlay_menu_icon.png";

    private final Paint mBackgroundPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path mClipPath = new Path();
    private Drawable mDrawable;
    private boolean mHasCustomIcon;
    private int mBaseBgColor;
    private int mBaseStrokeColor;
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
        mBaseBgColor = ContextCompat.getColor(getContext(), R.color.qk_surface_float);
        mBaseStrokeColor = ContextCompat.getColor(getContext(), R.color.qk_accent_border);
        mBackgroundPaint.setStyle(Paint.Style.FILL);
        mStrokePaint.setStyle(Paint.Style.STROKE);
        mStrokePaint.setStrokeWidth(getResources().getDisplayMetrics().density);
        setAlpha(1f);
        applyStyle();
    }

    /** 实时应用用户自定义的大小、背景透明度与图标图片。 */
    public void applyStyle() {
        SharedPreferences prefs = getContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        int sizeDp = Math.max(28, Math.min(64, prefs.getInt(KEY_SIZE_DP, 36)));
        int bgAlphaPct = Math.max(0, Math.min(100, prefs.getInt(KEY_BG_ALPHA, 100)));
        int borderAlphaPct = Math.max(0, Math.min(100, prefs.getInt(KEY_BORDER_ALPHA, 100)));

        int bgAlpha = Math.round(((mBaseBgColor >>> 24) & 0xFF) * (bgAlphaPct / 100f));
        mBackgroundPaint.setColor((mBaseBgColor & 0x00FFFFFF) | (bgAlpha << 24));
        int strokeAlpha = Math.round(((mBaseStrokeColor >>> 24) & 0xFF) * (borderAlphaPct / 100f));
        mStrokePaint.setColor((mBaseStrokeColor & 0x00FFFFFF) | (strokeAlpha << 24));

        File custom = new File(getContext().getFilesDir(), CUSTOM_ICON_FILE);
        Bitmap bmp = custom.isFile() ? BitmapFactory.decodeFile(custom.getAbsolutePath()) : null;
        if (bmp != null) {
            mDrawable = new BitmapDrawable(getResources(), bmp);
            mHasCustomIcon = true;
        } else {
            mDrawable = ContextCompat.getDrawable(getContext(), R.drawable.ic_qk_cookie);
            mHasCustomIcon = false;
        }

        int sizePx = Math.round(sizeDp * getResources().getDisplayMetrics().density);
        ViewGroup.LayoutParams lp = getLayoutParams();
        if (lp != null && (lp.width != sizePx || lp.height != sizePx)) {
            lp.width = sizePx;
            lp.height = sizePx;
            setLayoutParams(lp);
        }
        invalidate();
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

    /** 将用户选择的图片缩放至 256px 内保存为自定义悬浮菜单图标，并立即刷新。 */
    public static boolean saveCustomIcon(Context ctx, android.net.Uri uri) {
        try (java.io.InputStream in = ctx.getContentResolver().openInputStream(uri)) {
            if (in == null) return false;
            Bitmap src = BitmapFactory.decodeStream(in);
            if (src == null) return false;
            int maxDim = 256;
            int w = src.getWidth(), h = src.getHeight();
            Bitmap out = src;
            if (w > maxDim || h > maxDim) {
                float s = Math.min(maxDim / (float) w, maxDim / (float) h);
                out = Bitmap.createScaledBitmap(src, Math.max(1, Math.round(w * s)), Math.max(1, Math.round(h * s)), true);
            }
            File dest = new File(ctx.getFilesDir(), CUSTOM_ICON_FILE);
            try (java.io.FileOutputStream fos = new java.io.FileOutputStream(dest)) {
                out.compress(Bitmap.CompressFormat.PNG, 95, fos);
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    public static void resetCustomIcon(Context ctx) {
        new File(ctx.getFilesDir(), CUSTOM_ICON_FILE).delete();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);

        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;
        float radius = Math.min(cx, cy) - mStrokePaint.getStrokeWidth() / 2f;
        if (radius <= 0f) return;
        if (mBackgroundPaint.getAlpha() > 0) {
            canvas.drawCircle(cx, cy, radius, mBackgroundPaint);
        }
        if (mStrokePaint.getAlpha() > 0) {
            canvas.drawCircle(cx, cy, radius, mStrokePaint);
        }

        if (mDrawable == null) return;

        if (mHasCustomIcon) {
            canvas.save();
            mClipPath.reset();
            mClipPath.addCircle(cx, cy, Math.max(1f, radius - mStrokePaint.getStrokeWidth()), Path.Direction.CW);
            canvas.clipPath(mClipPath);
            int d = Math.round(radius * 2f);
            mDrawable.setBounds(
                    Math.round(cx) - d / 2,
                    Math.round(cy) - d / 2,
                    Math.round(cx) + d / 2,
                    Math.round(cy) + d / 2);
            mDrawable.draw(canvas);
            canvas.restore();
            return;
        }

        int size = Math.round(Math.min(getWidth(), getHeight()) * 0.72f);
        int centerX = getWidth() / 2;
        int centerY = getHeight() / 2;
        int w = mDrawable.getIntrinsicWidth();
        int h = mDrawable.getIntrinsicHeight();
        int drawW = size;
        int drawH = size;
        if (w > 0 && h > 0) {
            if (w >= h) {
                drawH = Math.round(size * (h / (float) w));
            } else {
                drawW = Math.round(size * (w / (float) h));
            }
        }
        mDrawable.setBounds(
                centerX - drawW / 2,
                centerY - drawH / 2,
                centerX + drawW / 2,
                centerY + drawH / 2);
        mDrawable.draw(canvas);
    }
}
