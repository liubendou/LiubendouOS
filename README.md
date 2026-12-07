<div align="center">
  <h1>LiubendouOS</h1>
  <p><strong>Universal Android 8–16 Hardening, Multi-SoC Kernel Tuner & Zero-Latency LSPosed/Vector App Gate — in one 4.8 MB Magisk / KernelSU / APatch module</strong></p>

  <p>
    <a href="LICENSE"><img src="https://img.shields.io/badge/License-Apache--2.0%20%2F%20GPL--2.0-111111" alt="License"></a>
    <a href=".github/workflows/build.yml"><img src="https://img.shields.io/badge/Android-8.0%20--%2016%20(API%2026--36)-111111" alt="Android 8-16"></a>
    <a href="skills/liubendou-os/SKILL.md"><img src="https://img.shields.io/badge/Agent%20Skill%20%2B%20MCP-Ready-111111" alt="Agent Skill & MCP"></a>
    <a href="README.zh-CN.md">简体中文</a>
  </p>

  <img src="docs/previews/boot_animation_preview.gif" alt="LiubendouOS Swiss-Minimalist Boot Animation" width="220" />
</div>

**LiubendouOS** is an open-source Android hardening, multi-SoC kernel tuning, and system-level app gate suite built with Java, POSIX Shell, C, and Python for rooted Android 8–16 devices (Magisk, KernelSU, KernelSU-Next, APatch) and standalone non-rooted phones (`LiubendouVault.apk`). It replaces fragmented 4-module root setups with a single **4.80 MB** universal module (`65.2 KB` compiled DEX, **0** network permissions, **9** auto-probed OEM charging-limit sysfs nodes, and **0 ms** pre-launch ActivityStarter interception via SELinux-safe `ContentProvider` IPC), while shipping a native Agent Skill and stdio **MCP** server for **Claude Code**, **Cursor**, **Codex**, **Antigravity**, and **OpenClaw**.

---

## Before / After Comparison (15 Seconds)

| Without LiubendouOS (Before) | With LiubendouOS (After) |
| :--- | :--- |
| Stack 4+ separate modules (ACC + ZRAM script + sysctl tweaks + overlay app locker) and manually edit core IDs/frequencies per phone | Flash **1 universal 4.80 MB ZIP** — dynamically probes `cpufreq/policy*`, UtilClamp/SchedTune, and **9 OEM battery nodes** |
| Accessibility overlay lockers leak ~140 ms frame flashes and break on Android 12–16 due to `Settings.Global` `@Readable` restrictions | **0 ms pre-launch redirect** via LSPosed / Vector `ActivityStarter` hook + UID-checked `ContentProvider` IPC (100% SELinux Enforcing safe) |
| Post-boot `swapoff` freezes ZRAM reconfiguration when dirty swap pages already exist | Pre-Zygote `post-fs-data.sh` configures `zstd`/`lz4` ZRAM in milliseconds with ~0 dirty pages |
| Manual ADB debugging, brand customization, and config inspection | **1-command AI agent workflow** via `npx skills add`, `--json --yes` CLI, or stdio MCP server |

---

## Zero-Friction Install: Tell Your AI to Set It Up

Copy and paste this prompt into **Claude Code**, **Cursor**, **Codex**, or **Antigravity**:

> Please install and configure `https://github.com/liubendou/LiubendouOS`, verify the local benchmark suite (`benchmarks/run_benchmarks.py --json`), and build the universal Magisk/KernelSU/APatch module for my connected Android phone.

Or install manually in one line:

```bash
# Option A: Install as an Agent Skill (Claude Code / Cursor / Codex / Antigravity)
npx skills add liubendou/LiubendouOS

# Option B: Install the Python CLI & stdio MCP server directly
pip install git+https://github.com/liubendou/LiubendouOS.git
liubendou-os --help
```

> **Android Phone Quick Flash:** Download `LiubendouOS_Universal_Module.zip` from Releases and flash in **Magisk / KernelSU / KernelSU-Next / APatch**, or install `LiubendouVault.apk` standalone on any unrooted Android 8–16 phone.

