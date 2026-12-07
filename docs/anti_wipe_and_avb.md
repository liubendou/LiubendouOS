# Anti-Wipe & Hardware Lock Architecture (3-Layer Defense)

LiubendouOS documents and implements defense-in-depth against both **data extraction** and **unauthorized factory reset**, while staying honest about hardware bootloader boundaries.

## Layer 1 — In-OS Anti-Factory-Reset & Uninstall Lock (All Android 8–16 Devices)

On a freshly initialized device (before adding Google/OEM accounts), provision `LiubendouVault` as **Device Owner**:

```bash
python3 tools/deploy_assistant.py --provision-device-owner --yes --json
# Equivalent direct ADB command:
adb shell dpm set-device-owner com.liubendou.vault/.VaultDeviceAdminReceiver
```

Then authenticate in **LiubendouVault → Device Owner Policy Controls → Apply Device Owner Hardening Restrictions** to enforce:
- `UserManager.DISALLOW_FACTORY_RESET` — disables Settings → Factory Reset
- `UserManager.DISALLOW_SAFE_BOOT` — blocks Safe Mode bypass
- `UserManager.DISALLOW_ADD_USER` — blocks Guest / Secondary User bypass
- `UserManager.DISALLOW_UNINSTALL_APPS` + `dpm.setUninstallBlocked(admin, "com.liubendou.vault", true)` — prevents uninstalling the guard

Combine with the optional kernel module (`kernel_patch/liubendou_guard_kernel.c`) to intercept software `reboot recovery`, `reboot bootloader`, `reboot fastboot`, and `reboot edl` calls until the configured SHA-256 secret is written to `/dev/lbd_guard`.

## Layer 2 — Physical Recovery Protection (Unlocked-BL Custom ROMs)

On devices with an unlocked bootloader, pressing `Volume Up + Power` boots the `recovery` partition directly. To prevent casual wipes via physical keys:
- Flash a **password-protected Recovery** (such as OrangeFox Recovery with password lock enabled), or remove wipe/format capabilities from your custom recovery build.

## Layer 3 — Hardware Bootloader & Fastboot Protection (`avb_custom_key`)

While a device's Bootloader remains **Unlocked**, Qualcomm/MediaTek/SoC Fastboot runs before Linux or Android boots and can still accept physical `fastboot erase`/`flash`. Software inside Android cannot intercept physical Fastboot on an unlocked bootloader.

- **For true hardware-enforced anti-reflash** (GrapheneOS-style): use a device that officially supports **`avb_custom_key`** (e.g., Google Pixel series), sign your ROM/kernel with your own AVB2 keypair, relock the Bootloader, and disable `OEM Unlocking` under Device Owner policy.
- **Warning for legacy devices (e.g., Xiaomi Mi 6 `sagit`)**: never relock the Bootloader on custom ROMs on devices that lack `avb_custom_key` support — doing so causes a Verified Boot hard lock (`System Destroyed`). Use **Hardware FBE + numeric PIN + 60-min idle BFU reboot** so even a physical wipe yields zero readable user data.
