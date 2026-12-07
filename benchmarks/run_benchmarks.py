#!/usr/bin/env python3
"""
run_benchmarks.py - Reproducible, dynamically verified local audit & footprint suite for LiubendouOS.
Every reported metric is directly measured or parsed from source/artifacts (zero hardcoded marketing constants).
Outputs human-readable summary or structured JSON (--json) for CI and AI agents.
"""

from __future__ import annotations

import argparse
import ctypes
import ctypes.util
import json
import os
import pathlib
import re
import shutil
import subprocess
import time
import xml.etree.ElementTree as ET
import zipfile

REPO_ROOT = pathlib.Path(__file__).resolve().parent.parent
ANDROID_NS = "{http://schemas.android.com/apk/res/android}"


def read_module_version() -> str:
    prop = REPO_ROOT / "module" / "module.prop"
    if prop.is_file():
        for line in prop.read_text(encoding="utf-8").splitlines():
            if line.startswith("version="):
                return line.split("=", 1)[1].strip()
    return "unknown"


def find_aapt2() -> pathlib.Path | None:
    on_path = shutil.which("aapt2")
    if on_path:
        return pathlib.Path(on_path)
    for env_key in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
        root = os.environ.get(env_key)
        if root:
            bt = pathlib.Path(root) / "build-tools"
            if bt.is_dir():
                for ver in sorted(bt.iterdir(), key=lambda p: p.name, reverse=True):
                    cand = ver / "aapt2"
                    if cand.is_file():
                        return cand
    home_bt = pathlib.Path.home() / "Android" / "Sdk" / "build-tools"
    if home_bt.is_dir():
        for ver in sorted(home_bt.iterdir(), key=lambda p: p.name, reverse=True):
            cand = ver / "aapt2"
            if cand.is_file():
                return cand
    return None


def inspect_android_manifest() -> dict:
    manifest_path = REPO_ROOT / "app" / "AndroidManifest.xml"
    tree = ET.parse(manifest_path)
    root = tree.getroot()

    uses_sdk = root.find("uses-sdk")
    min_sdk = int(uses_sdk.attrib[f"{ANDROID_NS}minSdkVersion"]) if uses_sdk is not None else None
    target_sdk = int(uses_sdk.attrib[f"{ANDROID_NS}targetSdkVersion"]) if uses_sdk is not None else None

    perms = sorted({
        el.attrib[f"{ANDROID_NS}name"]
        for el in root.findall("uses-permission")
        if f"{ANDROID_NS}name" in el.attrib
    })

    app_el = root.find("application")
    exported = []
    if app_el is not None:
        for tag in ("activity", "service", "provider", "receiver"):
            for comp in app_el.findall(tag):
                if comp.attrib.get(f"{ANDROID_NS}exported") == "true":
                    exported.append(f"{tag}:{comp.attrib.get(f'{ANDROID_NS}name', '')}")

    return {
        "package": root.attrib.get("package"),
        "version_code": int(root.attrib.get(f"{ANDROID_NS}versionCode", "0")),
        "version_name": root.attrib.get(f"{ANDROID_NS}versionName", ""),
        "min_sdk": min_sdk,
        "target_sdk": target_sdk,
        "declared_permissions": perms,
        "manifest_has_internet_permission": "android.permission.INTERNET" in perms,
        "exported_components": sorted(exported),
    }


def inspect_apk_permissions(apk: pathlib.Path) -> dict:
    aapt2 = find_aapt2()
    if not apk.is_file() or aapt2 is None:
        return {"aapt2_verified": False, "apk_permissions": None, "apk_has_internet_permission": None}
    out = subprocess.check_output([str(aapt2), "dump", "permissions", str(apk)], text=True)
    perms = sorted(set(re.findall(r"uses-permission:\s+name='([^']+)'", out)))
    return {
        "aapt2_verified": True,
        "apk_permissions": perms,
        "apk_has_internet_permission": "android.permission.INTERNET" in perms,
    }


