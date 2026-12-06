#!/usr/bin/env python3
"""
gen_brand_assets.py - LiubendouOS Swiss-Minimalist Brand Visual Engine
Pure mathematical 4x supersampled monochrome vector renderer (#000000 + #FFFFFF).
Supports arbitrary Android screen resolutions (1080x1920, 1080x2400, 1440x3200, etc.)
and customizable brand wordmarks via CLI arguments.
"""

import argparse
import io
import math
import pathlib
import random
import zipfile
from PIL import Image, ImageChops, ImageDraw, ImageFont

REPO_ROOT = pathlib.Path(__file__).resolve().parent.parent

FONT_SANS_CANDIDATES = [
    "/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc",
    "/usr/share/fonts/noto-cjk/NotoSansCJK-Regular.ttc",
    "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
    "/System/Library/Fonts/PingFang.ttc",
]
FONT_SERIF_CANDIDATES = [
    "/usr/share/fonts/opentype/noto/NotoSerifCJK-Bold.ttc",
    "/usr/share/fonts/noto-cjk/NotoSerifCJK-Bold.ttc",
    "/usr/share/fonts/truetype/dejavu/DejaVuSerif-Bold.ttf",
    "/System/Library/Fonts/Songti.ttc",
]


def find_font(candidates, size: int) -> ImageFont.FreeTypeFont:
    for path in candidates:
        if pathlib.Path(path).exists():
            try:
                return ImageFont.truetype(path, size)
            except Exception:
                continue
    return ImageFont.load_default()


def cubic_bezier(t: float, p1x: float, p1y: float, p2x: float, p2y: float) -> float:
    t = max(0.0, min(1.0, t))
    u = t
    for _ in range(6):
        inv = 1.0 - u
        bx = 3.0 * inv * inv * u * p1x + 3.0 * inv * u * u * p2x + u * u * u
        dbx = 3.0 * inv * inv * p1x + 6.0 * inv * u * (p2x - p1x) + 3.0 * u * u * (1.0 - p2x)
        if abs(dbx) < 1e-6:
            break
        u = max(0.0, min(1.0, u - (bx - t) / dbx))
    inv = 1.0 - u
    return 3.0 * inv * inv * u * p1y + 3.0 * inv * u * u * p2y + u * u * u


def smooth_ease(t: float) -> float:
    """Swiss/Keynote-style critically damped easing cubic-bezier(0.22, 1.0, 0.36, 1.0)."""
    return cubic_bezier(t, 0.22, 1.0, 0.36, 1.0)


def draw_spaced_text(
    draw: ImageDraw.ImageDraw,
    center_x: int,
    y: int,
    text: str,
    font: ImageFont.FreeTypeFont,
    fill,
    tracking: int = 10,
):
    if not text:
        return
    widths = []
    for ch in text:
        bbox = draw.textbbox((0, 0), ch, font=font)
        widths.append(bbox[2] - bbox[0])
    total_w = sum(widths) + tracking * max(0, len(text) - 1)
    cur_x = center_x - total_w // 2
    for ch, cw in zip(text, widths):
        draw.text((cur_x, y), ch, font=font, fill=fill)
        cur_x += cw + tracking


def render_swiss_six_dots_mark(
    size: int = 240,
    spread: float = 1.0,
    hollow_ring_t: float = 1.0,
    brightness: float = 1.0,
    pulse_phase: float = -1.0,
) -> Image.Image:
    """4x supersampled 2x3 minimalist geometric six-dots mark (6th dot hollowed into a precision ring)."""
    ss = 4
    S = size * ss
    img = Image.new("RGB", (S, S), (0, 0, 0))
    d = ImageDraw.Draw(img)

    cx, cy = S * 0.5, S * 0.5
    dot_r = S * 0.105
    step_x = S * 0.285 * spread
    step_y = S * 0.285 * spread

    grid = [
        (-1.0, -0.5), (0.0, -0.5), (1.0, -0.5),
        (-1.0,  0.5), (0.0,  0.5), (1.0,  0.5),
    ]

    for idx, (gx, gy) in enumerate(grid):
        px = cx + gx * step_x
        py = cy + gy * step_y

        b = brightness
        if pulse_phase >= 0.0:
            wave = math.sin(2.0 * math.pi * (pulse_phase - idx * 0.11))
            b *= (0.86 + 0.14 * (0.5 + 0.5 * wave))

        v = max(0, min(255, int(round(255 * b))))
        col = (v, v, v)
        d.ellipse((px - dot_r, py - dot_r, px + dot_r, py + dot_r), fill=col)

        if idx == 5 and hollow_ring_t > 0.001:
            inner_r = dot_r * 0.68 * hollow_ring_t
            d.ellipse((px - inner_r, py - inner_r, px + inner_r, py + inner_r), fill=(0, 0, 0))

    return img.resize((size, size), Image.Resampling.LANCZOS)


