#!/usr/bin/env python3
"""
package_module.py - Assemble the universal Magisk / KernelSU / APatch flashable zip.
Supports --json and -y/--yes/--non-interactive for CI pipelines and AI agents.
"""

import argparse
import json
import pathlib
import subprocess
import sys
import zipfile

REPO_ROOT = pathlib.Path(__file__).resolve().parent.parent
MOD_DIR = REPO_ROOT / "module"
DIST_DIR = REPO_ROOT / "dist"
OUT_ZIP = DIST_DIR / "LiubendouOS_Universal_Module.zip"
DIST_APK = DIST_DIR / "LiubendouVault.apk"

EXEC_RELPATHS = {
    "META-INF/com/google/android/update-binary",
    "customize.sh",
    "post-fs-data.sh",
    "service.sh",
    "action.sh",
    "system/bin/lbd-kernel-tune",
    "system/bin/lbd-shell-sandbox",
}


def build_zip() -> int:
    DIST_DIR.mkdir(parents=True, exist_ok=True)
    file_count = 0
    with zipfile.ZipFile(OUT_ZIP, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=6) as zf:
        for path in sorted(MOD_DIR.rglob("*")):
            if path.is_dir():
                continue
            rel = path.relative_to(MOD_DIR).as_posix()
            if rel.endswith(".idsig") or path.name.startswith("."):
                continue
            zi = zipfile.ZipInfo(rel)
            zi.compress_type = zipfile.ZIP_STORED if rel.endswith("bootanimation.zip") else zipfile.ZIP_DEFLATED
            zi.external_attr = (0o100755 if rel in EXEC_RELPATHS else 0o100644) << 16
            zf.writestr(zi, path.read_bytes())
            file_count += 1
    return file_count


def main() -> int:
    parser = argparse.ArgumentParser(description="Build & package LiubendouOS Universal Module")
    parser.add_argument("--skip-build", action="store_true", help="Skip regenerating assets & APK")
    parser.add_argument("--json", action="store_true", help="Emit structured JSON output")
    parser.add_argument("-y", "--yes", "--non-interactive", action="store_true", help="Non-interactive mode")
    args = parser.parse_args()

    out_stream = subprocess.DEVNULL if args.json else None
    err_stream = subprocess.DEVNULL if args.json else None
    if not args.skip_build:
        if not (MOD_DIR / "system" / "media" / "bootanimation.zip").exists():
            subprocess.check_call([sys.executable, str(REPO_ROOT / "tools" / "gen_brand_assets.py")], stdout=out_stream, stderr=err_stream)
        if not (MOD_DIR / "system" / "media" / "audio" / "ui" / "Unlock.ogg").exists():
            subprocess.check_call([sys.executable, str(REPO_ROOT / "tools" / "gen_ui_sounds.py")], stdout=out_stream, stderr=err_stream)
        subprocess.check_call([sys.executable, str(REPO_ROOT / "tools" / "build_apk.py")], stdout=out_stream, stderr=err_stream)

    file_count = build_zip()
    payload = {
        "ok": True,
        "module_zip": str(OUT_ZIP),
        "module_size_mb": round(OUT_ZIP.stat().st_size / (1024 * 1024), 2),
        "file_count": file_count,
        "apk_path": str(DIST_APK) if DIST_APK.exists() else None,
        "apk_size_kb": round(DIST_APK.stat().st_size / 1024, 1) if DIST_APK.exists() else None,
    }
    if args.json:
        print(json.dumps(payload, indent=2, ensure_ascii=False))
    else:
        print(f"[SUCCESS] Packaged {OUT_ZIP} ({payload['module_size_mb']} MB, {file_count} files)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
