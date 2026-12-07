package com.liubendou.vault;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Process;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

/**
 * Dedicated cross-process state IPC provider (ContentProvider.call).
 * - Avoids Android 12+ Settings.Global @Readable restrictions.
 * - Persists state as JSON inside getFilesDir() (immune to LSPosed 2.x New XSharedPreferences
 *   /data/misc/apexdata SharedPreferences redirection under SELinux Enforcing).
 * - Strictly allows only self UID, SYSTEM_UID (1000), ROOT_UID (0), and SHELL_UID (2000).
 */
public class VaultStateProvider extends ContentProvider {

    public static final String AUTHORITY = "com.liubendou.vault.state";
    public static final Uri CONTENT_URI = Uri.parse("content://" + AUTHORITY);

    public static final String METHOD_CHECK_GATE      = "check_gate";
    public static final String METHOD_SET_GATE_CONFIG = "set_gate_config";
    public static final String METHOD_APPROVE_PKG     = "approve_pkg";
    public static final String METHOD_GET_STATUS      = "get_status";
    public static final String METHOD_APPEND_AUDIT    = "append_audit";
    public static final String METHOD_GET_AUDIT       = "get_audit";
    public static final String METHOD_CLEAR_AUDIT     = "clear_audit";
    public static final String METHOD_PUSH_ALERT      = "push_alert";
    public static final String METHOD_POP_ALERT       = "pop_alert";

    public static final String MODE_SELECTED = "selected";
    public static final String MODE_ALL      = "all";

    private static final Object STATE_LOCK = new Object();
    private static volatile boolean lsposedActive = false;
    private static volatile String approvedPkg = "";
    private static volatile long approvedExpireMs = 0L;
    private static volatile String pendingAlert = "";

    private static final StringBuilder auditBuffer = new StringBuilder();

    @Override
    public boolean onCreate() {
        return true;
    }

    private boolean isCallerAllowed() {
        int uid = Binder.getCallingUid();
        return uid == Process.myUid()
                || uid == Process.SYSTEM_UID
                || uid == Process.ROOT_UID
                || uid == Process.SHELL_UID;
    }

    private File getStateFile() {
        Context ctx = getContext();
        if (ctx == null) return null;
        try {
            Context dce = ctx.createDeviceProtectedStorageContext();
            File dir = dce.getFilesDir();
            if (dir != null && (dir.exists() || dir.mkdirs())) {
                return new File(dir, "vault_gate_state.json");
            }
        } catch (Throwable ignored) {
        }
        File dir = ctx.getFilesDir();
        return dir != null ? new File(dir, "vault_gate_state.json") : null;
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
            } catch (Throwable ignored) {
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
            } catch (Throwable ignored) {
                return;
            }
            //noinspection ResultOfMethodCallIgnored
            tmp.renameTo(f);
        }
    }

    private static Set<String> parseCsv(String csv) {
        Set<String> set = new HashSet<>();
        if (csv == null || csv.trim().isEmpty()) return set;
        for (String item : csv.split(",")) {
            String trimmed = item.trim();
            if (!trimmed.isEmpty()) set.add(trimmed);
        }
        return set;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        if (!isCallerAllowed()) {
            throw new SecurityException("Unauthorized VaultStateProvider caller UID=" + Binder.getCallingUid());
        }

        Bundle out = new Bundle();
        if (method == null) return out;

        switch (method) {
            case METHOD_CHECK_GATE: {
                if (Binder.getCallingUid() == Process.SYSTEM_UID) {
                    lsposedActive = true;
                }
                JSONObject st = readState();
                boolean enabled = st.optBoolean("guard_enabled", false);
                String mode = st.optString("guard_mode", MODE_SELECTED);

                boolean allow = !enabled;
                if (!allow && arg != null && !arg.isEmpty()) {
                    Set<String> dynWhite = parseCsv(st.optString("dynamic_whitelist", ""));
                    if (dynWhite.contains(arg)) {
                        allow = true;
                    } else if (MODE_SELECTED.equals(mode)) {
                        Set<String> guarded = parseCsv(st.optString("protected_pkgs", ""));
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
                    } catch (Throwable ignored) {
                    }
                }
                out.putBoolean("ok", true);
                break;
            }

            case METHOD_APPROVE_PKG: {
                if (arg != null && !arg.isEmpty()) {
                    long ttl = (extras != null) ? extras.getLong("ttl_ms", 15_000L) : 15_000L;
                    approvedPkg = arg;
                    approvedExpireMs = System.currentTimeMillis() + ttl;
                }
                out.putBoolean("ok", true);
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
                    synchronized (auditBuffer) {
                        if (auditBuffer.length() > 16384) {
                            auditBuffer.delete(0, auditBuffer.length() - 8192);
                        }
                        if (auditBuffer.length() > 0) auditBuffer.append('\n');
                        auditBuffer.append(arg.trim());
                    }
                }
                out.putBoolean("ok", true);
                break;
            }

            case METHOD_GET_AUDIT: {
                synchronized (auditBuffer) {
                    out.putString("audit", auditBuffer.toString());
                }
                break;
            }

            case METHOD_CLEAR_AUDIT: {
                synchronized (auditBuffer) {
                    auditBuffer.setLength(0);
                }
                out.putBoolean("ok", true);
                break;
            }

            case METHOD_PUSH_ALERT: {
                pendingAlert = (arg != null && !arg.trim().isEmpty()) ? arg.trim() : "SANDBOX_SHELL_EVENT";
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
