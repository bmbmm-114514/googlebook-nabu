package com.gbos.penstatus;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.ParcelFileDescriptor;
import android.util.Log;
import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Dynamically discovers desktop GUI apps (*.desktop + PNG icons) across all running
 * Droidspaces containers and skins com.anlandnext's 16 generic AwlSlot01..16 host Activities
 * via Android's privileged FabricatedOverlay API (CHANGE_OVERLAY_PACKAGES).
 *
 * Result: ANY newly installed Linux app automatically gets its own real icon and real app
 * name in Android 17 Desktop Mode's top-left window titlebar AND bottom taskbar — zero
 * hardcoding and zero APK rebuilds!
 */
public final class AnlandSlotSync {
    private static final String TAG = "gbos-anland-slots";
    static final String ACTION_SYNC = "com.gbos.devicehelper.SYNC_ANLAND_SLOTS";
    private static final String TARGET_PKG = DroidspacesBridge.PKG_ANLAND_WAYLAND;
    private static final String ICON_DIR = "/data/gbos-linux/anland-icons";
    private static final int MAX_SLOTS = 16;

    public static class Receiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            final PendingResult pr = goAsync();
            new Thread(() -> {
                try {
                    syncNow(context.getApplicationContext(), true);
                } finally {
                    pr.finish();
                }
            }, "anland-slot-sync").start();
        }
    }

    private static final class DiscoveredApp {
        String id;
        String name;
        String wmClass = "";
        String execBase = "";
        String iconPath = "";
    }

    /** Scans all running containers and updates com.anlandnext FabricatedOverlays + Settings.Global map. */
    static synchronized int syncNow(Context ctx, boolean force) {
        if (!DroidspacesBridge.isPackageInstalled(ctx, TARGET_PKG)) return 0;
        DroidspacesBridge.Status st = DroidspacesBridge.queryStatus();
        if (!st.rootOk || !st.backendInstalled) return 0;

        // 1. Scan all running containers' .desktop files + extract best PNG icons into ICON_DIR with apk_data_file label
        Map<String, DiscoveredApp> apps = new LinkedHashMap<>();
        StringBuilder scanScript = new StringBuilder();
        scanScript.append("mkdir -p ").append(ICON_DIR).append("\n");
        scanScript.append("chmod 0755 ").append(ICON_DIR).append("\n");
        scanScript.append("chcon u:object_r:apk_data_file:s0 ").append(ICON_DIR).append(" 2>/dev/null || true\n");

        boolean anyRunning = false;
        for (DroidspacesBridge.Container c : st.containers) {
            if (!c.running || c.pid <= 0) continue;
            anyRunning = true;
            String root = "/proc/" + c.pid + "/root";
            scanScript.append("ROOT=").append(DroidspacesBridge.shQuote(root)).append("\n");
            scanScript.append(
                "for f in \"$ROOT\"/usr/share/applications/*.desktop \"$ROOT\"/usr/local/share/applications/*.desktop \"$ROOT\"/home/*/.local/share/applications/*.desktop; do\n" +
                "  [ -f \"$f\" ] || continue\n" +
                "  grep -qi '^NoDisplay=true' \"$f\" && continue\n" +
                "  grep -qi '^Hidden=true' \"$f\" && continue\n" +
                "  grep -qi '^Type=Application' \"$f\" || continue\n" +
                "  id=$(basename \"$f\" .desktop)\n" +
                "  case \"$id\" in *Xwayland*|*pinentry*|*foot-server*|*footclient*) continue ;; esac\n" +
                "  name=$(grep -m1 '^Name=' \"$f\" | cut -d= -f2- | tr -d '\\r')\n" +
                "  [ -n \"$name\" ] || continue\n" +
                "  wm=$(grep -m1 '^StartupWMClass=' \"$f\" | cut -d= -f2- | tr -d '\\r')\n" +
                "  ex=$(grep -m1 '^Exec=' \"$f\" | cut -d= -f2- | awk '{print $1}' | xargs basename 2>/dev/null | tr -d '\\r')\n" +
                "  ic=$(grep -m1 '^Icon=' \"$f\" | cut -d= -f2- | tr -d '\\r')\n" +
                "  png=''\n" +
                "  if [ -n \"$ic\" ]; then\n" +
                "    case \"$ic\" in\n" +
                "      /*) [ -f \"$ROOT$ic\" ] && png=\"$ROOT$ic\" ;;\n" +
                "      *) for d in \"$ROOT\"/usr/share/icons/hicolor/256x256/apps \"$ROOT\"/usr/share/icons/hicolor/512x512/apps \"$ROOT\"/usr/share/icons/hicolor/128x128/apps \"$ROOT\"/usr/share/icons/hicolor/64x64/apps \"$ROOT\"/usr/share/pixmaps; do\n" +
                "           if [ -f \"$d/$ic.png\" ]; then png=\"$d/$ic.png\"; break; fi\n" +
                "         done\n" +
                "         if [ -z \"$png\" ]; then\n" +
                "           png=$(find \"$ROOT/usr/share/icons\" \"$ROOT/usr/share/pixmaps\" -type f -name \"$ic.png\" 2>/dev/null | head -n 1)\n" +
                "         fi ;;\n" +
                "    esac\n" +
                "  fi\n" +
                "  safe_id=$(echo \"$id\" | tr -cd 'A-Za-z0-9._-')\n" +
                "  out_png=''\n" +
                "  if [ -n \"$png\" ] && [ -f \"$png\" ]; then\n" +
                "    out_png=\"" + ICON_DIR + "/$safe_id.png\"\n" +
                "    cp -f \"$png\" \"$out_png\" 2>/dev/null || true\n" +
                "    chmod 0644 \"$out_png\" 2>/dev/null || true\n" +
                "    chcon u:object_r:apk_data_file:s0 \"$out_png\" 2>/dev/null || true\n" +
                "  fi\n" +
                "  printf 'APP\\t%s\\t%s\\t%s\\t%s\\t%s\\n' \"$safe_id\" \"$name\" \"$wm\" \"$ex\" \"$out_png\"\n" +
                "done\n");
        }
        if (!anyRunning) return 0;

        String out = DroidspacesBridge.suExec(scanScript.toString(), 15000);
        if (out == null || out.isEmpty()) return 0;

        for (String line : out.split("\n")) {
            if (!line.startsWith("APP\t")) continue;
            String[] p = line.split("\t", -1);
            if (p.length < 6) continue;
            String id = p[1].trim();
            String name = p[2].trim();
            if (id.isEmpty() || name.isEmpty() || apps.containsKey(id)) continue;
            DiscoveredApp a = new DiscoveredApp();
            a.id = id;
            a.name = name;
            a.wmClass = p[3].trim();
            a.execBase = p[4].trim();
            a.iconPath = p[5].trim();
            apps.put(id, a);
        }
        if (apps.isEmpty()) return 0;

        // 2. Stable slot assignment (01..16)
        SharedPreferences assign = ctx.getSharedPreferences("anland_slot_assign", Context.MODE_PRIVATE);
        Map<Integer, DiscoveredApp> bySlot = new java.util.TreeMap<>();
        List<DiscoveredApp> pending = new ArrayList<>();
        for (DiscoveredApp a : apps.values()) {
            int s0 = assign.getInt("id_" + a.id, 0);
            if (s0 >= 1 && s0 <= MAX_SLOTS && !bySlot.containsKey(s0)) {
                bySlot.put(s0, a);
            } else {
                pending.add(a);
            }
        }
        SharedPreferences.Editor ed = assign.edit();
        for (DiscoveredApp a : pending) {
            int pick = 0;
            for (int i = 1; i <= MAX_SLOTS; i++) {
                if (!bySlot.containsKey(i)) { pick = i; break; }
            }
            if (pick == 0) break;
            bySlot.put(pick, a);
            ed.putInt("id_" + a.id, pick);
        }
        ed.apply();

        // Check signature to skip redundant overlay commits (which can restart target activities)
        StringBuilder sig = new StringBuilder();
        StringBuilder mapSb = new StringBuilder();
        for (Map.Entry<Integer, DiscoveredApp> e : bySlot.entrySet()) {
            String nn = String.format(Locale.ROOT, "%02d", e.getKey());
            DiscoveredApp a = e.getValue();
            long mtime = a.iconPath.isEmpty() ? 0 : new File(a.iconPath).lastModified();
            sig.append(nn).append('=').append(a.id).append('|').append(a.name).append('|').append(mtime).append(';');
            addMapKey(mapSb, a.id, nn);
            addMapKey(mapSb, a.name, nn);
            addMapKey(mapSb, a.wmClass, nn);
            addMapKey(mapSb, a.execBase, nn);
        }
        String slotMapStr = mapSb.toString();
        DroidspacesBridge.suExec("settings put global gbos_anland_slots " + DroidspacesBridge.shQuote(slotMapStr), 4000);

        if (!force && sig.toString().equals(assign.getString("last_sig", ""))) {
            return bySlot.size();
        }

        // 3. Apply FabricatedOverlay to com.anlandnext for User $USER_ID
        int user = DroidspacesBridge.currentUserId();
        String ownerPkg = ctx.getPackageName();
        List<ParcelFileDescriptor> fds = new ArrayList<>();
        try {
            android.content.om.OverlayManager om = ctx.getSystemService(android.content.om.OverlayManager.class);
            Class<?> bc = Class.forName("android.content.om.OverlayManagerTransaction$Builder");
            Object tx = bc.getConstructor().newInstance();
            java.lang.reflect.Method reg = bc.getMethod("registerFabricatedOverlay", android.content.om.FabricatedOverlay.class);
            java.lang.reflect.Method unreg = bc.getMethod("unregisterFabricatedOverlay", android.content.om.OverlayIdentifier.class);
            Class<?> fbc = Class.forName("android.content.om.FabricatedOverlay$Builder");
            java.lang.reflect.Method en = bc.getMethod("setEnabled", android.content.om.OverlayIdentifier.class, boolean.class, int.class);

            java.util.Set<String> keep = new java.util.HashSet<>();
            for (int i : bySlot.keySet()) keep.add(String.format(Locale.ROOT, "anland_slot_%02d", i));
            for (android.content.om.OverlayInfo oi : om.getOverlayInfosForTarget(TARGET_PKG)) {
                String on = oi.getOverlayName();
                if (on != null && on.startsWith("anland_slot_") && !keep.contains(on)) {
                    unreg.invoke(tx, oi.getOverlayIdentifier());
                }
            }

            for (Map.Entry<Integer, DiscoveredApp> e : bySlot.entrySet()) {
                String nn = String.format(Locale.ROOT, "%02d", e.getKey());
                DiscoveredApp a = e.getValue();
                Object fb = fbc.getConstructor(String.class, String.class, String.class)
                        .newInstance(ownerPkg, "anland_slot_" + nn, TARGET_PKG);
                fbc.getMethod("setTargetOverlayable", String.class).invoke(fb, "AnlandApps");
                fbc.getMethod("setResourceValue", String.class, int.class, String.class, String.class)
                        .invoke(fb, TARGET_PKG + ":string/awl_slot_" + nn,
                                android.util.TypedValue.TYPE_STRING, a.name, null);
                if (!a.iconPath.isEmpty()) {
                    File iconFile = prepareAdaptiveIcon(ctx, a.iconPath, nn);
                    if (iconFile != null && iconFile.isFile()) {
                        ParcelFileDescriptor fd = ParcelFileDescriptor.open(iconFile, ParcelFileDescriptor.MODE_READ_ONLY);
                        fds.add(fd);
                        fbc.getMethod("setResourceValue", String.class, ParcelFileDescriptor.class, String.class)
                                .invoke(fb, TARGET_PKG + ":drawable/awl_fg_" + nn, fd, null);
                    }
                }
                android.content.om.FabricatedOverlay fo = (android.content.om.FabricatedOverlay) fbc.getMethod("build").invoke(fb);
                reg.invoke(tx, fo);
                en.invoke(tx, fo.getIdentifier(), true, user);
            }
            om.commit((android.content.om.OverlayManagerTransaction) bc.getMethod("build").invoke(tx));
            assign.edit().putString("last_sig", sig.toString()).apply();
            Log.i(TAG, "Synced " + bySlot.size() + " dynamic Anland app overlays: " + slotMapStr);
        } catch (Throwable t) {
            Log.e(TAG, "FabricatedOverlay sync failed", t);
        } finally {
            for (ParcelFileDescriptor fd : fds) {
                try { fd.close(); } catch (Exception ignored) { }
            }
        }
        return bySlot.size();
    }

    private static File prepareAdaptiveIcon(Context ctx, String srcPath, String nn) {
        File src = new File(srcPath);
        if (!src.isFile()) return null;
        try {
            android.graphics.Bitmap raw = android.graphics.BitmapFactory.decodeFile(srcPath);
            if (raw == null) return src;
            // Android adaptive-icon foreground is 108dp with a 72dp visible mask (66.7%).
            // Draw the Linux app icon centered at ~60% of a 192x192 canvas so circular/squircle
            // masks in Android 17 Desktop titlebar & taskbar never clip its edges.
            final int size = 192;
            final int inner = 114;
            android.graphics.Bitmap out = android.graphics.Bitmap.createBitmap(
                    size, size, android.graphics.Bitmap.Config.ARGB_8888);
            android.graphics.Canvas c = new android.graphics.Canvas(out);
            float scale = Math.min((float) inner / raw.getWidth(), (float) inner / raw.getHeight());
            int dw = Math.max(1, Math.round(raw.getWidth() * scale));
            int dh = Math.max(1, Math.round(raw.getHeight() * scale));
            int dx = (size - dw) / 2;
            int dy = (size - dh) / 2;
            android.graphics.Paint p = new android.graphics.Paint(
                    android.graphics.Paint.ANTI_ALIAS_FLAG | android.graphics.Paint.FILTER_BITMAP_FLAG);
            c.drawBitmap(raw, null, new android.graphics.Rect(dx, dy, dx + dw, dy + dh), p);
            raw.recycle();
            File tmp = new File(ctx.getCacheDir(), "anland_slot_" + nn + "_pad.png");
            try (java.io.FileOutputStream fos = new java.io.FileOutputStream(tmp)) {
                out.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, fos);
            }
            out.recycle();
            String dstPath = ICON_DIR + "/slot_" + nn + "_pad.png";
            DroidspacesBridge.suExec(
                    "cp -f " + DroidspacesBridge.shQuote(tmp.getAbsolutePath()) + " " + DroidspacesBridge.shQuote(dstPath) +
                    " && chmod 0644 " + DroidspacesBridge.shQuote(dstPath) +
                    " && chcon u:object_r:apk_data_file:s0 " + DroidspacesBridge.shQuote(dstPath), 4000);
            File dst = new File(dstPath);
            return dst.isFile() ? dst : src;
        } catch (Throwable t) {
            Log.w(TAG, "prepareAdaptiveIcon failed for " + srcPath, t);
            return src;
        }
    }

    private static void addMapKey(StringBuilder sb, String rawKey, String nn) {
        if (rawKey == null) return;
        String k = rawKey.trim().toLowerCase(Locale.ROOT).replace(";", "").replace("=", "");
        if (k.length() < 2) return;
        sb.append(k).append('=').append(nn).append(';');
    }
}
