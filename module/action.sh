#!/system/bin/sh
# One-tap status viewer for Magisk 28+ / KernelSU / APatch Manager Action button
if [ -x /system/bin/lbd-kernel-tune ]; then
    /system/bin/lbd-kernel-tune status
else
    echo "LiubendouOS module active. Reboot if freshly installed."
fi
