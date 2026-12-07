#!/system/bin/sh
# ==============================================================================
# post-fs-data.sh - LiubendouOS Early Boot (Pre-Zygote) ZRAM & Sysctl Baseline
# Universal multi-device RAM scaling (2GB - 24GB+) with zero post-boot swapoff stall.
# ==============================================================================

DATA_DIR="/data/adb/liubendou"
CONF="$DATA_DIR/config.conf"
ZRAM_TUNE_ENABLE=1
ZRAM_SIZE_MB=0

[ -f "$CONF" ] && . "$CONF"

w() {
    [ -e "$1" ] && echo "$2" > "$1" 2>/dev/null
}

# 1. Adaptive early ZRAM initialization (runs before Zygote when swap has ~0 dirty pages)
if [ "${ZRAM_TUNE_ENABLE:-1}" = "1" ] && [ -d /sys/block/zram0 ]; then
    MEM_KB="$(awk '/MemTotal/ {print $2}' /proc/meminfo 2>/dev/null)"
    MEM_MB=$(( ${MEM_KB:-4096000} / 1024 ))

    if [ "${ZRAM_SIZE_MB:-0}" -gt 256 ]; then
        TARGET_MB="$ZRAM_SIZE_MB"
    elif [ "$MEM_MB" -le 4200 ]; then
        TARGET_MB=$(( MEM_MB * 65 / 100 ))
    elif [ "$MEM_MB" -le 8500 ]; then
        TARGET_MB=$(( MEM_MB * 55 / 100 ))
    elif [ "$MEM_MB" -le 13000 ]; then
        TARGET_MB=6144
    else
        TARGET_MB=4096
    fi

    [ "$TARGET_MB" -lt 1024 ] && TARGET_MB=1024
    ZRAM_BYTES=$(( TARGET_MB * 1048576 ))

    CPU_CNT="$(nproc 2>/dev/null || grep -c '^processor' /proc/cpuinfo 2>/dev/null || echo 4)"
    [ "${CPU_CNT:-4}" -lt 2 ] && CPU_CNT=2

    AVAIL_ALGS="$(cat /sys/block/zram0/comp_algorithm 2>/dev/null)"
    TARGET_ALG=""
    for alg in zstd lz4 lzo-rle; do
        case "$AVAIL_ALGS" in
            *"$alg"*) TARGET_ALG="$alg"; break ;;
        esac
    done

    if [ -n "$TARGET_ALG" ]; then
        swapoff /dev/block/zram0 2>/dev/null
        w /sys/block/zram0/reset 1
        w /sys/block/zram0/max_comp_streams "$CPU_CNT"
        w /sys/block/zram0/comp_algorithm "$TARGET_ALG"
        w /sys/block/zram0/disksize "$ZRAM_BYTES"
        mkswap /dev/block/zram0 >/dev/null 2>&1
        swapon -p 100 /dev/block/zram0 >/dev/null 2>&1 || swapon /dev/block/zram0 >/dev/null 2>&1
    fi
fi

# 2. Early kernel security sysctl baseline
w /proc/sys/kernel/kptr_restrict 2
w /proc/sys/kernel/dmesg_restrict 1
w /proc/sys/kernel/yama/ptrace_scope 2
w /proc/sys/vm/page-cluster 0