def bench_artifact_footprint() -> dict:
    apk = REPO_ROOT / "dist" / "LiubendouVault.apk"
    mod = REPO_ROOT / "dist" / "LiubendouOS_Universal_Module.zip"
    boot = REPO_ROOT / "module" / "system" / "media" / "bootanimation.zip"
    dex_size = 0
    apk_kb = round(apk.stat().st_size / 1024.0, 1) if apk.is_file() else 0.0
    if apk.is_file():
        with zipfile.ZipFile(apk, "r") as zf:
            if "classes.dex" in zf.namelist():
                dex_size = zf.getinfo("classes.dex").file_size
    mod_mb = round(mod.stat().st_size / (1024.0 * 1024.0), 2) if mod.is_file() else 0.0
    boot_mb = round(boot.stat().st_size / (1024.0 * 1024.0), 2) if boot.is_file() else 0.0

    manifest_info = inspect_android_manifest()
    apk_perm_info = inspect_apk_permissions(apk)

    return {
        "apk_size_kb": apk_kb,
        "classes_dex_kb": round(dex_size / 1024.0, 1),
        "universal_module_mb": mod_mb,
        "bootanimation_mb": boot_mb,
        "manifest": manifest_info,
        "apk_binary_permissions": apk_perm_info,
    }


def bench_ui_audio_decode() -> dict:
    audio_dir = REPO_ROOT / "module" / "system" / "media" / "audio" / "ui"
    ogg_files = sorted(audio_dir.glob("*.ogg"))
    libname = ctypes.util.find_library("opusfile") or "libopusfile.so.0"
    try:
        libop = ctypes.CDLL(libname)
        libop.op_open_file.argtypes = [ctypes.c_char_p, ctypes.POINTER(ctypes.c_int)]
        libop.op_open_file.restype = ctypes.c_void_p
        libop.op_pcm_total.argtypes = [ctypes.c_void_p, ctypes.c_int]
        libop.op_pcm_total.restype = ctypes.c_int64
        libop.op_free.argtypes = [ctypes.c_void_p]
    except OSError:
        return {"verified": False, "file_count": len(ogg_files), "decode_ms": None}

    t0 = time.perf_counter()
    total_samples = 0
    for f in ogg_files:
        err = ctypes.c_int(0)
        handle = libop.op_open_file(str(f).encode(), ctypes.byref(err))
        if not handle or err.value != 0:
            raise RuntimeError(f"Failed to decode Ogg Opus file: {f}")
        total_samples += int(libop.op_pcm_total(handle, -1))
        libop.op_free(handle)
    elapsed_ms = round((time.perf_counter() - t0) * 1000.0, 2)
    return {
        "verified": True,
        "file_count": len(ogg_files),
        "total_decoded_samples": total_samples,
        "decode_ms": elapsed_ms,
    }


def bench_shell_syntax() -> dict:
    scripts = [
        REPO_ROOT / "module/customize.sh",
        REPO_ROOT / "module/post-fs-data.sh",
        REPO_ROOT / "module/service.sh",
        REPO_ROOT / "module/action.sh",
        REPO_ROOT / "module/system/bin/lbd-kernel-tune",
        REPO_ROOT / "module/system/bin/lbd-shell-sandbox",
    ]
    t0 = time.perf_counter()
    for s in scripts:
        subprocess.check_call(["sh", "-n", str(s)])
    elapsed_ms = round((time.perf_counter() - t0) * 1000.0, 2)
    return {
        "scripts_checked": len(scripts),
        "sh_syntax_pass": True,
        "check_method": "sh -n (syntax only; runtime behavior tested separately in tests/test_shell_logic.py)",
        "lint_ms": elapsed_ms,
    }


