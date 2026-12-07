package com.liubendou.vault;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Process;
import android.util.Log;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Set;

/**
 * Dedicated cross-process state IPC provider (ContentProvider.call).
 * - Avoids Android 12+ Settings.Global @Readable restrictions.
 * - Persists gate state and audit logs as atomic files inside DCE getFilesDir()
 *   (immune to LSPosed 2.x New XSharedPreferences /data/misc/apexdata redirection).
 * - Enforces least-privilege per-method UID authorization via GatePolicy.isCallerAuthorized():
 *   SHELL_UID (2000) CANNOT disable the gate, approve packages, clear/read audit logs, or mint tokens.
 * - Issues single-use 128-bit launch tokens to prevent AppGateActivity UI spoofing & Intent redirection.
 */
public class VaultStateProvider extends ContentProvider {

    private static final String TAG = "LbdStateProvider";

    public static final String AUTHORITY = "com.liubendou.vault.state";
    public static final Uri CONTENT_URI = Uri.parse("content://" + AUTHORITY);

    public static final String METHOD_CHECK_GATE           = GatePolicy.METHOD_CHECK_GATE;
    public static final String METHOD_SET_GATE_CONFIG      = GatePolicy.METHOD_SET_GATE_CONFIG;
    public static final String METHOD_APPROVE_PKG          = GatePolicy.METHOD_APPROVE_PKG;
    public static final String METHOD_GET_STATUS           = GatePolicy.METHOD_GET_STATUS;
    public static final String METHOD_APPEND_AUDIT         = GatePolicy.METHOD_APPEND_AUDIT;
    public static final String METHOD_GET_AUDIT            = GatePolicy.METHOD_GET_AUDIT;
    public static final String METHOD_CLEAR_AUDIT          = GatePolicy.METHOD_CLEAR_AUDIT;
    public static final String METHOD_PUSH_ALERT           = GatePolicy.METHOD_PUSH_ALERT;
    public static final String METHOD_POP_ALERT            = GatePolicy.METHOD_POP_ALERT;
    public static final String METHOD_ISSUE_LAUNCH_TOKEN   = GatePolicy.METHOD_ISSUE_LAUNCH_TOKEN;
    public static final String METHOD_CONSUME_LAUNCH_TOKEN = GatePolicy.METHOD_CONSUME_LAUNCH_TOKEN;

    public static final String MODE_SELECTED = "selected";
    public static final String MODE_ALL      = "all";

    private static final int MAX_AUDIT_BYTES = 65536;
    private static final int TRIM_AUDIT_BYTES = 32768;
    private static final int MAX_AUDIT_LINE_CHARS = 512;

    private static final Object STATE_LOCK = new Object();
    private static final Object AUDIT_LOCK = new Object();
    private static final GatePolicy.LaunchTokenStore LAUNCH_TOKENS = new GatePolicy.LaunchTokenStore();

    private static volatile boolean lsposedActive = false;
    private static volatile String approvedPkg = "";
    private static volatile long approvedExpireMs = 0L;
    private static volatile String pendingAlert = "";

    @Override
    public boolean onCreate() {
        return true;
    }

    private File getStorageDir() {
        Context ctx = getContext();
        if (ctx == null) return null;
        try {
            Context dce = ctx.createDeviceProtectedStorageContext();
            File dir = dce.getFilesDir();
            if (dir != null && (dir.exists() || dir.mkdirs())) {
                return dir;
            }
        } catch (Throwable t) {
            Log.w(TAG, "DCE storage unavailable, falling back to CE filesDir", t);
        }
        File dir = ctx.getFilesDir();
        if (dir != null && !dir.exists() && !dir.mkdirs()) {
            Log.w(TAG, "Failed to create storage directory: " + dir);
        }
        return dir;
    }

    private File getStateFile() {
        File dir = getStorageDir();
        return dir != null ? new File(dir, "vault_gate_state.json") : null;
    }

    private File getAuditFile() {
        File dir = getStorageDir();
        return dir != null ? new File(dir, "vault_audit.log") : null;
    }

    private JSONObject readState() {
        synchronized (STATE_LOCK) {
            File f = getStateFile();
            if (f == null || !f.isFile()) return new JSONObject();
            try (FileInputStream fis = new FileInputStream(f)) {
                byte[] buf = new byte[(int) Math.min(f.length(), 65536)];
                int n = fis.read(buf);
                if (n > 0) {
                    return new JSONObject(new String(buf, 0, n, StandardCharsets.UTF_8));
                }
            } catch (Throwable t) {
                Log.w(TAG, "Failed to read gate state JSON", t);
            }
            return new JSONObject();
        }
    }

