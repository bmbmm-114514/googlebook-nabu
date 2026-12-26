package com.gbos.penstatus;

import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract.Document;
import android.provider.DocumentsContract.Root;
import android.provider.DocumentsProvider;
import android.webkit.MimeTypeMap;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Storage Access Framework (SAF) DocumentsProvider exposing Droidspaces Linux containers
 * directly in the system Files app sidebar ("Linux 容器文件") without touching Linux permissions
 * or triggering Android MediaStore indexing.
 *
 * Document ID scheme:
 *   "root"                  -> Top-level list of visible containers
 *   "c:<name>"              -> Container entry (shows quick shortcuts /home and /)
 *   "p:<name>:<absPath>"    -> Real file or directory inside /proc/<pid>/root<absPath>
 *   "stopped:<name>"        -> Informational placeholder when container is stopped
 */
public class DroidspacesDocumentsProvider extends DocumentsProvider {
    public static final String AUTHORITY = "com.gbos.devicehelper.droidspaces.documents";
    private static final String ROOT_ID = "ds_root";
    private static final String DOC_ROOT = "root";

    private static final String[] DEFAULT_ROOT_PROJECTION = {
            Root.COLUMN_ROOT_ID,
            Root.COLUMN_MIME_TYPES,
            Root.COLUMN_FLAGS,
            Root.COLUMN_ICON,
            Root.COLUMN_TITLE,
            Root.COLUMN_SUMMARY,
            Root.COLUMN_DOCUMENT_ID,
    };

    private static final String[] DEFAULT_DOC_PROJECTION = {
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_LAST_MODIFIED,
            Document.COLUMN_FLAGS,
            Document.COLUMN_SIZE,
            Document.COLUMN_SUMMARY,
    };

    private Handler ioHandler;

    @Override
    public boolean onCreate() {
        HandlerThread ht = new HandlerThread("gbos-ds-saf");
        ht.start();
        ioHandler = new Handler(ht.getLooper());
        return true;
    }

    private boolean isZh() {
        Context c = getContext();
        return c != null && ZhLoc.isZh(c);
    }

    @Override
    public Cursor queryRoots(String[] projection) {
        String[] cols = projection != null ? projection : DEFAULT_ROOT_PROJECTION;
        MatrixCursor result = new MatrixCursor(cols);
        Context ctx = getContext();
        if (ctx == null) return result;

        boolean zh = isZh();
        MatrixCursor.RowBuilder row = result.newRow();
        row.add(Root.COLUMN_ROOT_ID, ROOT_ID);
        row.add(Root.COLUMN_DOCUMENT_ID, DOC_ROOT);
        row.add(Root.COLUMN_TITLE, zh ? "Linux 容器文件" : "Linux Containers");
        row.add(Root.COLUMN_SUMMARY, zh ? "Droidspaces 全盘读写" : "Droidspaces rootfs");
        row.add(Root.COLUMN_FLAGS,
                Root.FLAG_SUPPORTS_CREATE | Root.FLAG_LOCAL_ONLY | Root.FLAG_SUPPORTS_IS_CHILD);
        row.add(Root.COLUMN_MIME_TYPES, "*/*");
        row.add(Root.COLUMN_ICON, R.drawable.ic_x_linux);
        return result;
    }

    @Override
    public boolean isChildDocument(String parentDocumentId, String documentId) {
        if (parentDocumentId == null || documentId == null) return false;
        if (DOC_ROOT.equals(parentDocumentId)) return !DOC_ROOT.equals(documentId);
        if (parentDocumentId.startsWith("c:")) {
            String name = parentDocumentId.substring(2);
            return documentId.startsWith("p:" + name + ":") || documentId.equals("stopped:" + name);
        }
        if (parentDocumentId.startsWith("p:") && documentId.startsWith("p:")) {
            int p1 = parentDocumentId.indexOf(':', 2);
            int p2 = documentId.indexOf(':', 2);
            if (p1 < 0 || p2 < 0) return false;
            String n1 = parentDocumentId.substring(2, p1);
            String n2 = documentId.substring(2, p2);
            if (!n1.equals(n2)) return false;
            String path1 = normalizePath(parentDocumentId.substring(p1 + 1));
            String path2 = normalizePath(documentId.substring(p2 + 1));
            if (path1.equals("/")) return path2.startsWith("/");
            return path2.equals(path1) || path2.startsWith(path1 + "/");
        }
        return false;
    }

