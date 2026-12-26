package com.gbos.penstatus;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.BatteryManager;
import android.os.Bundle;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.io.FileOutputStream;

/**
 * "Settings for tablet" (tile on the Settings home page), Googlebook OS expressive style: side navigation, a hero card
 * with the tablet and pen batteries, one section at a time. Display size and refresh rate, battery (power mode, light
 * standby), pen buttons (PenButtons), cover and sensors, microphone check, Linux, system.
 * Applying is done by the vendor service gbos-ota from request files in files/ota (density, refresh, power_mode,
 * light_standby, lid, autorotate, autobrightness, linux_cmd, reboot_now); lid_behavior is Settings.Global.
 */
public class TabletSettingsActivity extends Activity {
    private static final int MIN_DPI = 180, MAX_DPI = 340, STEP = 10;
    private static final String[] SECTIONS = {"display", "battery", "pen", "cover", "mic", "linux", "system"};
    private Ui u;
    private int physical, current, chosen;
    private String section = "display";
    private LinearLayout nav, content;
    private ScrollView contentScroll;
    private PenArt penArt;
    private TextView penLive;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        u = new Ui(this);
        Ui.window(this);
        DisplayMetrics dm = getResources().getDisplayMetrics();
        current = dm.densityDpi;
        physical = readPhysicalDensity(current);
        chosen = current;
        String want = getIntent().getStringExtra("section");
        if (b != null) want = b.getString("section", want);
        if (want != null) section = want;
        setContentView(build());
    }

    @Override protected void onSaveInstanceState(Bundle b) { super.onSaveInstanceState(b); b.putString("section", section); }

    @Override protected void onResume() { super.onResume(); LinuxKeyboard.enable(this); listenPen(); }

    @Override protected void onPause() { super.onPause(); PenButtons.listener = null; }

    /** In desktop mode a window stays resumed when another one has the focus: test mode only while focused. */
    @Override public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (focus) listenPen(); else PenButtons.listener = null;
    }

    private void listenPen() {
        PenButtons.listener = !section.equals("pen") || !hasWindowFocus() ? null : (button, gesture, action) -> runOnUiThread(() -> {
            if (penArt != null) penArt.flash(button);
            if (penLive != null) {
                penLive.setText(buttonName(button) + " · " + gestureName(gesture) + "  →  " + actionName(action));
                penLive.setTextColor(Ui.BLUE);
                u.springIn(penLive, 0);
            }
        });
    }

    // ---------------------------------------------------------------- frame
    private View build() {
        boolean wide = getResources().getConfiguration().screenWidthDp >= 840;
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);

        nav = new LinearLayout(this);
        nav.setOrientation(wide ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        if (wide) {
            nav.setPadding(u.dp(24), u.dp(36), u.dp(12), u.dp(24));
            TextView title = u.text(u.t("Settings for tablet", "Settings for tablet"), 30, Ui.TEXT, 620);
            title.setPadding(u.dp(16), 0, 0, u.dp(22));
            nav.addView(title);
        } else nav.setPadding(u.dp(16), u.dp(16), u.dp(16), u.dp(4));
        for (String s : SECTIONS) nav.addView(navItem(s, wide));
        if (wide) {
            ScrollView ns = u.scroll(nav);
            root.addView(ns, new LinearLayout.LayoutParams(u.dp(290), -1));
        } else {
            HorizontalScrollView hs = new HorizontalScrollView(this);
            hs.setHorizontalScrollBarEnabled(false);
            hs.addView(nav);
            root.addView(hs, new LinearLayout.LayoutParams(-1, -2));
        }

        content = u.column();
        content.setPadding(u.dp(wide ? 20 : 24), u.dp(wide ? 36 : 12), u.dp(48), u.dp(48));
        contentScroll = u.scroll(content);
        root.addView(contentScroll, new LinearLayout.LayoutParams(wide ? 0 : -1, wide ? -1 : 0, 1));
        showSection(section, false);
        return root;
    }

    private View navItem(String s, boolean wide) {
        boolean on = s.equals(section);
        LinearLayout r = u.rowLayout();
        r.setPadding(u.dp(14), 0, u.dp(wide ? 18 : 20), 0);
        ImageView ic = u.badge(sectionIcon(s), on ? Ui.BLUE : Ui.S2, on ? Ui.ON_BLUE : Ui.TEXT2, 36);
        r.addView(ic, new LinearLayout.LayoutParams(u.dp(36), u.dp(36)));
        TextView t = u.text(sectionName(s), 18, on ? Ui.ON_BLUE_C : Ui.TEXT2, on ? 640 : 500);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-2, -2);
        tp.leftMargin = u.dp(14);
        r.addView(t, tp);
        r.setBackground(u.ripple(u.round(on ? Ui.BLUE_C : 0x00000000, 30), 0x22A8C7FA));
        r.setClickable(true);
        r.setOnClickListener(v -> { if (!s.equals(section)) { section = s; refreshNav(); showSection(s, true); } });
        r.setTag(s);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(wide ? -1 : -2, u.dp(60));
        p.topMargin = wide ? u.dp(4) : 0;
        p.rightMargin = wide ? 0 : u.dp(6);
        r.setLayoutParams(p);
        return r;
    }

    private void refreshNav() {
        boolean wide = nav.getOrientation() == LinearLayout.VERTICAL;
        for (int i = 0; i < nav.getChildCount(); i++) {
            Object tag = nav.getChildAt(i).getTag();
            if (tag instanceof String) {
                nav.removeViewAt(i);
                nav.addView(navItem((String) tag, wide), i);
            }
        }
    }

    private void showSection(String s, boolean animate) {
        content.removeAllViews();
        penArt = null; penLive = null;
        content.addView(hero());
        switch (s) {
            case "battery": battery(); break;
            case "pen": pen(); break;
            case "cover": cover(); break;
            case "mic": mic(); break;
            case "linux": linux(); break;
            case "system": system(); break;
            default: display(); break;
        }
        listenPen();
        contentScroll.scrollTo(0, 0);
        if (animate) u.stagger(content, 0, 55);
    }

    // ---------------------------------------------------------------- hero
    private View hero() {
        LinearLayout h = u.rowLayout();
        h.setPadding(u.dp(30), u.dp(26), u.dp(26), u.dp(26));
        h.setBackground(u.round(Ui.BLUE_C, 40));
        FrameLayout tablet = new FrameLayout(this);
        View screen = new View(this);
        android.graphics.drawable.GradientDrawable sg = u.round(Ui.BG, 16);
        sg.setStroke(u.dp(4), Ui.BLUE);
        screen.setBackground(sg);
        tablet.addView(screen, new FrameLayout.LayoutParams(u.dp(132), u.dp(88), Gravity.CENTER));
        Ui.ShapeView sh = new Ui.ShapeView(this, Ui.COOKIE, Ui.BLUE, 24);
        tablet.addView(sh, new FrameLayout.LayoutParams(u.dp(44), u.dp(44), Gravity.CENTER));
        h.addView(tablet, new LinearLayout.LayoutParams(u.dp(140), u.dp(96)));
        LinearLayout tx = u.column();
        tx.addView(u.text("Xiaomi Pad 5", 30, Ui.ON_BLUE_C, 620));
        tx.addView(u.text("Googlebook OS " + UpdateChecker.installedVersion(), 17, Ui.ON_BLUE_C, 430), u.top(4));
        LinearLayout.LayoutParams txp = new LinearLayout.LayoutParams(0, -2, 1);
        txp.leftMargin = u.dp(24);
        h.addView(tx, txp);
        int batt = getSystemService(BatteryManager.class).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
        h.addView(stat(batt + "%", u.t("Battery", "Batteria")));
        String[] pen = sysprop("debug.gbos.pen").split(" ");
        if (pen.length >= 3 && !pen[2].equals("0")) {
            LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-2, -2);
            sp.leftMargin = u.dp(10);
            h.addView(stat(pen[2] + "%", u.t("Pen", "Penna")), sp);
        }
        h.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        return h;
    }

    private View stat(String value, String label) {
        LinearLayout s = u.column();
        s.setPadding(u.dp(18), u.dp(12), u.dp(22), u.dp(14));
        s.setBackground(u.round(Ui.BLUE_D, 24));
        s.setMinimumWidth(u.dp(104));
        s.addView(u.text(value, 26, Ui.ON_BLUE_C, 640));
        s.addView(u.text(label, 14, Ui.ON_BLUE_C, 450));
        return s;
    }

    private void heading(String title) {
        TextView t = u.text(title, 24, Ui.TEXT, 620);
        t.setPadding(u.dp(8), 0, 0, 0);
        content.addView(t, u.top(30));
    }

    private LinearLayout addGroup() {
        LinearLayout g = u.group();
        content.addView(g, u.top(14));
        return g;
    }

    // ---------------------------------------------------------------- display
    private void display() {
        heading(u.t("Display", "Schermo"));
        LinearLayout g = addGroup();
        LinearLayout size = u.column();
        size.setPadding(u.dp(28), u.dp(22), u.dp(28), u.dp(20));
        LinearLayout top = u.rowLayout();
        top.addView(u.text(u.t("Text and app size", "Dimensioni di testo e app"), 20, Ui.TEXT, 550),
                new LinearLayout.LayoutParams(0, -2, 1));
        TextView val = u.text("", 17, Ui.BLUE, 640);
        top.addView(val);
        size.addView(top);
        LinearLayout sl = u.rowLayout();
        sl.addView(u.text("A", 15, Ui.TEXT3, 500));
        Ui.XSlider slider = new Ui.XSlider(this, MIN_DPI, MAX_DPI, STEP, Math.max(MIN_DPI, Math.min(MAX_DPI, current)),
                (v, done) -> { chosen = v; val.setText(dpiLabel()); });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, -2, 1);
        slp.leftMargin = u.dp(14); slp.rightMargin = u.dp(14);
        sl.addView(slider, slp);
        sl.addView(u.text("A", 26, Ui.TEXT3, 500));
        size.addView(sl, u.top(10));
        LinearLayout btns = u.rowLayout();
        btns.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        btns.addView(u.button(u.t("Reset", "Ripristina"), Ui.TEXTB, 48, () -> {
            chosen = physical; slider.setValue(physical); val.setText(dpiLabel()); apply("reset");
        }));
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(-2, -2);
        ap.leftMargin = u.dp(8);
        btns.addView(u.button(u.t("Apply", "Applica"), Ui.FILLED, 48, () -> apply(String.valueOf(chosen))), ap);
        size.addView(btns, u.top(8));
        val.setText(dpiLabel());
        g.addView(size, new LinearLayout.LayoutParams(-1, -2));

        String rate = readOta("refresh", "120");
        LinearLayout seg = u.segmented(new String[] {"60 Hz", "120 Hz"}, rate.equals("60") ? 0 : 1, i -> {
            if (request("refresh", i == 0 ? "60" : "120")) showSection(section, false);
        });
        g.addView(u.row(u.t("Refresh rate", "Frequenza di aggiornamento"),
                u.t("120 Hz is smoother, 60 Hz saves battery.", "120 Hz è più fluido, 60 Hz consuma meno."), seg));
        u.regroup(g);
    }

    private String dpiLabel() {
        String tag = chosen == physical ? u.t(" · default", " · predefinita") : chosen == current ? u.t(" · current", " · attuale") : "";
        return chosen + " dpi" + tag;
    }

    // ---------------------------------------------------------------- battery
    private void battery() {
        heading(u.t("Power mode", "Modalità di consumo"));
        String cur = powerMode();
        String[][] modes = {
            {"performance", u.t("Performance", "Prestazioni"), u.t("Always at full speed. Best with the charger plugged in.",
                    "Sempre al massimo. Ideale con il caricatore collegato.")},
            {"normal", u.t("Balanced", "Bilanciata"), u.t("Fast when needed, light when idle. Recommended.",
                    "Veloce quando serve, leggera a riposo. Consigliata.")},
            {"saver", u.t("Battery saver", "Risparmio"), u.t("A calmer processor to last all day.",
                    "Processore più calmo per durare tutta la giornata.")}};
        float[][] shapes = {Ui.BURST, Ui.CLOVER, Ui.CIRCLE};
        int[] colors = {Ui.YELLOW, Ui.BLUE, Ui.GREEN};
        LinearLayout row = new LinearLayout(this);
        for (int i = 0; i < modes.length; i++) {
            String[] m = modes[i];
            boolean on = m[0].equals(cur);
            LinearLayout card = u.column();
            card.setPadding(u.dp(26), u.dp(26), u.dp(26), u.dp(26));
            card.setBackground(u.ripple(u.round(on ? Ui.BLUE_C : Ui.S1, on ? 48 : 28), 0x22A8C7FA));
            FrameLayout top = new FrameLayout(this);
            top.addView(new Ui.ShapeView(this, shapes[i], on ? Ui.BLUE : colors[i], on ? 20 : 6),
                    new FrameLayout.LayoutParams(u.dp(68), u.dp(68)));
            if (on) top.addView(u.badge(R.drawable.ic_x_check, Ui.ON_BLUE, Ui.BLUE, 40),
                    new FrameLayout.LayoutParams(u.dp(40), u.dp(40), Gravity.END | Gravity.TOP));
            card.addView(top, new LinearLayout.LayoutParams(-1, u.dp(72)));
            card.addView(u.text(m[1], 26, on ? Ui.ON_BLUE_C : Ui.TEXT, 620), u.top(34));
            card.addView(u.text(m[2], 16, on ? Ui.ON_BLUE_C : Ui.TEXT3, 430), u.top(6));
            card.setClickable(true);
            card.setOnClickListener(v -> { if (request("power_mode", m[0])) showSection(section, false); });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -1, 1);
            if (i > 0) p.leftMargin = u.dp(14);
            row.addView(card, p);
        }
        content.addView(row, u.top(14));

        heading(u.t("Standby", "Standby"));
        LinearLayout g = addGroup();
        g.addView(u.switchRow(u.t("Light standby", "Standby leggero"),
                u.t("Turn on only if the tablet restarts by itself with the screen off: it skips deep sleep, but uses more battery.",
                        "Attivalo solo se il tablet si riavvia da solo a schermo spento: evita la sospensione profonda, ma consuma di più."),
                readOta("light_standby", "0").equals("1"), on -> request("light_standby", on ? "1" : "0")));
        u.regroup(g);
    }

    // ---------------------------------------------------------------- pen
    private String penButton = PenButtons.PRIMARY, penGesture = PenButtons.PRESS;

    private void pen() {
        // side by side when the window is wide enough, else the pen card on top
        int avail = getResources().getConfiguration().screenWidthDp - (nav.getOrientation() == LinearLayout.VERTICAL ? 290 : 0) - 70;
        boolean side = avail >= 1050;
        LinearLayout split = new LinearLayout(this);
        split.setOrientation(side ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        LinearLayout left = side ? u.column() : u.rowLayout();
        left.setPadding(u.dp(26), u.dp(26), u.dp(26), u.dp(22));
        left.setBackground(u.round(Ui.S1, 40));
        LinearLayout texts = u.column();
        texts.addView(u.text(u.t("Pen buttons", "Pulsanti della penna"), 30, Ui.TEXT, 620));
        texts.addView(u.text(u.t("A shortcut for a press and one for a long press of each button.",
                "Una scorciatoia per la pressione e una per la pressione lunga di ogni pulsante."), 16, Ui.TEXT3, 430), u.top(6));
        LinearLayout buttons = u.segmented(new String[] {u.t("Lower", "Inferiore"), u.t("Upper", "Superiore")},
                penButton.equals(PenButtons.PRIMARY) ? 0 : 1, i -> {
                    penButton = i == 0 ? PenButtons.PRIMARY : PenButtons.SECONDARY; showSection(section, false);
                }, true);
        penArt = new PenArt(this);
        penArt.select(penButton);
        if (side) {
            left.addView(texts);
            left.addView(penArt, new LinearLayout.LayoutParams(-1, u.dp(330)));
            left.addView(buttons, u.top(8));
            split.addView(left, new LinearLayout.LayoutParams(u.dp(400), -2));
        } else {
            left.addView(penArt, new LinearLayout.LayoutParams(u.dp(200), u.dp(240)));
            texts.addView(buttons, u.top(22));
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, -2, 1);
            tp.leftMargin = u.dp(16);
            left.addView(texts, tp);
            split.addView(left, new LinearLayout.LayoutParams(-1, -2));
        }

        // right: gesture, actions, test area
        LinearLayout right = u.column();
        LinearLayout top = u.rowLayout();
        LinearLayout tabs = u.segmented(new String[] {u.t("Press", "Pressione"), u.t("Long press", "Pressione lunga")},
                penGesture.equals(PenButtons.PRESS) ? 0 : 1, i -> {
                    penGesture = i == 0 ? PenButtons.PRESS : PenButtons.HOLD; showSection(section, false);
                });
        top.addView(tabs);
        top.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        top.addView(u.text(u.t("Shortcuts", "Scorciatoie"), 16, Ui.TEXT2, 500));
        LinearLayout.LayoutParams swp = new LinearLayout.LayoutParams(-2, -2);
        swp.leftMargin = u.dp(12);
        top.addView(u.xswitch(PenButtons.enabled(this), on -> {
            PenButtons.prefs(this).edit().putBoolean("enabled", on).apply(); return true;
        }), swp);
        right.addView(top);
        right.addView(u.text(buttonName(penButton) + " · " + gestureName(penGesture), 26, Ui.TEXT, 620), u.top(24));

        String chosenAction = PenButtons.action(this, penButton, penGesture);
        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(3);
        int idx = 0;
        for (String a : PenButtons.ACTIONS) {
            boolean on = a.equals(chosenAction);
            int[] tone = actionTone(a);
            LinearLayout tile = u.column();
            tile.setPadding(u.dp(18), u.dp(18), u.dp(18), u.dp(16));
            tile.setBackground(u.ripple(u.round(on ? tone[1] : Ui.S1, on ? 40 : 24), 0x22FFFFFF));
            tile.addView(u.badge(actionIcon(a), tone[0], tone[1], 48), new LinearLayout.LayoutParams(u.dp(48), u.dp(48)));
            tile.addView(u.text(actionName(a), 18, on ? tone[0] : Ui.TEXT, 620), u.top(16));
            tile.addView(u.text(actionDesc(a), 14, on ? tone[0] : Ui.TEXT3, 430), u.top(2));
            tile.setClickable(true);
            tile.setOnClickListener(v -> { PenButtons.setAction(this, penButton, penGesture, a); showSection(section, false); });
            GridLayout.LayoutParams gp = new GridLayout.LayoutParams(GridLayout.spec(idx / 3), GridLayout.spec(idx % 3, 1f));
            gp.width = 0;
            gp.height = u.dp(164);
            gp.setMargins(idx % 3 == 0 ? 0 : u.dp(5), idx < 3 ? 0 : u.dp(5), idx % 3 == 2 ? 0 : u.dp(5), u.dp(5));
            grid.addView(tile, gp);
            idx++;
        }
        right.addView(grid, u.top(16));

        LinearLayout testArea = u.column();
        testArea.setGravity(Gravity.CENTER);
        testArea.setPadding(u.dp(20), u.dp(22), u.dp(20), u.dp(22));
        android.graphics.drawable.GradientDrawable dash = u.round(0x00000000, 28);
        dash.setStroke(u.dp(2), Ui.OUTLINE, u.dp(10), u.dp(8));
        testArea.setBackground(dash);
        penLive = u.text(u.t("Hold the pen here and press a button to try it", "Avvicina la penna qui e premi un pulsante per provarlo"),
                17, Ui.TEXT3, 480);
        penLive.setGravity(Gravity.CENTER);
        testArea.addView(penLive);
        right.addView(testArea, u.top(10));
        TextView note = u.text(u.t("“App default” leaves the button to the app (Page down / Page up, handy for slides). A "
                        + "button with a shortcut on one of its gestures is no longer passed to apps. The pen must be connected via Bluetooth.",
                "“Predefinita dell'app” lascia il pulsante all'app (Pagina giù / su, comodo per le slide). Un pulsante con una "
                        + "scorciatoia su uno dei due gesti non arriva più alle app. La penna deve essere collegata via Bluetooth."), 14, Ui.TEXT3, 420);
        right.addView(note, u.top(12));

        LinearLayout.LayoutParams rp = side ? new LinearLayout.LayoutParams(0, -2, 1) : new LinearLayout.LayoutParams(-1, -2);
        if (side) rp.leftMargin = u.dp(24); else rp.topMargin = u.dp(26);
        split.addView(right, rp);
        content.addView(split, u.top(22));
    }

    /** Pen drawing: a tilted pen with its two side buttons; the selected one is blue, a gesture makes it pulse. */
    private class PenArt extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private String sel = PenButtons.PRIMARY, flash;
        private float glow;

        PenArt(android.content.Context c) { super(c); }

        void select(String b) { sel = b; invalidate(); }

        void flash(String b) {
            flash = b;
            android.animation.ValueAnimator a = android.animation.ValueAnimator.ofFloat(1f, 0f);
            a.setDuration(900);
            a.addUpdateListener(x -> { glow = (float) x.getAnimatedValue(); invalidate(); });
            a.start();
        }

        @Override protected void onDraw(Canvas cv) {
            float d = getResources().getDisplayMetrics().density, cx = getWidth() / 2f, cy = getHeight() / 2f;
            cv.save();
            cv.rotate(-16, cx, cy);
            float w = 58 * d, len = 250 * d, top = cy - len / 2;
            p.setColor(Ui.TEXT);
            cv.drawRoundRect(new RectF(cx - w / 2, top, cx + w / 2, top + len), w / 2, w / 2, p);
            android.graphics.Path tip = new android.graphics.Path();
            tip.moveTo(cx - w / 2 + 4 * d, top + len - 20 * d);
            tip.lineTo(cx + w / 2 - 4 * d, top + len - 20 * d);
            tip.lineTo(cx, top + len + 34 * d);
            tip.close();
            cv.drawPath(tip, p);
            p.setColor(Ui.BLUE);
            cv.drawRoundRect(new RectF(cx - 16 * d, top + 22 * d, cx + 16 * d, top + 29 * d), 4 * d, 4 * d, p);
            // side buttons: upper = secondary, lower (nearer the tip) = primary
            drawButton(cv, cx + w / 2 - 6 * d, top + 120 * d, PenButtons.SECONDARY, d);
            drawButton(cv, cx + w / 2 - 6 * d, top + 170 * d, PenButtons.PRIMARY, d);
            cv.restore();
        }

        private void drawButton(Canvas cv, float x, float y, String b, float d) {
            boolean on = b.equals(sel);
            if (b.equals(flash) && glow > 0) {
                p.setColor(Ui.BLUE);
                p.setAlpha(Math.round(90 * glow));
                cv.drawRoundRect(new RectF(x - 10 * d, y - 12 * d, x + 24 * d, y + 50 * d), 18 * d, 18 * d, p);
                p.setAlpha(255);
            }
            p.setColor(on ? Ui.BLUE : 0xFF8E96A3);
            cv.drawRoundRect(new RectF(x, y, x + 14 * d, y + 38 * d), 7 * d, 7 * d, p);
        }
    }

    private String buttonName(String b) {
        return b.equals(PenButtons.PRIMARY) ? u.t("Lower button", "Pulsante inferiore") : u.t("Upper button", "Pulsante superiore");
    }

    private String gestureName(String g) {
        return g.equals(PenButtons.PRESS) ? u.t("press", "pressione") : u.t("long press", "pressione lunga");
    }

    private String actionName(String a) {
        switch (a) {
            case "magic": return u.t("Magic Pointer", "Cursore magico");
            case "circle": return u.t("Circle to Search", "Cerchia e cerca");
            case "gemini": return "Gemini";
            case "shot": return "Screenshot";
            case "note": return u.t("Quick note", "Nota rapida");
            case "back": return u.t("Back", "Indietro");
            case "default": return u.t("App default", "Predefinita dell'app");
            default: return u.t("Nothing", "Nessuna azione");
        }
    }

    private String actionDesc(String a) {
        switch (a) {
            case "magic": return u.t("Point to ask Gemini", "Punta per chiedere a Gemini");
            case "circle": return u.t("Search what you see", "Cerca quello che vedi");
            case "gemini": return u.t("Talk or type to Gemini", "Parla o scrivi a Gemini");
            case "shot": return u.t("Capture the screen", "Cattura lo schermo");
            case "note": return u.t("Open a new note", "Apri una nuova nota");
            case "back": return u.t("Go back one step", "Torna indietro di un passo");
            case "default": return u.t("Page down / up, e.g. for slides", "Pagina giù / su, es. per le slide");
            default: return u.t("The button does nothing", "Il pulsante non fa nulla");
        }
    }

    private int actionIcon(String a) {
        switch (a) {
            case "magic": return R.drawable.ic_x_magic;
            case "circle": return R.drawable.ic_x_search;
            case "gemini": return R.drawable.ic_x_sparkle_fill;
            case "shot": return R.drawable.ic_x_screenshot;
            case "note": return R.drawable.ic_x_note;
            case "back": return R.drawable.ic_x_back;
            case "default": return R.drawable.ic_x_rclick;
            default: return R.drawable.ic_x_none;
        }
    }

    /** {container, accent} */
    private int[] actionTone(String a) {
        switch (a) {
            case "magic": case "gemini": return new int[] {Ui.BLUE_C, Ui.BLUE};
            case "circle": return new int[] {Ui.GREEN_C, Ui.GREEN};
            case "shot": return new int[] {Ui.YELLOW_C, Ui.YELLOW};
            case "note": return new int[] {Ui.CORAL_C, Ui.CORAL};
            case "default": return new int[] {Ui.PURPLE_C, Ui.PURPLE};
            default: return new int[] {Ui.S3, Ui.TEXT2};
        }
    }

    // ---------------------------------------------------------------- cover and sensors
    private void cover() {
        heading(u.t("Cover and sensors", "Cover e sensori"));
        LinearLayout g = addGroup();
        g.addView(u.switchRow(u.t("Lock when the cover is closed", "Blocca quando chiudi la cover"),
                u.t("Closing the keyboard cover turns off the screen and locks the tablet. Opening it wakes it up.",
                        "Chiudere la cover con tastiera spegne lo schermo e blocca il tablet. Aprirla lo riattiva."),
                Settings.Global.getInt(getContentResolver(), "lid_behavior", 0) != 0, on -> {
                    try {
                        Settings.Global.putInt(getContentResolver(), "lid_behavior", on ? 1 : 0);
                        return request("lid", on ? "1" : "0");
                    } catch (SecurityException e) {
                        Toast.makeText(this, "Not allowed on this build", Toast.LENGTH_LONG).show();
                        return false;
                    }
                }));
        g.addView(u.switchRow(u.t("Auto-rotate screen", "Rotazione automatica"),
                u.t("Turns the screen when you rotate the tablet. Lying flat, it keeps the current orientation.",
                        "Gira lo schermo quando ruoti il tablet. Appoggiato sul tavolo mantiene l'orientamento attuale."),
                readOta("autorotate", "0").equals("1"), on -> request("autorotate", on ? "1" : "0")));
        g.addView(u.switchRow(u.t("Auto-brightness", "Luminosità automatica"),
                u.t("Adjusts the brightness to the light around you. The brightness bar still works until the light changes.",
                        "Regola la luminosità in base alla luce intorno a te. La barra funziona finché la luce non cambia."),
                readOta("autobrightness", "0").equals("1"), on -> request("autobrightness", on ? "1" : "0")));
        u.regroup(g);
    }

    // ---------------------------------------------------------------- microphone
    private void mic() {
        heading(u.t("Microphone", "Microfono"));
        LinearLayout card = u.column();
        card.setPadding(u.dp(28), u.dp(26), u.dp(28), u.dp(24));
        card.setBackground(u.round(Ui.S1, 32));
        LinearLayout top = u.rowLayout();
        Ui.ShapeView sh = new Ui.ShapeView(this, Ui.SOFT, Ui.S3, 0);
        top.addView(sh, new LinearLayout.LayoutParams(u.dp(64), u.dp(64)));
        LinearLayout tx = u.column();
        tx.addView(u.text(u.t("Check the microphones", "Controlla i microfoni"), 22, Ui.TEXT, 600));
        tx.addView(u.text(u.t("See whether the built-in microphones work in this startup.",
                "Verifica che i microfoni integrati funzionino in questo avvio."), 16, Ui.TEXT3, 430), u.top(4));
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, -2, 1);
        tp.leftMargin = u.dp(20);
        top.addView(tx, tp);
        card.addView(top);
        TextView status = u.text("", 18, Ui.TEXT, 520);
        status.setVisibility(View.GONE);
        card.addView(status, u.top(18));
        LinearLayout btns = u.rowLayout();
        btns.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        Ui.Btn restart = u.button(u.t("Restart now", "Riavvia ora"), Ui.FILLED, 48, () -> {
            if (request("reboot_now", "1")) Toast.makeText(this, u.t("Restarting…", "Riavvio…"), Toast.LENGTH_SHORT).show();
        });
        restart.setVisibility(View.GONE);
        Ui.Btn check = u.button(u.t("Check", "Controlla"), Ui.TONAL, 48, null);
        check.setOnClickListener(v -> {
            String st = sysprop("debug.gbos.mic");
            status.setVisibility(View.VISIBLE);
            if (st.equals("ok")) {
                status.setText(u.t("The microphone is working.", "Il microfono funziona."));
                status.setTextColor(Ui.GREEN);
                sh.morphTo(Ui.COOKIE, Ui.GREEN);
                restart.setVisibility(View.GONE);
            } else if (st.equals("restart")) {
                status.setText(u.t("The microphone isn't available in this startup: the sound system was slow to start. "
                        + "Restart the tablet to turn it on.", "Il microfono non è disponibile in questo avvio: il sistema "
                        + "audio era lento a partire. Riavvia il tablet per accenderlo."));
                status.setTextColor(Ui.TEXT);
                sh.morphTo(Ui.BURST, Ui.YELLOW);
                restart.setVisibility(View.VISIBLE);
            } else {
                status.setText(u.t("The sound system is still starting. Try again in a minute.",
                        "Il sistema audio sta ancora partendo. Riprova tra un minuto."));
                status.setTextColor(Ui.TEXT2);
                sh.morphTo(Ui.CLOVER, Ui.BLUE);
                restart.setVisibility(View.GONE);
            }
            u.springIn(status, 0);
        });
        btns.addView(check);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-2, -2);
        rp.leftMargin = u.dp(8);
        btns.addView(restart, rp);
        card.addView(btns, u.top(18));
        content.addView(card, u.top(14));
    }

    // ---------------------------------------------------------------- Linux
    /** Ultime righe del registro di gbos-linux per l'utente (files/ota/linux_log), "" se non c'è. */
    private String linuxLog(int lines) {
        try {
            java.util.List<String> all = java.nio.file.Files.readAllLines(
                    new File(new File(getExternalFilesDir(null), "ota"), "linux_log").toPath());
            return String.join("\n", all.subList(Math.max(0, all.size() - lines), all.size()));
        } catch (Exception e) { return ""; }
    }

    /** Riquadro del registro: testo a spaziatura fissa su superficie scura, scorre in fondo. */
    private TextView logBox(LinearLayout card, String text) {
        TextView log = u.text(text, 13, Ui.TEXT2, 400);
        log.setTypeface(android.graphics.Typeface.MONOSPACE);
        log.setLineSpacing(0, 1.25f);
        log.setPadding(u.dp(16), u.dp(12), u.dp(16), u.dp(12));
        log.setBackground(u.round(Ui.BG, 18));
        card.addView(log, u.top(14));
        return log;
    }

    private boolean linuxArchive() {
        return new File(new File(getExternalFilesDir(null), "linux"), "debian.tar.gz").isFile();
    }

    private void linux() {
        boolean zh = ZhLoc.isZh(this);
        final int userId = DroidspacesBridge.currentUserId();
        heading(zh ? "Linux 开发环境 (Droidspaces + Anland 6)" : "Linux (Droidspaces + Anland 6)");
        LinearLayout box = u.column();
        TextView loading = u.text(zh ? "正在查询 Droidspaces 容器与挂载配置…" : "Checking Droidspaces containers…",
                16, Ui.TEXT3, 430);
        box.addView(loading, u.top(12));
        content.addView(box, u.top(8));

        new Thread(() -> {
            DroidspacesBridge.Status st = DroidspacesBridge.queryStatus();
            boolean dsInstalled = DroidspacesBridge.isPackageInstalled(this, DroidspacesBridge.PKG_DROIDSPACES);
            boolean anlandShellInstalled = DroidspacesBridge.isPackageInstalled(this, DroidspacesBridge.PKG_ANLAND_SHELL);
            if (st.rootOk && st.backendInstalled && !st.containers.isEmpty()) {
                DroidspacesBridge.applyAutoTemplateIfNew(this, st.containers);
                AnlandSlotSync.syncNow(this, false);
            }
            java.util.Map<String, DroidspacesBridge.ContainerMounts> mountMap = new java.util.LinkedHashMap<>();
            if (st.rootOk && st.backendInstalled) {
                for (DroidspacesBridge.Container c : st.containers) {
                    mountMap.put(c.name, DroidspacesBridge.readContainerMounts(c.name));
                }
            }
            h.post(() -> {
                if (!section.equals("linux") || isFinishing()) return;
                box.removeAllViews();

                int runningCnt = 0;
                for (DroidspacesBridge.Container c : st.containers) if (c.running) runningCnt++;
                boolean active = st.daemonRunning || runningCnt > 0;

                LinearLayout card = u.column();
                card.setPadding(u.dp(28), u.dp(26), u.dp(28), u.dp(24));
                card.setBackground(u.round(active ? Ui.GREEN_C : Ui.S1, 32));
                LinearLayout top = u.rowLayout();
                top.addView(u.badge(R.drawable.ic_x_linux, active ? Ui.GREEN : Ui.S3, active ? Ui.GREEN_C : Ui.TEXT2, 56),
                        new LinearLayout.LayoutParams(u.dp(56), u.dp(56)));
                LinearLayout tx = u.column();
                tx.addView(u.text(zh ? "Droidspaces · Anland 6 桌面容器" : "Droidspaces · Anland 6 Desktop", 22,
                        active ? Ui.ON_GREEN_C : Ui.TEXT, 600));

                String sub;
                if (!st.rootOk) {
                    sub = zh ? "尚未授予「设备助手」Root 权限。请在 BakaSU 中允许 Root 后刷新，即可管理容器、双向文件共享与桌面窗口。"
                             : "Grant Root to Device helper in BakaSU to manage containers, file sharing, and desktop windows.";
                } else if (!st.backendInstalled) {
                    sub = zh ? "尚未检测到 Droidspaces 后端，请先打开 Droidspaces 应用完成后端初始化。"
                             : "Droidspaces backend not installed. Open Droidspaces app to initialize.";
                } else {
                    String ver = st.version.isEmpty() ? "" : " " + st.version;
                    sub = zh ? ("后端" + ver + (st.daemonRunning ? " · 运行中" : " · 未运行")
                            + " · 共 " + st.containers.size() + " 个容器（" + runningCnt + " 个运行中）· 当前桌面 User " + userId)
                             : ("Backend" + ver + (st.daemonRunning ? " · Running" : " · Stopped")
                            + " · " + st.containers.size() + " containers (" + runningCnt + " running) · User " + userId);
                }
                tx.addView(u.text(sub, 16, active ? Ui.ON_GREEN_C : Ui.TEXT3, 430), u.top(4));
                LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, -2, 1);
                tp.leftMargin = u.dp(20);
                top.addView(tx, tp);
                card.addView(top);

                HorizontalScrollView btnScroll = new HorizontalScrollView(this);
                btnScroll.setHorizontalScrollBarEnabled(false);
                LinearLayout btns = u.rowLayout();
                btns.setGravity(Gravity.CENTER_VERTICAL);
                btns.addView(u.button(zh ? "刷新" : "Refresh", Ui.TEXTB, 46, () -> showSection("linux", false)));

                if (!st.rootOk) {
                    Ui.Btn bsu = u.button(zh ? "打开 BakaSU 授权" : "Open BakaSU", Ui.TONAL, 46, () -> {
                        if (!DroidspacesBridge.launchApp(this, DroidspacesBridge.PKG_BAKASU))
                            Toast.makeText(this, zh ? "未安装 BakaSU 管理器" : "BakaSU not installed", Toast.LENGTH_SHORT).show();
                    });
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
                    lp.leftMargin = u.dp(8);
                    btns.addView(bsu, lp);
                }
                if (anlandShellInstalled) {
                    Ui.Btn appGridBtn = u.button(zh ? "Linux 应用网格" : "Linux Apps", Ui.FILLED, 46, () -> {
                        if (!DroidspacesBridge.launchApp(this, DroidspacesBridge.PKG_ANLAND_SHELL))
                            Toast.makeText(this, zh ? "无法启动 Anland Shell" : "Failed to open Anland Shell", Toast.LENGTH_SHORT).show();
                    });
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
                    lp.leftMargin = u.dp(8);
                    btns.addView(appGridBtn, lp);
                }
                Ui.Btn filesBtn = u.button(zh ? "容器文件" : "Container Files", Ui.TONAL, 46, () -> {
                    if (!DroidspacesBridge.openLinuxFilesRoot(this))
                        Toast.makeText(this, zh ? "请在系统「文件」App 左侧栏点击「Linux 容器文件」" : "Open 'Linux Containers' in Files app", Toast.LENGTH_LONG).show();
                });
                LinearLayout.LayoutParams lpF = new LinearLayout.LayoutParams(-2, -2);
                lpF.leftMargin = u.dp(8);
                btns.addView(filesBtn, lpF);

                if (dsInstalled) {
                    Ui.Btn dsBtn = u.button("Droidspaces", Ui.TONAL, 46, () ->
                            DroidspacesBridge.launchApp(this, DroidspacesBridge.PKG_DROIDSPACES));
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
                    lp.leftMargin = u.dp(8);
                    btns.addView(dsBtn, lp);
                }
                Ui.Btn syncBtn = u.button(zh ? "同步应用图标" : "Sync Icons", Ui.TONAL, 46, () -> {
                    Toast.makeText(this, zh ? "正在扫描容器 .desktop 自动同步标题栏图标…" : "Syncing container app icons…", Toast.LENGTH_SHORT).show();
                    new Thread(() -> {
                        int n = AnlandSlotSync.syncNow(this, true);
                        h.post(() -> Toast.makeText(this, zh
                                ? ("已自动同步 " + n + " 个 Linux 应用图标与窗口标题")
                                : ("Synced " + n + " Linux app icons"), Toast.LENGTH_SHORT).show());
                    }).start();
                });
                LinearLayout.LayoutParams lpS = new LinearLayout.LayoutParams(-2, -2);
                lpS.leftMargin = u.dp(8);
                btns.addView(syncBtn, lpS);

                Ui.Btn termBtn = u.button(zh ? "打开终端" : "Terminal", Ui.TONAL, 46, () ->
                        startActivity(new Intent().setClassName(this, "com.gbos.penstatus.LinuxActivity")));
                LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(-2, -2);
                lp2.leftMargin = u.dp(8);
                btns.addView(termBtn, lp2);
                btnScroll.addView(btns);
                card.addView(btnScroll, u.top(18));
                box.addView(card, u.top(8));

                if (st.rootOk && st.backendInstalled) {
                    // Global auto-template setting
                    TextView th = u.text(zh ? "双向文件共享与自动挂载模板" : "Bidirectional Storage & Auto-Mount", 16, Ui.TEXT3, 550);
                    box.addView(th, u.top(24));
                    LinearLayout tplGroup = u.group();
                    tplGroup.addView(u.switchRow(
                            zh ? "新容器自动套用默认挂载模板" : "Auto-apply mounts to new containers",
                            zh ? ("自动识别当前桌面用户 (User " + userId + ") 与容器名，为新容器注入 Anland 窗口 (/run/anland + GPU)、平板存储 (/mnt/android) 与应用私有目录 (/mnt/android-apps:ro)")
                               : ("Auto-injects Anland (/run/anland + GPU), /data/media/" + userId + " -> /mnt/android, and /data/user/" + userId + " -> /mnt/android-apps:ro"),
                            DroidspacesBridge.isAutoTemplateEnabled(this),
                            on -> { DroidspacesBridge.setAutoTemplateEnabled(this, on); return true; }));
                    tplGroup.addView(u.row(
                            zh ? "系统「文件」App 侧边栏直通" : "Android Files sidebar integration",
                            zh ? "打开系统「文件」App，左侧栏可直接进入「Linux 容器文件」全盘读写，无需 SFTP、不破坏权限、不扫描进相册。"
                               : "Browse and edit running containers directly from Android Files sidebar ('Linux Containers').",
                            u.chip(zh ? "SAF 已内置" : "SAF Ready", Ui.GREEN_C, Ui.ON_GREEN_C)));
                    u.regroup(tplGroup);
                    box.addView(tplGroup, u.top(10));

                    TextView ch = u.text(zh ? "容器列表与独立挂载开关" : "Containers & Mount Toggles", 16, Ui.TEXT3, 550);
                    box.addView(ch, u.top(24));
                    if (st.containers.isEmpty()) {
                        LinearLayout g = u.group();
                        g.addView(u.row(
                                zh ? "暂无 Linux 容器" : "No containers yet",
                                zh ? "请点击上方「Droidspaces」创建或导入容器；也可以直接点「打开终端」使用本机 Root Shell。"
                                   : "Create or import a container in Droidspaces, or open Terminal for host root shell.",
                                null));
                        u.regroup(g);
                        box.addView(g, u.top(10));
                    } else {
                        for (DroidspacesBridge.Container c : st.containers) {
                            final DroidspacesBridge.ContainerMounts cm = mountMap.getOrDefault(c.name, new DroidspacesBridge.ContainerMounts());
                            LinearLayout g = u.group();

                            LinearLayout actRow = u.rowLayout();
                            actRow.setGravity(Gravity.CENTER_VERTICAL);
                            Ui.Btn toggle = u.button(c.running ? (zh ? "停止" : "Stop") : (zh ? "启动" : "Start"),
                                    Ui.TONAL, 42, null);
                            toggle.setOnClickListener(v -> {
                                toggle.setEnabled(false);
                                toggle.setText(c.running ? (zh ? "停止中…" : "Stopping…") : (zh ? "启动中…" : "Starting…"));
                                new Thread(() -> {
                                    boolean ok = c.running
                                            ? DroidspacesBridge.stopContainer(c.name)
                                            : DroidspacesBridge.startContainer(c.name);
                                    h.post(() -> {
                                        if (!ok) Toast.makeText(this, zh ? "操作失败" : "Failed", Toast.LENGTH_SHORT).show();
                                        showSection("linux", false);
                                    });
                                }).start();
                            });
                            actRow.addView(toggle);

                            if (c.running) {
                                Ui.Btn restartBtn = u.button(zh ? "重启生效" : "Restart", Ui.TONAL, 42, null);
                                restartBtn.setOnClickListener(v -> {
                                    restartBtn.setEnabled(false);
                                    restartBtn.setText(zh ? "重启中…" : "Restarting…");
                                    new Thread(() -> {
                                        boolean ok = DroidspacesBridge.restartContainer(c.name);
                                        h.post(() -> {
                                            Toast.makeText(this, ok
                                                    ? (zh ? "容器已重启，新挂载已生效" : "Container restarted")
                                                    : (zh ? "重启失败" : "Restart failed"), Toast.LENGTH_SHORT).show();
                                            showSection("linux", false);
                                        });
                                    }).start();
                                });
                                LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-2, -2);
                                rp.leftMargin = u.dp(6);
                                actRow.addView(restartBtn, rp);
                            }

                            Ui.Btn conn = u.button(zh ? "终端" : "Terminal", Ui.FILLED, 42, () ->
                                    startActivity(new Intent()
                                            .setClassName(this, "com.gbos.penstatus.LinuxActivity")
                                            .putExtra("container", c.name)));
                            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-2, -2);
                            cp.leftMargin = u.dp(6);
                            actRow.addView(conn, cp);

                            String cDesc = c.running
                                    ? (zh ? "运行中" : "Running")
                                      + (c.pid > 0 ? " · PID " + c.pid : "")
                                      + (c.ip != null && !c.ip.isEmpty() ? " · " + c.ip : "")
                                    : (zh ? "已停止（连接终端时将自动启动）" : "Stopped (auto-starts when connected)");
                            g.addView(u.row(c.name, cDesc, actRow));

                            // Toggle 1: Anland 6 + GPU
                            g.addView(u.switchRow(
                                    zh ? "Anland 6 独立窗口 + 主线 GPU 加速" : "Anland 6 Desktop Windows + GPU",
                                    zh ? "挂载 /data/local/tmp/awl → /run/anland 并透传 /dev/dri/renderD128（修改后点「重启生效」）"
                                       : "Bind-mounts /run/anland and enables /dev/dri/renderD128 GPU access",
                                    cm.anlandMount && cm.gpuMode,
                                    on -> { saveMountAsync(c.name, cm, userId, () -> { cm.anlandMount = on; cm.gpuMode = on; }, zh); return true; }));

                            // Toggle 2: Android user storage (/mnt/android)
                            g.addView(u.switchRow(
                                    zh ? "挂载平板存储 → /mnt/android（读写）" : "Mount Tablet Storage -> /mnt/android (RW)",
                                    zh ? ("绑定 /data/media/" + userId + " → /mnt/android，可与平板「下载/文档/Android/data」实时双向同步")
                                       : ("Binds /data/media/" + userId + " -> /mnt/android (real-time bidirectional sync)"),
                                    cm.storageMount,
                                    on -> { saveMountAsync(c.name, cm, userId, () -> cm.storageMount = on, zh); return true; }));

                            // Toggle 3: Android app private data (/mnt/android-apps)
                            LinearLayout appsEnd = u.rowLayout();
                            appsEnd.setGravity(Gravity.CENTER_VERTICAL);
                            if (cm.appsMount) {
                                Ui.Btn modeBtn = u.button(cm.appsMountRw ? (zh ? "读写 RW" : "RW") : (zh ? "只读 :ro" : "RO"),
                                        cm.appsMountRw ? Ui.FILLED : Ui.TONAL, 38, () ->
                                                saveMountAsync(c.name, cm, userId, () -> cm.appsMountRw = !cm.appsMountRw, zh));
                                appsEnd.addView(modeBtn);
                                if (cm.appsMountRw) {
                                    Ui.Btn fixSe = u.button(zh ? "修复标签" : "restorecon", Ui.TEXTB, 38, () -> {
                                        Toast.makeText(this, zh ? "正在执行 restorecon 修复 SELinux 标签…" : "Running restorecon…", Toast.LENGTH_SHORT).show();
                                        new Thread(() -> {
                                            boolean ok = DroidspacesBridge.restoreconApps(userId);
                                            h.post(() -> Toast.makeText(this, ok
                                                    ? (zh ? "SELinux 标签修复完成" : "restorecon done")
                                                    : (zh ? "修复失败" : "restorecon failed"), Toast.LENGTH_SHORT).show());
                                        }).start();
                                    });
                                    LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(-2, -2);
                                    fp.leftMargin = u.dp(4);
                                    appsEnd.addView(fixSe, fp);
                                }
                            }
                            Ui.XSwitch appsSw = u.xswitch(cm.appsMount, on -> {
                                    saveMountAsync(c.name, cm, userId, () -> { cm.appsMount = on; if (!on) cm.appsMountRw = false; }, zh);
                                    return true;
                            });
                            LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-2, -2);
                            sp.leftMargin = u.dp(8);
                            appsEnd.addView(appsSw, sp);
                            g.addView(u.row(
                                    zh ? "挂载应用私有目录 → /mnt/android-apps" : "Mount App Private Data -> /mnt/android-apps",
                                    zh ? ("绑定 /data/user/" + userId + "，方便抓包/拆库分析；默认只读 (:ro) 防误改，需要写回时可切读写并点「修复标签」")
                                       : ("Binds /data/user/" + userId + " (read-only by default for safe inspection)"),
                                    appsEnd));

                            // Toggle 4: Visible in Android Files sidebar
                            g.addView(u.switchRow(
                                    zh ? "在系统「文件」侧边栏显示" : "Show in Android Files sidebar",
                                    zh ? "在「Linux 容器文件」盘符下暴露此容器的 /home 与根目录 /"
                                       : "Expose /home and / of this container under 'Linux Containers' in Files app",
                                    DroidspacesBridge.isFilesVisible(this, c.name),
                                    on -> { DroidspacesBridge.setFilesVisible(this, c.name, on); return true; }));

                            u.regroup(g);
                            box.addView(g, u.top(12));
                        }
                    }
                }
            });
        }).start();
    }

    private void saveMountAsync(String name, DroidspacesBridge.ContainerMounts cm, int userId,
                                Runnable mutate, boolean zh) {
        mutate.run();
        new Thread(() -> {
            boolean ok = DroidspacesBridge.saveContainerMounts(name, cm, userId);
            h.post(() -> {
                Toast.makeText(this, ok
                        ? (zh ? "已写入 " + name + " 配置，点击「重启生效」即可应用" : "Saved to " + name + "; tap Restart to apply")
                        : (zh ? "写入配置失败" : "Failed to save config"), Toast.LENGTH_SHORT).show();
                showSection("linux", false);
            });
        }).start();
    }

    private final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());

    private String kernelRelease() {
        try {
            return android.system.Os.uname().release;
        } catch (Exception e) {
            return System.getProperty("os.version", "6.18.39");
        }
    }

    // ---------------------------------------------------------------- system
    private void system() {
        boolean zh = ZhLoc.isZh(this);
        heading(u.t("System", "Sistema"));
        LinearLayout g = addGroup();
        g.addView(u.row(
                zh ? "系统版本" : "OS Version",
                zh ? "Googlebook OS " + UpdateChecker.installedVersion() + " · 6.18.39 定制移植版"
                   : "Googlebook OS " + UpdateChecker.installedVersion() + " · Linux 6.18.39 Custom Port",
                u.chip("6.18.39", Ui.BLUE_C, Ui.ON_BLUE_C)));
        g.addView(u.row(zh ? "Linux 内核" : "Kernel", kernelRelease(), null));
        String patch = sysprop("ro.build.version.security_patch");
        g.addView(u.row(u.t("Android security update", "Aggiornamento di sicurezza Android"), patch, null));
        g.addView(u.row(u.t("Device", "Dispositivo"),
                zh ? "Xiaomi Pad 5 (nabu) · 骁龙 860 · 12GB + 512GB" : "Xiaomi Pad 5 (nabu) · Snapdragon 860 · 12GB + 512GB",
                null));
        u.regroup(g);

        heading(zh ? "Root 与容器环境" : "Root & Containers");
        LinearLayout r = addGroup();
        boolean hasBaka = DroidspacesBridge.isPackageInstalled(this, DroidspacesBridge.PKG_BAKASU);
        View bakaBtn = hasBaka
                ? u.button(zh ? "打开" : "Open", Ui.FILLED, 48, () -> DroidspacesBridge.launchApp(this, DroidspacesBridge.PKG_BAKASU))
                : u.chip(zh ? "未安装" : "Not installed", Ui.S3, Ui.TEXT2);
        r.addView(u.row(
                zh ? "BakaSU Root 管理器 (LKM)" : "BakaSU Manager (LKM)",
                zh ? "内核已采用纯净 6.18.39 + LKM 动态加载模式，点击打开管理器控制应用 Root 权限与模块。"
                   : "Clean 6.18.39 kernel with LKM Root. Open manager to control root access and modules.",
                bakaBtn));

        boolean hasDs = DroidspacesBridge.isPackageInstalled(this, DroidspacesBridge.PKG_DROIDSPACES);
        View dsBtn = hasDs
                ? u.button(zh ? "打开" : "Open", Ui.TONAL, 48, () -> DroidspacesBridge.launchApp(this, DroidspacesBridge.PKG_DROIDSPACES))
                : u.chip(zh ? "未安装" : "Not installed", Ui.S3, Ui.TEXT2);
        r.addView(u.row(
                zh ? "Droidspaces Linux 容器" : "Droidspaces Containers",
                zh ? "已完整开启 36/36 内核容器特性，可在「Linux」页面或内置终端直接连接任意容器。"
                   : "All 36/36 kernel container features enabled. Connect from the Linux tab or Terminal.",
                dsBtn));
        u.regroup(r);
    }

    // ---------------------------------------------------------------- names and icons
    private String sectionName(String s) {
        switch (s) {
            case "battery": return u.t("Battery", "Batteria");
            case "pen": return u.t("Pen", "Penna");
            case "cover": return u.t("Cover and sensors", "Cover e sensori");
            case "mic": return u.t("Microphone", "Microfono");
            case "linux": return "Linux";
            case "system": return u.t("System", "Sistema");
            default: return u.t("Display", "Schermo");
        }
    }

    private int sectionIcon(String s) {
        switch (s) {
            case "battery": return R.drawable.ic_x_battery;
            case "pen": return R.drawable.ic_x_pen;
            case "cover": return R.drawable.ic_x_cover;
            case "mic": return R.drawable.ic_x_mic;
            case "linux": return R.drawable.ic_x_linux;
            case "system": return R.drawable.ic_x_system;
            default: return R.drawable.ic_x_display;
        }
    }

    // ---------------------------------------------------------------- requests (gbos-ota)
    private static String sysprop(String name) {
        try {
            Process p = Runtime.getRuntime().exec(new String[] {"/system/bin/getprop", name});
            String v = new String(p.getInputStream().readAllBytes()).trim();
            p.waitFor();
            return v;
        } catch (Exception e) { return ""; }
    }

    private static int readPhysicalDensity(int fallback) {
        String v = sysprop("ro.sf.lcd_density");
        try { return v.isEmpty() ? fallback : Integer.parseInt(v); } catch (Exception e) { return fallback; }
    }

    /** Asks the vendor service (gbos-ota) to change the display density (value in dpi or "reset"). */
    private void apply(String value) {
        if (request("density", value)) Toast.makeText(this, u.t("Applying display size…", "Applico le dimensioni…"),
                Toast.LENGTH_SHORT).show();
    }

    private String readOta(String name, String def) {
        try {
            String v = new String(java.nio.file.Files.readAllBytes(
                    new File(new File(getExternalFilesDir(null), "ota"), name).toPath()), "UTF-8").trim();
            return v.isEmpty() ? def : v;
        } catch (Exception e) { return def; }
    }

    private String powerMode() {
        String v = readOta("power_mode", "normal");
        return v.equals("performance") || v.equals("saver") ? v : "normal";
    }

    /** Writes a request file for the vendor service gbos-ota in files/ota (written atomically). */
    private boolean request(String name, String value) {
        try {
            File dir = new File(getExternalFilesDir(null), "ota");
            dir.mkdirs();
            File tmp = new File(dir, name + ".tmp");
            try (FileOutputStream o = new FileOutputStream(tmp)) { o.write(value.getBytes("UTF-8")); }
            return tmp.renameTo(new File(dir, name));
        } catch (Exception e) {
            Toast.makeText(this, "Could not apply: " + e.getMessage(), Toast.LENGTH_LONG).show();
            return false;
        }
    }
}