---

## Why LiubendouOS? (Objective Comparison & Benchmarks)

> All local footprint, audio decode, and shell checks are reproducible via [`benchmarks/run_benchmarks.py`](./benchmarks/run_benchmarks.py) (`python3 benchmarks/run_benchmarks.py --json`).

| Dimension | **LiubendouOS v2.2.0** | **GrapheneOS** | **ACC (VR-25)** | **Legacy Overlay App Lockers** |
| :--- | :---: | :---: | :---: | :---: |
| Supported Hardware | **Any Android 8–16 (Snapdragon / MediaTek / Tensor / Exynos)** | Google Pixel only | Any rooted Android | Any Android |
| Single-Package Size / Bytecode | **4.80 MB ZIP** (`65.2 KB` DEX, `1.06 MB` APK) | Full OS image (~1.5 GB) | ~2 MB CLI module | 15–60 MB (often ad-SDK heavy) |
| Pre-Launch App Gate (LSPosed / Vector) | **0 ms `ActivityStarter` hook** + Accessibility fallback | Secondary User Profiles | Not included | Overlay only (~140 ms flash) |
| Hardware-Backed Local Notes Vault | **AndroidKeyStore AES-256-GCM** + PBKDF2-HMAC-SHA256 | OS-level FBE | Not included | Rarely hardware-backed |
| Multi-OEM Battery Charge Cap | **9 OEM sysfs nodes** auto-probed (opt-in) | Pixel native charging opt. | **100+ charging switches** | Not included |
| Pre-Zygote Adaptive ZRAM & Sysctl | **Included** (2 GB–24 GB+ RAM auto-scaling) | Built into OS kernel | Not included | Not included |
| AI Agent Automation (`SKILL.md` + MCP + `--json`) | **Native** (Claude Code / Cursor / Codex / Antigravity) | None | None | None |
| Offline-Only (`INTERNET` permission) | **0 network permissions** | Full OS | CLI only | Often requests network |

**Honest Selection Advice:**
- If you own a **Google Pixel** and want verified boot with `avb_custom_key` and hardened bionic/malloc across the entire OS, install **GrapheneOS** — a Magisk module cannot replace Pixel hardware verified boot.
- If you only need ultra-granular voltage/current/temperature charging schedules across obscure devices, **ACC (VR-25)** has the deepest charging-switch database.
- If you run a **non-Pixel Android phone** (Xiaomi, OnePlus, Samsung, Nothing, Motorola, Sony, MediaTek) and want a single offline-only, open-source package combining **LSPosed/Vector zero-latency App Gate + AndroidKeyStore AES-256-GCM vault + pre-Zygote ZRAM/kernel hardening + multi-OEM battery guard + AI agent tooling**, choose **LiubendouOS**.

---

## 30-Second Minimal Examples

```bash
# 1. Build APK + universal Magisk/KernelSU/APatch ZIP (non-interactive JSON output)
python3 tools/package_module.py --yes --json

# 2. Run reproducible footprint, POSIX sh, and RFC 7845 Opus verification benchmarks
python3 benchmarks/run_benchmarks.py --json

# 3. Probe connected Android device over ADB (JSON mode for CI / AI agents)
python3 tools/deploy_assistant.py --probe --json
```

### Connect via MCP (Claude Code / Cursor / Antigravity)

Add the zero-dependency stdio MCP server to your `mcpServers` config:

```json
{
  "mcpServers": {
    "liubendou-os": {
      "command": "python3",
      "args": ["/path/to/LiubendouOS/tools/mcp_server.py"]
    }
  }
}
```

Or customize the Swiss-minimalist boot animation & wallpapers for any screen resolution:

```bash
python3 tools/gen_brand_assets.py --width 1080 --height 2400 --brand-cn "六本豆" --brand-en "LIUBENDOU"
```

---

## Core Architecture & Safety Guarantees

