# LiubendouOS Reproducible Verification Suite

Run locally after building (`python3 tools/package_module.py --yes`):

```bash
python3 benchmarks/run_benchmarks.py
python3 benchmarks/run_benchmarks.py --json
python3 tests/run_all_tests.py
```

Every metric emitted by `benchmarks/run_benchmarks.py` is **directly measured or parsed** from source files and compiled artifacts (zero hardcoded constants).

## Measured Results (`v2.3.0`, OpenJDK 17 / `--release 11`, Android SDK 34)

| Metric | Measured Value | How It Is Verified |
| :--- | :---: | :--- |
| Compiled `LiubendouVault.apk` size | **1,097.0 KB** (~1.07 MB) | `stat()` on `dist/LiubendouVault.apk` |
| Compiled `classes.dex` bytecode | **83.7 KB** | `zipfile` entry size inside APK |
| Universal Magisk/KSU/APatch ZIP | **4.81 MB** (18 files) | `stat()` on `dist/LiubendouOS_Universal_Module.zip` |
| `AndroidManifest.xml` SDK levels | `minSdk=26`, `targetSdk=34` | `xml.etree.ElementTree` parse of `app/AndroidManifest.xml` |
| Network permissions (`INTERNET`) | **Absent (0)** | XML parse of `AndroidManifest.xml` **and** `aapt2 dump permissions` on compiled APK |
| RFC 7845 Ogg Opus audio decode | **4 files / 39,648 samples** | Live `ctypes` decode via `libopusfile` |
| Shell syntax check | **6 scripts pass `sh -n`** | `sh -n` (functional shell behavior verified in `tests/test_shell_logic.py`) |
| OEM battery control sysfs nodes | **9 unique control nodes** | Regex extraction from `set_charging_allowed()` in `module/service.sh` |
| Exact-match baseline whitelist | **43 entries** (`0` substring rules) | AST/regex parse of `GatePolicy.java` + comment-stripped scan across `app/src/` |
| Silent `catch (Throwable ignored)` | **0** | Comment-stripped scan across all Java sources |
| Automated unit & security tests | **Java + Shell + Python + MCP** | `python3 tests/run_all_tests.py` (runs in CI on every push/PR) |
