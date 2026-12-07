package com.liubendou.vault;

import android.app.WallpaperManager;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.UserManager;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.system.Os;
import android.util.Base64;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Core cryptography, hardware keystore AES-256-GCM vault, persistent brute-force lockout,
 * exact-match multi-OEM launcher/IME discovery, Device Owner policy controls, and live telemetry.
 * Uses atomic JSON file storage inside getFilesDir() (immune to LSPosed 2.x SharedPreferences
 * apexdata redirection under SELinux Enforcing).
 */
public final class VaultSecurity {

    private static final String TAG = "LbdVaultSecurity";
    private static final String KEY_ALIAS = "liubendou_vault_aes256_gcm";
    private static final Object STORE_LOCK = new Object();

    private static Typeface cachedLightFont;
    private static Typeface cachedMonoFont;

    /** Exact-match baseline system whitelist delegated to GatePolicy (zero substring matching). */
    public static final Set<String> SYSTEM_WHITELIST = GatePolicy.SYSTEM_WHITELIST;

    private VaultSecurity() {}

    // -------------------------------------------------------------------------
    // Atomic Private JSON Config Store (Immune to LSPosed SharedPreferences Hook)
    // -------------------------------------------------------------------------

    private static File getConfigFile(Context ctx) {
        File dir = ctx.getApplicationContext().getFilesDir();
        return new File(dir, "vault_config.json");
    }

    private static JSONObject readConfig(Context ctx) {
        synchronized (STORE_LOCK) {
            File f = getConfigFile(ctx);
            if (!f.isFile()) return new JSONObject();
            try (FileInputStream fis = new FileInputStream(f)) {
                byte[] buf = new byte[(int) Math.min(f.length(), 262144)];
                int n = fis.read(buf);
                if (n > 0) {
                    return new JSONObject(new String(buf, 0, n, StandardCharsets.UTF_8));
                }
            } catch (Throwable t) {
                Log.w(TAG, "Failed to read vault_config.json", t);
            }
            return new JSONObject();
        }
    }

