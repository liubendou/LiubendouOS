#!/usr/bin/env python3
"""
build_apk.py - Portable offline compiler & signer for LiubendouVault.apk.
- Zero hardcoded machine paths: auto-discovers ANDROID_HOME / ANDROID_SDK_ROOT / ~/Android/Sdk.
- Generates a Swiss-minimalist monochrome obsidian icon (2x3 six-dots geometric mark).
- Signs using LBD_KEYSTORE env vars if provided, or auto-creates a gitignored local debug keystore.
"""

import os
import pathlib
import shutil
import subprocess
import sys
import zipfile
from PIL import Image, ImageDraw

REPO_ROOT = pathlib.Path(__file__).resolve().parent.parent
APP_DIR = REPO_ROOT / "app"
BUILD_DIR = REPO_ROOT / "build" / "apk"
DIST_DIR = REPO_ROOT / "dist"
MODULE_APK = REPO_ROOT / "module" / "system" / "priv-app" / "LiubendouVault" / "LiubendouVault.apk"
DIST_APK = DIST_DIR / "LiubendouVault.apk"

sys.path.insert(0, str(REPO_ROOT / "tools"))
from gen_brand_assets import render_swiss_six_dots_mark


def discover_android_sdk() -> tuple[pathlib.Path, pathlib.Path]:
    candidates = [
        os.environ.get("ANDROID_HOME"),
        os.environ.get("ANDROID_SDK_ROOT"),
        str(pathlib.Path.home() / "Android" / "Sdk"),
        str(pathlib.Path.home() / "Library" / "Android" / "sdk"),
        "/usr/lib/android-sdk",
    ]
    sdk = None
    for c in candidates:
        if c and pathlib.Path(c).is_dir():
            sdk = pathlib.Path(c)
            break
    if sdk is None:
        raise RuntimeError(
            "Android SDK not found. Set ANDROID_HOME or ANDROID_SDK_ROOT (requires build-tools & android-34+)."
        )

    bt_root = sdk / "build-tools"
    bt_versions = sorted([p for p in bt_root.iterdir() if p.is_dir()], key=lambda p: p.name, reverse=True)
    if not bt_versions:
        raise RuntimeError(f"No build-tools found under {bt_root}")
    bt = bt_versions[0]

    plat_root = sdk / "platforms"
    android_jars = sorted(
        [p / "android.jar" for p in plat_root.glob("android-*") if (p / "android.jar").is_file()],
        key=lambda p: int("".join(ch for ch in p.parent.name if ch.isdigit()) or "0"),
        reverse=True,
    )
    if not android_jars:
        raise RuntimeError(f"No platforms/android-*/android.jar found under {plat_root}")
    android_jar = android_jars[0]
    print(f"[SDK] build-tools={bt.name} | platform={android_jar.parent.name}")
    return bt, android_jar


def render_minimalist_app_icon(size: int = 192) -> Image.Image:
    """Swiss-minimalist matte obsidian rounded-square icon with 4x supersampled 2x3 mark."""
    ss = 3
    S = size * ss
    img = Image.new("RGBA", (S, S), (0, 0, 0, 0))

    bg = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    bd = ImageDraw.Draw(bg)
    for y in range(S):
        t = y / float(S)
        v = int(24 - 14 * t)
        bd.line([(0, y), (S, y)], fill=(v, v, v + 2, 255))

    mask = Image.new("L", (S, S), 0)
    md = ImageDraw.Draw(mask)
    md.rounded_rectangle((12, 12, S - 13, S - 13), radius=int(S * 0.24), fill=255)
    bg.putalpha(mask)
    img = Image.alpha_composite(img, bg)

    # Subtle hairline border
    border = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    dr = ImageDraw.Draw(border)
    dr.rounded_rectangle((14, 14, S - 15, S - 15), radius=int(S * 0.235), outline=(66, 66, 76, 180), width=4)
    img = Image.alpha_composite(img, border)

    # Crisp pure-white 2x3 mark centered
    mark_sz = int(S * 0.56)
    mark_rgb = render_swiss_six_dots_mark(size=mark_sz, spread=1.0, hollow_ring_t=1.0, brightness=0.96)
    mark_rgba = mark_rgb.convert("RGBA")
    # Convert black background pixels to transparent while preserving smooth AA alpha
    px = mark_rgba.load()
    for y in range(mark_sz):
        for x in range(mark_sz):
            r, g, b, _ = px[x, y]
            px[x, y] = (248, 248, 250, r)
    off = (S - mark_sz) // 2
    img.alpha_composite(mark_rgba, (off, off))

    return img.resize((size, size), Image.Resampling.LANCZOS)


def prepare_resources():
    icon_dir = APP_DIR / "res" / "mipmap-xxxhdpi"
    icon_dir.mkdir(parents=True, exist_ok=True)
    render_minimalist_app_icon(192).save(icon_dir / "ic_launcher.png")

    assets_wp = APP_DIR / "assets" / "wallpapers"
    assets_wp.mkdir(parents=True, exist_ok=True)
    src_wp = REPO_ROOT / "module" / "assets" / "wallpapers"
    for wp in sorted(src_wp.glob("*.png")):
        shutil.copy2(wp, assets_wp / wp.name)

    assets_fonts = APP_DIR / "assets" / "fonts"
    assets_fonts.mkdir(parents=True, exist_ok=True)
    for fname in ("DejaVuSans-ExtraLight.ttf", "DejaVuSansMono-Bold.ttf"):
        for root in (
            pathlib.Path("/usr/share/fonts/truetype/dejavu"),
            pathlib.Path("/usr/share/fonts/TTF"),
        ):
            src_font = root / fname
            if src_font.exists():
                shutil.copy2(src_font, assets_fonts / fname)
                break


