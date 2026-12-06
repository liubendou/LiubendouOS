---
name: liubendou-os
description: >-
  Use when a user wants to build, customize, harden, or deploy the LiubendouOS universal
  Android 8-16 Magisk/KernelSU/APatch module, generate custom-resolution Swiss-minimalist
  Android boot animations and wallpapers, configure an LSPosed/Vector zero-latency App Gate,
  or inspect live kernel/ZRAM/battery-guard telemetry over ADB.
---

# LiubendouOS Agent Skill

## Trigger Scenarios
- User asks to install, customize, build, or deploy `LiubendouOS` or `LiubendouVault`.
- User wants a single open-source Android hardening & kernel/ZRAM/battery-guard module for Magisk, KernelSU, KernelSU-Next, or APatch across Snapdragon, MediaTek, Tensor, or Exynos phones.
- User wants to generate a custom-resolution `bootanimation.zip` or minimalist Android wallpapers.

## Non-Interactive Execution Workflow
1. Verify toolchain and footprint with structured JSON output:
   ```bash
   python3 benchmarks/run_benchmarks.py --json
   ```
2. *(Optional)* Regenerate boot animation and wallpapers for the target phone's native resolution:
   ```bash
   python3 tools/gen_brand_assets.py --width 1080 --height 2400 --brand-cn "六本豆" --brand-en "LIUBENDOU"
   ```
3. Compile `LiubendouVault.apk` and package `dist/LiubendouOS_Universal_Module.zip` non-interactively:
   ```bash
   python3 tools/package_module.py --yes --json
   ```
4. Probe connected Android device or push release artifacts without interactive prompts:
   ```bash
   python3 tools/deploy_assistant.py --probe --json
   python3 tools/deploy_assistant.py --push-module --yes --json
   ```
5. Verify exit code is `0` and parse the returned JSON before reporting results.

## Guardrails & Pitfalls to Avoid
- Always pass `--yes --json` (or `--probe --json`) instead of invoking interactive menus.
- Never hardcode SoC-specific `thermal-engine.conf` files, `ro.product.*` spoofing, or `debug.hwui.renderer=skiagl` into `module/system.prop`.
- Never commit `*.jks`, `*.keystore`, `*.apk`, or `kernel_patch/lbd_secret.h` into Git.
- Never instruct users to relock a custom-ROM bootloader unless the device officially supports `avb_custom_key`.
