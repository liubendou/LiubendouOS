package com.liubendou.vault;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;

import java.util.Collections;
import java.util.Set;

/**
 * Accessibility fallback App Gate service for non-LSPosed devices.
 * - Uses exact-match whitelist only (zero substring matching).
 * - Launches AppGateActivity exclusively with a single-use server-issued launch token.
 * - Yields automatically when the LSPosed framework hook is active.
 */
public class VaultGateAccessibilityService extends AccessibilityService {

    private static final String TAG = "LbdGateAccessibility";
    private static final long DYNAMIC_SAFE_CACHE_MS = 30_000L;

    private static volatile String lastApprovedPkg = "";
    private static volatile long lastApprovedTime = 0L;

    private Set<String> cachedDynamicSafe = Collections.emptySet();
    private long dynamicSafeFetchedAt = 0L;

    public static void markPackageApproved(String pkg) {
        lastApprovedPkg = pkg == null ? "" : pkg;
        lastApprovedTime = System.currentTimeMillis();
    }

    private Set<String> getDynamicSafePackages() {
        long now = System.currentTimeMillis();
        if (now - dynamicSafeFetchedAt > DYNAMIC_SAFE_CACHE_MS) {
            cachedDynamicSafe = VaultSecurity.detectDynamicSafePackages(this);
            dynamicSafeFetchedAt = now;
        }
        return cachedDynamicSafe;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            return;
        }
        if (!VaultSecurity.isGuardEnabled(this)) {
            return;
        }
        if (VaultSecurity.isLsposedHookActive(this)) {
            return;
        }
        CharSequence cs = event.getPackageName();
        if (cs == null) return;
        String pkg = cs.toString();

        if (GatePolicy.isWhitelisted(pkg, getDynamicSafePackages())) {
            return;
        }
        if (pkg.equals(lastApprovedPkg) && (System.currentTimeMillis() - lastApprovedTime) < 12_000L) {
            return;
        }
        if (!pkg.equals(lastApprovedPkg)) {
            lastApprovedPkg = "";
        }

        String launchToken;
        try {
            Bundle res = getContentResolver().call(
                    VaultStateProvider.CONTENT_URI,
                    VaultStateProvider.METHOD_CHECK_GATE,
                    pkg,
                    null);
            if (res == null || res.getBoolean("allow", true)) {
                return;
            }
            launchToken = res.getString("launch_token", null);
        } catch (Throwable t) {
            Log.w(TAG, "Failed to query VaultStateProvider for " + pkg, t);
            return;
        }

        if (launchToken == null || launchToken.isEmpty()) {
            Log.w(TAG, "No launch token issued for blocked package: " + pkg);
            return;
        }

        Intent gate = new Intent(this, AppGateActivity.class);
        gate.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        gate.putExtra(AppGateActivity.EXTRA_LAUNCH_TOKEN, launchToken);
        startActivity(gate);
    }

    @Override
    public void onInterrupt() {
        Log.i(TAG, "Accessibility service interrupted");
    }
}
