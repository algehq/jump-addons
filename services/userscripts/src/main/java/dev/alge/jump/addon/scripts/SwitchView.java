package dev.alge.jump.addon.scripts;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.View;

/** Small animated pill switch (40x22dp), matching Jump's settings and add-on rows. */
final class SwitchView extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int offColor;
    private final int accent;
    private float anim;

    SwitchView(Context c, int offColor, int accent) {
        super(c);
        this.offColor = offColor;
        this.accent = accent;
        int w = Math.round(40 * c.getResources().getDisplayMetrics().density);
        int h = Math.round(22 * c.getResources().getDisplayMetrics().density);
        setLayoutParams(new android.widget.LinearLayout.LayoutParams(w, h));
    }

    void snap(boolean checked) {
        anim = checked ? 1f : 0f;
        invalidate();
    }

    void animateTo(boolean checked) {
        float from = anim, to = checked ? 1f : 0f;
        ValueAnimator va = ValueAnimator.ofFloat(from, to);
        va.setDuration(160);
        va.addUpdateListener(a -> {
            anim = (float) a.getAnimatedValue();
            invalidate();
        });
        va.start();
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        float r = h / 2f;
        p.setStyle(Paint.Style.FILL);
        p.setColor(blend(offColor, accent, anim));
        c.drawRoundRect(0, 0, w, h, r, r, p);
        float pad = h * 0.12f;
        float dr = r - pad;
        float cx = pad + dr + (w - 2 * (pad + dr)) * anim;
        p.setColor(0xFFFFFFFF);
        c.drawCircle(cx, h / 2f, dr, p);
    }

    private static int blend(int from, int to, float t) {
        return Color.argb(
                (int) (Color.alpha(from) + (Color.alpha(to) - Color.alpha(from)) * t),
                (int) (Color.red(from) + (Color.red(to) - Color.red(from)) * t),
                (int) (Color.green(from) + (Color.green(to) - Color.green(from)) * t),
                (int) (Color.blue(from) + (Color.blue(to) - Color.blue(from)) * t));
    }
}
