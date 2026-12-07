<div align="center">
  <h1>LiubendouOS</h1>
  <p><strong>Universal Android Hardening, Multi-SoC Kernel/ZRAM/Battery Tuner & Pre-Launch LSPosed App Gate — in one 4.81 MB Magisk / KernelSU / APatch module</strong></p>

  <p>
    <a href="LICENSE"><img src="https://img.shields.io/badge/License-Apache--2.0%20%2F%20GPL--2.0-111111" alt="License"></a>
    <a href=".github/workflows/build.yml"><img src="https://img.shields.io/badge/Android-API%2026%2B%20(minSdk%2026)-111111" alt="Android API 26+"></a>
    <a href="skills/liubendou-os/SKILL.md"><img src="https://img.shields.io/badge/Agent%20Skill%20%2B%20MCP-Ready-111111" alt="Agent Skill & MCP"></a>
    <a href="README.zh-CN.md">简体中文</a>
  </p>

  <img src="docs/previews/boot_animation_preview.gif" alt="LiubendouOS Swiss-Minimalist Boot Animation" width="220" />
</div>

**LiubendouOS** is an open-source Android tuning, hardening, and local App Gate suite built with Java, POSIX Shell, C, and Python for rooted Android devices (**Magisk**, **KernelSU**, **KernelSU-Next**, **APatch**) and standalone non-rooted installs (`LiubendouVault.apk`, `minSdk=26`, `targetSdk=34`). It combines multi-SoC kernel/ZRAM tuning, a persistent multi-OEM charging guard, Swiss-minimalist boot/audio assets, an offline `AndroidKeyStore` AES-256-GCM notes vault, and a pre-launch LSPosed `ActivityStarter` App Gate (with Accessibility fallback) into a single **4.81 MB** flashable ZIP (`83.7 KB` compiled DEX, **0** `INTERNET` permissions verified via both Manifest XML and `aapt2 dump permissions`), alongside a native Agent Skill and zero-dependency stdio **MCP** server.

---

## Before / After Comparison

| Typical Fragmented Root Setup | With LiubendouOS v2.3.0 |
| :--- | :--- |
| Stack 4+ separate modules (charging controller + ZRAM script + sysctl tweaks + overlay app locker) and hand-edit CPU core IDs per SoC | Flash **1 universal 4.81 MB ZIP** — dynamically probes `cpufreq/policy*`, UtilClamp/SchedTune, and **9 OEM battery control sysfs nodes** with read-back verification |
| Accessibility-only overlay app lockers react after the target window renders, and legacy Xposed lockers break on Android 12+ `Settings.Global` `@Readable` restrictions | **Pre-launch `ActivityStarter` redirect** via LSPosed / Vector covering launcher, cross-app implicit (`ACTION_VIEW`), and in-task starts, backed by least-privilege `ContentProvider` IPC and single-use 128-bit launch tokens |
| Post-boot `swapoff` can stall ZRAM reconfiguration once swap pages are dirty | Pre-Zygote `post-fs-data.sh` configures `zstd`/`lz4` ZRAM early before userspace allocates heavy swap |
| Manual ADB probing, custom-resolution asset generation, and packaging | **Scriptable CLI & AI Agent tooling** (`npx skills add`, `--json --yes` CLI, stdio MCP server, and automated JVM/Shell/Python test suite) |

---

## Quick Start

Tell **Claude Code**, **Cursor**, **Codex**, or **Antigravity**:

> Please clone `https://github.com/liubendou/LiubendouOS`, run `python3 tests/run_all_tests.py` and `python3 benchmarks/run_benchmarks.py --json` to verify everything locally, and build the universal Magisk/KernelSU/APatch module for my connected Android device.

Or run directly from the shell:

```bash
# Option A: Install as an Agent Skill
npx skills add liubendou/LiubendouOS

# Option B: Install the Python CLI & stdio MCP server
pip install git+https://github.com/liubendou/LiubendouOS.git
liubendou-os --help
```

> **Android Phone Flash:** Download `LiubendouOS_Universal_Module.zip` from Releases and flash in **Magisk / KernelSU / KernelSU-Next / APatch**, or install `LiubendouVault.apk` standalone on an unrooted Android 8.0+ (`minSdk=26`) device.

---

## Objective Comparison & Scope

> Local footprint, permission audits (`AndroidManifest.xml` + `aapt2`), Ogg Opus decoding, static security checks, and unit tests are reproducible via [`benchmarks/run_benchmarks.py`](./benchmarks/run_benchmarks.py) and [`tests/run_all_tests.py`](./tests/run_all_tests.py).

