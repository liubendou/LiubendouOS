# Kernel Guard Integration Guide (Linux 4.4 – 6.12+ / GKI)

`liubendou_guard_kernel.c` is an optional GPL-2.0 Linux kernel module that adds:
- `/proc/liubendou_guard` — read-only runtime status interface
- `/dev/lbd_guard` — write-only admin secret unlock node (constant-time SHA-256 verification via `crypto_shash` + `crypto_memneq`)
- Exported symbol `liubendou_should_block_flash_reboot(const char *cmd)` for optional `kernel/reboot.c` integration

> **Note:** The main Magisk/KernelSU/APatch module works on **any** rooted Android device **without** compiling a custom kernel. This kernel module is strictly optional for ROM/kernel builders.

## 1. Generate Your Own Secret Header

Never compile with `lbd_secret_example.h`. Generate a gitignored `kernel_patch/lbd_secret.h` first:

```bash
python3 tools/gen_kernel_secret_header.py
```

## 2. Build Out-of-Tree (or Copy Into Kernel Tree)

### Out-of-Tree (Standard Linux / Android Kernel Headers)
```bash
make -C kernel_patch KDIR=/path/to/your/kernel/out ARCH=arm64 CROSS_COMPILE=aarch64-linux-gnu-
```

### In-Tree (Custom Android Kernel Source)
1. Copy `kernel_patch/liubendou_guard_kernel.c` and `kernel_patch/lbd_secret.h` to `drivers/misc/`.
2. Add `obj-y += liubendou_guard_kernel.o` to `drivers/misc/Makefile`.
3. Optionally merge `kernel_patch/liubendou_hardening.config` into your device defconfig.
4. Optionally call `liubendou_should_block_flash_reboot(arg)` in `kernel/reboot.c` inside `kernel_restart()` if you want software `reboot bootloader`/`recovery` gated until `/dev/lbd_guard` is unlocked.
