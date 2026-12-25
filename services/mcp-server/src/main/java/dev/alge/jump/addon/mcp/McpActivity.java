package dev.alge.jump.addon.mcp;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.util.Locale;

import dev.alge.jump.addon.IJumpBrowserControl;

/** Native control screen for the MCP automation add-on. */
public class McpActivity extends Activity {
    private static final String HOST = "dev.alge.jump";

    private static final class Palette {
        int bg, panel, text, sub, hint, divider, accent, accentText, field, border, ripple, good, bad;
    }

    private static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private static final Typeface MONO = Typeface.create("monospace", Typeface.NORMAL);

    private final Handler ui = new Handler(Looper.getMainLooper());
    private Palette pal;
    private boolean night;
    private boolean sessionActive;
    private String sessionMode = "visible";

    private TextView statusDot;
    private TextView statusText;
    private TextView portText;
    private TextView endpointText;
    private TextView tokenText;
    private TextView controlText;
    private TextView sessionText;
    private TextView serverStart;
    private TextView serverStop;
    private LinearLayout modeVisible;
    private LinearLayout modeBackground;
    private TextView logView;
    private TextView notice;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            refresh();
            ui.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        String token = getIntent() == null ? null : getIntent().getStringExtra("token");
        if (!McpAddonService.consumeUiToken(token)) {
            finish();
            return;
        }
        night = getIntent() != null && getIntent().hasExtra("night")
                ? getIntent().getBooleanExtra("night", false)
                : (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        setTheme(night ? R.style.Theme_Mcp : R.style.Theme_Mcp_Light);
        super.onCreate(state);
        pal = palette(night);
        sessionMode = McpAddonService.instance() == null ? "visible" : McpAddonService.instance().mode();
        setupWindow();
        build();
        querySession();
    }

    private void setupWindow() {
        Window w = getWindow();
        w.setBackgroundDrawable(new ColorDrawable(pal.bg));
        w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        w.setStatusBarColor(pal.bg);
        w.setNavigationBarColor(pal.bg);
        applyBarIcons();
    }