    @Override
    public Cursor queryDocument(String documentId, String[] projection) throws FileNotFoundException {
        String[] cols = projection != null ? projection : DEFAULT_DOC_PROJECTION;
        MatrixCursor cursor = new MatrixCursor(cols);
        boolean zh = isZh();

        if (DOC_ROOT.equals(documentId)) {
            addRow(cursor, DOC_ROOT, Document.MIME_TYPE_DIR,
                    zh ? "Linux 容器文件" : "Linux Containers",
                    System.currentTimeMillis(), 0, 0, null);
            return cursor;
        }
        if (documentId.startsWith("c:")) {
            String name = documentId.substring(2);
            validateName(name);
            int pid = DroidspacesBridge.getContainerPid(name);
            addRow(cursor, documentId, Document.MIME_TYPE_DIR, name,
                    System.currentTimeMillis(), 0, 0,
                    pid > 0 ? (zh ? "运行中 · PID " + pid : "Running · PID " + pid)
                            : (zh ? "已停止" : "Stopped"));
            return cursor;
        }
        if (documentId.startsWith("stopped:")) {
            String name = documentId.substring(8);
            addRow(cursor, documentId, "text/plain",
                    zh ? "容器「" + name + "」未运行（请在平板设置 → Linux 中启动）"
                       : "Container '" + name + "' is stopped",
                    System.currentTimeMillis(), 0, 0, null);
            return cursor;
        }
        if (documentId.startsWith("p:")) {
            ParsedPath pp = parsePathDoc(documentId);
            int pid = requirePid(pp.name);
            String hostPath = hostPath(pid, pp.path);
            String out = DroidspacesBridge.suExec(
                    "P=" + DroidspacesBridge.shQuote(hostPath) + "\n" +
                    "if [ ! -e \"$P\" ] && [ ! -L \"$P\" ]; then echo __MISSING__; exit 0; fi\n" +
                    "if [ -d \"$P\" ]; then T=D; S=0; else T=F; S=$(stat -L -c %s \"$P\" 2>/dev/null || echo 0); fi\n" +
                    "M=$(stat -L -c %Y \"$P\" 2>/dev/null || echo 0)\n" +
                    "printf '%s\\t%s\\t%s\\n' \"$T\" \"$S\" \"$M\"", 5000);
            if (out == null || out.trim().equals("__MISSING__") || out.trim().isEmpty()) {
                throw new FileNotFoundException("Not found: " + documentId);
            }
            String[] parts = out.trim().split("\t");
            boolean isDir = parts.length > 0 && "D".equals(parts[0]);
            long size = parts.length > 1 ? parseLong(parts[1], 0) : 0;
            long mtime = parts.length > 2 ? parseLong(parts[2], 0) * 1000L : System.currentTimeMillis();
            String disp = displayNameFor(pp.path, zh);
            String mime = isDir ? Document.MIME_TYPE_DIR : guessMime(disp);
            int flags = isDir
                    ? (Document.FLAG_DIR_SUPPORTS_CREATE | Document.FLAG_SUPPORTS_DELETE | Document.FLAG_SUPPORTS_RENAME)
                    : (Document.FLAG_SUPPORTS_WRITE | Document.FLAG_SUPPORTS_DELETE | Document.FLAG_SUPPORTS_RENAME);
            if ("/".equals(pp.path)) flags = Document.FLAG_DIR_SUPPORTS_CREATE;
            addRow(cursor, documentId, mime, disp, mtime, flags, size, null);
            return cursor;
        }
        throw new FileNotFoundException("Unknown documentId: " + documentId);
    }

