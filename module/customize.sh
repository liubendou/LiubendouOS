#!/system/bin/sh
# ==============================================================================
# customize.sh - LiubendouOS Universal Installer (Magisk / KernelSU / APatch)
# Auto-adapts bootanimation mount path across AOSP, Pixel, HyperOS/MIUI,
# ColorOS/OxygenOS, OriginOS, Nothing OS, and LineageOS.
# ==============================================================================
SKIPUNZIP=0

API="$(getprop ro.build.version.sdk)"
DEV="$(getprop ro.product.device)"
MODEL="$(getprop ro.product.model)"
ARCH="$(getprop ro.product.cpu.abi)"

ui_print "===================================================="
ui_print "  L I U B E N D O U   O S   v2.1.0  (Open Source)"
ui_print "===================================================="
ui_print "- Device : ${MODEL:-Unknown} (${DEV:-generic})"
ui_print "- Android: API ${API:-unknown} | ABI: ${ARCH:-unknown}"

if [ -n "$API" ] && [ "$API" -lt 26 ]; then
    abort "! Android 8.0 (API 26) or newer is required."
fi

# Dynamically mirror bootanimation.zip to the active ROM media path(s)
BOOT_SRC="$MODPATH/system/media/bootanimation.zip"
if [ -f "$BOOT_SRC" ]; then
    if [ -f /system/media/bootsamsung.qmg ] || [ -f /system/media/bootsamsungloop.qmg ]; then
        ui_print "! Samsung QMG boot animation detected; skipping bootanimation.zip overlay."
        rm -f "$BOOT_SRC"
    else
        PLACED=0
        if [ -f /system/product/media/bootanimation.zip ] || [ -f /product/media/bootanimation.zip ]; then
            mkdir -p "$MODPATH/system/product/media"
            cp -f "$BOOT_SRC" "$MODPATH/system/product/media/bootanimation.zip"
            ui_print "- Installed bootanimation -> /system/product/media/"
            PLACED=1
        fi
        if [ -f /system/system_ext/media/bootanimation.zip ] || [ -f /system_ext/media/bootanimation.zip ]; then
            mkdir -p "$MODPATH/system/system_ext/media"
            cp -f "$BOOT_SRC" "$MODPATH/system/system_ext/media/bootanimation.zip"
            ui_print "- Installed bootanimation -> /system/system_ext/media/"
            PLACED=1
        fi
        if [ -f /system/media/bootanimation.zip ] || [ "$PLACED" = "0" ]; then
            ui_print "- Installed bootanimation -> /system/media/"
        else
            rm -f "$BOOT_SRC"
        fi
    fi
fi

# Mirror UI sounds to /system/product/media/audio/ui if ROM uses product audio overlay
if [ -d /system/product/media/audio/ui ] || [ -d /product/media/audio/ui ]; then
    mkdir -p "$MODPATH/system/product/media/audio/ui"
    cp -f "$MODPATH/system/media/audio/ui/"*.ogg "$MODPATH/system/product/media/audio/ui/" 2>/dev/null
    ui_print "- Installed Ogg Opus UI sounds -> /system/product/media/audio/ui/"
else
    ui_print "- Installed Ogg Opus UI sounds -> /system/media/audio/ui/"
fi

# Set clean permissions
set_perm_recursive "$MODPATH" 0 0 0755 0644
set_perm "$MODPATH/post-fs-data.sh" 0 0 0755
set_perm "$MODPATH/service.sh" 0 0 0755
set_perm "$MODPATH/action.sh" 0 0 0755
set_perm "$MODPATH/system/bin/lbd-kernel-tune" 0 0 0755
set_perm "$MODPATH/system/bin/lbd-shell-sandbox" 0 0 0755
set_perm "$MODPATH/system/priv-app/LiubendouVault/LiubendouVault.apk" 0 0 0644

ui_print "----------------------------------------------------"
ui_print "  Config file: /data/adb/liubendou/config.conf"
ui_print "  CLI status : su -c 'lbd-kernel-tune status'"
ui_print "  Reboot to apply LiubendouOS."
ui_print "===================================================="
