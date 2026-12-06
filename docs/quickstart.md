# Quickstart Guide

## 1. Flash on Any Rooted Android 8–16 Phone

1. Download `LiubendouOS_Universal_Module.zip` from Releases (or build with `python3 tools/package_module.py --yes`).
2. Flash in **Magisk**, **KernelSU**, **KernelSU-Next**, or **APatch**, then reboot.
3. *(Optional, recommended)* Enable `LiubendouVault` inside **LSPosed** or **Vector** with scope set strictly to **System Framework (`android`)**, then reboot.
4. Open **LiubendouVault** to set your App Gate passphrase and Admin Master Password, choose **Selected Apps** or **All Non-System Apps**, and toggle the gate ON.

## 2. Configure Runtime Guards

Edit `/data/adb/liubendou/config.conf` (changes apply automatically within 15 seconds):

```ini
ZRAM_TUNE_ENABLE=1
BATTERY_GUARD_ENABLE=1
BATTERY_STOP_PCT=80
BATTERY_RESUME_PCT=70
AUTO_REBOOT_LOCKED_MINUTES=0
USB_LOCK_WHEN_SCREEN_OFF=0
```

Verify live status anytime via terminal or the Magisk/KSU/APatch **Action** button:

```bash
su -c "lbd-kernel-tune status"
```

## 3. Use with AI Coding Agents (Claude Code / Cursor / Codex / Antigravity)

- **Agent Skill**: `npx skills add liubendou/LiubendouOS`
- **MCP Server**: `python3 tools/mcp_server.py` (stdio JSON-RPC 2.0, zero external dependencies)
- **Non-Interactive CLI**:
  ```bash
  python3 tools/package_module.py --yes --json
  python3 tools/deploy_assistant.py --probe --json
  python3 benchmarks/run_benchmarks.py --json
  ```
