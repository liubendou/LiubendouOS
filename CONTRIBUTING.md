# Contributing to LiubendouOS

Contributions are welcome! Please keep the following engineering principles in mind:

1. **Zero Personal Data or Hardcoded Secrets**: Never commit personal names, photos, private keystores (`*.jks`), passwords, or secret hashes (`kernel_patch/lbd_secret.h`).
2. **Universal Device Safety**:
   - Do not hardcode SoC-specific core indices (e.g., `cpu0`/`cpu4`), frequency tables, or `vendor/etc/thermal-engine.conf` inside `module/`.
   - Do not modify `ro.product.*` in `module/system.prop` or disable hardware thermal throttling.
   - Keep shell scripts strictly POSIX `sh` compatible (`sh -n` clean) for Android `mksh` / `toybox`.
3. **Device-Specific Add-ons**: Place optional single-device profiles and notes under `device-profiles/<vendor>-<device>-<codename>/`.
4. **Testing Before PR**:
   ```bash
   sh -n module/customize.sh module/post-fs-data.sh module/service.sh module/action.sh module/system/bin/lbd-kernel-tune module/system/bin/lbd-shell-sandbox
   python3 tools/package_module.py
   ```