def compose_frame(
    width: int,
    height: int,
    brand_cn: str,
    brand_en: str,
    os_footer: str,
    mark_spread: float,
    hollow_t: float,
    mark_bright: float,
    mark_y_ratio: float,
    wordmark_reveal: float,
    pulse_phase: float = -1.0,
    bar_phase: float = -1.0,
) -> Image.Image:
    scale = min(width / 1080.0, height / 1920.0)
    canvas = Image.new("RGB", (width, height), (0, 0, 0))

    mark_sz = max(96, int(round(224 * scale)))
    mark_y = int(round(height * mark_y_ratio))
    mark = render_swiss_six_dots_mark(
        size=mark_sz,
        spread=mark_spread,
        hollow_ring_t=hollow_t,
        brightness=mark_bright,
        pulse_phase=pulse_phase,
    )
    canvas.paste(mark, ((width - mark_sz) // 2, mark_y - mark_sz // 2))

    if wordmark_reveal > 0.001:
        f_cn = find_font(FONT_SERIF_CANDIDATES, max(18, int(round(44 * scale))))
        f_en = find_font(FONT_SANS_CANDIDATES, max(12, int(round(18 * scale))))

        band_h = max(80, int(round(160 * scale)))
        band = Image.new("RGB", (width, band_h), (0, 0, 0))
        bd = ImageDraw.Draw(band)

        p = smooth_ease(wordmark_reveal)
        slide_y = int(round((1.0 - p) * 28 * scale))
        v_main = int(round(248 * min(1.0, p * 1.15)))
        v_en = int(round(136 * min(1.0, p * 1.15)))

        if brand_cn:
            draw_spaced_text(
                bd, width // 2, int(round(16 * scale)) + slide_y,
                brand_cn, f_cn, (v_main, v_main, v_main), tracking=max(6, int(round(24 * scale)))
            )
            draw_spaced_text(
                bd, width // 2, int(round(86 * scale)) + slide_y,
                brand_en, f_en, (v_en, v_en, v_en), tracking=max(4, int(round(14 * scale)))
            )
        else:
            draw_spaced_text(
                bd, width // 2, int(round(36 * scale)) + slide_y,
                brand_en, f_cn, (v_main, v_main, v_main), tracking=max(6, int(round(16 * scale)))
            )

        clip_y = int(round(band_h * p))
        if clip_y > 0:
            cropped = band.crop((0, 0, width, clip_y))
            canvas.paste(cropped, (0, mark_y + int(round(112 * scale))))

    if bar_phase >= 0.0:
        d = ImageDraw.Draw(canvas)
        track_w = max(80, int(round(136 * scale)))
        track_h = max(2, int(round(3 * scale)))
        track_y = int(round(height * 0.895))
        x0 = (width - track_w) // 2
        d.rounded_rectangle((x0, track_y, x0 + track_w, track_y + track_h), radius=2, fill=(34, 34, 34))
        pos = 0.5 - 0.5 * math.cos(2.0 * math.pi * bar_phase)
        pill_w = max(24, int(round(42 * scale)))
        px = int(round(x0 + pos * (track_w - pill_w)))
        d.rounded_rectangle((px, track_y, px + pill_w, track_y + track_h), radius=2, fill=(232, 232, 232))

    if os_footer and wordmark_reveal > 0.35:
        d = ImageDraw.Draw(canvas)
        f_foot = find_font(FONT_SANS_CANDIDATES, max(11, int(round(16 * scale))))
        v_ft = int(round(92 * min(1.0, (wordmark_reveal - 0.35) / 0.65)))
        draw_spaced_text(
            d, width // 2, int(round(height * 0.92)),
            os_footer, f_foot, (v_ft, v_ft, v_ft), tracking=max(4, int(round(12 * scale)))
        )

    return canvas


def make_matte_obsidian_base(width: int, height: int, top_v: int = 15, bot_v: int = 7, grain: int = 2) -> Image.Image:
    strip = Image.new("RGB", (1, height))
    for y in range(height):
        t = y / float(max(1, height - 1))
        arc = math.exp(-((t - 0.38) ** 2) / 0.14) * 5.0
        v = int(round(top_v * (1.0 - t) + bot_v * t + arc))
        strip.putpixel((0, y), (v, v, min(255, v + 1)))
    base = strip.resize((width, height), Image.Resampling.BILINEAR)

    rng = random.Random(202601)
    nw, nh = max(1, width // 2), max(1, height // 2)
    noise_small = Image.new("L", (nw, nh))
    noise_small.putdata([128 + rng.randint(-grain, grain) for _ in range(nw * nh)])
    noise = noise_small.resize((width, height), Image.Resampling.NEAREST)

    px_b = base.load()
    px_n = noise.load()
    for y in range(height):
        for x in range(width):
            r, g, b = px_b[x, y]
            delta = px_n[x, y] - 128
            px_b[x, y] = (
                max(0, min(255, r + delta)),
                max(0, min(255, g + delta)),
                max(0, min(255, b + delta)),
            )
    return base


def generate_wallpapers(out_wall: pathlib.Path, out_preview: pathlib.Path, width: int, height: int, brand_en: str):
    out_wall.mkdir(parents=True, exist_ok=True)
    out_preview.mkdir(parents=True, exist_ok=True)
    scale = min(width / 1080.0, height / 1920.0)

    # 1. Home wallpaper: matte obsidian + subtle laser-etched 2x3 emblem
    home = make_matte_obsidian_base(width, height, top_v=14, bot_v=6, grain=2)
    hd = ImageDraw.Draw(home)
    cy_cross = int(round(height * 0.095))
    arm = int(round(20 * scale))
    hd.line([(width // 2, cy_cross - arm), (width // 2, cy_cross + arm)], fill=(28, 28, 30), width=1)
    hd.line([(width // 2 - arm, cy_cross), (width // 2 + arm, cy_cross)], fill=(28, 28, 30), width=1)

    msz = max(96, int(round(240 * scale)))
    mark_home = render_swiss_six_dots_mark(size=msz, spread=1.0, hollow_ring_t=1.0, brightness=0.19)
    layer = Image.new("RGB", (width, height), (0, 0, 0))
    layer.paste(mark_home, ((width - msz) // 2, (height - msz) // 2 - int(round(40 * scale))))
    home = ImageChops.lighter(home, layer)

    home_path = out_wall / "liubendou_home_obsidian.png"
    home.save(home_path, format="PNG", optimize=True)
    home.save(out_preview / "wallpaper_home.png", format="PNG", optimize=True)
    print(f"[OK] Home wallpaper: {home_path} ({home_path.stat().st_size / 1024:.1f} KB)")

    # 2. Lock wallpaper: open upper region for clock, crisp mark in lower third
    lock = make_matte_obsidian_base(width, height, top_v=18, bot_v=4, grain=2)
    msz_l = max(72, int(round(148 * scale)))
    mark_lock = render_swiss_six_dots_mark(size=msz_l, spread=1.0, hollow_ring_t=1.0, brightness=0.88)
    layer2 = Image.new("RGB", (width, height), (0, 0, 0))
    lock_y = int(round(height * 0.615))
    layer2.paste(mark_lock, ((width - msz_l) // 2, lock_y))
    lock = ImageChops.lighter(lock, layer2)

    ld = ImageDraw.Draw(lock)
    f_tiny = find_font(FONT_SANS_CANDIDATES, max(11, int(round(16 * scale))))
    rule_y = lock_y + msz_l + int(round(40 * scale))
    half_rule = int(round(48 * scale))
    ld.line([(width // 2 - half_rule, rule_y), (width // 2 + half_rule, rule_y)], fill=(48, 48, 52), width=2)
    draw_spaced_text(
        ld, width // 2, rule_y + int(round(28 * scale)),
        brand_en, f_tiny, (124, 126, 132), tracking=max(5, int(round(16 * scale)))
    )

    lock_path = out_wall / "liubendou_lock_graphite.png"
    lock.save(lock_path, format="PNG", optimize=True)
    lock.save(out_preview / "wallpaper_lock.png", format="PNG", optimize=True)
    print(f"[OK] Lock wallpaper: {lock_path} ({lock_path.stat().st_size / 1024:.1f} KB)")


def generate_bootanimation(
    out_zip: pathlib.Path,
    out_preview: pathlib.Path,
    width: int,
    height: int,
    fps: int,
    brand_cn: str,
    brand_en: str,
    os_footer: str,
):
    out_zip.parent.mkdir(parents=True, exist_ok=True)
    out_preview.mkdir(parents=True, exist_ok=True)
    gif_frames = []

    with zipfile.ZipFile(out_zip, "w", compression=zipfile.ZIP_STORED) as zf:
        zf.writestr("desc.txt", f"{width} {height} {fps}\np 1 0 part0\np 0 0 part1\n")

        total_p0 = 72
        for i in range(total_p0):
            if i < 8:
                frame = Image.new("RGB", (width, height), (0, 0, 0))
            else:
                p_spread = smooth_ease((i - 8) / 26.0)
                p_bright = min(1.0, (i - 8) / 14.0)
                p_hollow = smooth_ease((i - 26) / 20.0) if i >= 26 else 0.0
                p_lift = smooth_ease((i - 30) / 28.0) if i >= 30 else 0.0
                p_text = max(0.0, min(1.0, (i - 38) / 26.0)) if i >= 38 else 0.0

                cur_y_ratio = 0.461 - 0.021 * p_lift
                frame = compose_frame(
                    width=width, height=height,
                    brand_cn=brand_cn, brand_en=brand_en, os_footer=os_footer,
                    mark_spread=p_spread, hollow_t=p_hollow, mark_bright=p_bright,
                    mark_y_ratio=cur_y_ratio, wordmark_reveal=p_text,
                )

            buf = io.BytesIO()
            frame.save(buf, format="JPEG", quality=92, optimize=True)
            zf.writestr(f"part0/{i:04d}.jpg", buf.getvalue())

            if i % 2 == 0:
                gif_frames.append(frame.resize((360, int(round(360 * height / width))), Image.Resampling.LANCZOS))
            if i == 71:
                frame.save(out_preview / "boot_final.png", format="PNG", optimize=True)

        total_p1 = 72
        for i in range(total_p1):
            t = i / float(total_p1)
            frame = compose_frame(
                width=width, height=height,
                brand_cn=brand_cn, brand_en=brand_en, os_footer=os_footer,
                mark_spread=1.0, hollow_t=1.0, mark_bright=1.0,
                mark_y_ratio=0.440, wordmark_reveal=1.0,
                pulse_phase=t, bar_phase=t,
            )
            buf = io.BytesIO()
            frame.save(buf, format="JPEG", quality=92, optimize=True)
            zf.writestr(f"part1/{i:04d}.jpg", buf.getvalue())

            if i % 2 == 0:
                gif_frames.append(frame.resize((360, int(round(360 * height / width))), Image.Resampling.LANCZOS))

    gif_path = out_preview / "boot_animation_preview.gif"
    gif_frames[0].save(
        gif_path,
        save_all=True,
        append_images=gif_frames[1:],
        duration=int(round(2000 / max(1, fps))),
        loop=0,
        optimize=True,
    )
    print(f"[OK] Bootanimation: {out_zip} ({out_zip.stat().st_size / (1024 * 1024):.2f} MB, 144 frames)")
    print(f"[OK] Preview GIF  : {gif_path} ({gif_path.stat().st_size / 1024:.1f} KB)")


def main():
    parser = argparse.ArgumentParser(description="Generate LiubendouOS Swiss-minimalist bootanimation and wallpapers")
    parser.add_argument("--width", type=int, default=1080, help="Target width in pixels (default: 1080)")
    parser.add_argument("--height", type=int, default=1920, help="Target height in pixels (default: 1920; pure #000000 scales cleanly on 19.5:9 / 20:9)")
    parser.add_argument("--fps", type=int, default=30, help="Boot animation frame rate (default: 30)")
    parser.add_argument("--brand-cn", type=str, default="六本豆", help="Primary wordmark (empty to omit)")
    parser.add_argument("--brand-en", type=str, default="LIUBENDOU", help="Latin wordmark")
    parser.add_argument("--os-footer", type=str, default="LIUBENDOU OS", help="Bottom system footer label")
    args = parser.parse_args()

    out_boot = REPO_ROOT / "module" / "system" / "media" / "bootanimation.zip"
    out_wall = REPO_ROOT / "module" / "assets" / "wallpapers"
    out_preview = REPO_ROOT / "docs" / "previews"

    generate_bootanimation(
        out_boot, out_preview,
        args.width, args.height, args.fps,
        args.brand_cn, args.brand_en, args.os_footer,
    )
    generate_wallpapers(out_wall, out_preview, args.width, args.height, args.brand_en)


if __name__ == "__main__":
    main()
