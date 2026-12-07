#!/usr/bin/env python3
"""
test_shell_logic.py - Functional unit tests for LiubendouOS POSIX shell scripts:
  - R1: service.sh::is_device_locked (no false positives on StatusBar/NavBar showing=true)
  - R2: service.sh::usb_lock_step & usb_restore_step (fallback strictly 'none', never 'mtp,adb')
  - R3: lbd-kernel-tune sysctl defaults (rp_filter=2, tcp_ecn=2, no iostats=0, w_verify readback)
  - R4: service.sh::battery_guard_step (normal + inverted nodes, readback check, resume failure retry, restart recovery)
  - R6: lbd-shell-sandbox token-aware filtering (no 'confirm'/'add' false positives, honest output)
"""

from __future__ import annotations

import os
import pathlib
import stat
import subprocess
import tempfile
import unittest

REPO_ROOT = pathlib.Path(__file__).resolve().parent.parent
SERVICE_SH = REPO_ROOT / "module" / "service.sh"
TUNE_SH = REPO_ROOT / "module" / "system" / "bin" / "lbd-kernel-tune"
SANDBOX_SH = REPO_ROOT / "module" / "system" / "bin" / "lbd-shell-sandbox"


def make_exec(path: pathlib.Path, content: str) -> None:
    path.write_text(content, encoding="utf-8")
    path.chmod(path.stat().st_mode | stat.S_IXUSR | stat.S_IXGRP | stat.S_IXOTH)


