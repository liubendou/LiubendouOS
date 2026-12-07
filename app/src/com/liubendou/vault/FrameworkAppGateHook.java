package com.liubendou.vault;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * Universal LSPosed / Xposed Framework App Gate Hook (Android 10 - Android 16).
 * - Queries VaultStateProvider via ContentResolver.call() (SELinux Enforcing safe, no Settings.Global keys).
 * - Uses 2-second per-package micro-cache to eliminate redundant Binder IPC during internal screen transitions.
 * - Broad multi-OEM whitelist prevents accidental lockout on Pixel, Xiaomi, Samsung, OnePlus, OPPO, Vivo, Nothing, etc.
 */
public class FrameworkAppGateHook implements IXposedHookLoadPackage {

    private static final String SELF_PKG = "com.liubendou.vault";
    private static final Uri STATE_URI = Uri.parse("content://com.liubendou.vault.state");

    private static volatile String cachedAllowPkg = "";
    private static volatile long cachedAllowExpire = 0L;

    private static final Set<String> HARD_WHITELIST = new HashSet<>(Arrays.asList(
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
            "org.fcitx.fcitx5.android"
    ));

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
                            Intent redirected = maybeBuildGateIntent(sysCtx, (Intent) param.args[i]);
                            if (redirected != null) {
                                param.args[i] = redirected;
                            }
                            break;
                        }
                    }
                }
            });

            XposedBridge.log("LiubendouVault: ActivityStarter hook active via ContentProvider IPC.");
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
    }

    private static void handleRequestObject(Context sysCtx, Object req) {
        try {
            Field intentField = findIntentField(req.getClass());
            if (intentField == null) return;
            Object val = intentField.get(req);
            if (!(val instanceof Intent)) return;

            Intent redirected = maybeBuildGateIntent(sysCtx, (Intent) val);
            if (redirected != null) {
                intentField.set(req, redirected);
            }
        } catch (Throwable ignored) {
        }
    }

    private static Field findIntentField(Class<?> cls) {
        try {
            Field f = cls.getDeclaredField("intent");
            f.setAccessible(true);
            if (Intent.class.isAssignableFrom(f.getType())) return f;
        } catch (Throwable ignored) {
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
        } catch (Throwable ignored) {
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
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static Intent maybeBuildGateIntent(Context sysCtx, Intent origIntent) {
        String targetPkg = resolveTargetPackage(origIntent);
        if (targetPkg == null || isWhitelisted(targetPkg)) {
            return null;
        }
        if (!shouldInterceptIntent(origIntent)) {
            return null;
        }
        if (targetPkg.equals(cachedAllowPkg) && System.currentTimeMillis() < cachedAllowExpire) {
            return null;
        }
        if (queryAllowFromProvider(sysCtx, targetPkg)) {
            cachedAllowPkg = targetPkg;
            cachedAllowExpire = System.currentTimeMillis() + 2000L;
            return null;
        }

        Intent gateIntent = new Intent();
        gateIntent.setComponent(new ComponentName(SELF_PKG, SELF_PKG + ".AppGateActivity"));
        gateIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        gateIntent.putExtra(AppGateActivity.EXTRA_TARGET_PKG, targetPkg);
        gateIntent.putExtra(AppGateActivity.EXTRA_ORIGINAL_INTENT, new Intent(origIntent));
        return gateIntent;
    }

    private static String resolveTargetPackage(Intent intent) {
        if (intent.getComponent() != null) {
            return intent.getComponent().getPackageName();
        }
        return intent.getPackage();
    }

    private static boolean shouldInterceptIntent(Intent intent) {
        if (Intent.ACTION_MAIN.equals(intent.getAction()) && intent.hasCategory(Intent.CATEGORY_LAUNCHER)) {
            return true;
        }
        return intent.getComponent() != null && (intent.getFlags() & Intent.FLAG_ACTIVITY_NEW_TASK) != 0;
    }

    private static boolean isWhitelisted(String pkg) {
        return HARD_WHITELIST.contains(pkg)
                || pkg.contains("inputmethod")
                || pkg.contains("keyboard")
                || pkg.contains("launcher")
                || pkg.contains("systemui");
    }

    private static boolean queryAllowFromProvider(Context sysCtx, String targetPkg) {
        if (sysCtx == null) return true;
        try {
            Bundle res = sysCtx.getContentResolver().call(STATE_URI, "check_gate", targetPkg, null);
            if (res != null) {
                return res.getBoolean("allow", true);
            }
        } catch (Throwable ignored) {
            // Fail-open during early boot before ContentProvider is mounted
            return true;
        }
        return true;
    }
}
