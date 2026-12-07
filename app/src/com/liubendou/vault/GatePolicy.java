package com.liubendou.vault;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * Pure Java security policy & cryptographic core for LiubendouOS App Gate.
 * Intentionally free of android.* imports so every security invariant can be
 * exhaustively unit-tested on a standard JVM in CI.
 */
public final class GatePolicy {

    public static final String SELF_PKG = "com.liubendou.vault";

    public static final int UID_ROOT   = 0;
    public static final int UID_SYSTEM = 1000;
    public static final int UID_SHELL  = 2000;

    public static final String METHOD_CHECK_GATE           = "check_gate";
    public static final String METHOD_SET_GATE_CONFIG      = "set_gate_config";
    public static final String METHOD_APPROVE_PKG          = "approve_pkg";
    public static final String METHOD_GET_STATUS           = "get_status";
    public static final String METHOD_APPEND_AUDIT         = "append_audit";
    public static final String METHOD_GET_AUDIT            = "get_audit";
    public static final String METHOD_CLEAR_AUDIT          = "clear_audit";
    public static final String METHOD_PUSH_ALERT           = "push_alert";
    public static final String METHOD_POP_ALERT            = "pop_alert";
    public static final String METHOD_ISSUE_LAUNCH_TOKEN   = "issue_launch_token";
    public static final String METHOD_CONSUME_LAUNCH_TOKEN = "consume_launch_token";

    public static final int MIN_GATE_PASSPHRASE_LEN = 8;
    public static final int MIN_ADMIN_PASSWORD_LEN  = 10;

    public static final int PBKDF2_ITERATIONS = 120_000;
    public static final int PBKDF2_KEY_BITS   = 256;

    public static final long MAX_LOCKOUT_MS = 600_000L; // 10 minutes cap
    public static final long LAUNCH_TOKEN_TTL_MS = 15_000L;

    private static final Pattern VALID_PACKAGE_NAME =
            Pattern.compile("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$");

