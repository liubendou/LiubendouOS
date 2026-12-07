#!/usr/bin/env python3
"""
test_repo_integrity.py - Verifies reproducible benchmarks, security invariants,
kernel C hardening checks, MCP JSON-RPC protocol, and open-source privacy hygiene.
"""

from __future__ import annotations

import json
import pathlib
import re
import subprocess
import sys
import unittest

REPO_ROOT = pathlib.Path(__file__).resolve().parent.parent


class TestRepoIntegrity(unittest.TestCase):
    def test_benchmarks_json_dynamic_verification(self):
        out = subprocess.check_output(
            [sys.executable, str(REPO_ROOT / "benchmarks" / "run_benchmarks.py"), "--json"],
            text=True,
        )
        data = json.loads(out)
        self.assertEqual(data["project"], "LiubendouOS")
        self.assertTrue(data["version"].startswith("v2."))

        mf = data["footprint"]["manifest"]
        self.assertEqual(mf["min_sdk"], 26)
        self.assertFalse(mf["manifest_has_internet_permission"])
        self.assertNotIn("activity:.SecurityAlertActivity", mf["exported_components"])

        apk_perm = data["footprint"]["apk_binary_permissions"]
        if apk_perm["aapt2_verified"]:
            self.assertFalse(apk_perm["apk_has_internet_permission"])
            self.assertEqual(apk_perm["apk_permissions"], mf["declared_permissions"])

        sv = data["static_verification"]
        self.assertEqual(sv["oem_battery_control_node_count"], 9)
        self.assertEqual(sv["substring_whitelist_violations"], 0)
        self.assertEqual(sv["silent_catch_throwable_count"], 0)
        self.assertTrue(sv["kernel_c_root_only_mode_0200"])
        self.assertTrue(sv["kernel_c_cap_sys_admin_check"])
        self.assertTrue(sv["kernel_c_constant_time_memneq"])
        self.assertTrue(data["shell_syntax"]["sh_syntax_pass"])

    def test_kernel_c_s5_hardening_invariants(self):
        src = (REPO_ROOT / "kernel_patch" / "liubendou_guard_kernel.c").read_text(encoding="utf-8")
        self.assertIn(".mode  = 0200", src)
        self.assertNotIn("0222", src)
        self.assertIn("capable(CAP_SYS_ADMIN)", src)
        self.assertIn("if (!proc_entry)", src)
        self.assertIn("return -EINVAL;", src)
        self.assertIn("return -EBUSY;", src)
        self.assertIn("crypto_memneq(", src)
        self.assertIn("memzero_explicit(", src)

    def test_mcp_server_jsonrpc_roundtrip(self):
        reqs = (
            '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{}}\n'
            '{"jsonrpc":"2.0","id":2,"method":"tools/list","params":{}}\n'
            '{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"run_repo_benchmarks","arguments":{}}}\n'
        )
        p = subprocess.run(
            [sys.executable, str(REPO_ROOT / "tools" / "mcp_server.py")],
            input=reqs,
            capture_output=True,
            text=True,
            check=True,
        )
        lines = [json.loads(line) for line in p.stdout.strip().splitlines() if line.strip()]
        self.assertEqual(len(lines), 3)
        self.assertEqual(lines[0]["id"], 1)
        self.assertIn("protocolVersion", lines[0]["result"])
        tool_names = [t["name"] for t in lines[1]["result"]["tools"]]
        self.assertIn("run_repo_benchmarks", tool_names)
        self.assertFalse(lines[2]["result"]["isError"])
        bench_payload = json.loads(lines[2]["result"]["content"][0]["text"])
        self.assertEqual(bench_payload["static_verification"]["substring_whitelist_violations"], 0)

    def test_no_leaked_secrets_or_host_paths(self):
        self.assertFalse(
            (REPO_ROOT / "kernel_patch" / "lbd_secret.h").exists(),
            "Real kernel secret header lbd_secret.h must stay gitignored",
        )
        for path in REPO_ROOT.rglob("*"):
            if not path.is_file():
                continue
            rel = path.relative_to(REPO_ROOT).as_posix()
            if rel.startswith((".git/", "build/", "dist/")) or path.suffix in {
                ".png", ".jpg", ".gif", ".ttf", ".ogg", ".apk", ".zip", ".pyc", ".jks"
            }:
                continue
            if rel == "tests/test_repo_integrity.py":
                continue
            txt = path.read_text(encoding="utf-8", errors="ignore")
            self.assertIsNone(
                re.search(r"/home/[a-zA-Z0-9._-]+/", txt),
                f"Hardcoded host home path found in {rel}",
            )
            self.assertNotIn("BEGIN OPENSSH PRIVATE KEY", txt, f"Private key found in {rel}")


if __name__ == "__main__":
    unittest.main()
