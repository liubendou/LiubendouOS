# LiubendouOS Reproducible Benchmarks

Run locally after building (`python3 tools/package_module.py --yes`):

```bash
python3 benchmarks/run_benchmarks.py
python3 benchmarks/run_benchmarks.py --json
```

## Verified Results (v2.1.0, Android SDK 34, OpenJDK 11 Target)

| Metric | Measured Value | Verification Source |
| :--- | :---: | :--- |
| Compiled `LiubendouVault.apk` size | **1,089.0 KB** (~1.06 MB) | `benchmarks/run_benchmarks.py --json` |
| Compiled `classes.dex` bytecode | **65.2 KB** (zero bundled ad/tracking SDKs) | `benchmarks/run_benchmarks.py --json` |
| Universal Magisk/KSU/APatch ZIP | **4.80 MB** (single flashable package) | `benchmarks/run_benchmarks.py --json` |
| RFC 7845 Ogg Opus audio decode | **4 files / 39,648 samples** in **0.50 ms** (`libopusfile`) | `benchmarks/run_benchmarks.py --json` |
| POSIX Shell static syntax audit | **6 scripts** passed `sh -n` in **3.63 ms** | `benchmarks/run_benchmarks.py --json` |
| OEM battery charging control paths | **9 control sysfs nodes** auto-probed (Qualcomm, Pixel, Samsung, MTK, OPLUS, Moto, Huawei) | `module/service.sh` |
| Built-in OEM safe whitelist | **46 baseline entries** + dynamic runtime `CATEGORY_HOME` / IME discovery | `FrameworkAppGateHook.java`, `VaultSecurity.java` |
| Network permissions requested | **0** (`android.permission.INTERNET` omitted) | `aapt2 dump xmltree` |
