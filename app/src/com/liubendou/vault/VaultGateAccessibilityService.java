package com.liubendou.vault;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.os.Bundle;
import android.view.accessibility.AccessibilityEvent;

/**
 * Accessibility fallback App Gate service for non-LSPosed devices.
 * Automatically yields silently when the LSPosed framework hook is active.
 */
public class VaultGateAccessibilityService extends AccessibilityService {

    private static volatile String lastApprovedPkg = "";
    private static volatile long lastApprovedTime = 0L;

    public static void markPackageApproved(String pkg) {
        lastApprovedPkg = pkg == null ? "" : pkg;
        lastApprovedTime = System.currentTimeMillis();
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

        if (VaultSecurity.SYSTEM_WHITELIST.contains(pkg)
                || pkg.contains("inputmethod")
                || pkg.contains("keyboard")
                || pkg.contains("launcher")
                || pkg.contains("systemui")) {
            return;
        }
        if (pkg.equals(lastApprovedPkg) && (System.currentTimeMillis() - lastApprovedTime) < 12_000L) {
            return;
        }
        if (!pkg.equals(lastApprovedPkg)) {
            lastApprovedPkg = "";
        }

        try {
            Bundle res = getContentResolver().call(
                    VaultStateProvider.CONTENT_URI,
                    VaultStateProvider.METHOD_CHECK_GATE,
                    pkg,
                    null);
            if (res != null && res.getBoolean("allow", true)) {
                return;
            }
        } catch (Throwable ignored) {
            return;
        }

        Intent gate = new Intent(this, AppGateActivity.class);
        gate.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        gate.putExtra(AppGateActivity.EXTRA_TARGET_PKG, pkg);
        startActivity(gate);
    }

    @Override
    public void onInterrupt() {
    }
}
