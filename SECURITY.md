# Security Policy & Threat Model

## Honest Security Scope & Boundaries

LiubendouOS is a modular hardening, kernel/ZRAM tuning, and convenience App Gate suite for rooted Android devices (Magisk / KernelSU / APatch) and standalone Android installs. It is **not** a replacement for a full hardened OS with hardware verified boot (such as GrapheneOS on Pixel devices).

### Explicitly Documented Threat Model & Tradeoffs
- **Pre-Launch Hook vs. Accessibility Fallback**:
  - With **LSPosed / Vector** active, `FrameworkAppGateHook` redirects cross-app Activity launches inside `system_server` (`ActivityStarter`) before the target Activity renders, covering launcher launches, implicit cross-app intents (e.g., `ACTION_VIEW` / shares / notifications), and in-task cross-app transitions while exempting intra-app navigation (`callingPkg == targetPkg`).
  - **Availability Tradeoff (Fail-Open Window)**: During early boot before `VaultStateProvider` mounts, or if the provider fails to respond, the hook fails open and logs a rate-limited diagnostic message so the user cannot be permanently locked out of their device.
  - **Approval Window**: After successful authorization, a 15-second package window (`VaultStateProvider`) and 2-second hook micro-cache allow the app to launch smoothly.
  - Without LSPosed, `VaultGateAccessibilityService` provides window-transition monitoring (reactive fallback, not pre-launch).
- **Zero Substring Whitelisting**: Both the LSPosed hook and Accessibility service use **exact package-name matching** against `GatePolicy.SYSTEM_WHITELIST` plus dynamically discovered installed HOME launchers, enabled Android IMEs, and default dialers. Attacker-controlled package names containing substrings like `"launcher"` or `"keyboard"` cannot bypass the gate.
- **Least-Privilege IPC Isolation (`VaultStateProvider`)**:
  - `set_gate_config`, `approve_pkg`, `clear_audit`, `pop_alert`, and `consume_launch_token` are restricted strictly to `Process.myUid()`.
  - `SYSTEM_UID (1000)` may only call `check_gate`, `get_status`, and `issue_launch_token`.
  - `SHELL_UID (2000)` (`adb shell`) is **denied** (`SecurityException`) from modifying gate configuration, approving packages, reading/clearing audit logs, or issuing/consuming tokens; it may only query read-only `get_status` and append length-capped sandbox audit lines.
- **Anti-Spoofing & Anti-Intent-Redirection (`AppGateActivity`)**:
  - `AppGateActivity` sets `FLAG_SECURE` and immediately finishes without rendering unless it consumes a valid, single-use 128-bit `launch_token` issued by `VaultStateProvider` (`myUid` / `SYSTEM_UID` only).
  - Untrusted `Parcelable` `original_intent` forwarding has been removed; unlocking resumes strictly via `PackageManager.getLaunchIntentForPackage(verifiedTargetPkg)`.
  - `SecurityAlertActivity` is `android:exported="false"`.
- **Cryptography, Brute-Force Lockout & NFC 2FA**:
  - **Zero Network Permissions**: `LiubendouVault` declares no `android.permission.INTERNET` (verified against both `AndroidManifest.xml` and compiled APK `aapt2 dump permissions` in CI).
  - **Passphrases & Admin Password**: Minimum **8 characters** (App Gate) and **10 characters** (Admin Master Password), stored as salted `PBKDF2WithHmacSHA256` (`120,000` iterations, 16-byte `SecureRandom` salt, constant-time `MessageDigest.isEqual`).
  - **Persistent Exponential Lockout**: Consecutive failures are persisted in atomic JSON storage and trigger `30s -> 60s -> 120s -> 300s -> 600s` lockouts starting at attempt 5, with lockout events written to the persistent DCE file-backed audit log (`vault_audit.log`).
  - **NFC Tag Second Factor (2FA)**: Because passive NFC tag UIDs can be read and cloned with hardware tools (e.g., PN532), NFC tags are **never** accepted as a single-factor unlock. When bound, NFC serves as a physical presence **second factor** paired with the PBKDF2 passphrase (with Admin Master Password as documented lost-tag recovery).
  - **Encrypted Local Notes**: `AndroidKeyStore` hardware-backed `AES/GCM/NoPadding` (256-bit key, keystore-generated 96-bit IV per write).
- **Optional Kernel Guard Module (`kernel_patch/liubendou_guard_kernel.c`)**:
  - `/dev/lbd_guard` is restricted to `0200` + `CAP_SYS_ADMIN`, rejects oversized inputs (>64 bytes) with `-EINVAL` (never truncates), and enforces monotonic exponential backoff (`5s -> 15s -> 60s -> 300s`).
  - `liubendou_should_block_flash_reboot()` is an exported symbol that **only takes effect if a custom kernel builder patches `kernel/reboot.c`** (see `kernel_patch/reboot_hook.patch`). Flashing the Magisk/KSU ZIP alone does not activate kernel reboot interception.
- **Bootloader Warning**: Never relock your device's Bootloader on a custom ROM unless the hardware officially supports custom `avb_custom_key` signing (e.g., Google Pixel with GrapheneOS).

## Reporting a Vulnerability

Please report security issues privately via GitHub Security Advisories on the repository rather than opening a public issue with exploit details.