1. **Zero Lockout & Zero OEM Breakage**: App Gate defaults to **standby** until you set your own PBKDF2-HMAC-SHA256 passphrase (`120,000` iterations + random salt). Dynamic launcher (`CATEGORY_HOME`) and IME (`DEFAULT_INPUT_METHOD`) discovery plus **46** built-in OEM safeguards prevent lockouts across Pixel, HyperOS/MIUI, OneUI, ColorOS/OxygenOS, OriginOS, Nothing OS, and Harmony/EMUI. `system.prop` never spoofs `ro.product.*` or forces `skiagl`.
2. **Android 12–16 & KernelSU/LSPosed 2.x Real-Device Compliance**: Installs `LiubendouVault.apk` to `/data/app/` (immune to KernelSU/APatch `umount`), stores config as atomic JSON in `getFilesDir()` (immune to LSPosed 2.2.x `SharedPreferences` `/data/misc/apexdata` redirection), uses UID-restricted `VaultStateProvider` IPC, forces soft-keyboard auto-popup on `AppGateActivity`, and auto-grants `ACCESS_RESTRICTED_SETTINGS`.
3. **3-Layer Anti-Wipe Protection ([docs/anti_wipe_and_avb.md](./docs/anti_wipe_and_avb.md))**: One-command Device Owner provisioning (`python3 tools/deploy_assistant.py --provision-device-owner --yes`) enforces `DISALLOW_FACTORY_RESET`, `DISALLOW_SAFE_BOOT`, `DISALLOW_ADD_USER`, `DISALLOW_UNINSTALL_APPS`, and `setUninstallBlocked`, paired with optional kernel reboot interception (`kernel_patch/liubendou_guard_kernel.c`), password-locked Recovery guidance, and `avb_custom_key` hardware relocking notes.
4. **Runtime Hot Config (`/data/adb/liubendou/config.conf`)**: Toggle 80%/70% battery guard, lockscreen idle BFU auto-reboot, lockscreen USB data cutoff (safely restores original `sys.usb.config` on unlock), and ZRAM size without reflashing. Run `su -c "lbd-kernel-tune status"` or tap the **Action** button in Magisk 28+ / KernelSU / APatch.

---

## Frequently Asked Questions (FAQ)

### 1. How does LiubendouOS differ from GrapheneOS or traditional Android app lockers?
GrapheneOS is a full Pixel-exclusive hardened OS, whereas LiubendouOS runs as a single 4.80 MB Magisk/KernelSU/APatch module (or standalone APK) on any Android 8–16 device. Unlike Accessibility-only overlay app lockers that flash ~140 ms of app content and break on Android 12+ `Settings.Global` restrictions, LiubendouOS redirects `ActivityStarter` inside `system_server` via LSPosed/Vector and UID-authenticated `ContentProvider` IPC with zero network permissions.

### 2. Does it support Claude Code, Cursor, Codex, Antigravity, and MCP?
Yes. Install the bundled Agent Skill via `npx skills add liubendou/LiubendouOS`, run any CLI script with `--json --yes`, or register `tools/mcp_server.py` (zero external Python dependencies) in your MCP host configuration.

### 3. Will flashing this break Samsung devices, camera HALs, or Vulkan rendering?
No. `customize.sh` detects Samsung `.qmg` boot animations and skips `bootanimation.zip` overlay automatically, `system.prop` leaves `ro.product.*` and GPU renderers untouched, and `lbd-kernel-tune` never disables GPU thermal throttling.

### 4. Can I use LiubendouVault without root?
Yes. Install `dist/LiubendouVault.apk` directly on any unrooted Android 8–16 phone to use the AndroidKeyStore AES-256-GCM encrypted notes vault, Accessibility App Gate, NFC physical key binding, and Swiss-minimalist wallpapers.

---

## License

- Android application, scripts, and tooling: **Apache-2.0** ([LICENSE](./LICENSE))
- Optional Linux kernel module (`kernel_patch/liubendou_guard_kernel.c`): **GPL-2.0-only**
