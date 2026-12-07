#!/usr/bin/env python3
"""
run_all_tests.py - Single entry point to run all Java JVM, POSIX shell, and Python/MCP unit tests.
"""

from __future__ import annotations

import pathlib
import subprocess
import sys
import tempfile

REPO_ROOT = pathlib.Path(__file__).resolve().parent.parent


def run_java_unit_tests() -> None:
    print("=== [1/2] Compiling & Running Java JVM Security Unit Tests (GatePolicyTest) ===")
    with tempfile.TemporaryDirectory() as tmp:
        out_dir = pathlib.Path(tmp)
        gate_policy = REPO_ROOT / "app" / "src" / "com" / "liubendou" / "vault" / "GatePolicy.java"
        gate_test = REPO_ROOT / "tests" / "java" / "GatePolicyTest.java"
        subprocess.check_call([
            "javac", "--release", "11", "-encoding", "UTF-8",
            "-d", str(out_dir), str(gate_policy), str(gate_test),
        ])
        subprocess.check_call(["java", "-cp", str(out_dir), "com.liubendou.vault.GatePolicyTest"])


def run_python_and_shell_tests() -> None:
    print("\n=== [2/2] Running Shell Logic & Repository Security/MCP Integrity Tests ===")
    subprocess.check_call([
        sys.executable, "-m", "unittest", "discover",
        "-s", str(REPO_ROOT / "tests"), "-p", "test_*.py", "-v",
    ])


def main() -> int:
    run_java_unit_tests()
    run_python_and_shell_tests()
    print("\n[ALL TESTS PASSED]")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
