package dev.alge.jump.addon.mcp;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Jump's in-app toast capsule (dark rounded pill, info icon, 180ms in/out), reproduced for
 * add-on windows that cover the browser. Platform {@code Toast} is never used.
 *
 * <p>The host keeps its own copy in {@code JumpToast}; the {@code toast} browser-control
 * command shows that one while the browser is visible. Copy this class into other native
 * add-on screens to keep the same look.</p>
 */
final class AddonToast {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static View current;
    private static Runnable hideTask;

    private AddonToast() {
    }

    static void show(Activity a, String message) {
        show(a, message, 1600L);
    }

    static void show(Activity a, String message, long duration) {
        if (a == null || message == null || message.isEmpty()) return;
        MAIN.post(() -> showNow(a, message, duration));
    }

    private static void showNow(Activity a, String message, long duration) {
        if (a.isFinishing() || (Build.VERSION.SDK_INT >= 17 && a.isDestroyed())) return;
        View content = a.findViewById(android.R.id.content);
        if (!(content instanceof ViewGroup)) return;
        ViewGroup root = (ViewGroup) content;
        removeCurrent();
        View toast = build(a, message);
        root.addView(toast);
        current = toast;
        toast.setAlpha(0f);
        toast.setTranslationY(dp(a, 20));
        toast.animate().alpha(1f).translationY(0f).setDuration(180)
                .setInterpolator(new DecelerateInterpolator()).start();
        toast.postDelayed(() -> {
            try {
                toast.sendAccessibilityEvent(
                        android.view.accessibility.AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED);
            } catch (Throwable ignored) {
            }
        }, 30);
        hideTask = () -> animateOut(toast, root);
        MAIN.postDelayed(hideTask, Math.max(600L, duration));
    }

    private static void removeCurrent() {
        if (hideTask != null) {
            MAIN.removeCallbacks(hideTask);
            hideTask = null;
        }
        View v = current;
        current = null;
        if (v == null) return;
        ViewGroup parent = v.getParent() instanceof ViewGroup ? (ViewGroup) v.getParent() : null;
        if (parent == null) return;
        v.animate().cancel();
        parent.removeView(v);
    }

    private static View build(Activity a, String message) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setMinimumHeight(dp(a, 40));
        box.setPadding(dp(a, 16), dp(a, 10), dp(a, 16), dp(a, 10));
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setColor(0xCC1E1E1E);
        bg.setCornerRadius(dp(a, 30));
        box.setBackground(bg);

        ImageView icon = new ImageView(a);
        icon.setImageResource(R.drawable.ic_info);
        icon.setImageTintList(android.content.res.ColorStateList.valueOf(0xFFFFFFFF));
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(a, 22), dp(a, 22));
        ilp.rightMargin = dp(a, 8);
        box.addView(icon, ilp);

        TextView tv = new TextView(a);
        tv.setText(message);
        tv.setTextSize(14);
        tv.setTextColor(0xFFFFFFFF);
        tv.setMaxWidth(dp(a, 360));
        box.addView(tv);

        final int base = dp(a, 48);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.leftMargin = dp(a, 16);
        lp.rightMargin = dp(a, 16);
        lp.bottomMargin = base;
        box.setLayoutParams(lp);
        box.setOnApplyWindowInsetsListener((v, insets) -> {
            int ime;
            if (Build.VERSION.SDK_INT >= 30) ime = insets.getInsets(WindowInsets.Type.ime()).bottom;
            else ime = insets.getSystemWindowInsetBottom();
            FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) v.getLayoutParams();
            int mb = base + (ime > 0 ? ime : 0);
            if (p.bottomMargin != mb) {
                p.bottomMargin = mb;
                v.setLayoutParams(p);
            }
            return insets;
        });
        return box;
    }

    private static void animateOut(View v, ViewGroup parent) {
        if (hideTask != null) {
            MAIN.removeCallbacks(hideTask);
            hideTask = null;
        }
        if (v.getParent() != parent) return;
        v.animate().alpha(0f).translationY(dp(v.getContext(), 20)).setDuration(180)
                .setInterpolator(new AccelerateInterpolator())
                .withEndAction(() -> {
                    if (v.getParent() == parent) parent.removeView(v);
                    if (current == v) current = null;
                }).start();
    }

    private static int dp(android.content.Context c, int v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }
}
