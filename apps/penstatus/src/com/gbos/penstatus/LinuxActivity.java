package com.gbos.penstatus;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONObject;

/**
 * Built-in Googlebook OS Linux Terminal — modded for Xiaomi Pad 5 (6.18.39) to connect directly
 * to ANY Droidspaces Linux container (user-selectable per tab) or the Android Host Root Shell,
 * backed by xterm.js + a real static ARM64 PTY bridge (gbos-ds-pty).
 */
public class LinuxActivity extends Activity {
    private static final int BG = 0xFF131314, CARD = 0xFF1F1F1F, SURFACE = 0xFF282A2F,
            TEXT = 0xFFE3E3E3, TEXT2 = 0xFFC4C7C5, ACCENT = 0xFFA8C7FA, ON_ACCENT = 0xFF062E6F,
            GREEN = 0xFF6DD58C, DIVIDER = 0xFF3C4043;
    private static final int MAX_TABS = 8;

    private final Handler h = new Handler(Looper.getMainLooper());
    private FrameLayout frame;
    private View statusWrap;
    private TextView statusTitle, statusDesc, statusPrimary, statusSecondary, statusTertiary;
    private LinearLayout termRoot, tabStrip, keyRow;
    private FrameLayout webHolder;
    private TextView containerPill, ctrlKey, selectKey, flash;

    private final List<Tab> tabs = new ArrayList<>();
    private Tab cur;
    private boolean ctrlOn, selectOn;
    private DroidspacesBridge.TermServer server;
    private DroidspacesBridge.Status lastStatus;
    private String selectedTarget = DroidspacesBridge.HOST_TARGET;
    private String pendingIntentContainer = null;

    static boolean startInBackground(android.content.Context ctx, boolean store) {
        return false; // Legacy upstream Debian downloader disabled; Droidspaces manages containers.
    }

    static volatile boolean importing = false;

    private static final class Tab {
        WebView web;
        LinearLayout chip;
        TextView label, close;
        String target = DroidspacesBridge.HOST_TARGET;
        String title = "";
        int number;
    }

    private final class Bridge {
        @android.webkit.JavascriptInterface public void copy(String s) { h.post(() -> copyText(s)); }
        @android.webkit.JavascriptInterface public void ctrlUsed() { h.post(() -> setCtrl(false)); }
        @android.webkit.JavascriptInterface public void shortcut(String k) {
            h.post(() -> {
                switch (k) {
                    case "new": addTab(selectedTarget); break;
                    case "close": if (cur != null) closeTab(cur); break;
                    case "next": cycleTab(1); break;
                    case "prev": cycleTab(-1); break;
                    case "paste": pasteText(); break;
                    default: break;
                }
            });
        }
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setBackgroundDrawable(new ColorDrawable(BG));
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);

        SharedPreferences sp = getSharedPreferences("ds_term", MODE_PRIVATE);
        selectedTarget = sp.getString("last_target", DroidspacesBridge.HOST_TARGET);
        String extra = getIntent().getStringExtra("container");
        if (extra != null && !extra.isEmpty()) pendingIntentContainer = extra;

        frame = new FrameLayout(this);
        frame.setBackgroundColor(BG);
        statusWrap = buildStatusPanel();
        frame.addView(statusWrap, new FrameLayout.LayoutParams(-1, -1));
        setContentView(frame);

