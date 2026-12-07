#!/system/bin/sh
# ==============================================================================
# service.sh - LiubendouOS Universal Background Daemon
#   1. Multi-SoC kernel optimization & hardened sysctl (lbd-kernel-tune)
#   2. Multi-OEM Battery Charging Guard (Qualcomm, Pixel, Samsung, MTK, OPLUS, Moto, Huawei)
#   3. Optional BFU auto-reboot on idle lockscreen & screen-off USB data cut (safe restore)
#   4. Optional USB ConfigFS custom manufacturer/product labels (opt-in)
#   5. Optional export of Swiss-minimalist wallpapers to /sdcard/Pictures/LiubendouOS/
# ==============================================================================

MODDIR="${0%/*}"
DATA_DIR="/data/adb/liubendou"
CONF="$DATA_DIR/config.conf"

mkdir -p "$DATA_DIR"

if [ ! -f "$CONF" ]; then
    cat << 'EOF' > "$CONF"
# ==============================================================================
# LiubendouOS Universal Configuration (/data/adb/liubendou/config.conf)
# Changes take effect dynamically within 15 seconds (ZRAM changes on next reboot).
# ==============================================================================

# Enable early ZRAM optimization in post-fs-data (1=enabled, 0=keep ROM default)
ZRAM_TUNE_ENABLE=1
# Optional fixed ZRAM size in MB (0=auto-scale based on device RAM)
ZRAM_SIZE_MB=0

# Enable multi-SoC kernel & network tuning at boot (1=enabled, 0=disabled)
KERNEL_TUNE_ENABLE=1

# Battery anti-degradation charging guard (0=disabled by default for safety, 1=enabled)
# When enabled, pauses charging at BATTERY_STOP_PCT and resumes at BATTERY_RESUME_PCT.
BATTERY_GUARD_ENABLE=0
BATTERY_STOP_PCT=80
BATTERY_RESUME_PCT=70

# Auto-reboot to BFU encrypted state after N minutes locked (0=disabled, e.g. 1440 = 24h)
AUTO_REBOOT_LOCKED_MINUTES=0

# Cut USB data channel while screen is locked (0=disabled by default so ADB stays safe, 1=enabled)
USB_LOCK_WHEN_SCREEN_OFF=0

# Optional USB ConfigFS device string customization (0=disabled, 1=enabled)
USB_BRAND_ENABLE=0
USB_MANUFACTURER="LIUBENDOU"
USB_PRODUCT="LiubendouOS Device"

# Export bundled Swiss-minimalist wallpapers to /sdcard/Pictures/LiubendouOS/ on first boot
EXPORT_WALLPAPERS=1
EOF
fi

. "$CONF"

while [ "$(getprop sys.boot_completed)" != "1" ]; do
    sleep 1
done
sleep 3

# 1. Run universal multi-SoC kernel tuner
if [ "${KERNEL_TUNE_ENABLE:-1}" = "1" ] && [ -x /system/bin/lbd-kernel-tune ]; then
    /system/bin/lbd-kernel-tune >/dev/null 2>&1
fi

# 2. Subtle universal boot confirmation haptic (Android 11+ cmd vibrator or legacy timed_output)
if command -v cmd >/dev/null 2>&1; then
    cmd vibrator vibrate 35 >/dev/null 2>&1
elif [ -w /sys/class/timed_output/vibrator/enable ]; then
    echo 35 > /sys/class/timed_output/vibrator/enable 2>/dev/null
fi

# 3. Export Swiss-minimalist wallpapers on first boot (never overwrites user's current wallpaper)
WALL_DST="/sdcard/Pictures/LiubendouOS"
if [ "${EXPORT_WALLPAPERS:-1}" = "1" ] && [ -d "$MODDIR/assets/wallpapers" ] && [ ! -f "$WALL_DST/liubendou_home_obsidian.png" ]; then
    mkdir -p "$WALL_DST" 2>/dev/null
    cp -f "$MODDIR/assets/wallpapers/"*.png "$WALL_DST/" 2>/dev/null
fi

