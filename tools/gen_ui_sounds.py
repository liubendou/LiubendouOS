#!/usr/bin/env python3
"""
gen_ui_sounds.py - Synthesize minimalist industrial Android UI sounds as true RFC 7845 Ogg Opus (.ogg).
Uses system libopus via ctypes (zero ffmpeg dependency).
"""

import ctypes
import ctypes.util
import math
import pathlib
import struct

REPO_ROOT = pathlib.Path(__file__).resolve().parent.parent
OUT_AUDIO = REPO_ROOT / "module" / "system" / "media" / "audio" / "ui"


def _ogg_crc32(data: bytes) -> int:
    crc = 0
    for b in data:
        crc ^= b << 24
        for _ in range(8):
            if crc & 0x80000000:
                crc = ((crc << 1) ^ 0x04C11DB7) & 0xFFFFFFFF
            else:
                crc = (crc << 1) & 0xFFFFFFFF
    return crc


def _build_ogg_page(header_type: int, granule_pos: int, serial: int, seq: int, packets) -> bytes:
    lacing = bytearray()
    body = bytearray()
    for pkt in packets:
        n = len(pkt)
        while n >= 255:
            lacing.append(255)
            n -= 255
        lacing.append(n)
        body.extend(pkt)
    hdr = struct.pack("<4sBBqIIIB", b"OggS", 0, header_type, granule_pos, serial, seq, 0, len(lacing))
    page = bytearray(hdr) + lacing + body
    struct.pack_into("<I", page, 22, _ogg_crc32(page))
    return bytes(page)


def _load_libopus():
    candidates = [ctypes.util.find_library("opus"), "libopus.so.0", "libopus.so", "libopus.dylib"]
    for name in candidates:
        if not name:
            continue
        try:
            return ctypes.CDLL(name)
        except OSError:
            continue
    raise RuntimeError("libopus not found. Install libopus0 (Debian/Ubuntu) or opus (macOS/Homebrew).")


def write_true_ogg_opus(path: pathlib.Path, samples_float, sr: int = 48000, title: str = "LiubendouOS"):
    libopus = _load_libopus()
    libopus.opus_encoder_create.argtypes = [ctypes.c_int32, ctypes.c_int, ctypes.c_int, ctypes.POINTER(ctypes.c_int)]
    libopus.opus_encoder_create.restype = ctypes.c_void_p
    libopus.opus_encode.argtypes = [
        ctypes.c_void_p, ctypes.POINTER(ctypes.c_int16), ctypes.c_int, ctypes.c_char_p, ctypes.c_int32
    ]
    libopus.opus_encode.restype = ctypes.c_int32
    libopus.opus_encoder_destroy.argtypes = [ctypes.c_void_p]

    err = ctypes.c_int(0)
    enc = libopus.opus_encoder_create(sr, 1, 2049, ctypes.byref(err))
    if not enc or err.value != 0:
        raise RuntimeError(f"opus_encoder_create failed: {err.value}")

    try:
        frame_size = 960  # 20ms @ 48kHz
        preskip = 312
        pcm_int = [0] * preskip + [int(max(-0.96, min(0.96, s)) * 32767) for s in samples_float]
        total_pcm_with_preskip = len(pcm_int)
        rem = len(pcm_int) % frame_size
        if rem:
            pcm_int.extend([0] * (frame_size - rem))

        serial = 0x4C424400 ^ (sum(ord(c) for c in title) & 0xFFFF)
        out = bytearray()

        opus_head = struct.pack("<8sBBHIhB", b"OpusHead", 1, 1, preskip, sr, 0, 0)
        out.extend(_build_ogg_page(0x02, 0, serial, 0, [opus_head]))

        vendor = b"LiubendouOS-AudioEngine"
        comment = f"TITLE={title}".encode("utf-8")
        opus_tags = (
            b"OpusTags"
            + struct.pack("<I", len(vendor)) + vendor
            + struct.pack("<I", 1)
            + struct.pack("<I", len(comment)) + comment
        )
        out.extend(_build_ogg_page(0x00, 0, serial, 1, [opus_tags]))

        packets = []
        out_buf = ctypes.create_string_buffer(4000)
        for off in range(0, len(pcm_int), frame_size):
            chunk = (ctypes.c_int16 * frame_size)(*pcm_int[off : off + frame_size])
            nbytes = libopus.opus_encode(enc, chunk, frame_size, out_buf, 4000)
            if nbytes < 0:
                raise RuntimeError(f"opus_encode error: {nbytes}")
            packets.append(out_buf.raw[:nbytes])

        out.extend(_build_ogg_page(0x04, total_pcm_with_preskip, serial, 2, packets))
        path.write_bytes(bytes(out))
    finally:
        libopus.opus_encoder_destroy(enc)


def synth_note(t: float, freq: float, decay: float, attack: float = 0.004) -> float:
    if t < 0.0:
        return 0.0
    env = min(1.0, t / attack) * math.exp(-t * decay)
    return env * (0.82 * math.sin(2.0 * math.pi * freq * t) + 0.18 * math.sin(2.0 * math.pi * freq * 2.0 * t))


def main():
    OUT_AUDIO.mkdir(parents=True, exist_ok=True)
    sr = 48000

    sounds = {
        "Unlock": [
            0.55 * synth_note(i / sr, 880.0, 26.0) + 0.62 * synth_note(i / sr - 0.038, 1318.5, 22.0)
            for i in range(int(sr * 0.16))
        ],
        "Lock": [
            0.48 * synth_note(i / sr, 659.2, 34.0) + 0.56 * synth_note(i / sr - 0.028, 440.0, 30.0)
            for i in range(int(sr * 0.12))
        ],
        "ChargingStarted": [
            0.42 * synth_note(i / sr, 523.25, 8.5, 0.008)
            + 0.42 * synth_note(i / sr - 0.065, 659.25, 8.0, 0.008)
            + 0.48 * synth_note(i / sr - 0.130, 783.99, 7.2, 0.008)
            + 0.28 * synth_note(i / sr - 0.195, 987.77, 6.5, 0.010)
            for i in range(int(sr * 0.52))
        ],
        "Effect_Tick": [
            0.46 * synth_note(i / sr, 1480.0, 140.0, 0.0015)
            for i in range(int(sr * 0.026))
        ],
    }

    for name, data in sounds.items():
        p_ogg = OUT_AUDIO / f"{name}.ogg"
        write_true_ogg_opus(p_ogg, data, sr, title=f"LiubendouOS-{name}")
        print(f"[OK] Ogg Opus sound: {p_ogg} ({p_ogg.stat().st_size} bytes)")


if __name__ == "__main__":
    main()