        initAndConnect();
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        String c = i.getStringExtra("container");
        if (c != null && !c.isEmpty()) {
            selectedTarget = c;
            saveLastTarget(c);
            if (termRoot != null && server != null) {
                termRoot.setVisibility(View.VISIBLE);
                statusWrap.setVisibility(View.GONE);
                addTab(c);
                updateContainerPill();
            } else {
                pendingIntentContainer = c;
                initAndConnect();
            }
        }
    }

    @Override
    public void onBackPressed() {
        if (termRoot != null && termRoot.getVisibility() == View.VISIBLE) moveTaskToBack(true);
        else super.onBackPressed();
    }

    private void saveLastTarget(String t) {
        getSharedPreferences("ds_term", MODE_PRIVATE).edit().putString("last_target", t).apply();
    }

    private void initAndConnect() {
        showStatus("正在初始化终端…", "正在检查 BakaSU Root 权限与 Droidspaces 容器列表…",
                null, null, null, null, null, null);
        new Thread(() -> {
            DroidspacesBridge.Status st = DroidspacesBridge.queryStatus();
            lastStatus = st;
            if (!st.rootOk) {
                h.post(() -> showStatus(
                        "需要 Root 权限",
                        "内置终端需要 Root 权限才能连接 Droidspaces 中的 Linux 容器。\n请打开 BakaSU 管理器，在超级用户列表中为「设备助手」开启 Root 权限后点重试。",
                        "打开 BakaSU 授权", v -> DroidspacesBridge.launchApp(this, DroidspacesBridge.PKG_BAKASU),
                        "重试", v -> initAndConnect(),
                        null, null));
                return;
            }
            String pty = DroidspacesBridge.ensurePtyBinary(this);
            if (pty == null) {
                h.post(() -> showStatus(
                        "PTY 桥接器初始化失败",
                        "无法释放终端 PTY 组件，请确认 BakaSU Root 权限正常后重试。",
                        "重试", v -> initAndConnect(),
                        null, null, null, null));
                return;
            }
            try {
                server = DroidspacesBridge.TermServer.get(this);
            } catch (Exception e) {
                h.post(() -> showStatus(
                        "本地终端服务启动失败",
                        String.valueOf(e.getMessage()),
                        "重试", v -> initAndConnect(),
                        null, null, null, null));
                return;
            }

            h.post(() -> {
                if (isFinishing()) return;
                if (pendingIntentContainer != null) {
                    selectedTarget = pendingIntentContainer;
                    pendingIntentContainer = null;
                    saveLastTarget(selectedTarget);
                    openTerminalWith(selectedTarget);
                    return;
                }
                // Check if saved target still exists in containers (or is __host__)
                boolean targetValid = DroidspacesBridge.HOST_TARGET.equals(selectedTarget);
                if (!targetValid) {
                    for (DroidspacesBridge.Container c : st.containers) {
                        if (c.name.equals(selectedTarget)) { targetValid = true; break; }
                    }
                }
                if (!targetValid && !st.containers.isEmpty()) {
                    // Pick first running container, or first container
                    selectedTarget = st.containers.get(0).name;
                    saveLastTarget(selectedTarget);
                    openTerminalWith(selectedTarget);
                } else if (!st.containers.isEmpty()) {
                    openTerminalWith(selectedTarget);
                } else {
                    // No Droidspaces containers yet: offer clear choices
                    showStatus(
                            "连接 Droidspaces Linux 容器",
                            st.backendInstalled
                                    ? "Droidspaces 后端已就绪，但当前尚未创建任何 Linux 容器。\n您可以去 Droidspaces 创建容器，或先直接进入本机 Root Shell。"
                                    : "尚未检测到 Droidspaces 后端。\n请先打开 Droidspaces 初始化后端并创建容器，或直接进入本机 Root Shell。",
                            "打开 Droidspaces", v -> DroidspacesBridge.launchApp(this, DroidspacesBridge.PKG_DROIDSPACES),
                            "进入本机 Root Shell", v -> {
                                selectedTarget = DroidspacesBridge.HOST_TARGET;
                                saveLastTarget(selectedTarget);
                                openTerminalWith(selectedTarget);
                            },
                            "刷新容器列表", v -> initAndConnect());
                }
            });
        }).start();
    }

    private void openTerminalWith(String target) {
        if (termRoot == null) buildTerminal();
        statusWrap.setVisibility(View.GONE);
        termRoot.setVisibility(View.VISIBLE);
        updateContainerPill();
        if (tabs.isEmpty()) addTab(target);
        if (cur != null && !selectOn) cur.web.requestFocus();
    }

    private void showStatus(String t, String d,
                            String pLabel, View.OnClickListener pAct,
                            String sLabel, View.OnClickListener sAct,
                            String tLabel, View.OnClickListener tAct) {
        if (termRoot != null) termRoot.setVisibility(View.GONE);
        statusWrap.setVisibility(View.VISIBLE);
        statusTitle.setText(t);
        statusDesc.setText(d);
        setBtn(statusPrimary, pLabel, pAct);
        setBtn(statusSecondary, sLabel, sAct);
        setBtn(statusTertiary, tLabel, tAct);
    }

    private void setBtn(TextView b, String label, View.OnClickListener act) {
        if (label == null) {
            b.setVisibility(View.GONE);
        } else {
            b.setText(label);
            b.setOnClickListener(act);
            b.setVisibility(View.VISIBLE);
        }
    }

    // ---------------------------------------------------------------- terminal UI
    private void buildTerminal() {
        termRoot = new LinearLayout(this);
        termRoot.setOrientation(LinearLayout.VERTICAL);
        termRoot.setBackgroundColor(BG);

        // Top bar: [Container selector pill] [Tabs...] [+]
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(8), dp(6), dp(8), dp(6));

        containerPill = text("", 13, ACCENT, "google-sans", Typeface.BOLD);
        containerPill.setGravity(Gravity.CENTER_VERTICAL);
        containerPill.setSingleLine(true);
        containerPill.setPadding(dp(14), 0, dp(14), 0);
        containerPill.setBackground(ripple(SURFACE, 100));
        containerPill.setOnClickListener(v -> showContainerPicker());
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-2, dp(36));
        cp.rightMargin = dp(8);
        top.addView(containerPill, cp);

        android.widget.HorizontalScrollView sc = new android.widget.HorizontalScrollView(this);
        sc.setHorizontalScrollBarEnabled(false);
        tabStrip = new LinearLayout(this);
        tabStrip.setOrientation(LinearLayout.HORIZONTAL);
        tabStrip.setGravity(Gravity.CENTER_VERTICAL);
        sc.addView(tabStrip);
        top.addView(sc, new LinearLayout.LayoutParams(0, -2, 1));

        TextView add = iconKey("+", 22);
        add.setContentDescription(getString(R.string.linux_term_new_tab));
        add.setOnClickListener(v -> addTab(selectedTarget));
        add.setOnLongClickListener(v -> { showContainerPicker(); return true; });
        top.addView(add, new LinearLayout.LayoutParams(dp(40), dp(36)));
        termRoot.addView(top, new LinearLayout.LayoutParams(-1, -2));

        webHolder = new FrameLayout(this);
        webHolder.setBackgroundColor(BG);
        termRoot.addView(webHolder, new LinearLayout.LayoutParams(-1, 0, 1));

        // Shortcut bar
        android.widget.HorizontalScrollView ks = new android.widget.HorizontalScrollView(this);
        ks.setHorizontalScrollBarEnabled(false);
        ks.setFocusable(false);
        keyRow = new LinearLayout(this);
        keyRow.setOrientation(LinearLayout.HORIZONTAL);
        keyRow.setGravity(Gravity.CENTER_VERTICAL);
        keyRow.setPadding(dp(8), dp(6), dp(8), dp(6));
        ks.addView(keyRow);
        key("Esc", "\u001b");
        key("Tab", "\t");
        ctrlKey = key("Ctrl", null);
        ctrlKey.setOnClickListener(v -> setCtrl(!ctrlOn));
        gap();
        key("^C", "\u0003");
        key("^D", "\u0004");
        key("^L", "\u000c");
        key("^Z", "\u001a");
        gap();
        key("←", "\u001b[D");
        key("↑", "\u001b[A");
        key("↓", "\u001b[B");
        key("→", "\u001b[C");
        key("Home", "\u001b[H");
        key("End", "\u001b[F");
        gap();
        selectKey = key(getString(R.string.linux_term_select), null);
        selectKey.setOnClickListener(v -> setSelect(!selectOn));
        key(getString(R.string.linux_term_copy), null).setOnClickListener(v -> js("gbos.copy()"));
        key(getString(R.string.linux_term_paste), null).setOnClickListener(v -> pasteText());
        termRoot.addView(ks, new LinearLayout.LayoutParams(-1, -2));

        frame.addView(termRoot, new FrameLayout.LayoutParams(-1, -1));

        flash = text("", 14, ON_ACCENT, "google-sans", Typeface.BOLD);
        flash.setPadding(dp(18), dp(10), dp(18), dp(10));
        GradientDrawable fb = new GradientDrawable();
        fb.setCornerRadius(dp(100));
        fb.setColor(ACCENT);
        flash.setBackground(fb);
        flash.setAlpha(0f);
        flash.setVisibility(View.GONE);
        FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        flp.bottomMargin = dp(72);
        frame.addView(flash, flp);
    }

    private String targetDisplayName(String target) {
        return DroidspacesBridge.HOST_TARGET.equals(target) ? "本机 Root" : target;
    }

    private void updateContainerPill() {
        if (containerPill == null) return;
        String t = cur != null ? cur.target : selectedTarget;
        containerPill.setText("容器: " + targetDisplayName(t) + " ▾");
    }

    private void showContainerPicker() {
        Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(24), dp(22), dp(24), dp(18));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(24));
        bg.setColor(SURFACE);
        box.setBackground(bg);

        TextView hdr = text("选择要连接的容器", 20, TEXT, "google-sans", Typeface.BOLD);
        box.addView(hdr);
        TextView sub = text("点击任意容器即可在新标签页中直连其终端（未运行时自动启动）", 13, TEXT2, "google-sans-text", Typeface.NORMAL);
        box.addView(sub, topMargin(dp(6)));

        LinearLayout listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        TextView loading = text("正在刷新容器列表…", 14, TEXT2, "google-sans-text", Typeface.NORMAL);
        listBox.addView(loading, topMargin(dp(14)));
        box.addView(listBox, topMargin(dp(10)));

        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.END);
        TextView openDs = button("打开 Droidspaces", false, v -> {
            d.dismiss();
            DroidspacesBridge.launchApp(this, DroidspacesBridge.PKG_DROIDSPACES);
        });
        TextView close = button("关闭", false, v -> d.dismiss());
        footer.addView(openDs);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
        clp.leftMargin = dp(8);
        footer.addView(close, clp);
        box.addView(footer, topMargin(dp(16)));

        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        d.setContentView(sv);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout(Math.min(dp(520), getResources().getDisplayMetrics().widthPixels - dp(32)), -2);
        }
        d.show();

        new Thread(() -> {
            DroidspacesBridge.Status st = DroidspacesBridge.queryStatus();
            lastStatus = st;
            h.post(() -> {
                if (!d.isShowing()) return;
                listBox.removeAllViews();
                if (st.containers.isEmpty()) {
                    listBox.addView(text("当前 Droidspaces 中尚无容器，请先点击下方「打开 Droidspaces」创建。",
                            14, TEXT2, "google-sans-text", Typeface.NORMAL), topMargin(dp(6)));
                } else {
                    for (DroidspacesBridge.Container c : st.containers) {
                        String desc = c.running
                                ? "🟢 运行中" + (c.pid > 0 ? " · PID " + c.pid : "")
                                : "⚪ 已停止（点击自动启动并进入）";
                        listBox.addView(pickerRow(c.name, desc, c.name.equals(selectedTarget), () -> {
                            d.dismiss();
                            selectedTarget = c.name;
                            saveLastTarget(c.name);
                            addTab(c.name);
                            updateContainerPill();
                        }), topMargin(dp(8)));
                    }
                }
                listBox.addView(pickerRow(
                        "Android 本机 Root Shell",
                        "直接进入平板系统 /system/bin/sh（Root 权限）",
                        DroidspacesBridge.HOST_TARGET.equals(selectedTarget),
                        () -> {
                            d.dismiss();
                            selectedTarget = DroidspacesBridge.HOST_TARGET;
                            saveLastTarget(selectedTarget);
                            addTab(selectedTarget);
                            updateContainerPill();
                        }), topMargin(dp(10)));
            });
        }).start();
    }

    private View pickerRow(String titleText, String subText, boolean selected, Runnable onClick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(18), dp(14), dp(18), dp(14));
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(dp(16));
        shape.setColor(selected ? 0xFF333945 : CARD);
        shape.setStroke(dp(1), selected ? ACCENT : DIVIDER);
        GradientDrawable mask = new GradientDrawable();
        mask.setCornerRadius(dp(16));
        mask.setColor(Color.WHITE);
        row.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33A8C7FA), shape, mask));
        row.setClickable(true);
        row.setOnClickListener(v -> onClick.run());
        row.addView(text(titleText + (selected ? "  ✓" : ""), 16, selected ? ACCENT : TEXT, "google-sans", Typeface.BOLD));
        row.addView(text(subText, 13, TEXT2, "google-sans-text", Typeface.NORMAL), topMargin(dp(3)));
        return row;
    }

    @android.annotation.SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    private void addTab(String target) {
        if (server == null) return;
        if (tabs.size() >= MAX_TABS) { notice(getString(R.string.linux_term_max_tabs)); return; }
        Tab t = new Tab();
        t.target = target;
        int n = 1;
        for (boolean used = true; used; ) {
            used = false;
            for (Tab o : tabs) if (o.number == n) { used = true; n++; break; }
        }
        t.number = n;
        WebView w = new WebView(this);
        t.web = w;
        w.setBackgroundColor(BG);
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        w.addJavascriptInterface(new Bridge(), "GbosTerm");
        String basePrefix = "http://127.0.0.1:" + server.port() + "/";
        w.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, android.webkit.WebResourceRequest r) {
                return !r.getUrl().toString().startsWith(basePrefix);
            }
            @Override public void onPageFinished(WebView v, String url) {
                if (!url.startsWith(basePrefix)) return;
                if (t == cur) {
                    v.evaluateJavascript("window.gbos&&(gbos.ctrl(" + ctrlOn + "),gbos.select(" + selectOn + "))", null);
                }
            }
        });
        w.setWebChromeClient(new android.webkit.WebChromeClient() {
            @Override public void onReceivedTitle(WebView v, String title) {
                String x = title == null ? "" : title.trim();
                if (x.startsWith("http") || x.equals("Terminal") || x.equals(t.target)) x = "";
                t.title = x;
                refreshChip(t);
            }
        });

        t.chip = new LinearLayout(this);
        t.chip.setOrientation(LinearLayout.HORIZONTAL);
        t.chip.setGravity(Gravity.CENTER_VERTICAL);
        t.chip.setPadding(dp(14), 0, dp(6), 0);
        t.label = text("", 13, TEXT2, "google-sans", Typeface.NORMAL);
        t.label.setSingleLine(true);
        t.label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.label.setMaxWidth(dp(220));
        t.chip.addView(t.label);
        t.close = text("✕", 13, TEXT2, "google-sans", Typeface.NORMAL);
        t.close.setGravity(Gravity.CENTER);
        t.close.setContentDescription(getString(R.string.linux_term_close_tab));
        t.close.setOnClickListener(v -> closeTab(t));
        t.close.setBackground(ripple(Color.TRANSPARENT, 100));
        t.chip.addView(t.close, new LinearLayout.LayoutParams(dp(28), dp(28)));
        t.chip.setOnClickListener(v -> selectTab(t));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(36));
        lp.rightMargin = dp(6);
        tabStrip.addView(t.chip, lp);
        tabs.add(t);
        webHolder.addView(w, new FrameLayout.LayoutParams(-1, -1));
        w.loadUrl(server.urlFor(target));
        selectTab(t);
    }

    private void selectTab(Tab t) {
        if (cur != null && cur != t) cur.web.evaluateJavascript("window.gbos&&(gbos.ctrl(false),gbos.select(false))", null);
        cur = t;
        ctrlOn = false;
        selectOn = false;
        for (Tab o : tabs) {
            o.web.setVisibility(o == t ? View.VISIBLE : View.INVISIBLE);
            refreshChip(o);
        }
        styleToggle(ctrlKey, false);
        styleToggle(selectKey, false);
        updateContainerPill();
        t.web.requestFocus();
        js("gbos.focus()");
        final View chip = t.chip;
        chip.post(() -> chip.requestRectangleOnScreen(new android.graphics.Rect(0, 0, chip.getWidth(), chip.getHeight())));
    }

    private void closeTab(Tab t) {
        if (tabs.size() <= 1) return;
        int i = tabs.indexOf(t);
        tabs.remove(t);
        tabStrip.removeView(t.chip);
        webHolder.removeView(t.web);
        t.web.destroy();
        if (cur == t) selectTab(tabs.get(Math.min(i, tabs.size() - 1)));
        else for (Tab o : tabs) refreshChip(o);
    }

    private void cycleTab(int dir) {
        if (tabs.size() < 2 || cur == null) return;
        int i = (tabs.indexOf(cur) + dir + tabs.size()) % tabs.size();
        selectTab(tabs.get(i));
    }

    private void refreshChip(Tab t) {
        boolean on = t == cur;
        String base = targetDisplayName(t.target);
        t.label.setText(t.title.isEmpty() ? t.number + " · " + base : t.number + " · " + base + " · " + t.title);
        t.label.setTextColor(on ? ON_ACCENT : TEXT2);
        t.label.setTypeface(Typeface.create("google-sans", on ? Typeface.BOLD : Typeface.NORMAL));
        t.close.setTextColor(on ? ON_ACCENT : TEXT2);
        t.close.setVisibility(tabs.size() > 1 ? View.VISIBLE : View.GONE);
        t.chip.setPadding(dp(14), 0, tabs.size() > 1 ? dp(6) : dp(14), 0);
        t.chip.setBackground(ripple(on ? ACCENT : CARD, 100));
    }

    private void setCtrl(boolean on) {
        ctrlOn = on;
        styleToggle(ctrlKey, on);
        js("gbos.ctrl(" + on + ")");
    }

    private void setSelect(boolean on) {
        selectOn = on;
        styleToggle(selectKey, on);
        js("gbos.select(" + on + ")");
        if (on) notice(getString(R.string.linux_term_select_hint));
    }

    private void js(String code) {
        if (cur != null) cur.web.evaluateJavascript("window.gbos&&" + code, null);
    }

    private void sendKeys(String seq) {
        js("gbos.send(" + JSONObject.quote(seq) + ")");
        if (ctrlOn) setCtrl(false);
    }

    private void copyText(String s) {
        if (s == null || s.isEmpty()) { notice(getString(R.string.linux_term_nothing_selected)); return; }
        android.content.ClipboardManager cm = getSystemService(android.content.ClipboardManager.class);
        cm.setPrimaryClip(android.content.ClipData.newPlainText("Terminal", s));
        if (selectOn) setSelect(false);
        notice(getString(R.string.linux_term_copied));
    }

    private void pasteText() {
        android.content.ClipboardManager cm = getSystemService(android.content.ClipboardManager.class);
        android.content.ClipData c = cm.getPrimaryClip();
        if (c == null || c.getItemCount() == 0) return;
        CharSequence t = c.getItemAt(0).coerceToText(this);
        if (t == null || t.length() == 0) return;
        js("gbos.paste(" + JSONObject.quote(t.toString()) + ")");
    }

    private void notice(String s) {
        flash.animate().cancel();
        flash.setText(s);
        flash.setVisibility(View.VISIBLE);
        flash.animate().alpha(1f).setDuration(150).withEndAction(() ->
                flash.animate().alpha(0f).setStartDelay(1400).setDuration(300)
                        .withEndAction(() -> flash.setVisibility(View.GONE))).start();
    }

    private TextView key(String label, String seq) {
        TextView k = text(label, 14, TEXT, "google-sans", Typeface.NORMAL);
        k.setGravity(Gravity.CENTER);
        k.setMinWidth(dp(48));
        k.setPadding(dp(12), 0, dp(12), 0);
        k.setFocusable(false);
        k.setBackground(ripple(CARD, 10));
        if (seq != null) k.setOnClickListener(v -> sendKeys(seq));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(40));
        lp.rightMargin = dp(6);
        keyRow.addView(k, lp);
        return k;
    }

    private void gap() {
        keyRow.addView(new View(this), new LinearLayout.LayoutParams(dp(10), 1));
    }

    private TextView iconKey(String label, int sp) {
        TextView k = text(label, sp, TEXT, "google-sans", Typeface.NORMAL);
        k.setGravity(Gravity.CENTER);
        k.setFocusable(false);
        k.setBackground(ripple(CARD, 100));
        return k;
    }

    private void styleToggle(TextView k, boolean on) {
        if (k == null) return;
        k.setTextColor(on ? ON_ACCENT : TEXT);
        k.setTypeface(Typeface.create("google-sans", on ? Typeface.BOLD : Typeface.NORMAL));
        k.setBackground(ripple(on ? ACCENT : CARD, 10));
    }

    private android.graphics.drawable.Drawable ripple(int color, int radiusDp) {
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(dp(radiusDp));
        shape.setColor(color);
        GradientDrawable mask = new GradientDrawable();
        mask.setCornerRadius(dp(radiusDp));
        mask.setColor(Color.WHITE);
        return new RippleDrawable(ColorStateList.valueOf(0x33A8C7FA), shape, mask);
    }

    @Override
    protected void onDestroy() {
        for (Tab t : tabs) t.web.destroy();
        tabs.clear();
        super.onDestroy();
    }

    private View buildStatusPanel() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(dp(40), dp(36), dp(40), dp(36));
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(28));
        g.setColor(CARD);
        col.setBackground(g);

        android.widget.ImageView icon = new android.widget.ImageView(this);
        icon.setImageResource(R.drawable.ic_terminal);
        col.addView(icon, new LinearLayout.LayoutParams(dp(72), dp(72)));

        statusTitle = text("", 26, TEXT, "google-sans", Typeface.NORMAL);
        statusTitle.setGravity(Gravity.CENTER);
        col.addView(statusTitle, topMarginWrap(dp(18)));

        statusDesc = text("", 15, TEXT2, "google-sans-text", Typeface.NORMAL);
        statusDesc.setGravity(Gravity.CENTER);
        statusDesc.setLineSpacing(0, 1.3f);
        col.addView(statusDesc, topMarginWrap(dp(10)));

        statusPrimary = button("", true, null);
        col.addView(statusPrimary, topMarginWrap(dp(24)));

        statusSecondary = button("", false, null);
        col.addView(statusSecondary, topMarginWrap(dp(12)));

        statusTertiary = button("", false, null);
        col.addView(statusTertiary, topMarginWrap(dp(10)));

        FrameLayout wrap = new FrameLayout(this);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                Math.min(dp(560), getResources().getDisplayMetrics().widthPixels - dp(32)),
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        wrap.addView(col, lp);
        return wrap;
    }

    private TextView button(String label, boolean filled, View.OnClickListener l) {
        TextView t = text(label, 15, filled ? ON_ACCENT : ACCENT, "google-sans", Typeface.BOLD);
        t.setPadding(dp(28), dp(12), dp(28), dp(12));
        t.setGravity(Gravity.CENTER);
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(dp(100));
        shape.setColor(filled ? ACCENT : Color.TRANSPARENT);
        if (!filled) shape.setStroke(dp(1), 0xFF8E918F);
        GradientDrawable mask = new GradientDrawable();
        mask.setCornerRadius(dp(100));
        mask.setColor(Color.WHITE);
        t.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33A8C7FA), shape, mask));
        t.setClickable(true);
        t.setOnClickListener(l);
        return t;
    }

    private TextView text(String s, int sp, int color, String family, int style) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(Typeface.create(family, style));
        return t;
    }

    private LinearLayout.LayoutParams topMargin(int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = top;
        return p;
    }

    private LinearLayout.LayoutParams topMarginWrap(int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
        p.topMargin = top;
        return p;
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