    private void applyBarIcons() {
        Window w = getWindow();
        if (w == null) return;
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                WindowInsetsController c = w.getInsetsController();
                if (c != null) {
                    int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    c.setSystemBarsAppearance(night ? 0 : mask, mask);
                    return;
                }
            } catch (Throwable ignored) {
            }
        }
        int vis = w.getDecorView().getSystemUiVisibility();
        int light = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        if (Build.VERSION.SDK_INT >= 26) light |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        if (night) vis &= ~light;
        else vis |= light;
        w.getDecorView().setSystemUiVisibility(vis);
    }

    private static Palette palette(boolean night) {
        Palette p = new Palette();
        if (night) {
            p.bg = 0xFF121212;
            p.panel = 0xFF1C1C1E;
            p.text = 0xFFF2F2F2;
            p.sub = 0xFF9B9B9F;
            p.hint = 0xFF757579;
            p.divider = 0xFF2C2C2E;
            p.accent = 0xFFE06B47;
            p.accentText = 0xFFFFFFFF;
            p.field = 0xFF242426;
            p.border = 0xFF343436;
            p.ripple = 0x33FFFFFF;
            p.good = 0xFF86C25E;
            p.bad = 0xFFE06B47;
        } else {
            p.bg = 0xFFFFFFFF;
            p.panel = 0xFFF7F7F8;
            p.text = 0xFF1B1B1D;
            p.sub = 0xFF6E6E73;
            p.hint = 0xFF8E8E93;
            p.divider = 0xFFE5E5E7;
            p.accent = 0xFFC43E18;
            p.accentText = 0xFFFFFFFF;
            p.field = 0xFFF1F1F3;
            p.border = 0xFFDCDCDE;
            p.ripple = 0x1F000000;
            p.good = 0xFF4E862E;
            p.bad = 0xFFC43E18;
        }
        return p;
    }

    private void build() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(pal.bg);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        col.setPadding(pad, dp(8), pad, dp(28));
        scroll.addView(col, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        // Header
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = tv("‹", 30, pal.text, false);
        back.setGravity(Gravity.CENTER);
        back.setLayoutParams(new LinearLayout.LayoutParams(dp(44), dp(48)));
        back.setBackground(ripple(pal.ripple, round(0, dp(22), 0, 0)));
        back.setOnClickListener(v -> finish());
        header.addView(back);
        TextView title = tv("MCP Server", 20, pal.text, true);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tp.leftMargin = dp(4);
        header.addView(title, tp);
        col.addView(header);

        // Status panel
        LinearLayout status = panel();
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        statusDot = tv("●", 11, pal.bad, false);
        top.addView(statusDot);
        statusText = tv("Stopped", 16, pal.text, true);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        sp.leftMargin = dp(8);
        top.addView(statusText, sp);
        portText = tv("", 12, pal.sub, false);
        portText.setTypeface(MONO);
        top.addView(portText);
        status.addView(top);

        status.addView(label("Endpoint"));
        endpointText = tv("—", 12, pal.text, false);
        endpointText.setTypeface(MONO);
        endpointText.setTextIsSelectable(true);
        status.addView(endpointText);

        LinearLayout tokenRow = new LinearLayout(this);
        tokenRow.setOrientation(LinearLayout.HORIZONTAL);
        tokenRow.setGravity(Gravity.CENTER_VERTICAL);
        tokenRow.setPadding(0, dp(12), 0, 0);
        LinearLayout tokenCol = new LinearLayout(this);
        tokenCol.setOrientation(LinearLayout.VERTICAL);
        tokenCol.addView(label("Bearer token"));
        tokenText = tv("—", 12, pal.text, false);
        tokenText.setTypeface(MONO);
        tokenCol.addView(tokenText);
        tokenRow.addView(tokenCol, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView copyToken = smallButton("Copy");
        copyToken.setOnClickListener(v -> copy(tokenText.getText().toString()));
        tokenRow.addView(copyToken);
        status.addView(tokenRow);

        controlText = tv("Jump not connected", 12, pal.sub, false);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cp.topMargin = dp(10);
        status.addView(controlText, cp);
        col.addView(status);

        // Server buttons
        LinearLayout serverRow = new LinearLayout(this);
        serverRow.setOrientation(LinearLayout.HORIZONTAL);
        serverRow.setPadding(0, dp(14), 0, 0);
        serverStart = primaryButton("Start server");
        serverStart.setOnClickListener(v -> {
            McpAddonService.startServerFromUi();
            toast("Server starting");
        });
        serverStop = secondaryButton("Stop server");
        serverStop.setOnClickListener(v -> {
            McpAddonService.stopServerFromUi();
            toast("Server stopped");
        });
        LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(0, dp(46), 1f);
        b1.rightMargin = dp(8);
        serverRow.addView(serverStart, b1);
        serverRow.addView(serverStop, new LinearLayout.LayoutParams(0, dp(46), 1f));
        col.addView(serverRow);

        section(col, "Automation");
        modeVisible = modeRow(col, "Visible in Jump",
                "The real Jump browser stays on screen. You can watch and interact while the agent works.",
                "visible");
        modeBackground = modeRow(col, "Background",
                "Jump keeps the same session alive offscreen. A notification stays visible while automation runs.",
                "background");
        updateModeUi();

        LinearLayout sessionRow = new LinearLayout(this);
        sessionRow.setOrientation(LinearLayout.HORIZONTAL);
        sessionRow.setPadding(0, dp(14), 0, 0);
        TextView start = primaryButton("Start session");
        start.setOnClickListener(v -> startSession());
        TextView stop = secondaryButton("Stop");
        stop.setOnClickListener(v -> stopSession());
        LinearLayout.LayoutParams s1 = new LinearLayout.LayoutParams(0, dp(46), 1f);
        s1.rightMargin = dp(8);
        sessionRow.addView(start, s1);
        sessionRow.addView(stop, new LinearLayout.LayoutParams(0, dp(46), 1f));
        col.addView(sessionRow);

        LinearLayout openRow = new LinearLayout(this);
        openRow.setOrientation(LinearLayout.HORIZONTAL);
        openRow.setGravity(Gravity.CENTER_VERTICAL);
        openRow.setPadding(0, dp(10), 0, 0);
        TextView open = textButton("Open Jump");
        open.setOnClickListener(v -> launchJump());
        openRow.addView(open);
        sessionText = tv("No session", 12, pal.sub, false);
        LinearLayout.LayoutParams st = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        st.leftMargin = dp(10);
        openRow.addView(sessionText, st);
        col.addView(openRow);

        section(col, "Background reliability");
        TextView battery = textButton("Battery optimization settings");
        battery.setOnClickListener(v -> {
            try {
                startActivity(new Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (Throwable ignored) {
            }
        });
        col.addView(battery);
        TextView appInfo = textButton("MCP Server app settings");
        appInfo.setOnClickListener(v -> {
            try {
                startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.parse("package:" + getPackageName())));
            } catch (Throwable ignored) {
            }
        });
        col.addView(appInfo);
        TextView oem = tv("On TECNO, Infinix and itel phones, also enable Auto-start and lock MCP Server and Jump in Recents. Some systems freeze background apps even with a foreground service.", 12, pal.sub, false);
        oem.setPadding(0, dp(4), 0, dp(4));
        col.addView(oem);

        // Permissions
        section(col, "Permissions");        permRow(col, "browser.control", "Read and control tabs and pages.");
        permRow(col, "browser.automation", "Start visible or background automation sessions.");

        // Activity
        LinearLayout logHeader = new LinearLayout(this);
        logHeader.setOrientation(LinearLayout.HORIZONTAL);
        logHeader.setGravity(Gravity.CENTER_VERTICAL);
        logHeader.setPadding(0, dp(24), 0, dp(8));
        LinearLayout.LayoutParams lh = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        logHeader.addView(tv("Activity", 13, pal.sub, true), lh);
        TextView clear = textButton("Clear");
        clear.setOnClickListener(v -> {
            McpAddonService s = McpAddonService.instance();
            if (s != null) s.clearLog();
            refreshLog();
        });
        logHeader.addView(clear);
        col.addView(logHeader);

        logView = tv("No activity yet.", 11, pal.sub, false);
        logView.setTypeface(MONO);
        logView.setPadding(dp(12), dp(12), dp(12), dp(12));
        logView.setBackground(round(pal.field, dp(14), 0, 0));
        logView.setTextIsSelectable(true);
        col.addView(logView);

        notice = tv("", 12, pal.good, false);
        notice.setPadding(0, dp(12), 0, 0);
        col.addView(notice);

        TextView footer = tv("Loopback only · Bearer token required", 11, pal.hint, false);
        footer.setPadding(0, dp(20), 0, 0);
        col.addView(footer);

        root.addView(scroll, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int insetTop, insetBottom;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(
                        WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                insetTop = bars.top;
                insetBottom = bars.bottom;
            } else {
                insetTop = insets.getSystemWindowInsetTop();
                insetBottom = insets.getSystemWindowInsetBottom();
            }
            col.setPadding(pad, Math.max(dp(8), insetTop), pad, Math.max(dp(16), insetBottom));
            return insets;
        });
        root.post(() -> root.requestApplyInsets());
    }

    private void updateModeUi() {
        styleMode(modeVisible, "visible".equals(sessionMode));
        styleMode(modeBackground, "background".equals(sessionMode));
    }

    private void styleMode(LinearLayout box, boolean selected) {
        if (box == null) return;
        box.setBackground(round(selected ? pal.field : pal.panel, dp(14),
                selected ? pal.accent : 0, selected ? dp(1) : 0));
        View first = box.getChildAt(0);
        if (first instanceof TextView) {
            TextView title = (TextView) first;
            title.setTextColor(selected ? pal.accent : pal.text);
            title.setTypeface(selected ? MEDIUM : Typeface.DEFAULT);
            title.setCompoundDrawablesWithIntrinsicBounds(radio(selected), null, null, null);
            title.setCompoundDrawablePadding(dp(10));
        }
    }

    private Drawable radio(boolean selected) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(selected ? pal.accent : Color.TRANSPARENT);
        d.setStroke(dp(2), selected ? pal.accent : pal.hint);
        d.setSize(dp(18), dp(18));
        return d;
    }

    private LinearLayout modeRow(LinearLayout parent, String title, String sub, String value) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(14), dp(12), dp(14), dp(12));
        TextView t = tv(title, 15, pal.text, true);
        t.setCompoundDrawablePadding(dp(10));
        box.addView(t);
        TextView d = tv(sub, 12, pal.sub, false);
        d.setPadding(dp(28), dp(4), 0, 0);
        box.addView(d);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        box.setLayoutParams(lp);
        box.setOnClickListener(v -> {
            sessionMode = value;
            McpAddonService s = McpAddonService.instance();
            if (s != null) s.setMode(value);
            updateModeUi();
        });
        parent.addView(box);
        return box;
    }

    private void startSession() {
        final String mode = sessionMode;
        notice.setText("");
        if ("background".equals(mode)) {
            requestNotifyPermission();
            McpAddonService.startForegroundFromUi(this);
        }
        final boolean visible = "visible".equals(mode);
        new Thread(() -> {
            JSONObject first = callHost("automation_start", mode);
            if (!first.optBoolean("ok", false)) {
                runOnUiThread(this::launchJump);
                try {
                    Thread.sleep(1200);
                } catch (InterruptedException ignored) {
                }
                first = callHost("automation_start", mode);
            }
            final JSONObject r = first;
            runOnUiThread(() -> {
                boolean ok = r.optBoolean("ok", false);
                if (!ok) {
                    if ("background".equals(mode)) McpAddonService.stopForegroundFromUi(this);
                    toast("Could not start: " + r.optString("error", "unknown error"));
                    notice.setTextColor(pal.bad);
                    notice.setText(r.optString("error", "Could not start session"));
                    return;
                }
                sessionActive = true;
                note("Session started · " + mode);
                if (visible) launchJump();
            });
        }, "mcp-session-start").start();
    }

    private void stopSession() {
        new Thread(() -> {
            JSONObject r = callHost("automation_stop", sessionMode);
            runOnUiThread(() -> {
                sessionActive = false;
                McpAddonService.stopForegroundFromUi(this);
                note(r.optBoolean("ok", false) ? "Session stopped" : "Stop failed");
            });
        }, "mcp-session-stop").start();
    }

    private void querySession() {
        new Thread(() -> {
            JSONObject r = callHost("automation_status", sessionMode);
            if (!r.optBoolean("ok", false)) return;
            runOnUiThread(() -> {
                sessionActive = r.optBoolean("active", false);
                String mode = r.optString("mode", sessionMode);
                if (!mode.isEmpty()) sessionMode = mode;
                updateModeUi();
                updateSessionText(r.optString("url", ""));
            });
        }, "mcp-session-status").start();
    }

    private JSONObject callHost(String cmd, String mode) {
        JSONObject out = new JSONObject();
        try {
            McpAddonService svc = McpAddonService.instance();
            IJumpBrowserControl control = svc == null ? null : svc.control(3000);
            if (control == null) {
                out.put("ok", false);
                out.put("error", "Jump is not connected");
                return out;
            }
            JSONObject req = new JSONObject().put("cmd", cmd);
            if (mode != null) req.put("mode", mode);
            String raw = control.execute(req.toString());
            return new JSONObject(raw == null ? "{}" : raw);
        } catch (Throwable t) {
            try {
                out.put("ok", false);
                out.put("error", String.valueOf(t.getMessage()));
            } catch (Throwable ignored) {
            }
            return out;
        }
    }

    private void refresh() {
        McpAddonService svc = McpAddonService.instance();
        if (svc == null) {
            setStatus(false, "", false);
            endpointText.setText("—");
            tokenText.setText("—");
            controlText.setText("Add-on service is not running");
            serverStart.setAlpha(0.5f);
            serverStop.setAlpha(0.5f);
            sessionText.setText("No session");
            refreshLog();
            return;
        }
        try {
            JSONObject s = new JSONObject(svc.stateJson());
            boolean running = s.optBoolean("running", false);
            setStatus(running, running ? String.valueOf(s.optInt("port", 0)) : "",
                    s.optBoolean("controlBound", false));
            endpointText.setText(running ? s.optString("url", "—") : "—");
            String token = s.optString("token", "");
            tokenText.setText(mask(token));
            String conn = s.optBoolean("controlBound", false)
                    ? "Jump connected" : "Jump not connected";
            if (sessionActive) conn += " · " + sessionMode + " session";
            controlText.setText(conn);
            if (!s.optString("error", "").isEmpty()) {
                controlText.setText(s.optString("error"));
                controlText.setTextColor(pal.bad);
            } else {
                controlText.setTextColor(pal.sub);
            }
            serverStart.setAlpha(running ? 0.5f : 1f);
            serverStop.setAlpha(running ? 1f : 0.5f);
            sessionText.setText(sessionActive
                    ? ("Session active · " + sessionMode)
                    : "No session");
        } catch (Throwable ignored) {
        }
        refreshLog();
    }

    private void refreshLog() {
        McpAddonService svc = McpAddonService.instance();
        if (svc == null) {
            logView.setText("No activity yet.");
            return;
        }
        String text = svc.logText();
        if (text.length() > 4000) text = text.substring(0, 4000) + "\n…";
        logView.setText(text);
    }

    private void setStatus(boolean running, String port, boolean control) {
        statusDot.setTextColor(running ? pal.good : pal.bad);
        statusText.setText(running ? "Running" : "Stopped");
        portText.setText(port.isEmpty() ? "" : ":" + port);
    }

    private void updateSessionText(String url) {
        if (sessionActive) {
            sessionText.setText("Session active · " + sessionMode
                    + (url.isEmpty() ? "" : " · " + url));
        } else {
            sessionText.setText("No session");
        }
    }

    private void note(String text) {
        notice.setTextColor(pal.good);
        notice.setText(text);
    }

    private void launchJump() {
        try {
            Intent i = getPackageManager().getLaunchIntentForPackage(HOST);
            if (i != null) {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
            }
        } catch (Throwable ignored) {
        }
    }

    private void requestNotifyPermission() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 7);
        }
    }

    private void copy(String text) {
        if (text == null || text.isEmpty() || "—".equals(text)) return;
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("MCP", text));
        toast("Copied");
    }

    private void toast(String text) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }

    private void section(LinearLayout col, String title) {
        TextView t = tv(title, 13, pal.sub, true);
        t.setPadding(0, dp(26), 0, dp(8));
        col.addView(t);
    }

    private void permRow(LinearLayout col, String name, String desc) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(6), 0, dp(6));
        box.addView(tv(name, 13, pal.text, true));
        TextView d = tv(desc, 12, pal.sub, false);
        d.setPadding(0, dp(2), 0, 0);
        box.addView(d);
        col.addView(box);
    }

    private LinearLayout panel() {
        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setPadding(dp(16), dp(14), dp(16), dp(14));
        p.setBackground(round(pal.panel, dp(18), pal.border, dp(1)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(16);
        p.setLayoutParams(lp);
        return p;
    }

    private TextView label(String text) {
        TextView t = tv(text, 11, pal.sub, false);
        t.setPadding(0, dp(14), 0, dp(2));
        return t;
    }

    private TextView primaryButton(String text) {
        TextView b = tv(text, 14, pal.accentText, true);
        b.setGravity(Gravity.CENTER);
        b.setBackground(ripple(0x33FFFFFF, round(pal.accent, dp(14), 0, 0)));
        b.setClickable(true);
        b.setFocusable(true);
        return b;
    }

    private TextView secondaryButton(String text) {
        TextView b = tv(text, 14, pal.text, true);
        b.setGravity(Gravity.CENTER);
        b.setBackground(ripple(pal.ripple, round(pal.field, dp(14), pal.border, dp(1))));
        b.setClickable(true);
        b.setFocusable(true);
        return b;
    }

    private TextView smallButton(String text) {
        TextView b = tv(text, 12, pal.accent, true);
        b.setPadding(dp(14), dp(8), dp(14), dp(8));
        b.setBackground(ripple(pal.ripple, round(pal.field, dp(12), 0, 0)));
        return b;
    }

    private TextView textButton(String text) {
        TextView b = tv(text, 13, pal.accent, true);
        b.setPadding(dp(2), dp(8), dp(2), dp(8));
        b.setBackground(ripple(pal.ripple, round(0, dp(10), 0, 0)));
        return b;
    }

    private TextView tv(String text, float sp, int color, boolean medium) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (medium) t.setTypeface(MEDIUM);
        return t;
    }

    private GradientDrawable round(int color, int radius, int stroke, int width) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radius);
        if (width > 0) d.setStroke(width, stroke);
        return d;
    }

    private Drawable ripple(int color, Drawable content) {
        return new RippleDrawable(ColorStateList.valueOf(color), content, null);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private static String mask(String token) {
        if (token == null || token.isEmpty()) return "—";
        if (token.length() <= 10) return token;
        return token.substring(0, 4) + "…" + token.substring(token.length() - 4);
    }

    @Override
    protected void onResume() {
        super.onResume();
        applyBarIcons();
        ui.post(tick);
    }

    @Override
    protected void onPause() {
        ui.removeCallbacks(tick);
        super.onPause();
    }
}
