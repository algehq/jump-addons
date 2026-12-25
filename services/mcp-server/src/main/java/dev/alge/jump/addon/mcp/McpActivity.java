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
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import dev.alge.jump.addon.IJumpBrowserControl;

/** Native control screen for the MCP automation add-on. */
public class McpActivity extends Activity {
    private static final String HOST = "dev.alge.jump";

    /** Colours mirror Jump's native theme tokens so the add-on reads as part of the browser. */
    private static final class Palette {
        int bg, card, text, sub, hint, divider, accent, ripple, icon, good, bad;
    }

    private static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private static final Typeface MONO = Typeface.create("monospace", Typeface.NORMAL);

    private final Handler ui = new Handler(Looper.getMainLooper());
    private Palette pal;
    private boolean night;
    private boolean sessionActive;
    private String sessionMode = "visible";
    private String sessionUrl = "";
    private String tokenValue = "";
    private int insetTop = -1;
    private int insetBottom = -1;

    private TextView statusDot;
    private TextView statusText;
    private TextView portText;
    private TextView endpointText;
    private TextView lanText;
    private TextView tokenText;
    private TextView controlText;
    private TextView sessionText;
    private TextView serverStart;
    private TextView serverStop;
    private TextView copyEndpoint;
    private TextView copyLan;
    private TextView copyToken;
    private TextView sessionStart;
    private TextView sessionStop;
    private TextView copyLog;
    private TextView clearLog;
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
            p.card = 0xFF242326;
            p.text = 0xFFDEDEDE;
            p.sub = 0xFFAAAAAA;
            p.hint = 0xFFAAAAAA;
            p.divider = 0x14FFFFFF;
            p.accent = 0xFFE06B47;
            p.ripple = 0x33FFFFFF;
            p.icon = 0xFFBCBCBC;
            p.good = 0xFF86C25E;
            p.bad = 0xFFE06B47;
        } else {
            p.bg = 0xFFFFFFFF;
            p.card = 0xFFF1F1F1;
            p.text = 0xFF232323;
            p.sub = 0xFF8A8A8A;
            p.hint = 0xFF727272;
            p.divider = 0x14000000;
            p.accent = 0xFFC43E18;
            p.ripple = 0x25808080;
            p.icon = 0xFF232323;
            p.good = 0xFF4E862E;
            p.bad = 0xFFC43E18;
        }
        return p;
    }

    private void build() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(pal.bg);

        // Header matches Jump's native pages: 56dp row, 48dp circular back target, 18sp title.
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));
        ImageView back = new ImageView(this);
        back.setImageResource(R.drawable.ic_arrow_left);
        back.setImageTintList(ColorStateList.valueOf(pal.icon));
        back.setScaleType(ImageView.ScaleType.CENTER);
        back.setBackground(rippleCircle());
        back.setContentDescription("Navigate up");
        back.setOnClickListener(v -> finish());
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(48), dp(48));
        blp.leftMargin = dp(2);
        header.addView(back, blp);
        TextView title = tv("MCP Server", 18, pal.text, true);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = dp(2);
        header.addView(title, tlp);
        root.addView(header);
        root.addView(line());

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(false);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setClipToPadding(false);
        final LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, dp(4), 0, dp(32));
        scroll.addView(col, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Server
        section(col, "Server");

        LinearLayout status = rowShell();
        LinearLayout statusTexts = new LinearLayout(this);
        statusTexts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout statusTitle = new LinearLayout(this);
        statusTitle.setOrientation(LinearLayout.HORIZONTAL);
        statusTitle.setGravity(Gravity.CENTER_VERTICAL);
        statusDot = tv("●", 10, pal.bad, false);
        statusTitle.addView(statusDot, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        statusText = tv("Stopped", 14.5f, pal.text, false);
        LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stlp.leftMargin = dp(8);
        statusTitle.addView(statusText, stlp);
        statusTexts.addView(statusTitle);
        controlText = tv("Jump not connected", 12, pal.sub, false);
        controlText.setPadding(0, dp(3), 0, 0);
        controlText.setLineSpacing(dp(2), 1f);
        statusTexts.addView(controlText);
        status.addView(statusTexts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        portText = tv("", 12, pal.sub, false);
        portText.setTypeface(MONO);
        status.addView(portText);
        col.addView(status);
        divider(col);

        endpointText = tv("—", 12, pal.sub, false);
        endpointText.setTypeface(MONO);
        LinearLayout endpointRow = infoRow("Endpoint", endpointText);
        copyEndpoint = textButton("Copy");
        copyEndpoint.setOnClickListener(v -> copy(endpointText.getText().toString()));
        endpointRow.addView(copyEndpoint);
        col.addView(endpointRow);
        divider(col);

        lanText = tv("—", 12, pal.sub, false);
        lanText.setTypeface(MONO);
        LinearLayout lanRow = infoRow("Network endpoint", lanText);
        copyLan = textButton("Copy");
        copyLan.setOnClickListener(v -> copy(lanText.getText().toString()));
        lanRow.addView(copyLan);
        col.addView(lanRow);
        divider(col);

        tokenText = tv("—", 12, pal.sub, false);
        tokenText.setTypeface(MONO);
        LinearLayout tokenRow = infoRow("Bearer token", tokenText);
        copyToken = textButton("Copy");
        copyToken.setOnClickListener(v -> copy(tokenValue));
        tokenRow.addView(copyToken);
        col.addView(tokenRow);

        LinearLayout serverButtons = buttonRow();
        serverStart = textButton("Start server");
        serverStart.setOnClickListener(v -> {
            McpAddonService.startServerFromUi();
            toast("Server starting");
        });
        serverStop = textButton("Stop server");
        serverStop.setOnClickListener(v -> {
            McpAddonService.stopServerFromUi();
            toast("Server stopped");
        });
        serverButtons.addView(serverStart);
        serverButtons.addView(serverStop);
        col.addView(serverButtons);

        // Automation
        section(col, "Automation");
        modeVisible = modeRow(col, "Visible in Jump",
                "The real Jump browser stays on screen. You can watch and interact while the agent works.",
                "visible");
        divider(col);
        modeBackground = modeRow(col, "Background",
                "Jump keeps the same session alive offscreen. A notification stays visible while automation runs.",
                "background");
        updateModeUi();

        LinearLayout sessionButtons = buttonRow();
        sessionStart = textButton("Start session");
        sessionStart.setOnClickListener(v -> startSession());
        sessionStop = textButton("Stop session");
        sessionStop.setOnClickListener(v -> stopSession());
        sessionButtons.addView(sessionStart);
        sessionButtons.addView(sessionStop);
        col.addView(sessionButtons);

        LinearLayout openRow = actionRow("Open Jump", "No session", this::launchJump);
        sessionText = subOf(openRow);
        col.addView(openRow);

        // Background reliability
        section(col, "Background reliability");
        col.addView(actionRow("Battery optimization settings",
                "Exempt MCP Server and Jump from battery optimization.",
                () -> open(new Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))));
        divider(col);
        col.addView(actionRow("MCP Server app settings",
                "Notifications, battery usage and Auto-start.",
                () -> open(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.parse("package:" + getPackageName())))));
        TextView oem = tv("On TECNO, Infinix and itel phones, also enable Auto-start and lock MCP Server and Jump in Recents. Some systems freeze background apps even with a foreground service.",
                12, pal.sub, false);
        oem.setPadding(dp(16), dp(8), dp(16), dp(8));
        oem.setLineSpacing(dp(2), 1f);
        col.addView(oem);

        // Permissions
        section(col, "Permissions");
        permRow(col, "browser.control", "Read and control tabs and pages.");
        divider(col);
        permRow(col, "browser.automation", "Start visible or background automation sessions.");

        // Activity
        section(col, "Activity");
        logView = tv("No activity yet.", 11, pal.sub, false);
        logView.setTypeface(MONO);
        logView.setPadding(dp(12), dp(12), dp(12), dp(12));
        logView.setLineSpacing(dp(2), 1f);
        logView.setBackground(round(pal.card, dp(14)));
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        llp.leftMargin = dp(16);
        llp.rightMargin = dp(16);
        col.addView(logView, llp);

        LinearLayout logButtons = buttonRow();
        copyLog = textButton("Copy");
        copyLog.setOnClickListener(v -> copy(logText()));
        clearLog = textButton("Clear");
        clearLog.setOnClickListener(v -> {
            McpAddonService s = McpAddonService.instance();
            if (s != null) s.clearLog();
            refreshLog();
            refresh();
        });
        logButtons.addView(copyLog);
        logButtons.addView(clearLog);
        col.addView(logButtons);

        notice = tv("", 12, pal.good, false);
        notice.setPadding(dp(16), dp(10), dp(16), 0);
        col.addView(notice);

        TextView footer = tv("Localhost and local network · Bearer token required", 11.5f, pal.hint, false);
        footer.setPadding(dp(16), dp(20), dp(16), 0);
        col.addView(footer);

        setContentView(root);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int top, bottom;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(
                        WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                top = bars.top;
                bottom = bars.bottom;
            } else {
                top = insets.getSystemWindowInsetTop();
                bottom = insets.getSystemWindowInsetBottom();
            }
            // Re-applying padding mid-scroll moves the ScrollView, so only touch it on change.
            if (top != insetTop) {
                insetTop = top;
                root.setPadding(0, top, 0, 0);
            }
            if (bottom != insetBottom) {
                insetBottom = bottom;
                col.setPadding(0, dp(4), 0, dp(32) + bottom);
            }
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
        View dot = box.getChildAt(1);
        if (dot != null) dot.setBackground(radio(selected));
        if (box.getChildAt(0) instanceof LinearLayout) {
            View first = ((LinearLayout) box.getChildAt(0)).getChildAt(0);
            if (first instanceof TextView) ((TextView) first).setTextColor(selected ? pal.accent : pal.text);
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
        LinearLayout box = rowShell();
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(tv(title, 14.5f, pal.text, false));
        TextView d = tv(sub, 12, pal.sub, false);
        d.setPadding(0, dp(3), 0, 0);
        d.setLineSpacing(dp(2), 1f);
        texts.addView(d);
        box.addView(texts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        View dot = new View(this);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(18), dp(18));
        dlp.leftMargin = dp(12);
        box.addView(dot, dlp);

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
                sessionUrl = r.optString("url", "");
                note("Session started · " + mode);
                updateSessionText(sessionUrl);
                if (visible) launchJump();
            });
        }, "mcp-session-start").start();
    }

    private void stopSession() {
        new Thread(() -> {
            JSONObject r = callHost("automation_stop", sessionMode);
            runOnUiThread(() -> {
                sessionActive = false;
                sessionUrl = "";
                McpAddonService.stopForegroundFromUi(this);
                note(r.optBoolean("ok", false) ? "Session stopped" : "Stop failed");
                updateSessionText("");
            });
        }, "mcp-session-stop").start();
    }

    private void querySession() {
        new Thread(() -> {
            JSONObject r = callHost("automation_status", sessionMode);
            if (!r.optBoolean("ok", false)) return;
            runOnUiThread(() -> {
                sessionActive = r.optBoolean("active", false);
                sessionUrl = r.optString("url", "");
                String mode = r.optString("mode", sessionMode);
                if (!mode.isEmpty()) sessionMode = mode;
                updateModeUi();
                updateSessionText(sessionUrl);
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
            setStatus(false, "");
            set(endpointText, "—");
            set(lanText, "—");
            set(tokenText, "—");
            tokenValue = "";
            setColor(controlText, pal.sub, "Add-on service is not running");
            setActionEnabled(serverStart, false);
            setActionEnabled(serverStop, false);
            setActionEnabled(copyEndpoint, false);
            setActionEnabled(copyLan, false);
            setActionEnabled(copyToken, false);
            setActionEnabled(sessionStart, false);
            setActionEnabled(sessionStop, false);
            updateSessionText("");
            refreshLog();
            return;
        }
        try {
            JSONObject s = new JSONObject(svc.stateJson());
            boolean running = s.optBoolean("running", false);
            setStatus(running, running ? String.valueOf(s.optInt("port", 0)) : "");
            set(endpointText, running ? s.optString("url", "—") : "—");
            String lanUrl = s.optString("lanUrl", "");
            set(lanText, running && !lanUrl.isEmpty() ? lanUrl : "Not available");
            String token = s.optString("token", "");
            tokenValue = token;
            set(tokenText, mask(token));
            String conn = s.optBoolean("controlBound", false)
                    ? "Jump connected" : "Jump not connected";
            if (sessionActive) conn += " · " + sessionMode + " session";
            String error = s.optString("error", "");
            setColor(controlText, error.isEmpty() ? pal.sub : pal.bad,
                    error.isEmpty() ? conn : error);
            setActionEnabled(serverStart, !running);
            setActionEnabled(serverStop, running);
            setActionEnabled(copyEndpoint, running);
            setActionEnabled(copyLan, running && !lanUrl.isEmpty());
            setActionEnabled(copyToken, !token.isEmpty());
            setActionEnabled(sessionStart, !sessionActive);
            setActionEnabled(sessionStop, sessionActive);
            updateSessionText(sessionUrl);
        } catch (Throwable ignored) {
        }
        refreshLog();
    }

    private void refreshLog() {
        String text = logText();
        set(logView, text);
        boolean hasLog = !"No activity yet.".equals(text);
        setActionEnabled(copyLog, hasLog);
        setActionEnabled(clearLog, hasLog);
    }

    /** Dims and truly disables an action so tapping it does nothing. */
    private void setActionEnabled(TextView view, boolean enabled) {
        if (view == null) return;
        if (view.isEnabled() != enabled) view.setEnabled(enabled);
        if (view.isClickable() != enabled) view.setClickable(enabled);
        if (view.isFocusable() != enabled) view.setFocusable(enabled);
        float alpha = enabled ? 1f : 0.4f;
        if (view.getAlpha() != alpha) view.setAlpha(alpha);
    }

    private String logText() {
        McpAddonService svc = McpAddonService.instance();
        String text = svc == null ? "No activity yet." : svc.logText();
        if (text.length() > 4000) text = text.substring(0, 4000) + "\n…";
        return text;
    }

    private void setStatus(boolean running, String port) {
        statusDot.setTextColor(running ? pal.good : pal.bad);
        set(statusText, running ? "Running" : "Stopped");
        set(portText, port.isEmpty() ? "" : ":" + port);
    }

    private void updateSessionText(String url) {
        if (sessionActive) {
            set(sessionText, "Session active · " + sessionMode
                    + (url.isEmpty() ? "" : " · " + url));
        } else {
            set(sessionText, "No session");
        }
    }

    private void note(String text) {
        notice.setTextColor(pal.good);
        notice.setText(text);
    }

    private void open(Intent intent) {
        if (intent == null) return;
        try {
            startActivity(intent);
        } catch (Throwable ignored) {
        }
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
        // Android 13+ shows its own clipboard confirmation; a second toast would duplicate it.
        if (Build.VERSION.SDK_INT < 33) toast("Copied");
    }

    private void toast(String text) {
        AddonToast.show(this, text);
    }

    // ---- row builders -------------------------------------------------------------------

    private void section(LinearLayout col, String title) {
        TextView t = tv(title, 12.5f, pal.sub, false);
        t.setPadding(dp(16), dp(14), dp(16), dp(6));
        col.addView(t);
    }

    private LinearLayout rowShell() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(60));
        row.setPadding(dp(16), dp(10), dp(16), dp(10));
        row.setBackground(rippleRect());
        row.setClickable(true);
        row.setFocusable(true);
        return row;
    }

    private LinearLayout actionRow(String title, String sub, Runnable onClick) {
        LinearLayout row = rowShell();
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(tv(title, 14.5f, pal.text, false));
        if (sub != null && !sub.isEmpty()) {
            TextView s = tv(sub, 12, pal.sub, false);
            s.setPadding(0, dp(3), 0, 0);
            s.setLineSpacing(dp(2), 1f);
            texts.addView(s);
        }
        row.addView(texts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.setOnClickListener(v -> onClick.run());
        return row;
    }

    private LinearLayout infoRow(String title, TextView value) {
        LinearLayout row = rowShell();
        row.setClickable(false);
        row.setFocusable(false);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(tv(title, 14.5f, pal.text, false));
        value.setPadding(0, dp(3), 0, 0);
        texts.addView(value);
        row.addView(texts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    private LinearLayout permRow(LinearLayout col, String name, String desc) {
        LinearLayout row = rowShell();
        row.setClickable(false);
        row.setFocusable(false);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = tv(name, 13, pal.text, false);
        t.setTypeface(MONO);
        texts.addView(t);
        TextView d = tv(desc, 12, pal.sub, false);
        d.setPadding(0, dp(3), 0, 0);
        d.setLineSpacing(dp(2), 1f);
        texts.addView(d);
        row.addView(texts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        col.addView(row);
        return row;
    }

    private LinearLayout buttonRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        row.setPadding(dp(8), 0, dp(8), 0);
        return row;
    }

    private TextView subOf(LinearLayout row) {
        if (!(row.getChildAt(0) instanceof LinearLayout)) return null;
        LinearLayout texts = (LinearLayout) row.getChildAt(0);
        return texts.getChildCount() > 1 ? (TextView) texts.getChildAt(1) : null;
    }

    private TextView textButton(String text) {
        TextView b = tv(text, 14, pal.accent, true);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        b.setMinWidth(dp(56));
        b.setPadding(dp(16), dp(16), dp(16), dp(16));
        b.setBackground(rippleRound(dp(24)));
        b.setClickable(true);
        b.setFocusable(true);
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

    // ---- small helpers ------------------------------------------------------------------

    /** Avoids needless relayouts (and the ScrollView jumps they cause) on every tick. */
    private void set(TextView view, String text) {
        if (view == null) return;
        String next = text == null ? "" : text;
        if (!next.contentEquals(view.getText())) view.setText(next);
    }

    private void setColor(TextView view, int color, String text) {
        if (view == null) return;
        view.setTextColor(color);
        set(view, text);
    }

    private void divider(LinearLayout col) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
        lp.leftMargin = dp(16);
        lp.rightMargin = dp(16);
        col.addView(line(), lp);
    }

    private View line() {
        View v = new View(this);
        v.setBackgroundColor(pal.divider);
        v.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));
        return v;
    }

    private GradientDrawable round(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radius);
        return d;
    }

    private Drawable rippleRect() {
        return new RippleDrawable(ColorStateList.valueOf(pal.ripple), null,
                new ColorDrawable(Color.BLACK));
    }

    private Drawable rippleRound(int radius) {
        GradientDrawable mask = new GradientDrawable();
        mask.setShape(GradientDrawable.RECTANGLE);
        mask.setCornerRadius(radius);
        mask.setColor(Color.BLACK);
        return new RippleDrawable(ColorStateList.valueOf(pal.ripple), null, mask);
    }

    private Drawable rippleCircle() {
        GradientDrawable mask = new GradientDrawable();
        mask.setShape(GradientDrawable.OVAL);
        mask.setColor(Color.BLACK);
        return new RippleDrawable(ColorStateList.valueOf(pal.ripple), null, mask);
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
        ui.removeCallbacks(tick);
        ui.post(tick);
    }

    @Override
    protected void onPause() {
        ui.removeCallbacks(tick);
        super.onPause();
    }
}