# 4. Optional USB ConfigFS string customization (auto-discovers gadget directory)
apply_usb_branding() {
    [ "${USB_BRAND_ENABLE:-0}" != "1" ] && return
    GDIR=""
    if [ -d /config/usb_gadget/g1 ]; then
        GDIR="/config/usb_gadget/g1"
    else
        for d in /config/usb_gadget/*; do
            [ -d "$d/strings/0x409" ] && GDIR="$d" && break
        done
    fi
    [ -z "$GDIR" ] && return
    [ -n "$USB_MANUFACTURER" ] && echo "$USB_MANUFACTURER" > "$GDIR/strings/0x409/manufacturer" 2>/dev/null
    [ -n "$USB_PRODUCT" ] && echo "$USB_PRODUCT" > "$GDIR/strings/0x409/product" 2>/dev/null
}
apply_usb_branding

# 5. Install/update LiubendouVault in /data/app (immune to KernelSU/APatch/Magisk system umount),
#    grant non-invasive permissions, and start coordinator service
PKG="com.liubendou.vault"
APK_SRC="$MODDIR/assets/LiubendouVault.apk"
if [ -f "$APK_SRC" ]; then
    CUR_VER="$(dumpsys package "$PKG" 2>/dev/null | awk -F= '/versionCode=/{print $2; exit}' | awk '{print $1}')"
    if [ -z "$CUR_VER" ] || [ "$CUR_VER" -lt 220 ] 2>/dev/null; then
        pm install -r "$APK_SRC" >/dev/null 2>&1
    fi
fi
pm grant "$PKG" android.permission.POST_NOTIFICATIONS 2>/dev/null
appops set "$PKG" ACCESS_RESTRICTED_SETTINGS allow 2>/dev/null
appops set "$PKG" SYSTEM_ALERT_WINDOW allow 2>/dev/null
settings put secure show_ime_with_hard_keyboard 1 2>/dev/null
am start-foreground-service -n "$PKG/.VaultBackgroundService" >/dev/null 2>&1

# 6. Universal Multi-OEM Battery Charging Control (auto-probes vendor sysfs nodes)
# Returns 0 if a supported node was written, 1 if unsupported on this kernel.
set_charging_allowed() {
    ALLOW="$1"
    # Normal polarity nodes: 1 = charging enabled, 0 = charging paused
    for node in \
        /sys/class/power_supply/battery/charging_enabled \
        /sys/class/power_supply/battery/battery_charging_enabled \
        /sys/class/power_supply/battery/mmi_charging_enable \
        /sys/class/power_supply/main/charging_enabled \
        /sys/class/power_supply/charger/charging_enabled; do
        if [ -w "$node" ]; then
            echo "$ALLOW" > "$node" 2>/dev/null && return 0
        fi
    done

    # Inverted polarity nodes: 0 = charging enabled, 1 = charging paused / suspended
    INV_VAL="1"
    [ "$ALLOW" = "1" ] && INV_VAL="0"
    for node in \
        /sys/class/power_supply/battery/input_suspend \
        /sys/class/power_supply/battery/batt_slate_mode \
        /sys/class/power_supply/battery/charge_disable \
        /sys/class/power_supply/battery/stop_charging_enable; do
        if [ -w "$node" ]; then
            echo "$INV_VAL" > "$node" 2>/dev/null && return 0
        fi
    done
    return 1
}

# Universal Android 8 - Android 16 keyguard/lockscreen detection
is_device_locked() {
    if dumpsys window policy 2>/dev/null | grep -Eq "mShowingLockscreen=true|isStatusBarKeyguard=true|showing=true|isKeyguardLocked=true"; then
        return 0
    fi
    if dumpsys trust 2>/dev/null | grep -Eq "deviceLocked=1|deviceLocked=true"; then
        return 0
    fi
    return 1
}

# 7. Background monitor loop
LOCKED_SECONDS=0
USB_BLOCKED=0
SAVED_USB_CONFIG=""
CHARGE_PAUSED=0

while true; do
    sleep 15
    [ -f "$CONF" ] && . "$CONF"

    # A. Multi-OEM Battery Guard
    if [ "${BATTERY_GUARD_ENABLE:-0}" = "1" ]; then
        CAP="$(cat /sys/class/power_supply/battery/capacity 2>/dev/null)"
        if [ -n "$CAP" ]; then
            STOP_AT="${BATTERY_STOP_PCT:-80}"
            RESUME_AT="${BATTERY_RESUME_PCT:-70}"
            if [ "$CAP" -ge "$STOP_AT" ] && [ "$CHARGE_PAUSED" = "0" ]; then
                if set_charging_allowed 0; then
                    CHARGE_PAUSED=1
                fi
            elif [ "$CAP" -le "$RESUME_AT" ] && [ "$CHARGE_PAUSED" = "1" ]; then
                set_charging_allowed 1
                CHARGE_PAUSED=0
            fi
        fi
    elif [ "$CHARGE_PAUSED" = "1" ]; then
        set_charging_allowed 1
        CHARGE_PAUSED=0
    fi

    # B. Optional Screen-Off USB Data Cut & Idle Lockscreen BFU Auto-Reboot
    if [ "${USB_LOCK_WHEN_SCREEN_OFF:-0}" = "1" ] || [ "${AUTO_REBOOT_LOCKED_MINUTES:-0}" -gt 0 ]; then
        if is_device_locked; then
            LOCKED_SECONDS=$((LOCKED_SECONDS + 15))
            if [ "${USB_LOCK_WHEN_SCREEN_OFF:-0}" = "1" ] && [ "$USB_BLOCKED" = "0" ]; then
                CUR_USB="$(getprop sys.usb.config 2>/dev/null)"
                if [ -n "$CUR_USB" ] && [ "$CUR_USB" != "none" ]; then
                    SAVED_USB_CONFIG="$CUR_USB"
                fi
                setprop sys.usb.config none 2>/dev/null
                USB_BLOCKED=1
            fi
            if [ "${AUTO_REBOOT_LOCKED_MINUTES:-0}" -gt 0 ]; then
                LIMIT_SEC=$((AUTO_REBOOT_LOCKED_MINUTES * 60))
                if [ "$LOCKED_SECONDS" -ge "$LIMIT_SEC" ]; then
                    sync
                    reboot
                fi
            fi
        else
            LOCKED_SECONDS=0
            if [ "$USB_BLOCKED" = "1" ]; then
                RESTORE_USB="${SAVED_USB_CONFIG:-mtp,adb}"
                setprop sys.usb.config "$RESTORE_USB" 2>/dev/null
                apply_usb_branding
                USB_BLOCKED=0
            fi
        fi
    fi
done &