class TestServiceShellLogic(unittest.TestCase):
    def _run_service_fn(self, snippet: str, mock_bins: dict[str, str], extra_env: dict[str, str] | None = None):
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = pathlib.Path(tmp)
            bin_dir = tmp_path / "bin"
            bin_dir.mkdir()
            for name, body in mock_bins.items():
                make_exec(bin_dir / name, "#!/bin/sh\n" + body + "\n")

            env = os.environ.copy()
            env["PATH"] = f"{bin_dir}:{env.get('PATH', '/usr/bin:/bin')}"
            env["LBD_SERVICE_LIB_ONLY"] = "1"
            env["LBD_DATA_DIR"] = str(tmp_path / "data")
            if extra_env:
                env.update(extra_env)

            cmd = f'. "{SERVICE_SH}"\n{snippet}\n'
            return subprocess.run(["sh", "-c", cmd], env=env, capture_output=True, text=True)

    # ---- R1: Strict Lockscreen Detection ----
    def test_r1_unlocked_with_statusbar_showing_true_is_not_locked(self):
        """Unlocked screen with unrelated 'showing=true' in StatusBar/NavBar MUST NOT report locked."""
        mock_dumpsys = """
case "$1 $2" in
  "window policy")
    cat <<'EOF'
WINDOW MANAGER POLICY STATE:
  StatusBar:
    showing=true
  NavigationBar:
    showing=true
  KeyguardServiceDelegate:
    showing=false
    occluded=false
  mShowingLockscreen=false
EOF
    ;;
  "window ")
    echo "mShowingLockscreen=false mDreamingLockscreen=false"
    ;;
  "trust ")
    echo "deviceLocked=0"
    ;;
esac
"""
        p = self._run_service_fn("is_device_locked", {"dumpsys": mock_dumpsys})
        self.assertEqual(p.returncode, 1, f"Expected unlocked (rc=1), got rc={p.returncode}")

    def test_r1_locked_via_keyguard_delegate_showing_true(self):
        mock_dumpsys = """
case "$1 $2" in
  "window policy")
    cat <<'EOF'
WINDOW MANAGER POLICY STATE:
  KeyguardServiceDelegate:
    showing=true
  StatusBar:
    showing=true
EOF
    ;;
  *) echo "" ;;
esac
"""
        p = self._run_service_fn("is_device_locked", {"dumpsys": mock_dumpsys})
        self.assertEqual(p.returncode, 0, "Expected locked (rc=0) when KeyguardServiceDelegate showing=true")

    def test_r1_locked_via_dreaming_lockscreen_and_trust(self):
        p1 = self._run_service_fn(
            "is_device_locked",
            {"dumpsys": 'echo "mDreamingLockscreen=true"'},
        )
        self.assertEqual(p1.returncode, 0)

        p2 = self._run_service_fn(
            "is_device_locked",
            {"dumpsys": '[ "$1" = "trust" ] && echo "deviceLocked=1" || echo ""'},
        )
        self.assertEqual(p2.returncode, 0)

    # ---- R2: Safe USB Lock & Restore (Fallback = none, NEVER mtp,adb) ----
    def test_r2_usb_restore_never_enables_adb_when_saved_empty(self):
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = pathlib.Path(tmp)
            bin_dir = tmp_path / "bin"
            bin_dir.mkdir()
            log_path = tmp_path / "setprop.log"

            make_exec(bin_dir / "getprop", '#!/bin/sh\necho ""\n')
            make_exec(bin_dir / "setprop", f'#!/bin/sh\necho "$1=$2" >> "{log_path}"\n')

            env = os.environ.copy()
            env["PATH"] = f"{bin_dir}:{env.get('PATH', '/usr/bin:/bin')}"
            env["LBD_SERVICE_LIB_ONLY"] = "1"
            env["LBD_DATA_DIR"] = str(tmp_path / "data")

            script = f"""
. "{SERVICE_SH}"
USB_BLOCKED=1
SAVED_USB_CONFIG=""
usb_restore_step
"""
            p = subprocess.run(["sh", "-c", script], env=env, capture_output=True, text=True)
            self.assertEqual(p.returncode, 0)
            logged = log_path.read_text(encoding="utf-8").strip()
            self.assertEqual(logged, "sys.usb.config=none")
            self.assertNotIn("adb", logged)

    def test_r2_usb_roundtrip_preserves_original_config(self):
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = pathlib.Path(tmp)
            bin_dir = tmp_path / "bin"
            bin_dir.mkdir()
            log_path = tmp_path / "setprop.log"

            make_exec(bin_dir / "getprop", '#!/bin/sh\necho "mtp"\n')
            make_exec(bin_dir / "setprop", f'#!/bin/sh\necho "$1=$2" >> "{log_path}"\n')

            env = os.environ.copy()
            env["PATH"] = f"{bin_dir}:{env.get('PATH', '/usr/bin:/bin')}"
            env["LBD_SERVICE_LIB_ONLY"] = "1"
            env["LBD_DATA_DIR"] = str(tmp_path / "data")

            script = f"""
. "{SERVICE_SH}"
mkdir -p "$DATA_DIR"
USB_BLOCKED=0
SAVED_USB_CONFIG=""
usb_lock_step
# Simulate daemon restart wiping in-memory SAVED_USB_CONFIG
SAVED_USB_CONFIG=""
usb_restore_step
"""
            p = subprocess.run(["sh", "-c", script], env=env, capture_output=True, text=True)
            self.assertEqual(p.returncode, 0)
            lines = log_path.read_text(encoding="utf-8").strip().splitlines()
            self.assertEqual(lines, ["sys.usb.config=none", "sys.usb.config=mtp"])

    # ---- R4: Persistent Battery Charging Guard State Machine ----
    def test_r4_battery_guard_retry_on_resume_failure_and_persistence(self):
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = pathlib.Path(tmp)
            ps_bat = tmp_path / "power_supply" / "battery"
            ps_bat.mkdir(parents=True)
            data_dir = tmp_path / "data"
            data_dir.mkdir()

            cap_file = ps_bat / "capacity"
            suspend_file = ps_bat / "input_suspend"  # inverted polarity: 1=paused, 0=charging
            cap_file.write_text("85\n", encoding="utf-8")
            suspend_file.write_text("0\n", encoding="utf-8")

            env = os.environ.copy()
            env["LBD_SERVICE_LIB_ONLY"] = "1"
            env["LBD_DATA_DIR"] = str(data_dir)
            env["LBD_POWER_SUPPLY_ROOT"] = str(tmp_path / "power_supply")

            # Step 1: Pause at 85%
            script1 = f"""
. "{SERVICE_SH}"
BATTERY_GUARD_ENABLE=1
BATTERY_STOP_PCT=80
BATTERY_RESUME_PCT=70
CHARGE_PAUSED=0
battery_guard_step
echo "CHARGE_PAUSED=$CHARGE_PAUSED"
"""
            p1 = subprocess.run(["sh", "-c", script1], env=env, capture_output=True, text=True)
            self.assertEqual(p1.returncode, 0)
            self.assertIn("CHARGE_PAUSED=1", p1.stdout)
            self.assertEqual(suspend_file.read_text(encoding="utf-8").strip(), "1")
            self.assertTrue((data_dir / "charge_paused").is_file())

            # Step 2: Drop capacity to 65% BUT make sysfs node unwritable (simulate resume failure)
            cap_file.write_text("65\n", encoding="utf-8")
            suspend_file.chmod(0o444)
            script2 = f"""
. "{SERVICE_SH}"
BATTERY_GUARD_ENABLE=1
BATTERY_STOP_PCT=80
BATTERY_RESUME_PCT=70
CHARGE_PAUSED=1
battery_guard_step
echo "CHARGE_PAUSED=$CHARGE_PAUSED"
"""
            p2 = subprocess.run(["sh", "-c", script2], env=env, capture_output=True, text=True)
            self.assertEqual(p2.returncode, 0)
            # CRITICAL (R4): CHARGE_PAUSED MUST stay 1 and state file MUST remain!
            self.assertIn("CHARGE_PAUSED=1", p2.stdout)
            self.assertTrue((data_dir / "charge_paused").is_file())

            # Step 3: Make sysfs writable again + simulate daemon restart with guard disabled
            suspend_file.chmod(0o644)
            script3 = f"""
. "{SERVICE_SH}"
BATTERY_GUARD_ENABLE=0
CHARGE_PAUSED=0
battery_guard_step
echo "CHARGE_PAUSED=$CHARGE_PAUSED"
"""
            p3 = subprocess.run(["sh", "-c", script3], env=env, capture_output=True, text=True)
            self.assertEqual(p3.returncode, 0)
            self.assertIn("CHARGE_PAUSED=0", p3.stdout)
            self.assertEqual(suspend_file.read_text(encoding="utf-8").strip(), "0")
            self.assertFalse((data_dir / "charge_paused").exists())


