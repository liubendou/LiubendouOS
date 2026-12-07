package com.liubendou.vault;

import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * Standalone JVM unit & security test suite for GatePolicy.java.
 * Zero external test framework required; runs on JDK 11+ in CI via tests/run_all_tests.py.
 */
public class GatePolicyTest {

    private static int passed = 0;

    private static void assertTrue(String label, boolean cond) {
        if (!cond) {
            throw new AssertionError("FAIL [assertTrue]: " + label);
        }
        passed++;
    }

    private static void assertFalse(String label, boolean cond) {
        if (cond) {
            throw new AssertionError("FAIL [assertFalse]: " + label);
        }
        passed++;
    }

    private static void assertEquals(String label, Object expected, Object actual) {
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new AssertionError("FAIL [assertEquals]: " + label + " expected=" + expected + " actual=" + actual);
        }
        passed++;
    }

    private static void testS1ExactWhitelistNoSubstringBypass() {
        // Legitimate baseline system packages must be whitelisted
        assertTrue("self pkg whitelisted", GatePolicy.isWhitelisted("com.liubendou.vault", null));
        assertTrue("systemui whitelisted", GatePolicy.isWhitelisted("com.android.systemui", null));
        assertTrue("fcitx5 whitelisted", GatePolicy.isWhitelisted("org.fcitx.fcitx5.android", null));

        // Attacker-controlled substring spoofing MUST be rejected
        assertFalse("evil launchertools blocked", GatePolicy.isWhitelisted("com.evil.launchertools", null));
        assertFalse("evil inputmethod blocked", GatePolicy.isWhitelisted("com.spy.inputmethod.stealer", null));
        assertFalse("evil keyboard blocked", GatePolicy.isWhitelisted("com.fake.keyboard", null));
        assertFalse("evil systemui blocked", GatePolicy.isWhitelisted("com.malware.systemui.overlay", null));
        assertFalse("empty pkg blocked", GatePolicy.isWhitelisted("", null));
        assertFalse("null pkg blocked", GatePolicy.isWhitelisted(null, null));

        // Dynamic discovery must allow exact discovered launcher / IME only
        Set<String> dynamicImes = GatePolicy.parseInputMethodPackages(
                "com.custom.ime/.MainService",
                "org.fcitx.fcitx5.android/.input.FcitxInputMethodService;123:com.other.rime/.RimeIME;456:invalid_no_slash");
        assertTrue("default IME parsed", dynamicImes.contains("com.custom.ime"));
        assertTrue("enabled IME 1 parsed", dynamicImes.contains("org.fcitx.fcitx5.android"));
        assertTrue("enabled IME 2 parsed", dynamicImes.contains("com.other.rime"));
        assertFalse("invalid entry rejected", dynamicImes.contains("invalid_no_slash"));
        assertTrue("dynamic IME whitelisted", GatePolicy.isWhitelisted("com.custom.ime", dynamicImes));
        assertFalse("unrelated IME not whitelisted", GatePolicy.isWhitelisted("com.evil.ime.fake", dynamicImes));
    }

    private static void testS2ProviderUidAuthorizationMatrix() {
        int myUid = 10250;
        int evilAppUid = 10999;

        String[] allMethods = {
                GatePolicy.METHOD_CHECK_GATE,
                GatePolicy.METHOD_SET_GATE_CONFIG,
                GatePolicy.METHOD_APPROVE_PKG,
                GatePolicy.METHOD_GET_STATUS,
                GatePolicy.METHOD_APPEND_AUDIT,
                GatePolicy.METHOD_GET_AUDIT,
                GatePolicy.METHOD_CLEAR_AUDIT,
                GatePolicy.METHOD_PUSH_ALERT,
                GatePolicy.METHOD_POP_ALERT,
                GatePolicy.METHOD_ISSUE_LAUNCH_TOKEN,
                GatePolicy.METHOD_CONSUME_LAUNCH_TOKEN
        };

        // Self UID allowed on all methods
        for (String m : allMethods) {
            assertTrue("self allowed on " + m, GatePolicy.isCallerAuthorized(myUid, myUid, m));
        }

        // Arbitrary third-party app denied on ALL methods
        for (String m : allMethods) {
            assertFalse("third-party denied on " + m, GatePolicy.isCallerAuthorized(evilAppUid, myUid, m));
        }

        // SHELL_UID (2000) MUST NOT be able to disable gate, approve packages, read/clear audit, or touch tokens
        assertFalse("shell denied set_gate_config", GatePolicy.isCallerAuthorized(GatePolicy.UID_SHELL, myUid, GatePolicy.METHOD_SET_GATE_CONFIG));
        assertFalse("shell denied approve_pkg", GatePolicy.isCallerAuthorized(GatePolicy.UID_SHELL, myUid, GatePolicy.METHOD_APPROVE_PKG));
        assertFalse("shell denied clear_audit", GatePolicy.isCallerAuthorized(GatePolicy.UID_SHELL, myUid, GatePolicy.METHOD_CLEAR_AUDIT));
        assertFalse("shell denied get_audit", GatePolicy.isCallerAuthorized(GatePolicy.UID_SHELL, myUid, GatePolicy.METHOD_GET_AUDIT));
        assertFalse("shell denied pop_alert", GatePolicy.isCallerAuthorized(GatePolicy.UID_SHELL, myUid, GatePolicy.METHOD_POP_ALERT));
        assertFalse("shell denied issue_launch_token", GatePolicy.isCallerAuthorized(GatePolicy.UID_SHELL, myUid, GatePolicy.METHOD_ISSUE_LAUNCH_TOKEN));
        assertFalse("shell denied consume_launch_token", GatePolicy.isCallerAuthorized(GatePolicy.UID_SHELL, myUid, GatePolicy.METHOD_CONSUME_LAUNCH_TOKEN));
        assertFalse("shell denied check_gate", GatePolicy.isCallerAuthorized(GatePolicy.UID_SHELL, myUid, GatePolicy.METHOD_CHECK_GATE));
        // SHELL_UID allowed only on read-only status and append-only sandbox telemetry
        assertTrue("shell allowed get_status", GatePolicy.isCallerAuthorized(GatePolicy.UID_SHELL, myUid, GatePolicy.METHOD_GET_STATUS));
        assertTrue("shell allowed append_audit", GatePolicy.isCallerAuthorized(GatePolicy.UID_SHELL, myUid, GatePolicy.METHOD_APPEND_AUDIT));
        assertTrue("shell allowed push_alert", GatePolicy.isCallerAuthorized(GatePolicy.UID_SHELL, myUid, GatePolicy.METHOD_PUSH_ALERT));

        // SYSTEM_UID (1000) allowed only on check_gate, get_status, issue_launch_token
        assertTrue("system allowed check_gate", GatePolicy.isCallerAuthorized(GatePolicy.UID_SYSTEM, myUid, GatePolicy.METHOD_CHECK_GATE));
        assertTrue("system allowed get_status", GatePolicy.isCallerAuthorized(GatePolicy.UID_SYSTEM, myUid, GatePolicy.METHOD_GET_STATUS));
        assertTrue("system allowed issue_launch_token", GatePolicy.isCallerAuthorized(GatePolicy.UID_SYSTEM, myUid, GatePolicy.METHOD_ISSUE_LAUNCH_TOKEN));
        assertFalse("system denied set_gate_config", GatePolicy.isCallerAuthorized(GatePolicy.UID_SYSTEM, myUid, GatePolicy.METHOD_SET_GATE_CONFIG));
        assertFalse("system denied approve_pkg", GatePolicy.isCallerAuthorized(GatePolicy.UID_SYSTEM, myUid, GatePolicy.METHOD_APPROVE_PKG));
        assertFalse("system denied clear_audit", GatePolicy.isCallerAuthorized(GatePolicy.UID_SYSTEM, myUid, GatePolicy.METHOD_CLEAR_AUDIT));

        // ROOT_UID (0) cannot silently disable gate or clear audit either
        assertFalse("root denied set_gate_config", GatePolicy.isCallerAuthorized(GatePolicy.UID_ROOT, myUid, GatePolicy.METHOD_SET_GATE_CONFIG));
        assertFalse("root denied approve_pkg", GatePolicy.isCallerAuthorized(GatePolicy.UID_ROOT, myUid, GatePolicy.METHOD_APPROVE_PKG));
        assertFalse("root denied clear_audit", GatePolicy.isCallerAuthorized(GatePolicy.UID_ROOT, myUid, GatePolicy.METHOD_CLEAR_AUDIT));
    }

    private static void testS3SingleUseLaunchTokenStore() {
        GatePolicy.LaunchTokenStore store = new GatePolicy.LaunchTokenStore();
        long t0 = 1_000_000L;

        String tok = store.issue("com.example.bank", t0);
        assertTrue("token non-empty", tok != null && tok.length() >= 20);

        // Forged & empty tokens fail
        assertEquals("forged token rejected", null, store.consume("forged_token_12345", t0 + 100));
        assertEquals("null token rejected", null, store.consume(null, t0 + 100));

        // Valid consumption succeeds once and binds server-side package
        assertEquals("valid token returns bound pkg", "com.example.bank", store.consume(tok, t0 + 5_000L));
        // Replay MUST fail
        assertEquals("replayed token rejected", null, store.consume(tok, t0 + 5_001L));

        // Expired token MUST fail
        String tok2 = store.issue("com.example.chat", t0);
        assertEquals("expired token rejected", null, store.consume(tok2, t0 + GatePolicy.LAUNCH_TOKEN_TTL_MS + 1L));
    }

    private static void testS4BruteForceLockoutAndPbkdf2() throws Exception {
        // Strength minimums
        assertFalse("7-char gate passphrase rejected", GatePolicy.isValidGatePassphrase("1234567"));
        assertTrue("8-char gate passphrase accepted", GatePolicy.isValidGatePassphrase("12345678"));
        assertFalse("9-char admin password rejected", GatePolicy.isValidAdminPassword("123456789"));
        assertTrue("10-char admin password accepted", GatePolicy.isValidAdminPassword("1234567890"));

        // Exponential lockout curve
        assertEquals("attempt 1 no lockout", 0L, GatePolicy.computeLockoutDurationMs(1));
        assertEquals("attempt 4 no lockout", 0L, GatePolicy.computeLockoutDurationMs(4));
        assertEquals("attempt 5 -> 30s", 30_000L, GatePolicy.computeLockoutDurationMs(5));
        assertEquals("attempt 6 -> 60s", 60_000L, GatePolicy.computeLockoutDurationMs(6));
        assertEquals("attempt 7 -> 120s", 120_000L, GatePolicy.computeLockoutDurationMs(7));
        assertEquals("attempt 8 -> 300s", 300_000L, GatePolicy.computeLockoutDurationMs(8));
        assertEquals("attempt 9 -> 600s cap", 600_000L, GatePolicy.computeLockoutDurationMs(9));
        assertEquals("attempt 99 -> 600s cap", 600_000L, GatePolicy.computeLockoutDurationMs(99));

        // Clock skew safety cap
        assertEquals("future skew capped at MAX_LOCKOUT_MS",
                GatePolicy.MAX_LOCKOUT_MS,
                GatePolicy.remainingLockoutMs(10_000_000L, 1_000L));
        assertEquals("expired lockout returns 0", 0L, GatePolicy.remainingLockoutMs(1_000L, 2_000L));

        // PBKDF2-HMAC-SHA256 round-trip
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        String stored = GatePolicy.hashPbkdf2("StrongPassphrase!2026", salt);
        assertTrue("correct passphrase verifies", GatePolicy.verifyPbkdf2("StrongPassphrase!2026", stored));
        assertFalse("wrong passphrase rejected", GatePolicy.verifyPbkdf2("WrongPassphrase!2026", stored));
        assertFalse("prefix passphrase rejected", GatePolicy.verifyPbkdf2("StrongPassphrase!", stored));
        assertFalse("malformed hash rejected", GatePolicy.verifyPbkdf2("StrongPassphrase!2026", "not-a-valid-hash"));
    }

    private static void testS6CrossAppIntentInterception() {
        Set<String> dyn = new HashSet<>(Arrays.asList("com.custom.launcher"));

        // Launcher start -> intercept
        assertTrue("launcher launch intercepted",
                GatePolicy.shouldInterceptTransition("com.custom.launcher", "com.example.wallet", true, true, dyn));

        // Cross-app implicit ACTION_VIEW deep link (no explicit component!) -> intercept
        assertTrue("cross-app implicit deep link intercepted",
                GatePolicy.shouldInterceptTransition("com.android.chrome", "com.example.wallet", false, false, dyn));

        // In-task cross-app explicit start (without NEW_TASK) -> intercept
        assertTrue("in-task cross-app explicit start intercepted",
                GatePolicy.shouldInterceptTransition("com.example.mail", "com.example.wallet", false, true, dyn));

        // Intra-app navigation -> allow without re-prompting
        assertFalse("intra-app transition allowed",
                GatePolicy.shouldInterceptTransition("com.example.wallet", "com.example.wallet", false, true, dyn));

        // Exact whitelisted target -> allow
        assertFalse("dynamic launcher target allowed",
                GatePolicy.shouldInterceptTransition("com.example.wallet", "com.custom.launcher", false, true, dyn));
        assertFalse("systemui target allowed",
                GatePolicy.shouldInterceptTransition("com.example.wallet", "com.android.systemui", false, true, Collections.emptySet()));

        // Spoofed launcher name MUST still be intercepted
        assertTrue("spoofed launcher target intercepted",
                GatePolicy.shouldInterceptTransition("com.custom.launcher", "com.evil.launchertools", true, true, dyn));
    }

    public static void main(String[] args) throws Exception {
        testS1ExactWhitelistNoSubstringBypass();
        testS2ProviderUidAuthorizationMatrix();
        testS3SingleUseLaunchTokenStore();
        testS4BruteForceLockoutAndPbkdf2();
        testS6CrossAppIntentInterception();
        System.out.println("[PASS] GatePolicyTest: " + passed + " assertions passed.");
    }
}
