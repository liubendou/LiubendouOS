package com.liubendou.vault;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Bundle;

import java.lang.reflect.Field;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * Universal LSPosed / Xposed Framework App Gate Hook (Android 10 - Android 16).
 * - Exact-match whitelist only (via GatePolicy + dynamic whitelist synced in VaultStateProvider).
 * - Resolves both explicit and implicit cross-app intents (launcher, ACTION_VIEW, share, in-task).
 * - Passes only a single-use cryptographic launch_token to AppGateActivity (never forwards raw Intents).
 * - Documented availability tradeoff: fails open during early boot before VaultStateProvider mounts.
 */
public class FrameworkAppGateHook implements IXposedHookLoadPackage {

    private static final String SELF_PKG = GatePolicy.SELF_PKG;
    private static final Uri STATE_URI = Uri.parse("content://com.liubendou.vault.state");

    private static volatile String cachedAllowPkg = "";
    private static volatile long cachedAllowExpire = 0L;
    private static volatile long lastErrorLogMs = 0L;

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (!"android".equals(lpparam.packageName) && !"system".equals(lpparam.packageName)) {
            return;
        }
        try {
            Class<?> starterCls = XposedHelpers.findClassIfExists(
                    "com.android.server.wm.ActivityStarter", lpparam.classLoader);
            if (starterCls == null) {
                return;
            }

            // Android 11 - Android 16: ActivityStarter.executeRequest(Request)
            XposedBridge.hookAllMethods(starterCls, "executeRequest", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.args == null || param.args.length == 0 || param.args[0] == null) return;
                    Context sysCtx = extractSystemContext(param.thisObject);
                    handleRequestObject(sysCtx, param.args[0]);
                }
            });

            // Android 10 fallback: ActivityStarter.startActivityMayWait(..., Intent, ...)
            XposedBridge.hookAllMethods(starterCls, "startActivityMayWait", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.args == null) return;
                    Context sysCtx = extractSystemContext(param.thisObject);
                    for (int i = 0; i < param.args.length; i++) {
                        if (param.args[i] instanceof Intent) {
                            Intent redirected = maybeBuildGateIntent(sysCtx, (Intent) param.args[i], null, null);
                            if (redirected != null) {
                                param.args[i] = redirected;
                            }
                            break;
                        }
                    }
                }
            });

            XposedBridge.log("LiubendouVault: ActivityStarter hook active via authenticated ContentProvider IPC.");
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
    }

    private static void logRateLimited(String msg, Throwable t) {
        long now = System.currentTimeMillis();
        if (now - lastErrorLogMs > 10_000L) {
            lastErrorLogMs = now;
            XposedBridge.log("LiubendouVault: " + msg + (t != null ? (" (" + t.getClass().getSimpleName() + ": " + t.getMessage() + ")") : ""));
        }
    }

    private static void handleRequestObject(Context sysCtx, Object req) {
        try {
            Field intentField = findIntentField(req.getClass());
            if (intentField == null) return;
            Object val = intentField.get(req);
            if (!(val instanceof Intent)) return;

            String callingPkg = extractStringField(req, "callingPackage");
            String resolvedActivityPkg = extractActivityInfoPkg(req);

            Intent redirected = maybeBuildGateIntent(sysCtx, (Intent) val, callingPkg, resolvedActivityPkg);
            if (redirected != null) {
                intentField.set(req, redirected);
            }
        } catch (Throwable t) {
            logRateLimited("handleRequestObject failed", t);
        }
    }

    private static String extractStringField(Object obj, String name) {
        try {
            Object v = XposedHelpers.getObjectField(obj, name);
            return (v instanceof String) ? (String) v : null;
        } catch (Throwable t) {
            return null;
        }
    }

    private static String extractActivityInfoPkg(Object req) {
        try {
            Object ai = XposedHelpers.getObjectField(req, "activityInfo");
            if (ai instanceof ActivityInfo) {
                return ((ActivityInfo) ai).packageName;
            }
        } catch (Throwable t) {
            // Optional field across AOSP versions
        }
        return null;
    }

    private static Field findIntentField(Class<?> cls) {
        try {
            Field f = cls.getDeclaredField("intent");
            f.setAccessible(true);
            if (Intent.class.isAssignableFrom(f.getType())) return f;
        } catch (NoSuchFieldException e) {
            // Fall through to superclass scan
        }
        Class<?> cur = cls;
        while (cur != null && cur != Object.class) {
            for (Field f : cur.getDeclaredFields()) {
                if (Intent.class.isAssignableFrom(f.getType())) {
                    f.setAccessible(true);
                    return f;
                }
            }
            cur = cur.getSuperclass();
        }
        return null;
    }

    private static Context extractSystemContext(Object activityStarter) {
        if (activityStarter == null) return null;
        try {
            Object svc = XposedHelpers.getObjectField(activityStarter, "mService");
            if (svc != null) {
                Object ctx = XposedHelpers.getObjectField(svc, "mContext");
                if (ctx instanceof Context) return (Context) ctx;
            }
        } catch (Throwable t) {
            // Try Android 10 mSupervisor path below
        }
        try {
            Object sup = XposedHelpers.getObjectField(activityStarter, "mSupervisor");
            if (sup != null) {
                Object svc = XposedHelpers.getObjectField(sup, "mService");
                if (svc != null) {
                    Object ctx = XposedHelpers.getObjectField(svc, "mContext");
                    if (ctx instanceof Context) return (Context) ctx;
                }
            }
        } catch (Throwable t) {
            logRateLimited("Unable to resolve system_server Context", t);
        }
        return null;
    }

    private static Intent maybeBuildGateIntent(
            Context sysCtx, Intent origIntent, String callingPkg, String resolvedActivityPkg) {
        String targetPkg = resolveTargetPackage(sysCtx, origIntent, resolvedActivityPkg);
        boolean isLauncherIntent = Intent.ACTION_MAIN.equals(origIntent.getAction())
                && origIntent.hasCategory(Intent.CATEGORY_LAUNCHER);
        boolean hasExplicitComponent = origIntent.getComponent() != null;

        if (!GatePolicy.shouldInterceptTransition(
                callingPkg, targetPkg, isLauncherIntent, hasExplicitComponent, null)) {
            return null;
        }

        if (targetPkg.equals(cachedAllowPkg) && System.currentTimeMillis() < cachedAllowExpire) {
            return null;
        }

        Bundle gateRes = queryGateFromProvider(sysCtx, targetPkg);
        if (gateRes == null || gateRes.getBoolean("allow", true)) {
            cachedAllowPkg = targetPkg;
            cachedAllowExpire = System.currentTimeMillis() + 2000L;
            return null;
        }

        String launchToken = gateRes.getString("launch_token", null);
        if (launchToken == null || launchToken.isEmpty()) {
            logRateLimited("Provider denied package without launch token: " + targetPkg, null);
            return null;
        }

        Intent gateIntent = new Intent();
        gateIntent.setComponent(new ComponentName(SELF_PKG, SELF_PKG + ".AppGateActivity"));
        gateIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        gateIntent.putExtra(AppGateActivity.EXTRA_LAUNCH_TOKEN, launchToken);
        return gateIntent;
    }

    private static String resolveTargetPackage(Context sysCtx, Intent intent, String resolvedActivityPkg) {
        if (intent.getComponent() != null) {
            return intent.getComponent().getPackageName();
        }
        if (intent.getPackage() != null && !intent.getPackage().isEmpty()) {
            return intent.getPackage();
        }
        if (resolvedActivityPkg != null && !resolvedActivityPkg.isEmpty()) {
            return resolvedActivityPkg;
        }
        if (sysCtx != null) {
            try {
                PackageManager pm = sysCtx.getPackageManager();
                if (pm != null) {
                    ResolveInfo ri = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY);
                    if (ri != null && ri.activityInfo != null) {
                        return ri.activityInfo.packageName;
                    }
                }
            } catch (Throwable t) {
                logRateLimited("Implicit intent resolution failed", t);
            }
        }
        return null;
    }

    private static Bundle queryGateFromProvider(Context sysCtx, String targetPkg) {
        if (sysCtx == null) return null;
        try {
            return sysCtx.getContentResolver().call(STATE_URI, GatePolicy.METHOD_CHECK_GATE, targetPkg, null);
        } catch (Throwable t) {
            // Documented fail-open behavior before VaultStateProvider is ready during early boot
            logRateLimited("VaultStateProvider query failed (early boot / fail-open)", t);
            return null;
        }
    }
}