class TestKernelTuneAndSandbox(unittest.TestCase):
    # ---- R3: Safe Universal Sysctl Policy ----
    def test_r3_kernel_tune_safe_defaults(self):
        txt = TUNE_SH.read_text(encoding="utf-8")
        self.assertIn("w_verify /proc/sys/net/ipv4/conf/all/rp_filter 2", txt)
        self.assertIn("w_verify /proc/sys/net/ipv4/conf/default/rp_filter 2", txt)
        self.assertIn("w_verify /proc/sys/net/ipv4/tcp_ecn 2", txt)
        self.assertNotIn("queue/iostats", txt, "iostats=0 must not be set on block devices")
        self.assertNotIn("rp_filter 1", txt)
        self.assertNotIn("tcp_ecn 1", txt)

    # ---- R6: Token-Aware Sandbox Filter & Honest Mode ----
    def _run_sandbox_cmd(self, cmd_str: str) -> tuple[int, str, list[str]]:
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = pathlib.Path(tmp)
            bin_dir = tmp_path / "bin"
            bin_dir.mkdir()
            calls_log = tmp_path / "content.log"

            make_exec(bin_dir / "getprop", '#!/bin/sh\necho "testdev"\n')
            make_exec(bin_dir / "content", f'#!/bin/sh\necho "$*" >> "{calls_log}"\n')

            env = os.environ.copy()
            env["PATH"] = f"{bin_dir}:{env.get('PATH', '/usr/bin:/bin')}"

            p = subprocess.run(["sh", str(SANDBOX_SH), "-c", cmd_str], env=env, capture_output=True, text=True)
            calls = calls_log.read_text(encoding="utf-8").splitlines() if calls_log.is_file() else []
            return p.returncode, p.stdout, calls

    def test_r6_sandbox_no_substring_false_positives(self):
        benign_commands = [
            "confirm",
            "add 1 2",
            "echo address confirmed",
            "chmod 644 /sdcard/notes.txt",
            "uname -m arm64",
            "ls -la /sdcard/format_logs",
        ]
        for cmd in benign_commands:
            rc, out, calls = self._run_sandbox_cmd(cmd)
            self.assertEqual(rc, 0)
            self.assertNotIn("u:r:liubendou_sandbox:s0", out)
            self.assertFalse(
                any("push_alert" in c for c in calls),
                f"Benign command '{cmd}' falsely triggered push_alert: {calls}",
            )

    def test_r6_sandbox_catches_real_destructive_commands(self):
        flagged_commands = [
            "rm -rf /data/adb",
            "/system/bin/dd if=/dev/zero of=/dev/null",
            "pm uninstall com.liubendou.vault",
            "am force-stop com.liubendou.vault",
            "echo ok; reboot bootloader",
            "su -c 'kill -9 1234'",
        ]
        for cmd in flagged_commands:
            rc, out, calls = self._run_sandbox_cmd(cmd)
            self.assertEqual(rc, 0)
            self.assertTrue(
                any("push_alert" in c for c in calls),
                f"Sensitive command '{cmd}' failed to trigger push_alert: {calls}",
            )
            self.assertTrue(
                any("append_audit" in c for c in calls),
                f"Sensitive command '{cmd}' failed to append audit log: {calls}",
            )


if __name__ == "__main__":
    unittest.main()