    @Override
    public Cursor queryChildDocuments(String parentDocumentId, String[] projection, String sortOrder)
            throws FileNotFoundException {
        String[] cols = projection != null ? projection : DEFAULT_DOC_PROJECTION;
        MatrixCursor cursor = new MatrixCursor(cols);
        Context ctx = getContext();
        boolean zh = isZh();

        if (DOC_ROOT.equals(parentDocumentId)) {
            DroidspacesBridge.Status st = DroidspacesBridge.queryStatus();
            for (DroidspacesBridge.Container c : st.containers) {
                if (ctx != null && !DroidspacesBridge.isFilesVisible(ctx, c.name)) continue;
                String sum = c.running
                        ? (zh ? "运行中 · PID " + c.pid : "Running · PID " + c.pid)
                        : (zh ? "已停止（请先启动容器）" : "Stopped");
                addRow(cursor, "c:" + c.name, Document.MIME_TYPE_DIR, c.name,
                        System.currentTimeMillis(), 0, 0, sum);
            }
            return cursor;
        }

        if (parentDocumentId.startsWith("c:")) {
            String name = parentDocumentId.substring(2);
            validateName(name);
            int pid = DroidspacesBridge.getContainerPid(name);
            if (pid <= 0) {
                addRow(cursor, "stopped:" + name, "text/plain",
                        zh ? "容器未运行 — 请在「平板设置 → Linux」启动"
                           : "Container stopped — start in Tablet settings",
                        System.currentTimeMillis(), 0, 0, null);
                return cursor;
            }
            long now = System.currentTimeMillis();
            addRow(cursor, "p:" + name + ":/home", Document.MIME_TYPE_DIR,
                    zh ? "主目录 (/home)" : "Home (/home)",
                    now, Document.FLAG_DIR_SUPPORTS_CREATE, 0,
                    zh ? "用户目录与桌面配置" : "User home directories");
            addRow(cursor, "p:" + name + ":/", Document.MIME_TYPE_DIR,
                    zh ? "系统根目录 (/)" : "Root filesystem (/)",
                    now, Document.FLAG_DIR_SUPPORTS_CREATE, 0,
                    zh ? "完整 Linux 根文件系统" : "Full Linux rootfs");
            return cursor;
        }

        if (parentDocumentId.startsWith("p:")) {
            ParsedPath pp = parsePathDoc(parentDocumentId);
            int pid = requirePid(pp.name);
            String hostDir = hostPath(pid, pp.path);
            String cmd =
                    "D=" + DroidspacesBridge.shQuote(hostDir) + "\n" +
                    "[ -d \"$D\" ] || exit 0\n" +
                    "cd \"$D\" 2>/dev/null || exit 0\n" +
                    "for f in * .[!.]* ..?*; do\n" +
                    "  [ -e \"$f\" ] || [ -L \"$f\" ] || continue\n" +
                    "  if [ -d \"$f\" ]; then\n" +
                    "    T=D; S=0\n" +
                    "  else\n" +
                    "    T=F; S=$(stat -L -c %s \"$f\" 2>/dev/null || echo 0)\n" +
                    "  fi\n" +
                    "  M=$(stat -L -c %Y \"$f\" 2>/dev/null || echo 0)\n" +
                    "  printf '%s\\t%s\\t%s\\t%s\\n' \"$T\" \"$S\" \"$M\" \"$f\"\n" +
                    "done";
            String out = DroidspacesBridge.suExec(cmd, 15000);
            if (out == null || out.isEmpty()) return cursor;

            List<Entry> entries = new ArrayList<>();
            for (String line : out.split("\n")) {
                if (line.isEmpty()) continue;
                String[] parts = line.split("\t", 4);
                if (parts.length < 4) continue;
                boolean isDir = "D".equals(parts[0]);
                long size = parseLong(parts[1], 0);
                long mtime = parseLong(parts[2], 0) * 1000L;
                String fname = parts[3];
                if (fname.isEmpty() || ".".equals(fname) || "..".equals(fname)) continue;
                entries.add(new Entry(isDir, size, mtime, fname));
            }
            Collections.sort(entries, (a, b) -> {
                if (a.isDir != b.isDir) return a.isDir ? -1 : 1;
                return a.name.compareToIgnoreCase(b.name);
            });
            for (Entry e : entries) {
                String childPath = pp.path.equals("/") ? ("/" + e.name) : (pp.path + "/" + e.name);
                String childId = "p:" + pp.name + ":" + childPath;
                String mime = e.isDir ? Document.MIME_TYPE_DIR : guessMime(e.name);
                int flags = e.isDir
                        ? (Document.FLAG_DIR_SUPPORTS_CREATE | Document.FLAG_SUPPORTS_DELETE | Document.FLAG_SUPPORTS_RENAME)
                        : (Document.FLAG_SUPPORTS_WRITE | Document.FLAG_SUPPORTS_DELETE | Document.FLAG_SUPPORTS_RENAME);
                addRow(cursor, childId, mime, e.name, e.mtime, flags, e.size, null);
            }
            return cursor;
        }
        return cursor;
    }

