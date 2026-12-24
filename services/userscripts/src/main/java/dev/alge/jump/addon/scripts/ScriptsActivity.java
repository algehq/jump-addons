package dev.alge.jump.addon.scripts;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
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
import android.text.Editable;
import android.text.Html;
import android.text.InputType;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Native userscript manager UI: list, editor, metadata hints, help and delete flows. */
public class ScriptsActivity extends Activity {
    private static final class Palette {
        int bg, text, sub, hint, divider, field, accent, red, icon, panel, border, ripple, switchOff;
    }

    private static final class ModalBtn {
        final String label;
        final Runnable action;

        ModalBtn(String label, Runnable action) {
            this.label = label;
            this.action = action;
        }
    }

    private static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);

    private Palette pal;
    private ScriptStore store;
    private List<UserScript> scripts = new ArrayList<>();
    private FrameLayout rootFrame;
    private View screen;
    private Dialog modal;
    private UserScript current;
    private boolean nightMode;
    private boolean isNew;
    private boolean editing;

    private TextView listCount;
    private TextView editorTitle;
    private TextView editorSub;
    private TextView metaBar;
    private TextView addMetaBtn;
    private TextView statsView;
    private TextView deleteBtn;
    private TextView gutter;
    private android.widget.EditText codeEdit;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String token = getIntent() == null ? null : getIntent().getStringExtra("token");
        if (!ScriptsAddonService.consumeUiToken(token)) {
            finish();
            return;
        }
        boolean night = getIntent() != null && getIntent().hasExtra("night")
                ? getIntent().getBooleanExtra("night", false)
                : (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        nightMode = night;
        setTheme(night ? R.style.Theme_Scripts : R.style.Theme_Scripts_Light);
        pal = palette(night);
        store = new ScriptStore(this);
        scripts = store.load();
        setupWindow(night);
        rootFrame = new FrameLayout(this);
        rootFrame.setBackgroundColor(pal.bg);
        setContentView(rootFrame);
        applySystemBarIcons(night);
        rootFrame.post(() -> applySystemBarIcons(nightMode));
        showList();
    }

    private void setupWindow(boolean night) {
        Window w = getWindow();
        w.setBackgroundDrawable(new ColorDrawable(pal.bg));
        w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        w.setStatusBarColor(pal.bg);
        w.setNavigationBarColor(pal.bg);
        applySystemBarIcons(night);
    }

    private void applySystemBarIcons(boolean night) {
        Window w = getWindow();
        if (w == null) return;
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                WindowInsetsController ctl = w.getInsetsController();
                if (ctl != null) {
                    int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    ctl.setSystemBarsAppearance(night ? 0 : mask, mask);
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
            p.panel = 0xFF1C1B1D;
            p.text = 0xFFDEDEDE;
            p.icon = 0xFFBCBCBC;
            p.hint = 0xFFAAAAAA;
            p.sub = 0xFFAAAAAA;
            p.divider = 0x14FFFFFF;
            p.border = 0xFF3F3F3F;
            p.field = 0xFF2D2D2D;
            p.accent = 0xFFE06B47;
            p.red = 0xFFCC0000;
            p.ripple = 0x33FFFFFF;
            p.switchOff = 0xFF4A4A4C;
        } else {
            p.bg = 0xFFFFFFFF;
            p.panel = 0xFFFFFFFF;
            p.text = 0xFF232323;
            p.icon = 0xFF232323;
            p.hint = 0xFF727272;
            p.sub = 0xFF8A8A8A;
            p.divider = 0x14000000;
            p.border = 0xFFC8C8C8;
            p.field = 0xFFEFEFEF;
            p.accent = 0xFFC43E18;
            p.red = 0xFFCC0000;
            p.ripple = 0x25808080;
            p.switchOff = 0xFFC9C9C9;
        }
        return p;
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private TextView text(String s, float sp, int color, boolean bold) {
        TextView tv = new TextView(this);
        tv.setText(s);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        tv.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        tv.setIncludeFontPadding(false);
        return tv;
    }

    private void medium(TextView tv) {
        tv.setTypeface(MEDIUM);
    }

    private GradientDrawable round(int color, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    private Drawable rippleRect() {
        return new RippleDrawable(ColorStateList.valueOf(pal.ripple), null, new ColorDrawable(Color.BLACK));
    }

    private Drawable rippleRound(int radiusDp) {
        GradientDrawable mask = new GradientDrawable();
        mask.setShape(GradientDrawable.RECTANGLE);
        mask.setCornerRadius(dp(radiusDp));
        mask.setColor(Color.BLACK);
        return new RippleDrawable(ColorStateList.valueOf(pal.ripple), null, mask);
    }

    private Drawable rippleCircle() {
        GradientDrawable mask = new GradientDrawable();
        mask.setShape(GradientDrawable.OVAL);
        mask.setColor(Color.BLACK);
        return new RippleDrawable(ColorStateList.valueOf(pal.ripple), null, mask);
    }

    private ImageView iconView(int res, int color, String desc) {
        ImageView iv = new ImageView(this);
        iv.setImageResource(res);
        iv.setImageTintList(ColorStateList.valueOf(color));
        iv.setScaleType(ImageView.ScaleType.CENTER);
        iv.setContentDescription(desc);
        iv.setBackground(rippleCircle());
        iv.setClickable(true);
        return iv;
    }

    private TextView pillButton(String label, int color, Runnable action) {
        TextView tv = text(label, 13, color, false);
        medium(tv);
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        tv.setMinHeight(dp(44));
        tv.setPadding(dp(12), 0, dp(12), 0);
        tv.setBackground(rippleRound(12));
        tv.setClickable(true);
        tv.setOnClickListener(v -> action.run());
        return tv;
    }

    private TextView dialogButton(String label, Runnable action) {
        TextView tv = text(label, 14, pal.accent, false);
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        tv.setMinWidth(dp(56));
        tv.setPadding(dp(16), dp(16), dp(16), dp(16));
        tv.setBackground(rippleRound(24));
        tv.setClickable(true);
        tv.setOnClickListener(v -> action.run());
        return tv;
    }

    private View divider() {
        View v = new View(this);
        v.setBackgroundColor(pal.divider);
        v.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));
        return v;
    }

    private void setScreen(View v) {
        dismissModal();
        if (screen != null) rootFrame.removeView(screen);
        screen = v;
        rootFrame.addView(v, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private void hideKeyboard() {
        try {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            View f = getCurrentFocus();
            if (imm != null && f != null) imm.hideSoftInputFromWindow(f.getWindowToken(), 0);
        } catch (Throwable ignored) {
        }
    }

    private String genId() {
        return "s" + Long.toString(System.currentTimeMillis(), 36)
                + Long.toString((long) (Math.random() * 60466176L), 36);
    }

    // ---- list ---------------------------------------------------------------------------

    private void showList() {
        editing = false;
        current = null;
        isNew = false;
        codeEdit = null;
        gutter = null;
        editorTitle = null;
        editorSub = null;
        metaBar = null;
        addMetaBtn = null;
        statsView = null;
        deleteBtn = null;
        hideKeyboard();

        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setBackgroundColor(pal.bg);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));
        ImageView back = iconView(R.drawable.ic_arrow_left, pal.icon, "Navigation up");
        back.setOnClickListener(x -> finish());
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(48), dp(48));
        blp.leftMargin = dp(2);
        header.addView(back, blp);
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.addView(text("Scripts", 18, pal.text, true));
        listCount = text("", 12, pal.sub, false);
        listCount.setPadding(0, dp(2), 0, 0);
        titles.addView(listCount);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = dp(2);
        header.addView(titles, tlp);
        TextView add = pillButton("New script", pal.accent, this::newScript);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44));
        alp.rightMargin = dp(8);
        header.addView(add, alp);
        v.addView(header);
        v.addView(divider());

        ScrollView sc = new ScrollView(this);
        sc.setFillViewport(false);
        sc.setVerticalScrollBarEnabled(false);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, dp(4), 0, dp(32));
        renderList(list);
        sc.addView(list, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        v.addView(sc, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setScreen(v);
    }

    private void renderList(LinearLayout list) {
        list.removeAllViews();
        listCount.setText(scripts.size() + (scripts.size() == 1 ? " script" : " scripts"));
        if (scripts.isEmpty()) {
            LinearLayout empty = new LinearLayout(this);
            empty.setOrientation(LinearLayout.VERTICAL);
            empty.setGravity(Gravity.CENTER_HORIZONTAL);
            empty.setPadding(dp(32), dp(64), dp(32), dp(32));
            ImageView icon = new ImageView(this);
            icon.setImageResource(R.drawable.ic_source);
            icon.setImageTintList(ColorStateList.valueOf(pal.hint));
            icon.setScaleType(ImageView.ScaleType.CENTER);
            empty.addView(icon, new LinearLayout.LayoutParams(dp(36), dp(36)));
            TextView et = text("No scripts", 14.5f, pal.text, false);
            medium(et);
            et.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams etlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            etlp.topMargin = dp(16);
            empty.addView(et, etlp);
            TextView es = text("Tap New script to add one.", 12, pal.sub, false);
            es.setGravity(Gravity.CENTER);
            es.setLineSpacing(dp(2), 1f);
            LinearLayout.LayoutParams eslp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            eslp.topMargin = dp(6);
            empty.addView(es, eslp);
            TextView btn = pillButton("New script", pal.accent, this::newScript);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
            blp.topMargin = dp(14);
            empty.addView(btn, blp);
            list.addView(empty);
            return;
        }
        for (UserScript s : scripts) list.addView(scriptRow(s));
    }

    private View scriptRow(UserScript s) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(60));
        row.setPadding(dp(16), dp(12), dp(12), dp(12));
        row.setBackground(rippleRect());
        row.setClickable(true);
        row.setFocusable(true);
        row.setOnClickListener(v -> openScript(s));

        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.ic_source);
        icon.setImageTintList(ColorStateList.valueOf(pal.icon));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(24), dp(24));
        ilp.rightMargin = dp(22);
        row.addView(icon, ilp);

        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        row.addView(mid, mlp);

        TextView name = text(s.displayName(), 14.5f, pal.text, false);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        mid.addView(name);
        ScriptMeta meta = s.meta();
        String desc = s.description();
        String metaText = meta == null ? "No metadata" : ((desc.isEmpty() ? "" : desc + " • ") + "v" + s.version());
        TextView mv = text(metaText, 12, pal.sub, false);
        mv.setSingleLine(true);
        mv.setEllipsize(TextUtils.TruncateAt.END);
        mv.setPadding(0, dp(3), 0, 0);
        mid.addView(mv);

        FrameLayout wrap = new FrameLayout(this);
        wrap.setBackground(rippleCircle());
        wrap.setContentDescription((s.enabled ? "Disable " : "Enable ") + s.displayName());
        SwitchView sw = new SwitchView(this, pal.switchOff, pal.accent);
        sw.snap(s.enabled);
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(dp(40), dp(22), Gravity.CENTER);
        wrap.addView(sw, slp);
        wrap.setOnClickListener(v -> {
            s.enabled = !s.enabled;
            sw.animateTo(s.enabled);
            wrap.setContentDescription((s.enabled ? "Disable " : "Enable ") + s.displayName());
            store.save(scripts);
        });
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(dp(48), dp(48));
        wlp.leftMargin = dp(4);
        row.addView(wrap, wlp);
        return row;
    }

    private void newScript() {
        UserScript s = new UserScript();
        s.id = genId();
        s.enabled = true;
        s.code = ScriptMeta.DEFAULT_TEMPLATE;
        long now = System.currentTimeMillis();
        s.created = now;
        s.updated = now;
        current = s;
        isNew = true;
        showEditor();
    }

    private void openScript(UserScript s) {
        current = s;
        isNew = false;
        showEditor();
    }

    // ---- editor -------------------------------------------------------------------------

    private void showEditor() {
        editing = true;
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setBackgroundColor(pal.bg);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));
        ImageView back = iconView(R.drawable.ic_arrow_left, pal.icon, "Back");
        back.setOnClickListener(x -> showList());
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(48), dp(48));
        blp.leftMargin = dp(2);
        header.addView(back, blp);
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        editorTitle = text("Script", 18, pal.text, true);
        editorTitle.setSingleLine(true);
        editorTitle.setEllipsize(TextUtils.TruncateAt.END);
        titles.addView(editorTitle);
        editorSub = text("", 12, pal.sub, false);
        editorSub.setPadding(0, dp(2), 0, 0);
        titles.addView(editorSub);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = dp(2);
        header.addView(titles, tlp);
        ImageView help = iconView(R.drawable.ic_info, pal.icon, "Script help");
        help.setOnClickListener(x -> showHelp());
        header.addView(help, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView save = pillButton("Save", pal.accent, this::saveCurrent);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44));
        slp.rightMargin = dp(8);
        header.addView(save, slp);
        v.addView(header);
        v.addView(divider());

        LinearLayout metaRow = new LinearLayout(this);
        metaRow.setOrientation(LinearLayout.HORIZONTAL);
        metaRow.setGravity(Gravity.CENTER_VERTICAL);
        metaRow.setPadding(dp(16), dp(8), dp(8), dp(8));
        metaBar = text("", 12, pal.sub, false);
        metaBar.setLineSpacing(dp(2), 1f);
        metaRow.addView(metaBar, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        addMetaBtn = pillButton("Add metadata", pal.accent, this::addMetadataBlock);
        addMetaBtn.setVisibility(View.GONE);
        LinearLayout.LayoutParams amlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
        amlp.leftMargin = dp(8);
        metaRow.addView(addMetaBtn, amlp);
        v.addView(metaRow);
        v.addView(divider());

        LinearLayout editorRow = new LinearLayout(this);
        editorRow.setOrientation(LinearLayout.HORIZONTAL);
        gutter = new TextView(this);
        gutter.setTypeface(Typeface.MONOSPACE);
        gutter.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        gutter.setTextColor(pal.hint);
        gutter.setGravity(Gravity.TOP | Gravity.END);
        gutter.setIncludeFontPadding(false);
        gutter.setLineSpacing(0, 1.5f);
        gutter.setPadding(0, dp(12), dp(6), dp(24));
        gutter.setText("1");
        editorRow.addView(gutter, new LinearLayout.LayoutParams(dp(42), ViewGroup.LayoutParams.MATCH_PARENT));

        codeEdit = new android.widget.EditText(this);
        codeEdit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        codeEdit.setTypeface(Typeface.MONOSPACE);
        codeEdit.setTextColor(pal.text);
        codeEdit.setHintTextColor(pal.hint);
        codeEdit.setHint("// ==UserScript== ...");
        codeEdit.setBackground(null);
        codeEdit.setGravity(Gravity.TOP | Gravity.START);
        codeEdit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        codeEdit.setHorizontallyScrolling(true);
        codeEdit.setIncludeFontPadding(false);
        codeEdit.setLineSpacing(0, 1.5f);
        codeEdit.setPadding(dp(14), dp(12), dp(14), dp(24));
        codeEdit.setVerticalScrollBarEnabled(true);
        codeEdit.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        codeEdit.setText(current == null || current.code == null ? ScriptMeta.DEFAULT_TEMPLATE : current.code);
        codeEdit.setSelection(0);
        codeEdit.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                updateEditorUi();
            }
        });
        codeEdit.setOnScrollChangeListener((v1, scrollX, scrollY, oldScrollX, oldScrollY) -> {
            if (gutter != null) gutter.scrollTo(0, scrollY);
        });
        codeEdit.setOnKeyListener((v1, keyCode, event) -> {
            if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (keyCode == KeyEvent.KEYCODE_TAB && !event.isCtrlPressed() && !event.isAltPressed() && !event.isMetaPressed()) {
                insertText("  ");
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_ENTER && !event.isShiftPressed() && !event.isCtrlPressed() && !event.isAltPressed() && !event.isMetaPressed()) {
                int start = codeEdit.getSelectionStart();
                int end = codeEdit.getSelectionEnd();
                if (start != end || start < 0) return false;
                String before = codeEdit.getText().toString().substring(0, start);
                int lineStart = before.lastIndexOf('\n') + 1;
                String line = before.substring(lineStart);
                StringBuilder indent = new StringBuilder();
                for (int i = 0; i < line.length(); i++) {
                    char ch = line.charAt(i);
                    if (ch == ' ' || ch == '\t') indent.append(ch);
                    else break;
                }
                String trimmed = before.replaceAll("[ \\t]+$", "");
                char prev = trimmed.isEmpty() ? 0 : trimmed.charAt(trimmed.length() - 1);
                if (prev == '{' || prev == '[' || prev == '(') indent.append("  ");
                insertText("\n" + indent);
                return true;
            }
            return false;
        });
        editorRow.addView(codeEdit, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        v.addView(editorRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        v.addView(divider());

        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        footer.setMinimumHeight(dp(44));
        footer.setPadding(dp(16), 0, dp(8), 0);
        statsView = text("", 12, pal.sub, false);
        footer.addView(statsView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        deleteBtn = pillButton("Delete", pal.accent, this::deleteCurrent);
        deleteBtn.setVisibility(isNew ? View.GONE : View.VISIBLE);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44));
        footer.addView(deleteBtn, dlp);
        v.addView(footer);
        setScreen(v);
        updateEditorUi();
        codeEdit.post(() -> {
            if (codeEdit != null) codeEdit.requestFocus();
        });
    }

    private void updateEditorUi() {
        if (codeEdit == null || gutter == null || metaBar == null) return;
        String text = codeEdit.getText().toString();
        int lines = text.split("\n", -1).length;
        StringBuilder nums = new StringBuilder();
        for (int i = 1; i <= lines; i++) {
            if (i > 1) nums.append('\n');
            nums.append(i);
        }
        gutter.setText(nums);
        gutter.scrollTo(0, codeEdit.getScrollY());
        ScriptMeta meta = ScriptMeta.parse(text);
        if (meta == null) {
            metaBar.setText("No metadata block");
            metaBar.setTextColor(pal.red);
            addMetaBtn.setVisibility(View.VISIBLE);
        } else {
            List<String> pos = meta.positives();
            String name = meta.name.isEmpty() ? "Unnamed script" : meta.name;
            String ver = meta.version.isEmpty() ? "0.1" : meta.version;
            String summary = name + " • v" + ver + " • " + (pos.isEmpty() ? "no rule" : pos.size() + (pos.size() == 1 ? " rule" : " rules"));
            metaBar.setTextColor(pos.isEmpty() ? pal.red : pal.sub);
            metaBar.setText(summary);
            addMetaBtn.setVisibility(View.GONE);
        }
        if (editorTitle != null) {
            editorTitle.setText(meta != null && !meta.name.isEmpty() ? meta.name : (isNew ? "New script" : "Script"));
        }
        if (editorSub != null) {
            editorSub.setText(meta != null && !meta.version.isEmpty() ? "v" + meta.version : "");
        }
        if (statsView != null) {
            statsView.setText(lines + (lines == 1 ? " line" : " lines") + " · " + text.length() + " chars");
        }
        if (deleteBtn != null) deleteBtn.setVisibility(isNew ? View.GONE : View.VISIBLE);
    }

    private void insertText(String s) {
        if (codeEdit == null) return;
        int start = codeEdit.getSelectionStart();
        int end = codeEdit.getSelectionEnd();
        if (start < 0) start = 0;
        if (end < start) end = start;
        codeEdit.getText().replace(Math.min(start, codeEdit.getText().length()), Math.min(end, codeEdit.getText().length()), s);
    }

    private void addMetadataBlock() {
        if (codeEdit == null) return;
        String text = codeEdit.getText().toString();
        if (text.trim().isEmpty()) codeEdit.setText(ScriptMeta.DEFAULT_TEMPLATE);
        else codeEdit.setText(ScriptMeta.DEFAULT_METADATA + text);
        codeEdit.setSelection(0);
    }

    private void saveCurrent() {
        if (codeEdit == null || current == null) return;
        String text = codeEdit.getText().toString();
        ScriptMeta meta = ScriptMeta.parse(text);
        if (meta == null) {
            showModal("No metadata",
                    "Add a default metadata block?",
                    new ModalBtn("Cancel", this::dismissModal),
                    new ModalBtn("Add", () -> {
                        dismissModal();
                        addMetadataBlock();
                        saveCurrent();
                    }));
            return;
        }
        if (meta.positives().isEmpty()) {
            showModal("No match rule",
                    "Add @match or @include to choose where this script runs.",
                    new ModalBtn("OK", this::dismissModal));
            return;
        }
        UserScript s = current;
        if (s.id == null || s.id.isEmpty()) s.id = genId();
        s.code = text;
        long now = System.currentTimeMillis();
        if (s.created == 0) s.created = now;
        s.updated = now;
        int idx = -1;
        for (int i = 0; i < scripts.size(); i++) {
            UserScript x = scripts.get(i);
            if (x != null && s.id.equals(x.id)) {
                idx = i;
                break;
            }
        }
        if (idx >= 0) scripts.set(idx, s);
        else scripts.add(0, s);
        store.save(scripts);
        showList();
    }

    private void deleteCurrent() {
        if (current == null || isNew) return;
        final String id = current.id;
        final String name = current.displayName();
        showModal("Delete script", "Delete \"" + name + "\"?",
                new ModalBtn("Cancel", this::dismissModal),
                new ModalBtn("Delete", () -> {
                    dismissModal();
                    List<UserScript> next = new ArrayList<>();
                    for (UserScript s : scripts) {
                        if (s != null && !id.equals(s.id)) next.add(s);
                    }
                    scripts = next;
                    store.save(scripts);
                    showList();
                }));
    }

    // ---- help and modal -----------------------------------------------------------------

    private void showHelp() {
        String accent = String.format(Locale.US, "#%06X", pal.accent & 0xFFFFFF);
        String html = "<p><b><font color=\"" + accent + "\">Metadata</font></b><br><tt>// ==UserScript==<br>"
                + "// @name         My script<br>// @version      0.1<br>"
                + "// @match        *://*.example.com/*<br>// @run-at       document-end<br>"
                + "// @grant        none<br>// ==/UserScript==</tt></p>"
                + "<p><b><font color=\"" + accent + "\">Keys</font></b><br>"
                + "• <b>@match / @include</b> — pages to run on<br>"
                + "• <b>@exclude-match / @exclude</b> — pages to skip<br>"
                + "• <b>@run-at</b> — document-start, document-end or document-idle (runs after page load)<br>"
                + "• <b>@grant</b> — GM_* APIs to use</p>"
                + "<p><b><font color=\"" + accent + "\">GM_* APIs</font></b><br>"
                + "GM_getValue, GM_setValue, GM_deleteValue, GM_listValues, GM_addStyle, GM_addElement, "
                + "GM_setClipboard, GM_xmlhttpRequest, GM_download, GM_info, unsafeWindow</p>"
                + "<p><b><font color=\"" + accent + "\">Rules</font></b><br>"
                + "Use <tt>&lt;all_urls&gt;</tt> or <tt>*</tt> to match all http/https pages. "
                + "At least one @match or @include is required. Scripts never run on jump:// pages.</p>";
        Spanned sp = Html.fromHtml(html, Html.FROM_HTML_MODE_LEGACY);
        showModal("Script help", sp, new ModalBtn("Close", this::dismissModal));
    }

    private void showModal(String title, CharSequence message, ModalBtn... buttons) {
        dismissModal();
        Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.TRANSPARENT);
        root.setOnClickListener(v -> d.cancel());

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(round(pal.panel, 24));
        panel.setClickable(true);

        View topSpace = new View(this);
        topSpace.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(12)));
        panel.addView(topSpace);

        TextView tv = text(title, 16, pal.text, true);
        tv.setPadding(dp(16), dp(8), dp(16), dp(8));
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.bottomMargin = dp(6);
        panel.addView(tv, tlp);

        MaxHeightScrollView sv = new MaxHeightScrollView(this);
        sv.setMaxHeight(Math.max(dp(120), (int) (getResources().getDisplayMetrics().heightPixels * 4f / 7f)));
        sv.setVerticalScrollBarEnabled(true);
        sv.setScrollbarFadingEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        TextView body = text("", 14, pal.text, false);
        body.setText(message);
        body.setLineSpacing(dp(4), 1f);
        body.setTextIsSelectable(true);
        body.setPadding(dp(16), dp(8), dp(16), dp(8));
        sv.addView(body, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        panel.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        View bottomSpace = new View(this);
        bottomSpace.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(12)));
        panel.addView(bottomSpace);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        if (buttons != null) {
            for (ModalBtn b : buttons) {
                if (b == null) continue;
                actions.addView(dialogButton(b.label, () -> {
                    dismissModal();
                    if (b.action != null) b.action.run();
                }));
            }
        }
        panel.addView(actions, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        int sw = getResources().getDisplayMetrics().widthPixels;
        int sh = getResources().getDisplayMetrics().heightPixels;
        int dialogWidth = Math.min(sw, sh) - dp(72);
        if (sw > sh) dialogWidth = Math.min(dialogWidth, dp(300));
        dialogWidth = Math.max(dialogWidth, dp(220));
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(dialogWidth, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        root.addView(panel, plp);
        d.setContentView(root);

        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setGravity(Gravity.TOP | Gravity.START);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            w.setWindowAnimations(R.style.Anim_Scripts_Dialog);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.dimAmount = 0.2f;
            w.setAttributes(lp);
        }
        d.setCanceledOnTouchOutside(false);
        d.setCancelable(true);
        d.setOnDismissListener(dd -> {
            if (modal == d) modal = null;
        });
        modal = d;
        d.show();
    }

    private void dismissModal() {
        Dialog d = modal;
        modal = null;
        if (d != null) {
            try {
                if (d.isShowing()) d.dismiss();
            } catch (Throwable ignored) {
            }
        }
    }

    @Override
    public void onBackPressed() {
        if (modal != null) {
            dismissModal();
            return;
        }
        if (editing) {
            showList();
            return;
        }
        super.onBackPressed();
    }

    private static final class MaxHeightScrollView extends ScrollView {
        private int maxHeight = -1;

        MaxHeightScrollView(Context c) {
            super(c);
        }

        void setMaxHeight(int px) {
            maxHeight = px;
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            if (maxHeight > 0) {
                int mode = MeasureSpec.getMode(heightMeasureSpec);
                int size = MeasureSpec.getSize(heightMeasureSpec);
                if (mode == MeasureSpec.EXACTLY) {
                    heightMeasureSpec = MeasureSpec.makeMeasureSpec(Math.min(size, maxHeight), MeasureSpec.EXACTLY);
                } else {
                    int limit = mode == MeasureSpec.AT_MOST ? Math.min(size, maxHeight) : maxHeight;
                    heightMeasureSpec = MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST);
                }
            }
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        }
    }
}
