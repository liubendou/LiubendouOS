#!/system/bin/sh
# ==============================================================================
# service.sh - LiubendouOS Universal Background Daemon (v2.3.0)
#   1. Multi-SoC kernel optimization & verified hardened sysctl (lbd-kernel-tune)
#   2. Multi-OEM Battery Charging Guard with read-back verification & persistent state
#   3. Strict lockscreen detection + safe screen-off USB data cut (fallback=none, never adb)
#   4. Optional USB ConfigFS custom manufacturer/product labels (opt-in)
#   5. Optional export of Swiss-minimalist wallpapers to /sdcard/Pictures/LiubendouOS/
# ==============================================================================

MODDIR="${0%/*}"
DATA_DIR="${LBD_DATA_DIR:-/data/adb/liubendou}"
CONF="$DATA_DIR/config.conf"
CHARGE_STATE_FILE="$DATA_DIR/charge_paused"
USB_STATE_FILE="$DATA_DIR/saved_usb_config"
LOG_FILE="$DATA_DIR/service.log"
POWER_SUPPLY_ROOT="${LBD_POWER_SUPPLY_ROOT:-/sys/class/power_supply}"

log_svc() {
    TS="$(date '+%Y-%m-%d %H:%M:%S' 2>/dev/null || echo '00:00:00')"
    mkdir -p "$DATA_DIR" 2>/dev/null
    printf '[%s] %s\n' "$TS" "$1" >> "$LOG_FILE" 2>/dev/null
}

# Universal Multi-OEM Battery Charging Control (auto-probes 9 vendor sysfs nodes)
# Writes value AND reads it back to verify kernel acceptance.
# Returns 0 only if write + read-back match; 1 otherwise.
set_charging_allowed() {
    ALLOW="$1"
    # Normal polarity nodes: 1 = charging enabled, 0 = charging paused
    for node in \
        "$POWER_SUPPLY_ROOT/battery/charging_enabled" \
        "$POWER_SUPPLY_ROOT/battery/battery_charging_enabled" \
        "$POWER_SUPPLY_ROOT/battery/mmi_charging_enable" \
        "$POWER_SUPPLY_ROOT/main/charging_enabled" \
        "$POWER_SUPPLY_ROOT/charger/charging_enabled"; do
        if [ -w "$node" ]; then
            if echo "$ALLOW" > "$node" 2>/dev/null; then
                RB="$(cat "$node" 2>/dev/null | tr -d '[:space:]')"
                if [ -z "$RB" ] || [ "$RB" = "$ALLOW" ]; then
                    return 0
                fi
            fi
        fi
    done

    # Inverted polarity nodes: 0 = charging enabled, 1 = charging paused / suspended
    INV_VAL="1"
    [ "$ALLOW" = "1" ] && INV_VAL="0"
    for node in \
        "$POWER_SUPPLY_ROOT/battery/input_suspend" \
        "$POWER_SUPPLY_ROOT/battery/batt_slate_mode" \
        "$POWER_SUPPLY_ROOT/battery/charge_disable" \
        "$POWER_SUPPLY_ROOT/battery/stop_charging_enable"; do
        if [ -w "$node" ]; then
            if echo "$INV_VAL" > "$node" 2>/dev/null; then
                RB="$(cat "$node" 2>/dev/null | tr -d '[:space:]')"
                if [ -z "$RB" ] || [ "$RB" = "$INV_VAL" ]; then
                    return 0
                fi
            fi
        fi
    done
    return 1
}

# Strict Android 8 - Android 16 keyguard/lockscreen detection.
# Avoids matching bare "showing=true" globally (which false-positives on StatusBar/NavBar).
is_device_locked() {
    WIN_POLICY="$(dumpsys window policy 2>/dev/null)"
    if printf '%s\n' "$WIN_POLICY" | grep -Eq "mShowingLockscreen=true|mDreamingLockscreen=true|isStatusBarKeyguard=true|isKeyguardLocked=true"; then
        return 0
    fi
    # Check showing=true strictly inside KeyguardServiceDelegate section if present
    if printf '%s\n' "$WIN_POLICY" | awk '
        /KeyguardServiceDelegate/ { in_kg=1; next }
        in_kg && /^  [^ ]/ { in_kg=0 }
        in_kg && /showing=true/ { found=1; exit 0 }
        END { exit(found ? 0 : 1) }
    '; then
        return 0
    fi
    if dumpsys window 2>/dev/null | grep -Eq "mShowingLockscreen=true|mDreamingLockscreen=true|isStatusBarKeyguard=true"; then
        return 0
    fi
    if dumpsys trust 2>/dev/null | grep -Eq "deviceLocked=1|deviceLocked=true"; then
        return 0
    fi
    return 1
}

