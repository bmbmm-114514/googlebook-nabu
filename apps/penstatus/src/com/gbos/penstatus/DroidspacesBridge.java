package com.gbos.penstatus;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.util.Base64;
import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Bridge between Googlebook OS (TabletSettingsActivity & LinuxActivity) and Droidspaces + BakaSU.
 * Handles container discovery, start/stop, PTY helper deployment, and a local 127.0.0.1 HTTP/WebSocket
 * server for xterm.js terminal tabs.
 */
final class DroidspacesBridge {
    static final String PKG_BAKASU = "com.resukisu.resukisu";
    static final String PKG_DROIDSPACES = "com.droidspaces.app";
    static final String PKG_ANLAND_SHELL = "com.anland.shell";
    static final String PKG_ANLAND_WAYLAND = "com.anlandnext";
    static final String DS_DIR = "/data/local/Droidspaces";
    static final String DS_BIN = DS_DIR + "/bin/droidspaces";
    static final String PTY_BIN = DS_DIR + "/bin/gbos-ds-pty";
    static final String PTY_FALLBACK = "/data/local/tmp/gbos-ds-pty";
    static final String HOST_TARGET = "__host__";
    static final String AWL_HOST_DIR = "/data/local/tmp/awl";
    static final String PREFS_NAME = "gbos_ds_mounts";

    /** Auto-detected Android user ID (e.g. 10 on Googlebook OS Desktop, 0 on single-user). */
    static int currentUserId() {
        return android.os.Process.myUid() / 100000;
    }

    static final class ContainerMounts {
        boolean gpuMode;
        boolean anlandMount;
        boolean storageMount;
        boolean appsMount;
        boolean appsMountRw;
        final List<String> otherMounts = new ArrayList<>();
    }

    static final class Container {
        final String name;
        boolean running;
        String ip = "";
        int pid = 0;

        Container(String name, boolean running) {
            this.name = name;
            this.running = running;
        }
    }

    static final class Status {
        boolean rootOk;
        boolean backendInstalled;
        boolean daemonRunning;
        String version = "";
        final List<Container> containers = new ArrayList<>();
    }