    private void writeState(JSONObject obj) {
        synchronized (STATE_LOCK) {
            File f = getStateFile();
            if (f == null) return;
            File tmp = new File(f.getParentFile(), f.getName() + ".tmp");
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                fos.write(obj.toString().getBytes(StandardCharsets.UTF_8));
                fos.getFD().sync();
            } catch (Throwable t) {
                Log.e(TAG, "Failed to write gate state temp file", t);
                return;
            }
            if (!tmp.renameTo(f)) {
                Log.e(TAG, "Failed to atomically rename gate state file");
            }
        }
    }

    private String readPersistentAudit() {
        synchronized (AUDIT_LOCK) {
            File f = getAuditFile();
            if (f == null || !f.isFile()) return "";
            try (FileInputStream fis = new FileInputStream(f)) {
                int len = (int) Math.min(f.length(), MAX_AUDIT_BYTES);
                byte[] buf = new byte[len];
                int off = 0;
                while (off < len) {
                    int n = fis.read(buf, off, len - off);
                    if (n <= 0) break;
                    off += n;
                }
                return new String(buf, 0, off, StandardCharsets.UTF_8);
            } catch (Throwable t) {
                Log.w(TAG, "Failed to read persistent audit log", t);
                return "";
            }
        }
    }

    private void appendPersistentAudit(String line) {
        String clean = sanitizeAuditLine(line);
        if (clean.isEmpty()) return;
        synchronized (AUDIT_LOCK) {
            File f = getAuditFile();
            if (f == null) return;
            try {
                String existing = readPersistentAudit();
                String combined = existing.isEmpty() ? clean : (existing + "\n" + clean);
                byte[] bytes = combined.getBytes(StandardCharsets.UTF_8);
                if (bytes.length > MAX_AUDIT_BYTES) {
                    int start = Math.max(0, bytes.length - TRIM_AUDIT_BYTES);
                    String trimmed = new String(bytes, start, bytes.length - start, StandardCharsets.UTF_8);
                    int nl = trimmed.indexOf('\n');
                    if (nl >= 0 && nl + 1 < trimmed.length()) {
                        trimmed = trimmed.substring(nl + 1);
                    }
                    bytes = trimmed.getBytes(StandardCharsets.UTF_8);
                }
                File tmp = new File(f.getParentFile(), f.getName() + ".tmp");
                try (FileOutputStream fos = new FileOutputStream(tmp)) {
                    fos.write(bytes);
                    fos.getFD().sync();
                }
                if (!tmp.renameTo(f)) {
                    Log.w(TAG, "Failed to rotate persistent audit log");
                }
            } catch (Throwable t) {
                Log.w(TAG, "Failed to append persistent audit log", t);
            }
        }
    }

    private void clearPersistentAudit() {
        synchronized (AUDIT_LOCK) {
            File f = getAuditFile();
            if (f != null && f.exists() && !f.delete()) {
                Log.w(TAG, "Failed to delete persistent audit log");
            }
        }
    }

    private static String sanitizeAuditLine(String raw) {
        if (raw == null) return "";
        String s = raw.replace('\r', ' ').replace('\n', ' ').trim();
        if (s.length() > MAX_AUDIT_LINE_CHARS) {
            s = s.substring(0, MAX_AUDIT_LINE_CHARS) + "...";
        }
        return s;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        int callingUid = Binder.getCallingUid();
        if (!GatePolicy.isCallerAuthorized(callingUid, Process.myUid(), method)) {
            Log.w(TAG, "Denied VaultStateProvider call method=" + method + " uid=" + callingUid);
            throw new SecurityException(
                    "Unauthorized VaultStateProvider call: method=" + method + " uid=" + callingUid);
        }

        Bundle out = new Bundle();
        if (method == null) return out;

        switch (method) {
            case METHOD_CHECK_GATE: {
                if (callingUid == Process.SYSTEM_UID) {
                    lsposedActive = true;
                }
                JSONObject st = readState();
                boolean enabled = st.optBoolean("guard_enabled", false);
                String mode = st.optString("guard_mode", MODE_SELECTED);

                boolean allow = !enabled;
                if (!allow && arg != null && !arg.isEmpty()) {
                    Set<String> dynWhite = GatePolicy.parseCsv(st.optString("dynamic_whitelist", ""));
                    if (GatePolicy.isWhitelisted(arg, dynWhite)) {
                        allow = true;
                    } else if (MODE_SELECTED.equals(mode)) {
                        Set<String> guarded = GatePolicy.parseCsv(st.optString("protected_pkgs", ""));
                        if (!guarded.contains(arg)) {
                            allow = true;
                        }
                    }
                    if (!allow && arg.equals(approvedPkg) && System.currentTimeMillis() < approvedExpireMs) {
                        allow = true;
                    }
                }
                out.putBoolean("allow", allow);
                out.putBoolean("enabled", enabled);
                out.putString("mode", mode);
                if (!allow && arg != null && !arg.isEmpty()
                        && (callingUid == Process.myUid() || callingUid == Process.SYSTEM_UID)) {
                    String token = LAUNCH_TOKENS.issue(arg, System.currentTimeMillis());
                    if (token != null) {
                        out.putString("launch_token", token);
                    }
                }
                break;
            }

            case METHOD_SET_GATE_CONFIG: {
                if (extras != null) {
                    JSONObject st = readState();
                    try {
                        if (extras.containsKey("enabled")) {
                            st.put("guard_enabled", extras.getBoolean("enabled", false));
                        }
                        if (extras.containsKey("mode")) {
                            st.put("guard_mode", extras.getString("mode", MODE_SELECTED));
                        }
                        if (extras.containsKey("protected_pkgs")) {
                            st.put("protected_pkgs", extras.getString("protected_pkgs", ""));
                        }
                        if (extras.containsKey("dynamic_whitelist")) {
                            st.put("dynamic_whitelist", extras.getString("dynamic_whitelist", ""));
                        }
                        writeState(st);
                    } catch (Throwable t) {
                        Log.e(TAG, "Failed to update gate configuration", t);
                        out.putBoolean("ok", false);
                        break;
                    }
                }
                out.putBoolean("ok", true);
                break;
            }

            case METHOD_APPROVE_PKG: {
                if (arg != null && !arg.isEmpty()) {
                    long ttl = (extras != null) ? extras.getLong("ttl_ms", 15_000L) : 15_000L;
                    long clampedTtl = Math.max(1_000L, Math.min(ttl, 60_000L));
                    approvedPkg = arg;
                    approvedExpireMs = System.currentTimeMillis() + clampedTtl;
                }
                out.putBoolean("ok", true);
                break;
            }

            case METHOD_ISSUE_LAUNCH_TOKEN: {
                String token = LAUNCH_TOKENS.issue(arg, System.currentTimeMillis());
                out.putBoolean("ok", token != null);
                if (token != null) {
                    out.putString("launch_token", token);
                }
                break;
            }

            case METHOD_CONSUME_LAUNCH_TOKEN: {
                String target = LAUNCH_TOKENS.consume(arg, System.currentTimeMillis());
                out.putBoolean("valid", target != null);
                if (target != null) {
                    out.putString("target_pkg", target);
                }
                break;
            }

            case METHOD_GET_STATUS: {
                JSONObject st = readState();
                out.putBoolean("lsposed_active", lsposedActive);
                out.putBoolean("enabled", st.optBoolean("guard_enabled", false));
                out.putString("mode", st.optString("guard_mode", MODE_SELECTED));
                break;
            }

            case METHOD_APPEND_AUDIT: {
                if (arg != null && !arg.trim().isEmpty()) {
                    appendPersistentAudit(arg);
                }
                out.putBoolean("ok", true);
                break;
            }

            case METHOD_GET_AUDIT: {
                out.putString("audit", readPersistentAudit());
                break;
            }

            case METHOD_CLEAR_AUDIT: {
                clearPersistentAudit();
                out.putBoolean("ok", true);
                break;
            }

            case METHOD_PUSH_ALERT: {
                String clean = sanitizeAuditLine(arg);
                pendingAlert = !clean.isEmpty() ? clean : "SANDBOX_SHELL_EVENT";
                out.putBoolean("ok", true);
                break;
            }

            case METHOD_POP_ALERT: {
                String a = pendingAlert;
                pendingAlert = "";
                out.putString("alert", a);
                break;
            }

            default:
                Log.w(TAG, "Unknown VaultStateProvider method: " + method);
                break;
        }
        return out;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        return null;
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
