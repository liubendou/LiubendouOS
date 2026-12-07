# Kernel Guard Integration Guide (Linux 4.4 – 6.12+ / GKI)

`liubendou_guard_kernel.c` is an **optional** GPL-2.0 Linux kernel module for custom ROM/kernel builders. It provides:
- `/proc/liubendou_guard` — read-only runtime status interface (checks `proc_create` failure cleanly)
- `/dev/lbd_guard` — root-only (`0200`, `CAP_SYS_ADMIN`) write-only admin unlock node using constant-time SHA-256 (`crypto_shash` + `crypto_memneq`), strict length checks (rejects input >64 bytes with `-EINVAL`, never truncates), and monotonic exponential brute-force lockout (`5s -> 15s -> 60s -> 300s`)
- Exported helper symbol `liubendou_should_block_flash_reboot(const char *cmd)` for in-tree `kernel/reboot.c` integration

> **Important Scope Clarification:** Flashing `LiubendouOS_Universal_Module.zip` in Magisk/KernelSU/APatch does **not** automatically block `reboot bootloader`/`recovery`. `liubendou_should_block_flash_reboot()` only takes effect when compiled into a custom kernel and called from `kernel/reboot.c` (see [`reboot_hook.patch`](./reboot_hook.patch)).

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
2. Add `obj-y += liubendou_guard_kernel.o` to `drivers/misc/Makefile` (or guard with `CONFIG_LIUBENDOU_GUARD`).
3. Optionally merge `kernel_patch/liubendou_hardening.config` into your device defconfig.
4. Wire `liubendou_should_block_flash_reboot(cmd)` inside `kernel/reboot.c::kernel_restart()` following [`reboot_hook.patch`](./reboot_hook.patch) so software `reboot bootloader`/`recovery`/`edl` downgrades to a normal reboot until `/dev/lbd_guard` is unlocked by root with the configured secret.
