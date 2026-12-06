# AGENTS.md

## Common Commands (Non-Interactive & Agent-Ready)
- Build APK & universal module ZIP (JSON output): `python3 tools/package_module.py --yes --json`
- Run reproducible benchmarks & validation: `python3 benchmarks/run_benchmarks.py --json`
- Regenerate Swiss-minimalist visuals for custom resolution: `python3 tools/gen_brand_assets.py --width 1080 --height 2400`
- Synthesize RFC 7845 Ogg Opus UI sounds: `python3 tools/gen_ui_sounds.py`
- Probe connected Android phone via ADB: `python3 tools/deploy_assistant.py --probe --json`
- Lint all POSIX shell scripts: `sh -n module/customize.sh module/post-fs-data.sh module/service.sh module/action.sh module/system/bin/lbd-kernel-tune module/system/bin/lbd-shell-sandbox`
- Launch zero-dependency stdio MCP server: `python3 tools/mcp_server.py`

## Repository Map
- `app/`: `LiubendouVault` (`com.liubendou.vault`) Android sources, manifest, compileOnly Xposed stubs.
- `module/`: Universal Magisk / KernelSU / APatch module (`customize.sh`, `post-fs-data.sh`, `service.sh`, `action.sh`, `system/bin/`).
- `kernel_patch/`: Optional GPL-2.0-only Linux 4.4–6.12+ kernel guard module and hardening defconfig fragment.
- `tools/`: Portable Python build, asset generation, ADB deploy CLI, and stdio MCP server.
- `skills/liubendou-os/`: Distributable Agent Skill (`SKILL.md`) for `npx skills add`.
- `benchmarks/`: Reproducible footprint, shell syntax, and RFC 7845 Opus decode benchmarks.
- `docs/`: Public quickstart and visual preview assets.

## Engineering Guardrails
- Keep all CLI tools compatible with `--json` and `--yes` / `--non-interactive`.
- Keep all Android shell scripts strictly POSIX `sh` compatible (`sh -n` clean).
- Never add `android.permission.INTERNET` to `app/AndroidManifest.xml`.
- Never spoof `ro.product.*`, force `skiagl`, or disable GPU thermal throttling in the universal module.
- Never commit `*.jks`, `*.keystore`, `*.apk`, personal data, or `kernel_patch/lbd_secret.h`.
- When modifying CLI flags or MCP tools, update `skills/liubendou-os/SKILL.md` and `README.md` in the same commit.