    @Override
    public ParcelFileDescriptor openDocument(String documentId, String mode, CancellationSignal signal)
            throws FileNotFoundException {
        if (!documentId.startsWith("p:")) {
            throw new FileNotFoundException("Not a file: " + documentId);
        }
        ParsedPath pp = parsePathDoc(documentId);
        int pid = requirePid(pp.name);
        String target = hostPath(pid, pp.path);

        Context ctx = getContext();
        if (ctx == null) throw new FileNotFoundException("No context");
        File cacheDir = new File(ctx.getCacheDir(), "saf_tmp");
        if (!cacheDir.exists()) cacheDir.mkdirs();

        final boolean writeMode = mode != null && (mode.contains("w") || mode.contains("t") || mode.contains("a"));
        final boolean truncate = mode != null && mode.contains("t");
        final File tmp;
        try {
            tmp = File.createTempFile("ds_", ".bin", cacheDir);
            tmp.setReadable(true, false);
            tmp.setWritable(true, false);
        } catch (IOException e) {
            throw new FileNotFoundException("Cache temp failed: " + e.getMessage());
        }

        if (!truncate) {
            String cpCmd = "T=" + DroidspacesBridge.shQuote(target) + "; TMP=" + DroidspacesBridge.shQuote(tmp.getAbsolutePath()) +
                    "; if [ -f \"$T\" ]; then cat \"$T\" > \"$TMP\" && echo __OK__; elif [ -e \"$T\" ]; then echo __NOTFILE__; else echo __NEW__; fi";
            String res = DroidspacesBridge.suExec(cpCmd, 60000);
            if (res == null || res.contains("__NOTFILE__")) {
                tmp.delete();
                throw new FileNotFoundException("Cannot read " + documentId);
            }
            if (!writeMode && res.contains("__NEW__")) {
                tmp.delete();
                throw new FileNotFoundException("File not found: " + documentId);
            }
        }

        int accessMode = ParcelFileDescriptor.parseMode(mode == null ? "r" : mode);
        try {
            return ParcelFileDescriptor.open(tmp, accessMode, ioHandler, err -> {
                try {
                    if (writeMode && err == null && tmp.exists()) {
                        // Use redirection (cat > target) to preserve existing Linux owner/permissions!
                        String wbCmd = "cat " + DroidspacesBridge.shQuote(tmp.getAbsolutePath())
                                + " > " + DroidspacesBridge.shQuote(target);
                        DroidspacesBridge.suExec(wbCmd, 60000);
                    }
                } finally {
                    tmp.delete();
                }
            });
        } catch (IOException e) {
            tmp.delete();
            throw new FileNotFoundException("Open failed: " + e.getMessage());
        }
    }

    @Override
    public String createDocument(String parentDocumentId, String mimeType, String displayName)
            throws FileNotFoundException {
        if (!parentDocumentId.startsWith("p:")) {
            throw new FileNotFoundException("Cannot create under: " + parentDocumentId);
        }
        if (displayName == null || displayName.isEmpty() || displayName.contains("/") || displayName.equals(".") || displayName.equals("..")) {
            throw new FileNotFoundException("Invalid name: " + displayName);
        }
        ParsedPath pp = parsePathDoc(parentDocumentId);
        int pid = requirePid(pp.name);
        String childPath = pp.path.equals("/") ? ("/" + displayName) : (pp.path + "/" + displayName);
        String target = hostPath(pid, childPath);

        boolean isDir = Document.MIME_TYPE_DIR.equals(mimeType);
        String cmd = (isDir ? "mkdir -p " : ": > ") + DroidspacesBridge.shQuote(target) + " && echo __OK__";
        String res = DroidspacesBridge.suExec(cmd, 10000);
        if (res == null || !res.contains("__OK__")) {
            throw new FileNotFoundException("Create failed: " + childPath);
        }
        return "p:" + pp.name + ":" + childPath;
    }

    @Override
    public void deleteDocument(String documentId) throws FileNotFoundException {
        if (!documentId.startsWith("p:")) {
            throw new FileNotFoundException("Cannot delete: " + documentId);
        }
        ParsedPath pp = parsePathDoc(documentId);
        if ("/".equals(pp.path) || "/home".equals(pp.path)) {
            throw new FileNotFoundException("Protected system directory: " + pp.path);
        }
        int pid = requirePid(pp.name);
        String target = hostPath(pid, pp.path);
        String res = DroidspacesBridge.suExec("rm -rf " + DroidspacesBridge.shQuote(target) + " && echo __OK__", 20000);
        if (res == null || !res.contains("__OK__")) {
            throw new FileNotFoundException("Delete failed: " + documentId);
        }
    }

    @Override
    public void removeDocument(String documentId, String parentDocumentId) throws FileNotFoundException {
        deleteDocument(documentId);
    }