def bench_static_verification() -> dict:
    # 1. Extract unique OEM battery control sysfs nodes directly from set_charging_allowed()
    service_txt = (REPO_ROOT / "module/service.sh").read_text(encoding="utf-8")
    m_fn = re.search(r"set_charging_allowed\(\)\s*\{.*?\n\}", service_txt, flags=re.S)
    fn_body = m_fn.group(0) if m_fn else ""
    control_nodes = sorted(set(re.findall(r'\$POWER_SUPPLY_ROOT/([a-zA-Z0-9_/-]+)', fn_body)))

    # 2. Extract exact baseline whitelist from GatePolicy.java and verify zero substring matching
    gate_policy_txt = (REPO_ROOT / "app/src/com/liubendou/vault/GatePolicy.java").read_text(encoding="utf-8")
    m_wl = re.search(r"SYSTEM_WHITELIST\s*=.*?Arrays\.asList\((.*?)\)\)\);", gate_policy_txt, flags=re.S)
    wl_entries = sorted(set(re.findall(r'"([^"]+)"', m_wl.group(1)))) if m_wl else []
    if m_wl and "SELF_PKG" in m_wl.group(1):
        wl_entries = sorted(set(wl_entries + ["com.liubendou.vault"]))

    java_files = list((REPO_ROOT / "app/src").rglob("*.java"))
    substring_whitelist_hits = 0
    ignored_throwable_hits = 0
    for jf in java_files:
        raw = jf.read_text(encoding="utf-8")
        no_comments = re.sub(r"/\*.*?\*/", "", raw, flags=re.S)
        no_comments = re.sub(r"//.*", "", no_comments)
        if re.search(r'\.contains\s*\(\s*"(?:launcher|keyboard|inputmethod|systemui)"\s*\)', no_comments):
            substring_whitelist_hits += 1
        ignored_throwable_hits += len(re.findall(r"catch\s*\(\s*Throwable\s+ignored\s*\)", no_comments))

    # 3. Inspect kernel guard C source for real version guards & hardening primitives
    kernel_txt = (REPO_ROOT / "kernel_patch/liubendou_guard_kernel.c").read_text(encoding="utf-8")
    kernel_version_guards = sorted(set(re.findall(r"KERNEL_VERSION\(\s*(\d+\s*,\s*\d+\s*,\s*\d+)\s*\)", kernel_txt)))

    return {
        "oem_battery_control_nodes": control_nodes,
        "oem_battery_control_node_count": len(control_nodes),
        "exact_whitelist_count": len(wl_entries),
        "substring_whitelist_violations": substring_whitelist_hits,
        "silent_catch_throwable_count": ignored_throwable_hits,
        "kernel_c_version_guards": [v.replace(" ", "") for v in kernel_version_guards],
        "kernel_c_root_only_mode_0200": bool(re.search(r"\.mode\s*=\s*0200\b", kernel_txt)),
        "kernel_c_cap_sys_admin_check": "capable(CAP_SYS_ADMIN)" in kernel_txt,
        "kernel_c_constant_time_memneq": "crypto_memneq(" in kernel_txt,
    }


def main() -> int:
    parser = argparse.ArgumentParser(description="Run reproducible LiubendouOS verification & footprint checks")
    parser.add_argument("--json", action="store_true", help="Emit structured JSON output")
    parser.add_argument("-y", "--yes", "--non-interactive", action="store_true", help="Non-interactive mode")
    args = parser.parse_args()

    result = {
        "project": "LiubendouOS",
        "version": read_module_version(),
        "footprint": bench_artifact_footprint(),
        "audio_opus_rfc7845": bench_ui_audio_decode(),
        "shell_syntax": bench_shell_syntax(),
        "static_verification": bench_static_verification(),
    }

    if args.json:
        print(json.dumps(result, indent=2, ensure_ascii=False))
    else:
        fp = result["footprint"]
        mf = fp["manifest"]
        au = result["audio_opus_rfc7845"]
        sv = result["static_verification"]
        print(f"=== LiubendouOS {result['version']} Reproducible Verification Report ===")
        print(f"APK Size          : {fp['apk_size_kb']} KB (classes.dex: {fp['classes_dex_kb']} KB)")
        print(f"Manifest SDK      : minSdk={mf['min_sdk']} targetSdk={mf['target_sdk']} (INTERNET={mf['manifest_has_internet_permission']})")
        print(f"Universal Module  : {fp['universal_module_mb']} MB (single flashable ZIP)")
        print(f"Ogg Opus Decode   : {au['file_count']} files ({au.get('total_decoded_samples', 0)} samples) in {au['decode_ms']} ms")
        print(f"OEM Battery Nodes : {sv['oem_battery_control_node_count']} parsed control sysfs paths")
        print(f"Whitelist Policy  : {sv['exact_whitelist_count']} exact entries (substring_violations={sv['substring_whitelist_violations']})")
        print(f"Silent Catches    : {sv['silent_catch_throwable_count']} catch(Throwable ignored)")
        print(f"Shell Syntax      : {result['shell_syntax']['scripts_checked']} scripts passed sh -n in {result['shell_syntax']['lint_ms']} ms")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