    static boolean isPackageInstalled(Context c, String pkg) {
        try {
            c.getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    static boolean launchApp(Context c, String pkg) {
        try {
            Intent i = c.getPackageManager().getLaunchIntentForPackage(pkg);
            if (i == null) return false;
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    static String suExec(String cmd, int timeoutMs) {
        Process p = null;
        try {
            p = new ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            InputStream in = p.getInputStream();
            long deadline = System.currentTimeMillis() + timeoutMs;
            byte[] buf = new byte[4096];
            while (true) {
                while (in.available() > 0) {
                    int n = in.read(buf);
                    if (n <= 0) break;
                    out.write(buf, 0, n);
                }
                try {
                    p.exitValue();
                    while (in.available() > 0) {
                        int n = in.read(buf);
                        if (n <= 0) break;
                        out.write(buf, 0, n);
                    }
                    break;
                } catch (IllegalThreadStateException running) {
                    if (System.currentTimeMillis() > deadline) {
                        p.destroyForcibly();
                        break;
                    }
                    try { Thread.sleep(25); } catch (InterruptedException ignored) { break; }
                }
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        } finally {
            if (p != null) {
                try { p.destroy(); } catch (Exception ignored) {}
            }
        }
    }

    static boolean hasRoot() {
        String r = suExec("id -u", 3000);
        return r != null && r.trim().equals("0");
    }

    /** Shell-safe single-quote escaping. */
    static String shQuote(String s) {
        return "'" + s.replace("'", "'\"'\"'") + "'";
    }

    /** Validates container name (prevents injection). */
    static boolean validName(String s) {
        return s != null && !s.isEmpty() && s.length() <= 128 && s.matches("[A-Za-z0-9._-]+");
    }

    /** Queries root, Droidspaces daemon, and all running + stopped containers in a single su call. */
    static Status queryStatus() {
        Status st = new Status();
        String script =
            "echo __UID__=$(id -u)\n" +
            "if [ -x " + DS_BIN + " ]; then\n" +
            "  echo __BIN__=1\n" +
            "  echo __VER__=$(" + DS_BIN + " version 2>/dev/null | head -n 1)\n" +
            "  if pidof droidspaces >/dev/null 2>&1; then echo __DAEMON__=1; else echo __DAEMON__=0; fi\n" +
            "  echo __SHOW_BEGIN__\n" +
            "  " + DS_BIN + " --json show 2>/dev/null\n" +
            "  echo __SHOW_END__\n" +
            "  echo __CONF_BEGIN__\n" +
            "  for f in " + DS_DIR + "/Containers/*/container.config " + DS_DIR + "/*/container.config; do\n" +
            "    [ -f \"$f\" ] || continue\n" +
            "    d=$(dirname \"$f\")\n" +
            "    n=$(grep -E '^name=' \"$f\" 2>/dev/null | head -n 1 | cut -d= -f2- | tr -d '\"\\r')\n" +
            "    [ -n \"$n\" ] || n=$(basename \"$d\")\n" +
            "    echo \"$n\"\n" +
            "  done\n" +
            "  echo __CONF_END__\n" +
            "else\n" +
            "  echo __BIN__=0\n" +
            "fi\n";
        String out = suExec(script, 5000);
        if (out == null) return st;

        StringBuilder showJson = new StringBuilder();
        List<String> confNames = new ArrayList<>();
        int mode = 0; // 1=show, 2=conf
        for (String line : out.split("\n")) {
            String t = line.trim();
            if (t.startsWith("__UID__=")) {
                st.rootOk = t.substring(8).equals("0");
            } else if (t.startsWith("__BIN__=")) {
                st.backendInstalled = t.substring(8).equals("1");
            } else if (t.startsWith("__VER__=")) {
                st.version = t.substring(8).trim();
            } else if (t.startsWith("__DAEMON__=")) {
                st.daemonRunning = t.substring(11).equals("1");
            } else if (t.equals("__SHOW_BEGIN__")) {
                mode = 1;
            } else if (t.equals("__SHOW_END__")) {
                mode = 0;
            } else if (t.equals("__CONF_BEGIN__")) {
                mode = 2;
            } else if (t.equals("__CONF_END__")) {
                mode = 0;
            } else if (mode == 1) {
                showJson.append(line);
            } else if (mode == 2 && validName(t)) {
                confNames.add(t);
            }
        }

        Map<String, Container> map = new LinkedHashMap<>();
        String js = showJson.toString().trim();
        int brace = js.indexOf('{');
        if (brace >= 0) {
            try {
                JSONObject o = new JSONObject(js.substring(brace));
                JSONArray arr = o.optJSONArray("running");
                if (arr != null) {
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject item = arr.optJSONObject(i);
                        if (item == null) continue;
                        String name = item.optString("name", "").trim();
                        if (name.isEmpty()) continue;
                        Container c = new Container(name, true);
                        c.pid = item.optInt("pid", 0);
                        c.ip = item.optString("ip", "");
                        map.put(name, c);
                    }
                }
            } catch (Exception ignored) { }
        }

        for (String name : confNames) {
            if (!map.containsKey(name)) {
                map.put(name, new Container(name, false));
            }
        }

        st.containers.addAll(map.values());
        Collections.sort(st.containers, (a, b) -> {
            if (a.running != b.running) return a.running ? -1 : 1;
            return a.name.compareToIgnoreCase(b.name);
        });
        return st;
    }

    static boolean startContainer(String name) {
        if (!validName(name)) return false;
        String r = suExec(DS_BIN + " --name=" + shQuote(name) + " start; echo __RC__=$?", 20000);
        return r != null && r.contains("__RC__=0");
    }

    static boolean stopContainer(String name) {
        if (!validName(name)) return false;
        String r = suExec(DS_BIN + " --name=" + shQuote(name) + " stop; echo __RC__=$?", 15000);
        return r != null && r.contains("__RC__=0");
    }

    static boolean restartContainer(String name) {
        if (!validName(name)) return false;
        String r = suExec(DS_BIN + " --name=" + shQuote(name) + " restart; echo __RC__=$?", 25000);
        return r != null && r.contains("__RC__=0");
    }

    static int getContainerPid(String name) {
        if (!validName(name)) return 0;
        String r = suExec(DS_BIN + " --name=" + shQuote(name) + " pid 2>/dev/null", 3000);
        if (r == null) return 0;
        try {
            int p = Integer.parseInt(r.trim().split("\\s+")[0]);
            return p > 0 ? p : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    static String configPathFor(String name) {
        return DS_DIR + "/Containers/" + name + "/container.config";
    }

    static ContainerMounts readContainerMounts(String name) {
        ContainerMounts m = new ContainerMounts();
        if (!validName(name)) return m;
        String cfg = configPathFor(name);
        String out = suExec("cat " + shQuote(cfg) + " 2>/dev/null", 4000);
        if (out == null) return m;
        for (String line : out.split("\n")) {
            String t = line.trim();
            if (t.startsWith("enable_gpu_mode=")) {
                m.gpuMode = t.substring(16).trim().equals("1");
            } else if (t.startsWith("bind_mounts=")) {
                String raw = t.substring(12).trim();
                if (raw.isEmpty()) continue;
                for (String entry : raw.split(",")) {
                    String e = entry.trim();
                    if (e.isEmpty()) continue;
                    String[] parts = e.split(":");
                    String dest = parts.length >= 2 ? parts[1] : "";
                    String opt = parts.length >= 3 ? parts[2] : "";
                    if (dest.equals("/run/anland")) {
                        m.anlandMount = true;
                    } else if (dest.equals("/mnt/android")) {
                        m.storageMount = true;
                    } else if (dest.equals("/mnt/android-apps")) {
                        m.appsMount = true;
                        m.appsMountRw = !"ro".equals(opt);
                    } else {
                        m.otherMounts.add(e);
                    }
                }
            }
        }
        return m;
    }

    static boolean saveContainerMounts(String name, ContainerMounts m, int userId) {
        if (!validName(name)) return false;
        String cfg = configPathFor(name);
        List<String> list = new ArrayList<>();
        if (m.anlandMount) list.add(AWL_HOST_DIR + ":/run/anland");
        if (m.storageMount) list.add("/data/media/" + userId + ":/mnt/android");
        if (m.appsMount) list.add("/data/user/" + userId + ":/mnt/android-apps" + (m.appsMountRw ? "" : ":ro"));
        for (String other : m.otherMounts) {
            if (!other.isEmpty()) list.add(other);
        }
        String bmVal = String.join(",", list);
        String gpuVal = m.gpuMode ? "1" : "0";
        String qCfg = shQuote(cfg);
        String qBm = shQuote("bind_mounts=" + bmVal);
        String cmd =
                "CFG=" + qCfg + "\n" +
                "[ -f \"$CFG\" ] || exit 1\n" +
                "TMP=\"$CFG.tmp.$$\"\n" +
                "grep -v -E '^(enable_gpu_mode|bind_mounts)=' \"$CFG\" > \"$TMP\"\n" +
                "echo 'enable_gpu_mode=" + gpuVal + "' >> \"$TMP\"\n" +
                (bmVal.isEmpty() ? "" : "printf '%s\\n' " + qBm + " >> \"$TMP\"\n") +
                "mv -f \"$TMP\" \"$CFG\" && echo __OK__";
        String res = suExec(cmd, 5000);
        return res != null && res.contains("__OK__");
    }

    static boolean restoreconApps(int userId) {
        String r = suExec("restorecon -RF /data/user/" + userId + " 2>/dev/null; echo __OK__", 30000);
        return r != null && r.contains("__OK__");
    }

    static boolean isFilesVisible(Context ctx, String name) {
        return ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean("files_vis_" + name, true);
    }

    static void setFilesVisible(Context ctx, String name, boolean visible) {
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putBoolean("files_vis_" + name, visible).apply();
        try {
            ctx.getContentResolver().notifyChange(
                    android.provider.DocumentsContract.buildRootsUri(DroidspacesDocumentsProvider.AUTHORITY), null);
        } catch (Exception ignored) { }
    }

    static boolean isAutoTemplateEnabled(Context ctx) {
        return ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean("auto_template", true);
    }

    static void setAutoTemplateEnabled(Context ctx, boolean enabled) {
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putBoolean("auto_template", enabled).apply();
    }

    /** Automatically applies default mounts once to any newly discovered container. */
    static boolean applyAutoTemplateIfNew(Context ctx, List<Container> containers) {
        if (!isAutoTemplateEnabled(ctx) || containers == null || containers.isEmpty()) return false;
        android.content.SharedPreferences sp = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        int uid = currentUserId();
        boolean changed = false;
        for (Container c : containers) {
            String seenKey = "tpl_seen_" + c.name;
            if (sp.getBoolean(seenKey, false)) continue;
            ContainerMounts cm = readContainerMounts(c.name);
            if (!cm.anlandMount && !cm.storageMount && !cm.appsMount) {
                cm.gpuMode = true;
                cm.anlandMount = true;
                cm.storageMount = true;
                cm.appsMount = true;
                cm.appsMountRw = false;
                if (saveContainerMounts(c.name, cm, uid)) changed = true;
            }
            sp.edit().putBoolean(seenKey, true).apply();
        }
        return changed;
    }

    static boolean openLinuxFilesRoot(Context ctx) {
        try {
            android.net.Uri uri = android.provider.DocumentsContract.buildRootUri(
                    DroidspacesDocumentsProvider.AUTHORITY, "ds_root");
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(uri, android.provider.DocumentsContract.Root.MIME_TYPE_ITEM);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            return true;
        } catch (Exception e) {
            try {
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(i);
                return true;
            } catch (Exception e2) {
                return false;
            }
        }
    }

    /** Extracts gbos-ds-pty from APK assets and installs it via su so root can execute it. */
    static String ensurePtyBinary(Context ctx) {
        try {
            File local = new File(ctx.getCacheDir(), "gbos-ds-pty");
            byte[] assetBytes;
            try (InputStream in = ctx.getAssets().open("term/gbos-ds-pty")) {
                assetBytes = in.readAllBytes();
            }
            if (!local.isFile() || local.length() != assetBytes.length) {
                try (FileOutputStream out = new FileOutputStream(local)) {
                    out.write(assetBytes);
                }
            }
            String src = shQuote(local.getAbsolutePath());
            String cmd =
                "TARGET=" + PTY_BIN + "\n" +
                "[ -d " + DS_DIR + "/bin ] || TARGET=" + PTY_FALLBACK + "\n" +
                "if [ ! -x \"$TARGET\" ] || [ \"$(stat -c %s \"$TARGET\" 2>/dev/null)\" != \"" + assetBytes.length + "\" ]; then\n" +
                "  cp " + src + " \"$TARGET.tmp\" && chmod 0755 \"$TARGET.tmp\" && mv \"$TARGET.tmp\" \"$TARGET\"\n" +
                "fi\n" +
                "echo \"$TARGET\"";
            String res = suExec(cmd, 5000);
            if (res != null) {
                for (String line : res.split("\n")) {
                    String t = line.trim();
                    if (t.startsWith("/")) return t;
                }
            }
        } catch (Exception ignored) { }
        return null;
    }

    // ---------------------------------------------------------------- embedded 127.0.0.1 HTTP + WebSocket server
    static final class TermServer {
        private static TermServer instance;
        private final Context appCtx;
        private final ServerSocket server;
        private final String token;
        private volatile boolean alive = true;
        private volatile String ptyPath;

        static synchronized TermServer get(Context ctx) throws IOException {
            if (instance == null || !instance.alive || instance.server.isClosed()) {
                instance = new TermServer(ctx.getApplicationContext());
            }
            return instance;
        }

        private TermServer(Context ctx) throws IOException {
            this.appCtx = ctx;
            this.server = new ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"));
            byte[] rnd = new byte[16];
            new SecureRandom().nextBytes(rnd);
            StringBuilder sb = new StringBuilder();
            for (byte b : rnd) sb.append(String.format("%02x", b));
            this.token = sb.toString();
            Thread acceptThread = new Thread(this::acceptLoop, "gbos-term-srv");
            acceptThread.setDaemon(true);
            acceptThread.start();
        }

        int port() { return server.getLocalPort(); }
        String token() { return token; }

        String urlFor(String target) {
            try {
                return "http://127.0.0.1:" + port() + "/?token=" + token
                        + "&target=" + java.net.URLEncoder.encode(target, "UTF-8");
            } catch (Exception e) {
                return "http://127.0.0.1:" + port() + "/?token=" + token + "&target=__host__";
            }
        }

        private void acceptLoop() {
            while (alive && !server.isClosed()) {
                try {
                    Socket s = server.accept();
                    Thread t = new Thread(() -> handleClient(s), "gbos-term-cli");
                    t.setDaemon(true);
                    t.start();
                } catch (IOException e) {
                    if (!alive) break;
                }
            }
        }

        private void handleClient(Socket s) {
            try {
                s.setTcpNoDelay(true);
                BufferedInputStream in = new BufferedInputStream(s.getInputStream());
                OutputStream out = s.getOutputStream();

                String reqLine = readLine(in);
                if (reqLine == null || reqLine.isEmpty()) { s.close(); return; }
                String[] parts = reqLine.split(" ");
                if (parts.length < 2) { s.close(); return; }
                String uri = parts[1];

                Map<String, String> headers = new HashMap<>();
                String line;
                while ((line = readLine(in)) != null && !line.isEmpty()) {
                    int idx = line.indexOf(':');
                    if (idx > 0) headers.put(line.substring(0, idx).trim().toLowerCase(), line.substring(idx + 1).trim());
                }

                String path = uri;
                String query = "";
                int q = uri.indexOf('?');
                if (q >= 0) { path = uri.substring(0, q); query = uri.substring(q + 1); }

                if (path.equals("/ws")) {
                    handleWebSocket(s, in, out, headers, parseQuery(query));
                    return;
                }

                String assetName = null;
                String mime = "text/plain";
                boolean cacheable = false;
                if (path.equals("/") || path.equals("/index.html")) {
                    assetName = "term/index.html"; mime = "text/html; charset=utf-8";
                } else if (path.equals("/xterm.js")) {
                    assetName = "term/xterm.js"; mime = "application/javascript; charset=utf-8";
                } else if (path.equals("/addon-fit.js")) {
                    assetName = "term/addon-fit.js"; mime = "application/javascript; charset=utf-8";
                } else if (path.equals("/xterm.css")) {
                    assetName = "term/xterm.css"; mime = "text/css; charset=utf-8";
                } else if (path.equals("/MapleMono-NF-CN-Regular.woff2")) {
                    assetName = "term/MapleMono-NF-CN-Regular.woff2"; mime = "font/woff2"; cacheable = true;
                }

                if (assetName == null) {
                    out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                    out.flush();
                    s.close();
                    return;
                }

                byte[] body;
                try (InputStream ain = appCtx.getAssets().open(assetName)) {
                    body = ain.readAllBytes();
                }
                String hdr = "HTTP/1.1 200 OK\r\nContent-Type: " + mime + "\r\nContent-Length: " + body.length
                        + "\r\nCache-Control: " + (cacheable ? "public, max-age=31536000" : "no-store")
                        + "\r\nConnection: close\r\n\r\n";
                out.write(hdr.getBytes(StandardCharsets.US_ASCII));
                out.write(body);
                out.flush();
                s.close();
            } catch (Exception e) {
                try { s.close(); } catch (Exception ignored) {}
            }
        }

        private void handleWebSocket(Socket s, BufferedInputStream in, OutputStream out,
                                     Map<String, String> headers, Map<String, String> q) throws Exception {
            if (!token.equals(q.get("token"))) {
                out.write("HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                out.flush();
                s.close();
                return;
            }
            String wsKey = headers.get("sec-websocket-key");
            if (wsKey == null) { s.close(); return; }

            String accept = Base64.encodeToString(
                    MessageDigest.getInstance("SHA-1").digest(
                            (wsKey + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes(StandardCharsets.US_ASCII)),
                    Base64.NO_WRAP);
            String resp = "HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                    + "Sec-WebSocket-Accept: " + accept + "\r\n\r\n";
            out.write(resp.getBytes(StandardCharsets.US_ASCII));
            out.flush();

            String target = q.get("target");
            if (target == null || (!target.equals(HOST_TARGET) && !validName(target))) target = HOST_TARGET;
            String user = q.get("user");
            if (user != null && !validName(user)) user = "";
            int cols = parseInt(q.get("cols"), 80);
            int rows = parseInt(q.get("rows"), 24);

            if (ptyPath == null) ptyPath = ensurePtyBinary(appCtx);
            if (ptyPath == null) {
                sendWsBinary(out, "\r\n\033[1;31m[错误]\033[0m 无法获取 Root 权限或部署 PTY 桥接器。\r\n请在 BakaSU 管理器中授予「设备助手」Root 权限。\r\n".getBytes(StandardCharsets.UTF_8));
                s.close();
                return;
            }

            String cmd = shQuote(ptyPath) + " " + cols + " " + rows + " " + shQuote(target)
                    + (user != null && !user.isEmpty() ? " " + shQuote(user) : "");
            Process proc = new ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start();
            OutputStream pIn = proc.getOutputStream();
            InputStream pOut = proc.getInputStream();

            final Object wsLock = new Object();
            Thread pumpOut = new Thread(() -> {
                byte[] buf = new byte[4096];
                try {
                    int n;
                    while ((n = pOut.read(buf)) > 0) {
                        byte[] chunk = new byte[n];
                        System.arraycopy(buf, 0, chunk, 0, n);
                        synchronized (wsLock) { sendWsBinary(out, chunk); }
                    }
                } catch (Exception ignored) { }
                finally {
                    try { s.close(); } catch (Exception ignored) {}
                }
            }, "gbos-pty-out");
            pumpOut.setDaemon(true);
            pumpOut.start();

            try {
                while (!s.isClosed()) {
                    byte[] payload = readWsFrame(in, out, wsLock);
                    if (payload == null) break;
                    if (payload.length == 0) continue;
                    byte type = payload[0];
                    if (type == '0' && payload.length > 1) {
                        int len = payload.length - 1;
                        int off = 1;
                        while (len > 0) {
                            int chunk = Math.min(len, 8192);
                            pIn.write(0x00);
                            pIn.write((chunk >> 8) & 0xff);
                            pIn.write(chunk & 0xff);
                            pIn.write(payload, off, chunk);
                            off += chunk;
                            len -= chunk;
                        }
                        pIn.flush();
                    } else if (type == '1' && payload.length > 1) {
                        String sz = new String(payload, 1, payload.length - 1, StandardCharsets.US_ASCII);
                        String[] cr = sz.split(",");
                        if (cr.length == 2) {
                            int nc = parseInt(cr[0], 80);
                            int nr = parseInt(cr[1], 24);
                            pIn.write(0x01);
                            pIn.write((nc >> 8) & 0xff);
                            pIn.write(nc & 0xff);
                            pIn.write((nr >> 8) & 0xff);
                            pIn.write(nr & 0xff);
                            pIn.flush();
                        }
                    }
                }
            } finally {
                try { pIn.close(); } catch (Exception ignored) {}
                try { proc.destroy(); } catch (Exception ignored) {}
                try { s.close(); } catch (Exception ignored) {}
            }
        }

        private static void sendWsBinary(OutputStream out, byte[] data) throws IOException {
            out.write(0x82); // FIN + binary frame
            int len = data.length;
            if (len < 126) {
                out.write(len);
            } else if (len < 65536) {
                out.write(126);
                out.write((len >> 8) & 0xff);
                out.write(len & 0xff);
            } else {
                out.write(127);
                for (int i = 7; i >= 0; i--) out.write((len >> (8 * i)) & 0xff);
            }
            out.write(data);
            out.flush();
        }

        private static byte[] readWsFrame(InputStream in, OutputStream out, Object wsLock) throws IOException {
            while (true) {
                int b1 = in.read();
                if (b1 < 0) return null;
                int b2 = in.read();
                if (b2 < 0) return null;
                int opcode = b1 & 0x0f;
                boolean masked = (b2 & 0x80) != 0;
                long len = b2 & 0x7f;
                if (len == 126) {
                    int h1 = in.read(), h2 = in.read();
                    if (h1 < 0 || h2 < 0) return null;
                    len = ((h1 & 0xff) << 8) | (h2 & 0xff);
                } else if (len == 127) {
                    len = 0;
                    for (int i = 0; i < 8; i++) {
                        int x = in.read();
                        if (x < 0) return null;
                        len = (len << 8) | (x & 0xff);
                    }
                }
                if (len > 4 * 1024 * 1024) return null;
                byte[] mask = new byte[4];
                if (masked && !readFully(in, mask)) return null;
                byte[] data = new byte[(int) len];
                if (len > 0 && !readFully(in, data)) return null;
                if (masked) {
                    for (int i = 0; i < data.length; i++) data[i] ^= mask[i & 3];
                }
                if (opcode == 8) return null; // close
                if (opcode == 9) { // ping -> pong
                    synchronized (wsLock) {
                        out.write(0x8a);
                        out.write(Math.min(125, data.length));
                        if (data.length > 0) out.write(data, 0, Math.min(125, data.length));
                        out.flush();
                    }
                    continue;
                }
                if (opcode == 10) continue; // pong
                return data;
            }
        }

        private static boolean readFully(InputStream in, byte[] buf) throws IOException {
            int off = 0;
            while (off < buf.length) {
                int n = in.read(buf, off, buf.length - off);
                if (n <= 0) return false;
                off += n;
            }
            return true;
        }

        private static String readLine(InputStream in) throws IOException {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            int prev = -1, c;
            while ((c = in.read()) != -1) {
                if (c == '\n') {
                    byte[] b = baos.toByteArray();
                    int n = (b.length > 0 && prev == '\r') ? b.length - 1 : b.length;
                    return new String(b, 0, n, StandardCharsets.US_ASCII);
                }
                baos.write(c);
                prev = c;
            }
            return baos.size() == 0 ? null : new String(baos.toByteArray(), StandardCharsets.US_ASCII);
        }

        private static Map<String, String> parseQuery(String q) {
            Map<String, String> m = new HashMap<>();
            if (q == null || q.isEmpty()) return m;
            for (String kv : q.split("&")) {
                int eq = kv.indexOf('=');
                try {
                    if (eq > 0) m.put(URLDecoder.decode(kv.substring(0, eq), "UTF-8"),
                            URLDecoder.decode(kv.substring(eq + 1), "UTF-8"));
                } catch (Exception ignored) {}
            }
            return m;
        }

        private static int parseInt(String s, int def) {
            try { return Integer.parseInt(s.trim()); } catch (Exception e) { return def; }
        }
    }
}