| Dimension | **LiubendouOS v2.3.0** | **Manual Multi-Module Setup** | **ACC (VR-25)** | **Accessibility-Only App Lockers** |
| :--- | :---: | :---: | :---: | :---: |
| Delivery Footprint | **4.81 MB ZIP** (`83.7 KB` DEX, `1.07 MB` APK) | 4+ separate modules/scripts | ~2 MB CLI module | Typically 15–60 MB |
| Pre-Launch App Gate | **LSPosed `ActivityStarter` redirect** + Accessibility fallback | Separate third-party locker | Not included | Reactive window monitoring only |
| Whitelist & IPC Security | **43 exact entries** + dynamic HOME/IME discovery, least-privilege UID IPC, 128-bit launch tokens | Varies by module | N/A | Often substring or unauthenticated IPC |
| Brute-Force & Hardware Vault | **PBKDF2 (120k) + persistent exponential lockout + optional NFC 2FA + AES-256-GCM notes** | Separate app required | Not included | Varies; rarely hardware-keystore backed |
| Multi-OEM Battery Charge Cap | **9 control sysfs nodes** with read-back & restart-safe state (opt-in) | Separate module | **100+ charging switches** | Not included |
| Pre-Zygote ZRAM & Verified Sysctl | **Included** (auto-scaled RAM, `rp_filter=2`, `tcp_ecn=2`, preserves `iostats`) | Manual scripts | Not included | Not included |
| Offline-Only (`INTERNET` Permission) | **0 network permissions** (CI-verified via XML + `aapt2`) | Varies | CLI only | Often requests network |
| AI Agent Automation (`SKILL.md` + MCP) | **Native** (zero-dependency stdio MCP + `--json`) | None | None | None |

**Honest Selection & Threat Model Advice ([SECURITY.md](./SECURITY.md)):**
- **Want OS-level verified boot & hardened userspace?** A Magisk/KernelSU module operates at a different layer than a full hardened OS. If you own a **Google Pixel** and want `avb_custom_key` hardware verified boot and hardened bionic/malloc across the entire OS, install **GrapheneOS**.
- **Only need deep charging curves on obscure hardware?** **ACC (VR-25)** maintains a much larger device-specific charging switch database.
- **Threat Model Honesty:** LiubendouOS App Gate is designed for physical-access friction and local hardening, not as an unbypassable security boundary against an attacker with root/physical bootloader access. The LSPosed hook intentionally fails open during early boot before `VaultStateProvider` mounts to avoid bricking/lockout, and uses a 15-second post-unlock approval window. Passive NFC tag UIDs are cloneable and are therefore enforced only as a **2FA second factor** paired with the PBKDF2 passphrase (never single-factor). See [`SECURITY.md`](./SECURITY.md) for the complete threat model.

---

## 30-Second Minimal Examples

```bash
# 1. Build APK + universal Magisk/KernelSU/APatch ZIP (non-interactive JSON output)
python3 tools/package_module.py --yes --json

# 2. Run automated unit & security tests (Java JVM + Shell logic + Python/MCP/Static checks)
python3 tests/run_all_tests.py

# 3. Run reproducible footprint, Manifest/aapt2 permission, sh -n, and Opus verification
python3 benchmarks/run_benchmarks.py --json

# 4. Probe connected Android device over ADB (JSON mode for CI / AI agents)
python3 tools/deploy_assistant.py --probe --json
```

### Connect via MCP (Claude Code / Cursor / Antigravity)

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

Or generate Swiss-minimalist boot animations & wallpapers for any screen resolution:

```bash
python3 tools/gen_brand_assets.py --width 1080 --height 2400 --brand-cn "六本豆" --brand-en "LIUBENDOU"
```

---

## Core Architecture & Hardening Guarantees (v2.3.0)

1. **Hardened App Gate (`GatePolicy` + `VaultStateProvider` + `AppGateActivity`)**:
   - **Exact-match whitelist only**: 43 built-in system/OEM entries plus runtime-discovered `CATEGORY_HOME` launchers, enabled Android IMEs, and default dialers. Zero substring matching (attacker package names like `com.evil.launchertools` cannot bypass).
   - **Least-privilege IPC**: `set_gate_config`, `approve_pkg`, `clear_audit`, `pop_alert`, and `consume_launch_token` are strictly limited to `Process.myUid()`. `adb shell` (`SHELL_UID 2000`) receives `SecurityException` on all control-plane methods.
   - **Anti-spoofing & Anti-redirect**: `AppGateActivity` sets `FLAG_SECURE`, immediately exits without rendering unless it consumes a valid single-use 128-bit `launch_token` issued by `VaultStateProvider`, and never forwards untrusted `Parcelable` Intents (resumes strictly via `getLaunchIntentForPackage`). `SecurityAlertActivity` is `exported="false"`.
   - **Credential strength & brute-force defense**: Minimum **8-char** gate passphrase and **10-char** admin password (`PBKDF2-HMAC-SHA256`, 120k iterations), persistent exponential backoff (`30s -> 60s -> 120s -> 300s -> 600s` from attempt 5), persistent file-backed DCE audit log (`vault_audit.log`), and NFC enforced strictly as **2FA** alongside passphrase.
