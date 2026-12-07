#!/usr/bin/env python3
"""
mcp_server.py - Zero-dependency stdio Model Context Protocol (MCP) server for LiubendouOS.
Implements newline-delimited JSON-RPC 2.0 (MCP stdio transport) using Python stdlib only.

Tools exposed:
  - run_repo_benchmarks  : Run reproducible footprint, POSIX shell, and Ogg Opus verification checks.
  - build_universal_module : Compile LiubendouVault.apk and package LiubendouOS_Universal_Module.zip.
  - generate_brand_assets : Generate custom-resolution Swiss-minimalist bootanimation.zip and wallpapers.
  - probe_android_device : Probe a connected Android device over ADB (model, API, ABI, slot, root manager).
"""

from __future__ import annotations

import json
import pathlib
import subprocess
import sys

REPO_ROOT = pathlib.Path(__file__).resolve().parent.parent
PROTOCOL_VERSION = "2024-11-05"

TOOLS = [
    {
        "name": "run_repo_benchmarks",
        "description": "Run reproducible LiubendouOS verification checks (APK/DEX/ZIP footprint, parsed Manifest/aapt2 permissions, sh -n syntax, RFC 7845 Ogg Opus decode, static security assertions) and return structured JSON.",
        "inputSchema": {
            "type": "object",
            "properties": {},
            "additionalProperties": False,
        },
    },
    {
        "name": "build_universal_module",
        "description": "Compile LiubendouVault.apk and package dist/LiubendouOS_Universal_Module.zip non-interactively for Magisk, KernelSU, KernelSU-Next, and APatch.",
        "inputSchema": {
            "type": "object",
            "properties": {
                "skip_build": {
                    "type": "boolean",
                    "description": "Skip recompiling APK/assets and only repackage module/ into ZIP (default false).",
                }
            },
            "additionalProperties": False,
        },
    },
    {
        "name": "generate_brand_assets",
        "description": "Generate custom-resolution Swiss-minimalist Android bootanimation.zip and matte obsidian/graphite wallpapers using 4x supersampled vector math.",
        "inputSchema": {
            "type": "object",
            "properties": {
                "width": {"type": "integer", "description": "Screen width in pixels (default 1080)."},
                "height": {"type": "integer", "description": "Screen height in pixels (default 1920; e.g. 2400 for 20:9)."},
                "fps": {"type": "integer", "description": "Bootanimation FPS (default 30)."},
                "brand_cn": {"type": "string", "description": "Primary wordmark text (empty string to omit)."},
                "brand_en": {"type": "string", "description": "Secondary Latin wordmark (default LIUBENDOU)."},
                "os_footer": {"type": "string", "description": "Footer label (default LIUBENDOU OS)."},
            },
            "additionalProperties": False,
        },
    },
    {
        "name": "probe_android_device",
        "description": "Inspect a connected Android phone via ADB to report manufacturer, model, codename, Android API, CPU ABI, A/B slot, Linux kernel version, and detected root manager (Magisk/KernelSU/APatch).",
        "inputSchema": {
            "type": "object",
            "properties": {},
            "additionalProperties": False,
        },
    },
]


def _run_cmd(cmd: list[str]) -> tuple[int, str, str]:
    p = subprocess.run(cmd, capture_output=True, text=True, cwd=str(REPO_ROOT))
    return p.returncode, p.stdout.strip(), p.stderr.strip()


def _handle_tool_call(name: str, args: dict) -> dict:
    if name == "run_repo_benchmarks":
        rc, out, err = _run_cmd([sys.executable, str(REPO_ROOT / "benchmarks" / "run_benchmarks.py"), "--json"])
    elif name == "build_universal_module":
        cmd = [sys.executable, str(REPO_ROOT / "tools" / "package_module.py"), "--yes", "--json"]
        if args.get("skip_build"):
            cmd.append("--skip-build")
        rc, out, err = _run_cmd(cmd)
    elif name == "generate_brand_assets":
        cmd = [sys.executable, str(REPO_ROOT / "tools" / "gen_brand_assets.py")]
        for k, flag in (
            ("width", "--width"),
            ("height", "--height"),
            ("fps", "--fps"),
            ("brand_cn", "--brand-cn"),
            ("brand_en", "--brand-en"),
            ("os_footer", "--os-footer"),
        ):
            if k in args and args[k] is not None:
                cmd.extend([flag, str(args[k])])
        rc, out, err = _run_cmd(cmd)
    elif name == "probe_android_device":
        rc, out, err = _run_cmd([sys.executable, str(REPO_ROOT / "tools" / "deploy_assistant.py"), "--probe", "--json"])
    else:
        return {"isError": True, "content": [{"type": "text", "text": f"Unknown tool: {name}"}]}

    payload = out if out else (err or f"exit_code={rc}")
    return {
        "isError": rc != 0,
        "content": [{"type": "text", "text": payload}],
    }


def _send(obj: dict) -> None:
    sys.stdout.write(json.dumps(obj, ensure_ascii=False) + "\n")
    sys.stdout.flush()


def main() -> int:
    for raw_line in sys.stdin:
        line = raw_line.strip()
        if not line:
            continue
        try:
            req = json.loads(line)
        except json.JSONDecodeError as exc:
            _send({"jsonrpc": "2.0", "id": None, "error": {"code": -32700, "message": str(exc)}})
            continue

        req_id = req.get("id")
        method = req.get("method", "")
        params = req.get("params") or {}

        if method == "initialize":
            _send({
                "jsonrpc": "2.0",
                "id": req_id,
                "result": {
                    "protocolVersion": PROTOCOL_VERSION,
                    "capabilities": {"tools": {}},
                    "serverInfo": {"name": "liubendou-os-mcp", "version": "2.3.0"},
                },
            })
        elif method == "notifications/initialized":
            continue
        elif method == "tools/list":
            _send({"jsonrpc": "2.0", "id": req_id, "result": {"tools": TOOLS}})
        elif method == "tools/call":
            tool_name = params.get("name", "")
            tool_args = params.get("arguments") or {}
            res = _handle_tool_call(tool_name, tool_args)
            _send({"jsonrpc": "2.0", "id": req_id, "result": res})
        elif req_id is not None:
            _send({
                "jsonrpc": "2.0",
                "id": req_id,
                "error": {"code": -32601, "message": f"Method not found: {method}"},
            })
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
