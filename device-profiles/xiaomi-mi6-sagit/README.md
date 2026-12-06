# Optional Device Profiles

To preserve 100% cross-device safety, the core `LiubendouOS` Magisk/KernelSU/APatch module **never** bundles SoC-specific `thermal-engine.conf` files, hardware splash partitions, or `ro.product.*` spoofing.

Contributors who want to maintain device-specific add-ons (e.g., Xiaomi Mi 6 `sagit`, Pixel, OnePlus, Redmi) can place optional opt-in profiles in `device-profiles/<vendor>-<device>-<codename>/`:

- `README.md` — Device notes (SoC, Linux kernel version, A/B vs A-only, bootloader/AVB notes)
- Optional resolution generator command, e.g.:
  ```bash
  python3 tools/gen_brand_assets.py --width 1080 --height 2400 --fps 30
  ```

## Xiaomi Mi 6 (`sagit`, MSM8998, Linux 4.4, A-only) Notes
- Screen resolution: `1080x1920` (16:9) — default generator output fits natively.
- Partition scheme: A-only (non-A/B), no `avb_custom_key` support. **Do not relock Bootloader on custom ROMs.**
- Battery charging control sysfs: `/sys/class/power_supply/battery/charging_enabled` (auto-detected by `service.sh`).