2. **Real-Device KernelSU / LSPosed 2.x Compliance**:
   - Installs `LiubendouVault.apk` into `/data/app/` (immune to KernelSU/APatch `/system` `umount`), stores config and audit logs atomically in `getFilesDir()` (immune to LSPosed 2.2.x `SharedPreferences` `/data/misc/apexdata` redirection), and auto-sets `show_ime_with_hard_keyboard=1` for kernels with virtual touch-keyboard input nodes.
3. **Reliable Background Daemon & Safe Sysctl (`service.sh` + `lbd-kernel-tune`)**:
   - Scoped lockscreen detection (avoids false positives on StatusBar/NavBar `showing=true`).
   - Screen-off USB restore falls back strictly to `none` (never silently enables `adb`).
   - Persistent battery guard state file (`charge_paused`) with sysfs read-back verification so a failed resume retries automatically instead of leaving charging stuck off.
   - Mobile/VPN-safe network defaults (`rp_filter=2`, `tcp_ecn=2`), preserves kernel `iostats`, and read-back verifies critical sysctl nodes.
4. **Optional Kernel Guard Module (`kernel_patch/liubendou_guard_kernel.c`)**:
   - Root-only `/dev/lbd_guard` (`0200` + `CAP_SYS_ADMIN`), strict length validation (`-EINVAL` on >64 bytes, no prefix truncation), monotonic exponential lockout, and checked `proc_create`.
   - **Note**: `liubendou_should_block_flash_reboot()` is an exported helper symbol that requires custom kernel builders to patch `kernel/reboot.c` (see [`kernel_patch/reboot_hook.patch`](./kernel_patch/reboot_hook.patch)); flashing the Magisk/KSU ZIP alone does not activate kernel reboot interception.

---

## Frequently Asked Questions (FAQ)

### 1. Does flashing `LiubendouOS_Universal_Module.zip` alone block `reboot bootloader` or `recovery`?
No. Software flash-reboot interception requires compiling `kernel_patch/liubendou_guard_kernel.c` into a custom kernel and invoking `liubendou_should_block_flash_reboot()` from `kernel/reboot.c` (see [`kernel_patch/KERNEL_INTEGRATION.md`](./kernel_patch/KERNEL_INTEGRATION.md)). At the Android userspace layer, LiubendouOS provides Device Owner anti-wipe controls (`DISALLOW_FACTORY_RESET`, `DISALLOW_SAFE_BOOT`, `DISALLOW_UNINSTALL_APPS`) documented in [`docs/anti_wipe_and_avb.md`](./docs/anti_wipe_and_avb.md).

### 2. Can `adb shell` disable the App Gate via `content call`?
No. Since v2.3.0, `VaultStateProvider` enforces a least-privilege per-method UID matrix (`GatePolicy.isCallerAuthorized`): `SHELL_UID (2000)` is rejected with `SecurityException` on `set_gate_config`, `approve_pkg`, `clear_audit`, `get_audit`, and token endpoints.

### 3. Will flashing this break Samsung devices, dual-SIM/VPN networking, or Vulkan rendering?
`customize.sh` detects Samsung `.qmg` boot animations and skips `bootanimation.zip` overlay automatically; `system.prop` leaves `ro.product.*` and GPU renderers untouched; `lbd-kernel-tune` uses `rp_filter=2` (loose mode for multi-homed mobile/VPN traffic), `tcp_ecn=2`, and preserves `iostats` and GPU thermal throttling.

### 4. Can I use `LiubendouVault.apk` without root?
Yes. Install `dist/LiubendouVault.apk` directly on any unrooted Android 8.0+ (`minSdk=26`) device to use the AndroidKeyStore AES-256-GCM notes vault, Accessibility App Gate, NFC 2FA binding, and minimalist wallpapers.

---

## License

- Android application, scripts, tests, and tooling: **Apache-2.0** ([LICENSE](./LICENSE))
- Optional Linux kernel module (`kernel_patch/liubendou_guard_kernel.c`): **GPL-2.0-only**