def run(cmd):
    print(">>", " ".join(str(c) for c in cmd))
    subprocess.check_call([str(c) for c in cmd])


def resolve_keystore() -> tuple[pathlib.Path, str, str, str]:
    ks_env = os.environ.get("LBD_KEYSTORE")
    if ks_env:
        return (
            pathlib.Path(ks_env),
            os.environ.get("LBD_KEY_ALIAS", "liubendou"),
            os.environ.get("LBD_KS_PASS", "android"),
            os.environ.get("LBD_KEY_PASS", os.environ.get("LBD_KS_PASS", "android")),
        )
    ks_local = REPO_ROOT / "build" / "local_debug.jks"
    ks_local.parent.mkdir(parents=True, exist_ok=True)
    if not ks_local.exists():
        run([
            "keytool", "-genkeypair", "-v",
            "-keystore", ks_local,
            "-alias", "liubendou_dev",
            "-keyalg", "RSA", "-keysize", "2048", "-validity", "10000",
            "-storepass", "liubendou_dev_pass",
            "-keypass", "liubendou_dev_pass",
            "-dname", "CN=LiubendouOS Open Source, O=LiubendouOS, C=UN",
        ])
    return ks_local, "liubendou_dev", "liubendou_dev_pass", "liubendou_dev_pass"


def main():
    bt, android_jar = discover_android_sdk()
    prepare_resources()

    if BUILD_DIR.exists():
        shutil.rmtree(BUILD_DIR)
    for sub in ("res_flat", "gen", "stub_classes", "classes", "dex"):
        (BUILD_DIR / sub).mkdir(parents=True)

    # 1. Compile compileOnly Xposed stubs (excluded from final classes.dex)
    stub_files = list((APP_DIR / "xposed_stub").rglob("*.java"))
    run(["javac", "--release", "11", "-encoding", "UTF-8", "-d", BUILD_DIR / "stub_classes", *stub_files])

    # 2. Compile & link Android resources
    flat_zip = BUILD_DIR / "res_flat" / "resources.zip"
    run([bt / "aapt2", "compile", "--dir", APP_DIR / "res", "-o", flat_zip])

    unsigned_apk = BUILD_DIR / "unsigned.apk"
    run([
        bt / "aapt2", "link",
        "-I", android_jar,
        "--manifest", APP_DIR / "AndroidManifest.xml",
        "-A", APP_DIR / "assets",
        "--java", BUILD_DIR / "gen",
        "-o", unsigned_apk,
        flat_zip,
    ])

    # 3. Compile Java sources against android.jar + compileOnly Xposed stubs
    java_files = list((APP_DIR / "src").rglob("*.java")) + list((BUILD_DIR / "gen").rglob("*.java"))
    cp = f"{android_jar}{os.pathsep}{BUILD_DIR / 'stub_classes'}"
    run(["javac", "--release", "11", "-encoding", "UTF-8", "-cp", cp, "-d", BUILD_DIR / "classes", *java_files])

    # 4. Dex with d8
    class_files = list((BUILD_DIR / "classes").rglob("*.class"))
    run([bt / "d8", "--min-api", "26", "--lib", android_jar, "--output", BUILD_DIR / "dex", *class_files])

    with zipfile.ZipFile(unsigned_apk, "a", compression=zipfile.ZIP_DEFLATED) as zf:
        zf.write(BUILD_DIR / "dex" / "classes.dex", "classes.dex")

    aligned_apk = BUILD_DIR / "aligned.apk"
    run([bt / "zipalign", "-f", "-p", "4", unsigned_apk, aligned_apk])

    # 5. Sign & verify
    ks_path, alias, ks_pass, key_pass = resolve_keystore()
    DIST_DIR.mkdir(parents=True, exist_ok=True)
    run([
        bt / "apksigner", "sign",
        "--ks", ks_path,
        "--ks-key-alias", alias,
        "--ks-pass", f"pass:{ks_pass}",
        "--key-pass", f"pass:{key_pass}",
        "--out", DIST_APK,
        aligned_apk,
    ])
    run([bt / "apksigner", "verify", DIST_APK])
    idsig = DIST_APK.with_suffix(".apk.idsig")
    if idsig.exists():
        idsig.unlink()

    MODULE_APK.parent.mkdir(parents=True, exist_ok=True)
    shutil.copy2(DIST_APK, MODULE_APK)
    print(f"\n[SUCCESS] Built & verified LiubendouVault.apk ({DIST_APK.stat().st_size / 1024:.1f} KB)")
    print(f"          Dist  : {DIST_APK}")
    print(f"          Module: {MODULE_APK}")


if __name__ == "__main__":
    main()
