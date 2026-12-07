#!/usr/bin/env python3
"""
deploy_assistant.py - Universal Multi-Device Android ADB Deployment Assistant for LiubendouOS.
Supports both interactive menu and agent-friendly non-interactive flags (--probe, --push-module,
--install-apk, --status, --yes, --json) with structured exit codes.
"""

import argparse
import json
import pathlib
import shutil
import subprocess
import sys

REPO_ROOT = pathlib.Path(__file__).resolve().parent.parent
DIST_ZIP = REPO_ROOT / "dist" / "LiubendouOS_Universal_Module.zip"
DIST_APK = REPO_ROOT / "dist" / "LiubendouVault.apk"


def run_adb(args, check=False) -> str:
    adb = shutil.which("adb")
    if not adb:
        raise RuntimeError("`adb` not found in PATH. Install Android platform-tools and retry.")
    p = subprocess.run([adb, *args], capture_output=True, text=True)
    if check and p.returncode != 0:
        raise RuntimeError(f"adb {' '.join(args)} failed: {p.stderr.strip()}")
    return (p.stdout + "\n" + p.stderr).strip()


def probe_device() -> dict:
    devs = run_adb(["devices"])
    lines = [l for l in devs.splitlines()[1:] if l.strip() and "\tdevice" in l]
    if not lines:
        return {
            "connected": False,
            "error": "No authorized ADB device detected. Connect Android phone with USB Debugging enabled.",
        }

    def prop(k):
        return run_adb(["shell", "getprop", k]).strip()

    root_mgr = "None / Unrooted"
    su_out = run_adb(["shell", "su", "-c", "id"]).strip()
    if "uid=0" in su_out:
        if "magisk" in run_adb(["shell", "su", "-c", "magisk -v"]).lower():
            root_mgr = "Magisk"
        elif run_adb(["shell", "su", "-c", "ls /data/adb/ksu 2>/dev/null"]).strip():
            root_mgr = "KernelSU"
        elif run_adb(["shell", "su", "-c", "ls /data/adb/ap 2>/dev/null"]).strip():
            root_mgr = "APatch"
        else:
            root_mgr = "Rooted (su available)"

    return {
        "connected": True,
        "manufacturer": prop("ro.product.manufacturer"),
        "model": prop("ro.product.model"),
        "codename": prop("ro.product.device"),
        "android_release": prop("ro.build.version.release"),
        "api_level": prop("ro.build.version.sdk"),
        "abi": prop("ro.product.cpu.abi"),
        "partition_scheme": prop("ro.boot.slot_suffix") or "A-only",
        "kernel": run_adb(["shell", "uname", "-r"]).strip(),
        "root_manager": root_mgr,
    }


def emit(data: dict, as_json: bool) -> None:
    if as_json:
        print(json.dumps(data, indent=2, ensure_ascii=False))
    else:
        for k, v in data.items():
            print(f"  {k:<18}: {v}")


def main() -> int:
    parser = argparse.ArgumentParser(description="LiubendouOS Universal Multi-Device ADB Assistant")
    parser.add_argument("--probe", action="store_true", help="Probe connected Android device info and exit")
    parser.add_argument("--push-module", action="store_true", help="Push LiubendouOS_Universal_Module.zip to /sdcard/Download/")
    parser.add_argument("--install-apk", action="store_true", help="Install LiubendouVault.apk standalone via adb install -r")
    parser.add_argument("--provision-device-owner", action="store_true", help="Provision LiubendouVault as Device Owner (requires 0 accounts on freshly reset device)")
    parser.add_argument("--status", action="store_true", help="Query live `lbd-kernel-tune status` over ADB")
    parser.add_argument("--json", action="store_true", help="Emit structured JSON output")
    parser.add_argument("-y", "--yes", "--non-interactive", action="store_true", help="Non-interactive mode")
    args = parser.parse_args()

    try:
        info = probe_device()
    except RuntimeError as exc:
        emit({"connected": False, "error": str(exc)}, args.json)
        return 2

    if not info.get("connected"):
        emit(info, args.json)
        return 1

    # Non-interactive direct flag execution (ideal for CI & AI agents)
    if args.probe:
        emit(info, args.json)
        return 0

    if args.push_module:
        if not DIST_ZIP.exists():
            emit({"ok": False, "error": f"Missing {DIST_ZIP}. Run `python3 tools/package_module.py --yes` first."}, args.json)
            return 1
        out = run_adb(["push", str(DIST_ZIP), "/sdcard/Download/LiubendouOS_Universal_Module.zip"], check=True)
        emit({"ok": True, "action": "push_module", "remote": "/sdcard/Download/LiubendouOS_Universal_Module.zip", "adb_output": out}, args.json)
        return 0

    if args.install_apk:
        if not DIST_APK.exists():
            emit({"ok": False, "error": f"Missing {DIST_APK}. Run `python3 tools/build_apk.py` first."}, args.json)
            return 1
        out = run_adb(["install", "-r", str(DIST_APK)], check=True)
        emit({"ok": True, "action": "install_apk", "adb_output": out}, args.json)
        return 0

    if args.provision_device_owner:
        out = run_adb(["shell", "dpm", "set-device-owner", "com.liubendou.vault/.VaultDeviceAdminReceiver"])
        ok = "Success" in out
        emit({"ok": ok, "action": "provision_device_owner", "adb_output": out}, args.json)
        return 0 if ok else 1

    if args.status:
        out = run_adb(["shell", "su", "-c", "/system/bin/lbd-kernel-tune status"])
        emit({"ok": True, "action": "status", "output": out}, args.json)
        return 0

    if args.yes or args.json:
        emit(info, args.json)
        return 0

    # Interactive terminal mode
    print("============================================================")
    print("  LiubendouOS Universal Device Probe")
    print("============================================================")
    emit(info, False)
    print("============================================================")
    print("\nSelect action:")
    print("  [1] Push LiubendouOS_Universal_Module.zip to /sdcard/Download/")
    print("  [2] Install LiubendouVault.apk standalone")
    print("  [3] Inspect live kernel status (`su -c lbd-kernel-tune status`)")
    print("  [4] View current module config (`/data/adb/liubendou/config.conf`)")
    print("  [0] Exit")

    choice = input("\nEnter choice [1/2/3/4/0]: ").strip()
    if choice == "1":
        if not DIST_ZIP.exists():
            print(f"[!] Missing {DIST_ZIP}. Run `python3 tools/package_module.py --yes` first.")
            return 1
        print(run_adb(["push", str(DIST_ZIP), "/sdcard/Download/LiubendouOS_Universal_Module.zip"], check=True))
    elif choice == "2":
        if not DIST_APK.exists():
            print(f"[!] Missing {DIST_APK}. Run `python3 tools/build_apk.py` first.")
            return 1
        print(run_adb(["install", "-r", str(DIST_APK)], check=True))
    elif choice == "3":
        print(run_adb(["shell", "su", "-c", "/system/bin/lbd-kernel-tune status"]))
    elif choice == "4":
        print(run_adb(["shell", "su", "-c", "cat /data/adb/liubendou/config.conf"]))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