    private static void writeConfig(Context ctx, JSONObject obj) {
        synchronized (STORE_LOCK) {
            File f = getConfigFile(ctx);
            File parent = f.getParentFile();
            if (parent != null && !parent.exists() && !parent.mkdirs()) {
                Log.e(TAG, "Failed to create config directory: " + parent);
                return;
            }
            File tmp = new File(parent, f.getName() + ".tmp");
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                fos.write(obj.toString().getBytes(StandardCharsets.UTF_8));
                fos.getFD().sync();
            } catch (Throwable t) {
                Log.e(TAG, "Failed to write vault_config.json.tmp", t);
                return;
            }
            if (!tmp.renameTo(f)) {
                Log.e(TAG, "Failed to atomically rename vault_config.json");
            }
        }
    }

    private static void putString(Context ctx, String key, String val) {
        JSONObject obj = readConfig(ctx);
        try {
            if (val == null) obj.remove(key);
            else obj.put(key, val);
            writeConfig(ctx, obj);
        } catch (Throwable t) {
            Log.e(TAG, "Failed to persist key=" + key, t);
        }
    }

    private static void putBoolean(Context ctx, String key, boolean val) {
        JSONObject obj = readConfig(ctx);
        try {
            obj.put(key, val);
            writeConfig(ctx, obj);
        } catch (Throwable t) {
            Log.e(TAG, "Failed to persist boolean key=" + key, t);
        }
    }

    public static Typeface getLightFont(Context ctx) {
        if (cachedLightFont == null) {
            try {
                cachedLightFont = Typeface.createFromAsset(ctx.getAssets(), "fonts/DejaVuSans-ExtraLight.ttf");
            } catch (Throwable t) {
                Log.w(TAG, "Falling back to system sans-serif font", t);
                cachedLightFont = Typeface.SANS_SERIF;
            }
        }
        return cachedLightFont;
    }

    public static Typeface getMonoFont(Context ctx) {
        if (cachedMonoFont == null) {
            try {
                cachedMonoFont = Typeface.createFromAsset(ctx.getAssets(), "fonts/DejaVuSansMono-Bold.ttf");
            } catch (Throwable t) {
                Log.w(TAG, "Falling back to system monospace font", t);
                cachedMonoFont = Typeface.MONOSPACE;
            }
        }
        return cachedMonoFont;
    }

    // -------------------------------------------------------------------------
    // Salted PBKDF2-HMAC-SHA256 Passphrase, Admin Password & Brute-Force Lockout
    // -------------------------------------------------------------------------

    public static boolean hasPassphraseConfigured(Context ctx) {
        return !readConfig(ctx).optString("gate_pass_hash", "").isEmpty();
    }

    public static boolean hasAdminConfigured(Context ctx) {
        return !readConfig(ctx).optString("admin_pass_hash", "").isEmpty();
    }

    public static boolean setGatePassphrase(Context ctx, String passphrase) {
        if (!GatePolicy.isValidGatePassphrase(passphrase)) return false;
        try {
            byte[] salt = new byte[16];
            new SecureRandom().nextBytes(salt);
            putString(ctx, "gate_pass_hash", GatePolicy.hashPbkdf2(passphrase.trim(), salt));
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "Failed to hash gate passphrase", t);
            return false;
        }
    }

    public static boolean verifyGatePassphrase(Context ctx, String input) {
        String stored = readConfig(ctx).optString("gate_pass_hash", "");
        if (stored.isEmpty()) return false;
        return GatePolicy.verifyPbkdf2(input != null ? input.trim() : "", stored);
    }

    public static boolean setAdminPassword(Context ctx, String password) {
        if (!GatePolicy.isValidAdminPassword(password)) return false;
        try {
            byte[] salt = new byte[16];
            new SecureRandom().nextBytes(salt);
            putString(ctx, "admin_pass_hash", GatePolicy.hashPbkdf2(password.trim(), salt));
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "Failed to hash admin password", t);
            return false;
        }
    }

    public static boolean verifyAdminPassword(Context ctx, String input) {
        String stored = readConfig(ctx).optString("admin_pass_hash", "");
        if (stored.isEmpty()) return false;
        return GatePolicy.verifyPbkdf2(input != null ? input.trim() : "", stored);
    }

    public static long getRemainingLockoutMs(Context ctx) {
        JSONObject obj = readConfig(ctx);
        long until = obj.optLong("auth_lockout_until_ms", 0L);
        return GatePolicy.remainingLockoutMs(until, System.currentTimeMillis());
    }

    public static int getConsecutiveAuthFailures(Context ctx) {
        return readConfig(ctx).optInt("auth_failed_attempts", 0);
    }

    /**
     * Records a failed credential attempt persistently and computes exponential backoff lockout.
     * Returns the lockout duration in milliseconds (0 if below threshold).
     */
    public static long recordAuthFailure(Context ctx, String source) {
        synchronized (STORE_LOCK) {
            JSONObject obj = readConfig(ctx);
            int failures = obj.optInt("auth_failed_attempts", 0) + 1;
            long lockMs = GatePolicy.computeLockoutDurationMs(failures);
            try {
                obj.put("auth_failed_attempts", failures);
                if (lockMs > 0L) {
                    obj.put("auth_lockout_until_ms", System.currentTimeMillis() + lockMs);
                }
                writeConfig(ctx, obj);
            } catch (Throwable t) {
                Log.e(TAG, "Failed to persist auth failure state", t);
            }
            if (failures >= 5) {
                appendAuditEvent(ctx, "AUTH_LOCKOUT source=" + source
                        + " failures=" + failures + " backoff_s=" + (lockMs / 1000L));
            }
            return lockMs;
        }
    }

    public static void resetAuthFailures(Context ctx) {
        synchronized (STORE_LOCK) {
            JSONObject obj = readConfig(ctx);
            if (obj.optInt("auth_failed_attempts", 0) == 0 && obj.optLong("auth_lockout_until_ms", 0L) == 0L) {
                return;
            }
            try {
                obj.put("auth_failed_attempts", 0);
                obj.put("auth_lockout_until_ms", 0L);
                writeConfig(ctx, obj);
            } catch (Throwable t) {
                Log.w(TAG, "Failed to reset auth failure counter", t);
            }
        }
    }

    // -------------------------------------------------------------------------
    // Hardware-Backed AndroidKeyStore AES-256-GCM Encrypted Local Notes Vault
    // -------------------------------------------------------------------------

    private static SecretKey getOrCreateHardwareKey() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(KEY_ALIAS)) {
            return (SecretKey) ks.getKey(KEY_ALIAS, null);
        }
        KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        KeyGenParameterSpec.Builder builder = new KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256);
        kg.init(builder.build());
        return kg.generateKey();
    }

    public static void ensureHardwareKey() {
        try {
            getOrCreateHardwareKey();
        } catch (Throwable t) {
            Log.e(TAG, "Failed to initialize AndroidKeyStore AES-256-GCM key", t);
        }
    }

    public static String encryptString(String plaintext) throws Exception {
        SecretKey key = getOrCreateHardwareKey();
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key);
        byte[] iv = cipher.getIV();
        byte[] ct = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
        return Base64.encodeToString(iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(ct, Base64.NO_WRAP);
    }

    public static String decryptString(String blob) throws Exception {
        if (blob == null || !blob.contains(":")) return "";
        String[] parts = blob.split(":", 2);
        byte[] iv = Base64.decode(parts[0], Base64.NO_WRAP);
        byte[] ct = Base64.decode(parts[1], Base64.NO_WRAP);
        SecretKey key = getOrCreateHardwareKey();
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, iv));
        return new String(cipher.doFinal(ct), StandardCharsets.UTF_8);
    }

    public static List<String[]> loadVaultNotes(Context ctx) {
        List<String[]> out = new ArrayList<>();
        String enc = readConfig(ctx).optString("vault_notes_gcm", "");
        if (enc.isEmpty()) return out;
        try {
            String json = decryptString(enc);
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                out.add(new String[]{o.optString("title", "Note"), o.optString("body", "")});
            }
        } catch (Throwable t) {
            Log.e(TAG, "Failed to decrypt or parse vault notes", t);
        }
        return out;
    }

    public static boolean saveVaultNotes(Context ctx, List<String[]> notes) {
        try {
            JSONArray arr = new JSONArray();
            for (String[] pair : notes) {
                JSONObject o = new JSONObject();
                o.put("title", pair[0]);
                o.put("body", pair[1]);
                arr.put(o);
            }
            putString(ctx, "vault_notes_gcm", encryptString(arr.toString()));
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "Failed to encrypt and save vault notes", t);
            return false;
        }
    }

    // -------------------------------------------------------------------------
    // App Gate State, Dynamic Launcher/IME Discovery & Provider IPC
    // -------------------------------------------------------------------------

    public static boolean isGuardEnabled(Context ctx) {
        return readConfig(ctx).optBoolean("guard_enabled", false);
    }

    public static void setGuardEnabled(Context ctx, boolean enabled) {
        putBoolean(ctx, "guard_enabled", enabled);
        syncGateConfigToProvider(ctx);
        appendAuditEvent(ctx, "GATE_STATE enabled=" + enabled);
    }

    public static String getGuardMode(Context ctx) {
        return readConfig(ctx).optString("guard_mode", VaultStateProvider.MODE_SELECTED);
    }

    public static void setGuardMode(Context ctx, String mode) {
        putString(ctx, "guard_mode", mode);
        syncGateConfigToProvider(ctx);
        appendAuditEvent(ctx, "GATE_MODE mode=" + mode);
    }

    public static Set<String> getProtectedPackages(Context ctx) {
        return new HashSet<>(GatePolicy.parseCsv(readConfig(ctx).optString("protected_pkgs", "")));
    }

    public static void setProtectedPackages(Context ctx, Set<String> pkgs) {
        putString(ctx, "protected_pkgs", joinCsv(pkgs));
        syncGateConfigToProvider(ctx);
    }

    /**
     * Dynamically discovers exact safe packages installed on this device:
     * active HOME launchers, default & enabled Android IMEs, and default dialer.
     */
    public static Set<String> detectDynamicSafePackages(Context ctx) {
        Set<String> safe = new LinkedHashSet<>();
        safe.add(ctx.getPackageName());
        try {
            PackageManager pm = ctx.getPackageManager();
            Intent home = new Intent(Intent.ACTION_MAIN);
            home.addCategory(Intent.CATEGORY_HOME);
            List<ResolveInfo> homes = pm.queryIntentActivities(home, PackageManager.MATCH_DEFAULT_ONLY);
            if (homes != null) {
                for (ResolveInfo ri : homes) {
                    if (ri.activityInfo != null && GatePolicy.isValidPackageName(ri.activityInfo.packageName)) {
                        safe.add(ri.activityInfo.packageName);
                    }
                }
            }
            Intent dial = new Intent(Intent.ACTION_DIAL, Uri.parse("tel:"));
            ResolveInfo dialRi = pm.resolveActivity(dial, PackageManager.MATCH_DEFAULT_ONLY);
            if (dialRi != null && dialRi.activityInfo != null
                    && GatePolicy.isValidPackageName(dialRi.activityInfo.packageName)) {
                safe.add(dialRi.activityInfo.packageName);
            }
        } catch (Throwable t) {
            Log.w(TAG, "Failed to query dynamic launcher/dialer packages", t);
        }
        try {
            String defIme = Settings.Secure.getString(ctx.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
            String enabledImes = Settings.Secure.getString(ctx.getContentResolver(), Settings.Secure.ENABLED_INPUT_METHODS);
            safe.addAll(GatePolicy.parseInputMethodPackages(defIme, enabledImes));
        } catch (Throwable t) {
            Log.w(TAG, "Failed to query enabled IME packages", t);
        }
        return safe;
    }

    private static String joinCsv(Set<String> items) {
        StringBuilder sb = new StringBuilder();
        for (String s : items) {
            if (s == null || s.trim().isEmpty()) continue;
            if (sb.length() > 0) sb.append(',');
            sb.append(s.trim());
        }
        return sb.toString();
    }

    public static void syncGateConfigToProvider(Context ctx) {
        try {
            Bundle extras = new Bundle();
            extras.putBoolean("enabled", isGuardEnabled(ctx));
            extras.putString("mode", getGuardMode(ctx));
            extras.putString("protected_pkgs", joinCsv(getProtectedPackages(ctx)));
            extras.putString("dynamic_whitelist", joinCsv(detectDynamicSafePackages(ctx)));
            ctx.getContentResolver().call(
                    VaultStateProvider.CONTENT_URI,
                    VaultStateProvider.METHOD_SET_GATE_CONFIG,
                    null,
                    extras);
        } catch (Throwable t) {
            Log.w(TAG, "Failed to sync gate config to VaultStateProvider", t);
        }
    }

    public static void approvePackageWindow(Context ctx, String pkg, long ttlMs) {
        try {
            Bundle extras = new Bundle();
            extras.putLong("ttl_ms", ttlMs);
            ctx.getContentResolver().call(
                    VaultStateProvider.CONTENT_URI,
                    VaultStateProvider.METHOD_APPROVE_PKG,
                    pkg,
                    extras);
        } catch (Throwable t) {
            Log.w(TAG, "Failed to approve package window for " + pkg, t);
        }
    }

    public static String consumeLaunchToken(Context ctx, String token) {
        if (token == null || token.isEmpty()) return null;
        try {
            Bundle res = ctx.getContentResolver().call(
                    VaultStateProvider.CONTENT_URI,
                    VaultStateProvider.METHOD_CONSUME_LAUNCH_TOKEN,
                    token,
                    null);
            if (res != null && res.getBoolean("valid", false)) {
                return res.getString("target_pkg", null);
            }
        } catch (Throwable t) {
            Log.w(TAG, "Failed to consume launch token", t);
        }
        return null;
    }

    public static boolean isLsposedHookActive(Context ctx) {
        try {
            Bundle res = ctx.getContentResolver().call(
                    VaultStateProvider.CONTENT_URI,
                    VaultStateProvider.METHOD_GET_STATUS, null, null);
            return res != null && res.getBoolean("lsposed_active", false);
        } catch (Throwable t) {
            Log.w(TAG, "Failed to query LSPosed hook status", t);
            return false;
        }
    }

    // -------------------------------------------------------------------------
    // Physical NFC Tag Second Factor (Salted PBKDF2-HMAC-SHA256; paired with Passphrase)
    // -------------------------------------------------------------------------

    public static boolean bindNfcUid(Context ctx, String uidHex) {
        if (uidHex == null || uidHex.isEmpty()) return false;
        try {
            byte[] salt = new byte[16];
            new SecureRandom().nextBytes(salt);
            putString(ctx, "nfc_uid_hash", GatePolicy.hashPbkdf2("NFC:" + uidHex.toUpperCase(Locale.ROOT), salt));
            appendAuditEvent(ctx, "NFC_2FA bound=true");
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "Failed to bind NFC tag UID", t);
            return false;
        }
    }

    public static void clearBoundNfc(Context ctx) {
        putString(ctx, "nfc_uid_hash", null);
        appendAuditEvent(ctx, "NFC_2FA bound=false");
    }

    public static boolean hasBoundNfc(Context ctx) {
        return !readConfig(ctx).optString("nfc_uid_hash", "").isEmpty();
    }

    public static boolean matchesBoundNfc(Context ctx, String uidHex) {
        String stored = readConfig(ctx).optString("nfc_uid_hash", "");
        if (stored.isEmpty() || uidHex == null) return false;
        return GatePolicy.verifyPbkdf2("NFC:" + uidHex.toUpperCase(Locale.ROOT), stored);
    }

    // -------------------------------------------------------------------------
    // Wallpaper, Haptics, Device Owner, Persistent Audit Log & Telemetry
    // -------------------------------------------------------------------------

    public static boolean applyMinimalistWallpapers(Context ctx) {
        try {
            WallpaperManager wm = WallpaperManager.getInstance(ctx);
            if (wm == null) return false;
            try (InputStream homeIs = ctx.getAssets().open("wallpapers/liubendou_home_obsidian.png")) {
                wm.setStream(homeIs, null, true, WallpaperManager.FLAG_SYSTEM);
            }
            try (InputStream lockIs = ctx.getAssets().open("wallpapers/liubendou_lock_graphite.png")) {
                wm.setStream(lockIs, null, true, WallpaperManager.FLAG_LOCK);
            }
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "Failed to apply minimalist wallpapers", t);
            return false;
        }
    }

    public static void vibrateSubtleConfirm(Context ctx) {
        try {
            Vibrator v = (Vibrator) ctx.getSystemService(Context.VIBRATOR_SERVICE);
            if (v == null || !v.hasVibrator()) return;
            long[] pattern = {0, 28, 55, 42};
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                v.vibrate(VibrationEffect.createWaveform(pattern, -1));
            } else {
                v.vibrate(pattern, -1);
            }
        } catch (Throwable t) {
            Log.w(TAG, "Vibration feedback unavailable", t);
        }
    }

    public static void appendAuditEvent(Context ctx, String message) {
        if (message == null || message.trim().isEmpty()) return;
        try {
            String ts = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date());
            ctx.getContentResolver().call(
                    VaultStateProvider.CONTENT_URI,
                    VaultStateProvider.METHOD_APPEND_AUDIT,
                    "[" + ts + "] " + message.trim(),
                    null);
        } catch (Throwable t) {
            Log.w(TAG, "Failed to append audit event", t);
        }
    }

    public static String readAuditLog(Context ctx) {
        try {
            Bundle res = ctx.getContentResolver().call(
                    VaultStateProvider.CONTENT_URI,
                    VaultStateProvider.METHOD_GET_AUDIT, null, null);
            String log = (res != null) ? res.getString("audit", "") : "";
            if (log != null && !log.trim().isEmpty()) return log;
        } catch (Throwable t) {
            Log.w(TAG, "Failed to read audit log from provider", t);
        }
        return "No audit events recorded yet.\nSecurity lockouts, gate toggles, and lbd-shell-sandbox events are persisted here.";
    }

    public static void clearAuditLog(Context ctx) {
        try {
            ctx.getContentResolver().call(
                    VaultStateProvider.CONTENT_URI,
                    VaultStateProvider.METHOD_CLEAR_AUDIT, null, null);
        } catch (Throwable t) {
            Log.w(TAG, "Failed to clear audit log", t);
        }
    }

    public static boolean isDeviceOwner(Context ctx) {
        try {
            DevicePolicyManager dpm = (DevicePolicyManager) ctx.getSystemService(Context.DEVICE_POLICY_SERVICE);
            return dpm != null && dpm.isDeviceOwnerApp(ctx.getPackageName());
        } catch (Throwable t) {
            Log.w(TAG, "Failed to query Device Owner status", t);
            return false;
        }
    }

    public static boolean applyDeviceOwnerPolicies(Context ctx, boolean lock) {
        try {
            DevicePolicyManager dpm = (DevicePolicyManager) ctx.getSystemService(Context.DEVICE_POLICY_SERVICE);
            if (dpm == null || !dpm.isDeviceOwnerApp(ctx.getPackageName())) return false;
            ComponentName admin = new ComponentName(ctx, VaultDeviceAdminReceiver.class);
            String[] restrictions = {
                    UserManager.DISALLOW_FACTORY_RESET,
                    UserManager.DISALLOW_SAFE_BOOT,
                    UserManager.DISALLOW_ADD_USER,
                    UserManager.DISALLOW_UNINSTALL_APPS
            };
            for (String r : restrictions) {
                if (lock) dpm.addUserRestriction(admin, r);
                else dpm.clearUserRestriction(admin, r);
            }
            try {
                dpm.setUninstallBlocked(admin, ctx.getPackageName(), lock);
            } catch (Throwable t) {
                Log.w(TAG, "setUninstallBlocked unsupported on this Android version", t);
            }
            appendAuditEvent(ctx, "DEVICE_OWNER_POLICY lock=" + lock);
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "Failed to apply Device Owner policies", t);
            return false;
        }
    }

    public static String collectTelemetrySummary(Context ctx) {
        String kernel = "Unknown";
        try {
            kernel = Os.uname().release;
        } catch (Throwable t) {
            Log.w(TAG, "Failed to read kernel uname", t);
        }
        String abi = (Build.SUPPORTED_ABIS != null && Build.SUPPORTED_ABIS.length > 0)
                ? Build.SUPPORTED_ABIS[0] : "unknown";

        String batStr = "N/A";
        try {
            Intent bat = ctx.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (bat != null) {
                int lvl = bat.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scl = bat.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                int tmp = bat.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1);
                int st = bat.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                int pct = (lvl >= 0 && scl > 0) ? (lvl * 100 / scl) : -1;
                String stStr = (st == BatteryManager.BATTERY_STATUS_CHARGING) ? "Charging"
                        : (st == BatteryManager.BATTERY_STATUS_NOT_CHARGING ? "Paused/Guard" : "Idle");
                batStr = (pct >= 0 ? pct + "%" : "N/A")
                        + (tmp > 0 ? String.format(Locale.US, " · %.1f°C", tmp / 10.0f) : "")
                        + " (" + stStr + ")";
            }
        } catch (Throwable t) {
            Log.w(TAG, "Failed to read battery broadcast telemetry", t);
        }

        StringBuilder sb = new StringBuilder();
        sb.append("Device   : ").append(Build.MANUFACTURER).append(" ").append(Build.MODEL)
                .append(" (").append(Build.DEVICE).append(")\n");
        sb.append("Android  : ").append(Build.VERSION.RELEASE)
                .append(" (API ").append(Build.VERSION.SDK_INT).append(" · ").append(abi).append(")\n");
        sb.append("Kernel   : ").append(kernel).append("\n");
        sb.append("Battery  : ").append(batStr).append("\n");
        sb.append("Admin DO : ").append(isDeviceOwner(ctx) ? "Active" : "Not provisioned");
        return sb.toString();
    }
}