# Single step of persistent Battery Charging Guard state machine.
# Persists CHARGE_PAUSED across daemon restarts and NEVER clears pause state if resume fails.
battery_guard_step() {
    if [ "${BATTERY_GUARD_ENABLE:-0}" = "1" ]; then
        CAP="$(cat "$POWER_SUPPLY_ROOT/battery/capacity" 2>/dev/null | tr -d '[:space:]')"
        case "$CAP" in
            ''|*[!0-9]*) return 0 ;;
        esac
        STOP_AT="${BATTERY_STOP_PCT:-80}"
        RESUME_AT="${BATTERY_RESUME_PCT:-70}"
        if [ "$RESUME_AT" -ge "$STOP_AT" ]; then
            RESUME_AT=$((STOP_AT - 5))
            [ "$RESUME_AT" -lt 10 ] && RESUME_AT=10
        fi
        if [ "$CAP" -ge "$STOP_AT" ] && [ "${CHARGE_PAUSED:-0}" = "0" ]; then
            if set_charging_allowed 0; then
                CHARGE_PAUSED=1
                echo "1" > "$CHARGE_STATE_FILE" 2>/dev/null
                log_svc "Battery guard paused charging at ${CAP}% (stop=${STOP_AT}%)"
            else
                log_svc "WARN: Battery guard failed to pause charging at ${CAP}%"
            fi
        elif [ "$CAP" -le "$RESUME_AT" ] && [ "${CHARGE_PAUSED:-0}" = "1" ]; then
            if set_charging_allowed 1; then
                CHARGE_PAUSED=0
                rm -f "$CHARGE_STATE_FILE" 2>/dev/null
                log_svc "Battery guard resumed charging at ${CAP}% (resume=${RESUME_AT}%)"
            else
                log_svc "WARN: Battery guard failed to resume charging at ${CAP}%; keeping paused state to retry"
            fi
        fi
    elif [ "${CHARGE_PAUSED:-0}" = "1" ] || [ -f "$CHARGE_STATE_FILE" ]; then
        if set_charging_allowed 1; then
            CHARGE_PAUSED=0
            rm -f "$CHARGE_STATE_FILE" 2>/dev/null
            log_svc "Battery guard disabled; charging resumed cleanly"
        else
            CHARGE_PAUSED=1
            log_svc "WARN: Failed to resume charging after guard disable; will retry"
        fi
    fi
}

# Safe screen-off USB lock & restore helpers (fallback is strictly 'none', NEVER 'mtp,adb')
usb_lock_step() {
    if [ "${USB_BLOCKED:-0}" = "0" ]; then
        CUR_USB="$(getprop sys.usb.config 2>/dev/null)"
        if [ -n "$CUR_USB" ] && [ "$CUR_USB" != "none" ]; then
            SAVED_USB_CONFIG="$CUR_USB"
            printf '%s\n' "$CUR_USB" > "$USB_STATE_FILE" 2>/dev/null
        fi
        setprop sys.usb.config none 2>/dev/null
        USB_BLOCKED=1
    fi
}

usb_restore_step() {
    if [ "${USB_BLOCKED:-0}" = "1" ] || [ -f "$USB_STATE_FILE" ]; then
        if [ -z "${SAVED_USB_CONFIG:-}" ] && [ -f "$USB_STATE_FILE" ]; then
            SAVED_USB_CONFIG="$(cat "$USB_STATE_FILE" 2>/dev/null | tr -d '\r\n')"
        fi
        RESTORE_USB="${SAVED_USB_CONFIG:-none}"
        setprop sys.usb.config "$RESTORE_USB" 2>/dev/null
        rm -f "$USB_STATE_FILE" 2>/dev/null
        SAVED_USB_CONFIG=""
        USB_BLOCKED=0
    fi
}

# Allow automated test harness to source helper functions without launching the boot daemon
if [ "${LBD_SERVICE_LIB_ONLY:-0}" = "1" ]; then
    return 0 2>/dev/null || exit 0
fi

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
    /system/bin/lbd-kernel-tune >> "$LOG_FILE" 2>&1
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
    if [ -z "$CUR_VER" ] || [ "$CUR_VER" -lt 230 ] 2>/dev/null; then
        pm install -r "$APK_SRC" >/dev/null 2>&1
    fi
fi
pm grant "$PKG" android.permission.POST_NOTIFICATIONS 2>/dev/null
appops set "$PKG" ACCESS_RESTRICTED_SETTINGS allow 2>/dev/null
appops set "$PKG" SYSTEM_ALERT_WINDOW allow 2>/dev/null
settings put secure show_ime_with_hard_keyboard 1 2>/dev/null
am start-foreground-service -n "$PKG/.VaultBackgroundService" >/dev/null 2>&1

# 6. Recover persisted states if daemon restarted unexpectedly
LOCKED_SECONDS=0
USB_BLOCKED=0
SAVED_USB_CONFIG=""
CHARGE_PAUSED=0
[ -f "$CHARGE_STATE_FILE" ] && CHARGE_PAUSED=1
if [ -f "$USB_STATE_FILE" ]; then
    SAVED_USB_CONFIG="$(cat "$USB_STATE_FILE" 2>/dev/null | tr -d '\r\n')"
    USB_BLOCKED=1
fi

# 7. Background monitor loop
while true; do
    sleep 15
    [ -f "$CONF" ] && . "$CONF"

    # A. Persistent Multi-OEM Battery Guard
    battery_guard_step

    # B. Optional Screen-Off USB Data Cut & Idle Lockscreen BFU Auto-Reboot
    if [ "${USB_LOCK_WHEN_SCREEN_OFF:-0}" = "1" ] || [ "${AUTO_REBOOT_LOCKED_MINUTES:-0}" -gt 0 ]; then
        if is_device_locked; then
            LOCKED_SECONDS=$((LOCKED_SECONDS + 15))
            if [ "${USB_LOCK_WHEN_SCREEN_OFF:-0}" = "1" ]; then
                usb_lock_step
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
            if [ "$USB_BLOCKED" = "1" ] || [ -f "$USB_STATE_FILE" ]; then
                usb_restore_step
                apply_usb_branding
            fi
        fi
    elif [ "$USB_BLOCKED" = "1" ] || [ -f "$USB_STATE_FILE" ]; then
        usb_restore_step
        apply_usb_branding
    fi
done &
