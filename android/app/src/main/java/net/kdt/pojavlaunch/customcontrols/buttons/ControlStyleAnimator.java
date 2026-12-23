package net.kdt.pojavlaunch.customcontrols.buttons;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.graphics.drawable.GradientDrawable;
import android.view.animation.DecelerateInterpolator;
import android.widget.TextView;

import net.kdt.pojavlaunch.Tools;

/**
 * 按钮样式过渡动画器（对照 ZL2 `animateSwap`）：
 * 按下/抬起时同步过渡底色、描边色、描边线宽、文字色与四角圆角，
 * 避免只有底色渐变而边框与文字硬切。
 */
final class ControlStyleAnimator {
    private static final long DURATION_MS = 110L;
    private static final ArgbEvaluator ARGB = new ArgbEvaluator();
    private static final DecelerateInterpolator EASE = new DecelerateInterpolator();

    private ValueAnimator animator;
    private boolean initialized;
    private int curFill, curOutline, curText;
    private float curStrokeDp;
    private float[] curRadii = new float[8];

    void apply(
            GradientDrawable drawable,
            TextView textView,
            int fill,
            int outline,
            float strokeDp,
            int text,
            float[] radii,
            boolean animate
    ) {
        float clampedStroke = Math.max(0f, Math.min(100f, strokeDp));
        float[] targetRadii = (radii != null && radii.length == 8) ? radii : new float[8];

        if (!animate || !initialized) {
            cancel();
            setImmediate(drawable, textView, fill, outline, clampedStroke, text, targetRadii);
            return;
        }

        if (curFill == fill && curOutline == outline && curText == text
                && Math.abs(curStrokeDp - clampedStroke) < 0.01f
                && radiiEqual(curRadii, targetRadii)) {
            return;
        }

        final int f0 = curFill, o0 = curOutline, t0 = curText;
        final float s0 = curStrokeDp;
        final float[] r0 = curRadii.clone();
        final float[] rWork = new float[8];

        cancel();
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(DURATION_MS);
        animator.setInterpolator(EASE);
        animator.addUpdateListener(a -> {
            float p = (float) a.getAnimatedValue();
            int cf = (int) ARGB.evaluate(p, f0, fill);
            int co = (int) ARGB.evaluate(p, o0, outline);
            int ct = (int) ARGB.evaluate(p, t0, text);
            float cs = s0 + (clampedStroke - s0) * p;
            for (int i = 0; i < 8; i++) rWork[i] = r0[i] + (targetRadii[i] - r0[i]) * p;
            render(drawable, textView, cf, co, cs, ct, rWork);
            save(cf, co, cs, ct, rWork);
        });
        animator.start();
    }

    void cancel() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
    }

    private void setImmediate(
            GradientDrawable drawable,
            TextView textView,
            int fill,
            int outline,
            float strokeDp,
            int text,
            float[] radii
    ) {
        render(drawable, textView, fill, outline, strokeDp, text, radii);
        save(fill, outline, strokeDp, text, radii);
        initialized = true;
    }

    private static void render(
            GradientDrawable drawable,
            TextView textView,
            int fill,
            int outline,
            float strokeDp,
            int text,
            float[] radii
    ) {
        drawable.setColor(fill);
        drawable.setStroke(Math.round(Tools.dpToPx(strokeDp)), outline);
        drawable.setCornerRadii(radii);
        textView.setTextColor(text);
    }

    private void save(int fill, int outline, float strokeDp, int text, float[] radii) {
        curFill = fill;
        curOutline = outline;
        curStrokeDp = strokeDp;
        curText = text;
        System.arraycopy(radii, 0, curRadii, 0, 8);
    }

    private static boolean radiiEqual(float[] a, float[] b) {
        for (int i = 0; i < 8; i++) {
            if (Math.abs(a[i] - b[i]) >= 0.5f) return false;
        }
        return true;
    }
}