    @Override
    public String renameDocument(String documentId, String displayName) throws FileNotFoundException {
        if (!documentId.startsWith("p:")) {
            throw new FileNotFoundException("Cannot rename: " + documentId);
        }
        if (displayName == null || displayName.isEmpty() || displayName.contains("/") || displayName.equals(".") || displayName.equals("..")) {
            throw new FileNotFoundException("Invalid name: " + displayName);
        }
        ParsedPath pp = parsePathDoc(documentId);
        if ("/".equals(pp.path)) throw new FileNotFoundException("Cannot rename /");
        int pid = requirePid(pp.name);
        int slash = pp.path.lastIndexOf('/');
        String parent = slash <= 0 ? "/" : pp.path.substring(0, slash);
        String newPath = parent.equals("/") ? ("/" + displayName) : (parent + "/" + displayName);
        String src = hostPath(pid, pp.path);
        String dst = hostPath(pid, newPath);
        String res = DroidspacesBridge.suExec(
                "mv " + DroidspacesBridge.shQuote(src) + " " + DroidspacesBridge.shQuote(dst) + " && echo __OK__", 10000);
        if (res == null || !res.contains("__OK__")) {
            throw new FileNotFoundException("Rename failed");
        }
        return "p:" + pp.name + ":" + newPath;
    }

    // ---------------------------------------------------------------- helpers

    private static final class ParsedPath {
        final String name;
        final String path;
        ParsedPath(String name, String path) { this.name = name; this.path = path; }
    }

    private static final class Entry {
        final boolean isDir;
        final long size;
        final long mtime;
        final String name;
        Entry(boolean isDir, long size, long mtime, String name) {
            this.isDir = isDir; this.size = size; this.mtime = mtime; this.name = name;
        }
    }

    private static void validateName(String name) throws FileNotFoundException {
        if (!DroidspacesBridge.validName(name)) {
            throw new FileNotFoundException("Invalid container: " + name);
        }
    }

    private static ParsedPath parsePathDoc(String docId) throws FileNotFoundException {
        int colon = docId.indexOf(':', 2);
        if (colon < 0) throw new FileNotFoundException("Malformed docId: " + docId);
        String name = docId.substring(2, colon);
        validateName(name);
        String path = normalizePath(docId.substring(colon + 1));
        return new ParsedPath(name, path);
    }

    private static String normalizePath(String raw) {
        if (raw == null || raw.isEmpty()) return "/";
        List<String> parts = new ArrayList<>();
        for (String seg : raw.split("/")) {
            if (seg.isEmpty() || ".".equals(seg)) continue;
            if ("..".equals(seg)) {
                if (!parts.isEmpty()) parts.remove(parts.size() - 1);
            } else {
                parts.add(seg);
            }
        }
        if (parts.isEmpty()) return "/";
        StringBuilder sb = new StringBuilder();
        for (String p : parts) sb.append('/').append(p);
        return sb.toString();
    }

    private static int requirePid(String name) throws FileNotFoundException {
        int pid = DroidspacesBridge.getContainerPid(name);
        if (pid <= 0) throw new FileNotFoundException("Container not running: " + name);
        return pid;
    }

    private static String hostPath(int pid, String containerPath) {
        String clean = normalizePath(containerPath);
        return "/proc/" + pid + "/root" + (clean.equals("/") ? "" : clean);
    }

    private static String displayNameFor(String path, boolean zh) {
        if ("/".equals(path)) return zh ? "系统根目录 (/)" : "Root (/)";
        int idx = path.lastIndexOf('/');
        return idx >= 0 ? path.substring(idx + 1) : path;
    }

    private static String guessMime(String name) {
        int dot = name.lastIndexOf('.');
        if (dot > 0 && dot < name.length() - 1) {
            String ext = name.substring(dot + 1).toLowerCase(Locale.ROOT);
            String m = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
            if (m != null) return m;
            if (ext.equals("md") || ext.equals("conf") || ext.equals("cfg") || ext.equals("sh")
                    || ext.equals("py") || ext.equals("java") || ext.equals("c") || ext.equals("h")
                    || ext.equals("json") || ext.equals("yaml") || ext.equals("yml") || ext.equals("toml")
                    || ext.equals("log") || ext.equals("desktop") || ext.equals("service")) {
                return "text/plain";
            }
        }
        return "application/octet-stream";
    }

    private static long parseLong(String s, long def) {
        try { return Long.parseLong(s.trim()); } catch (Exception e) { return def; }
    }

    private static void addRow(MatrixCursor c, String docId, String mime, String name,
                               long mtime, int flags, long size, String summary) {
        MatrixCursor.RowBuilder r = c.newRow();
        r.add(Document.COLUMN_DOCUMENT_ID, docId);
        r.add(Document.COLUMN_MIME_TYPE, mime);
        r.add(Document.COLUMN_DISPLAY_NAME, name);
        r.add(Document.COLUMN_LAST_MODIFIED, mtime);
        r.add(Document.COLUMN_FLAGS, flags);
        r.add(Document.COLUMN_SIZE, size);
        if (summary != null) r.add(Document.COLUMN_SUMMARY, summary);
    }
}