    /**
     * Exact-match baseline system & multi-OEM whitelist.
     * Substring matching (e.g. pkg.contains("launcher")) is strictly forbidden
     * because third-party package names are attacker-controlled input.
     */
    public static final Set<String> SYSTEM_WHITELIST = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            SELF_PKG,
            "android",
            "com.android.systemui",
            "com.android.settings",
            "com.android.phone",
            "com.android.incallui",
            "com.android.dialer",
            "com.google.android.dialer",
            "com.samsung.android.incallui",
            "com.samsung.android.dialer",
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller",
            "com.android.packageinstaller",
            "com.google.android.packageinstaller",
            "com.android.launcher",
            "com.android.launcher3",
            "com.google.android.apps.nexuslauncher",
            "com.miui.home",
            "com.mi.android.globallauncher",
            "com.sec.android.app.launcher",
            "com.oppo.launcher",
            "com.oplus.launcher",
            "com.oneplus.launcher",
            "com.bbk.launcher2",
            "com.huawei.android.launcher",
            "com.hihonor.android.launcher",
            "com.nothing.launcher",
            "com.motorola.launcher3",
            "com.sonymobile.home",
            "com.teslacoilsw.launcher",
            "app.lawnchair",
            "bitpit.launcher",
            "com.android.inputmethod.latin",
            "com.google.android.inputmethod.latin",
            "com.samsung.android.honeyboard",
            "com.sohu.inputmethod.sogou",
            "com.baidu.input",
            "com.iflytek.inputmethod",
            "com.tencent.wetype",
            "com.touchtype.swiftkey",
            "dev.patrickgold.florisboard",
            "org.fcitx.fcitx5.android",
            "org.dslul.openboard.inputmethod.latin"
    )));

    private GatePolicy() {}

    // -------------------------------------------------------------------------
    // S1: Exact-Match Whitelist & Dynamic Package Parsing (Zero Substring Match)
    // -------------------------------------------------------------------------

    public static boolean isValidPackageName(String pkg) {
        if (pkg == null) return false;
        if ("android".equals(pkg)) return true;
        return VALID_PACKAGE_NAME.matcher(pkg).matches();
    }

    public static boolean isWhitelisted(String pkg, Set<String> dynamicSafePkgs) {
        if (pkg == null || pkg.isEmpty()) return false;
        if (SYSTEM_WHITELIST.contains(pkg)) return true;
        return dynamicSafePkgs != null && dynamicSafePkgs.contains(pkg);
    }

    public static Set<String> parseCsv(String csv) {
        Set<String> set = new LinkedHashSet<>();
        if (csv == null || csv.trim().isEmpty()) return set;
        for (String item : csv.split(",")) {
            String trimmed = item.trim();
            if (!trimmed.isEmpty()) {
                set.add(trimmed);
            }
        }
        return set;
    }

    /**
     * Parses Android Settings.Secure.DEFAULT_INPUT_METHOD and ENABLED_INPUT_METHODS
     * into exact validated IME package names.
     * Example input: "org.fcitx.fcitx5.android/.input.FcitxInputMethodService:com.android.inputmethod.latin/.LatinIME;1234"
     */
    public static Set<String> parseInputMethodPackages(String defaultIme, String enabledImes) {
        Set<String> pkgs = new LinkedHashSet<>();
        extractImePkgInto(defaultIme, pkgs);
        if (enabledImes != null && !enabledImes.isEmpty()) {
            for (String entry : enabledImes.split(":")) {
                extractImePkgInto(entry, pkgs);
            }
        }
        return pkgs;
    }

    private static void extractImePkgInto(String rawEntry, Set<String> out) {
        if (rawEntry == null) return;
        String entry = rawEntry.trim();
        int semi = entry.indexOf(';');
        if (semi >= 0) {
            entry = entry.substring(0, semi);
        }
        int slash = entry.indexOf('/');
        if (slash <= 0) return;
        String pkg = entry.substring(0, slash).trim();
        if (isValidPackageName(pkg)) {
            out.add(pkg);
        }
    }

    // -------------------------------------------------------------------------
    // S2: Least-Privilege ContentProvider UID Authorization Matrix
    // -------------------------------------------------------------------------

    public static boolean isCallerAuthorized(int callingUid, int myUid, String method) {
        if (method == null || method.isEmpty()) return false;

        // Self process: full authority over its own state provider
        if (callingUid == myUid) {
            return true;
        }

        // system_server (LSPosed ActivityStarter hook): read-only gate checks & launch tokens only
        if (callingUid == UID_SYSTEM) {
            return METHOD_CHECK_GATE.equals(method)
                    || METHOD_GET_STATUS.equals(method)
                    || METHOD_ISSUE_LAUNCH_TOKEN.equals(method);
        }

        // root (0): telemetry & audit append only; cannot silently disable gate or approve packages
        if (callingUid == UID_ROOT) {
            return METHOD_CHECK_GATE.equals(method)
                    || METHOD_GET_STATUS.equals(method)
                    || METHOD_APPEND_AUDIT.equals(method)
                    || METHOD_GET_AUDIT.equals(method)
                    || METHOD_PUSH_ALERT.equals(method);
        }

        // adb shell (2000): strictly read-only status & append-only sandbox audit events;
        // CANNOT call set_gate_config, approve_pkg, clear_audit, get_audit, pop_alert, or tokens.
        if (callingUid == UID_SHELL) {
            return METHOD_GET_STATUS.equals(method)
                    || METHOD_APPEND_AUDIT.equals(method)
                    || METHOD_PUSH_ALERT.equals(method);
        }

        return false;
    }

    // -------------------------------------------------------------------------
    // S3: Single-Use Cryptographic Launch Token Store (Anti-Spoofing & Anti-Redirect)
    // -------------------------------------------------------------------------

    public static final class LaunchTokenStore {
        private static final int MAX_ENTRIES = 32;
        private static final int TOKEN_BYTES = 16; // 128-bit random nonce

        private static final class Entry {
            final String targetPkg;
            final long expiresAtMs;

            Entry(String targetPkg, long expiresAtMs) {
                this.targetPkg = targetPkg;
                this.expiresAtMs = expiresAtMs;
            }
        }

        private final SecureRandom rng = new SecureRandom();
        private final LinkedHashMap<String, Entry> tokens = new LinkedHashMap<>();

        public synchronized String issue(String targetPkg, long nowMs) {
            if (targetPkg == null || targetPkg.trim().isEmpty()) {
                return null;
            }
            purgeExpiredLocked(nowMs);
            while (tokens.size() >= MAX_ENTRIES) {
                Iterator<String> it = tokens.keySet().iterator();
                if (it.hasNext()) {
                    it.next();
                    it.remove();
                } else {
                    break;
                }
            }
            byte[] raw = new byte[TOKEN_BYTES];
            rng.nextBytes(raw);
            String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
            tokens.put(token, new Entry(targetPkg.trim(), nowMs + LAUNCH_TOKEN_TTL_MS));
            return token;
        }

        public synchronized String consume(String token, long nowMs) {
            purgeExpiredLocked(nowMs);
            if (token == null || token.isEmpty()) {
                return null;
            }
            Entry e = tokens.remove(token);
            if (e == null || nowMs > e.expiresAtMs) {
                return null;
            }
            return e.targetPkg;
        }

        public synchronized int activeCount(long nowMs) {
            purgeExpiredLocked(nowMs);
            return tokens.size();
        }

        private void purgeExpiredLocked(long nowMs) {
            Iterator<Map.Entry<String, Entry>> it = tokens.entrySet().iterator();
            while (it.hasNext()) {
                if (nowMs > it.next().getValue().expiresAtMs) {
                    it.remove();
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // S4: Brute-Force Exponential Backoff, Credential Policy & PBKDF2-HMAC-SHA256
    // -------------------------------------------------------------------------

    public static boolean isValidGatePassphrase(String passphrase) {
        return passphrase != null && passphrase.trim().length() >= MIN_GATE_PASSPHRASE_LEN;
    }

    public static boolean isValidAdminPassword(String password) {
        return password != null && password.trim().length() >= MIN_ADMIN_PASSWORD_LEN;
    }

    public static long computeLockoutDurationMs(int consecutiveFailures) {
        if (consecutiveFailures < 5) return 0L;
        switch (consecutiveFailures) {
            case 5:  return 30_000L;
            case 6:  return 60_000L;
            case 7:  return 120_000L;
            case 8:  return 300_000L;
            default: return MAX_LOCKOUT_MS;
        }
    }

    public static long remainingLockoutMs(long lockoutUntilMs, long nowMs) {
        if (lockoutUntilMs <= nowMs) return 0L;
        long diff = lockoutUntilMs - nowMs;
        return Math.min(diff, MAX_LOCKOUT_MS);
    }

    public static String hashPbkdf2(String secret, byte[] salt) throws Exception {
        if (secret == null || salt == null || salt.length < 16) {
            throw new IllegalArgumentException("Secret and >=16-byte salt required");
        }
        PBEKeySpec spec = new PBEKeySpec(secret.toCharArray(), salt, PBKDF2_ITERATIONS, PBKDF2_KEY_BITS);
        try {
            SecretKeyFactory skf = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            byte[] hash = skf.generateSecret(spec).getEncoded();
            return Base64.getEncoder().encodeToString(salt) + ":" + Base64.getEncoder().encodeToString(hash);
        } finally {
            spec.clearPassword();
        }
    }

    public static boolean verifyPbkdf2(String secret, String stored) {
        if (secret == null || stored == null || !stored.contains(":")) return false;
        try {
            String[] parts = stored.split(":", 2);
            byte[] salt = Base64.getDecoder().decode(parts[0]);
            byte[] expected = Base64.getDecoder().decode(parts[1]);
            if (salt.length < 16 || expected.length == 0) return false;
            PBEKeySpec spec = new PBEKeySpec(secret.toCharArray(), salt, PBKDF2_ITERATIONS, expected.length * 8);
            try {
                SecretKeyFactory skf = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
                byte[] actual = skf.generateSecret(spec).getEncoded();
                return MessageDigest.isEqual(expected, actual);
            } finally {
                spec.clearPassword();
            }
        } catch (IllegalArgumentException | java.security.GeneralSecurityException e) {
            return false;
        }
    }

    // -------------------------------------------------------------------------
    // S6: Cross-App Intent Interception Decision
    // -------------------------------------------------------------------------

    /**
     * Determines whether an Activity launch transition should be checked against the App Gate.
     * Covers launcher launches, cross-app implicit intents (e.g. ACTION_VIEW / share / notifications),
     * and in-task cross-app explicit starts without FLAG_ACTIVITY_NEW_TASK, while exempting
     * intra-app navigation (callingPkg == targetPkg) and exact-match whitelisted system apps.
     */
    public static boolean shouldInterceptTransition(
            String callingPkg,
            String targetPkg,
            boolean isLauncherIntent,
            boolean hasExplicitComponent,
            Set<String> dynamicSafePkgs) {
        if (targetPkg == null || targetPkg.isEmpty()) {
            return false;
        }
        if (isWhitelisted(targetPkg, dynamicSafePkgs)) {
            return false;
        }
        if (callingPkg != null && callingPkg.equals(targetPkg)) {
            return false;
        }
        if (isLauncherIntent) {
            return true;
        }
        if (callingPkg != null && !callingPkg.isEmpty()) {
            return true;
        }
        return hasExplicitComponent;
    }
}
