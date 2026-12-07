/*
 * liubendou_guard_kernel.c - LiubendouOS Optional Hardened Kernel Guard Module
 * Compatible with Linux 4.4 through 6.12+ (arm64, arm, x86_64, Android GKI).
 *
 * SPDX-License-Identifier: GPL-2.0-only
 *
 * Provides:
 *   - /proc/liubendou_guard : read-only guard telemetry node
 *   - /dev/lbd_guard        : root-only (0200, CAP_SYS_ADMIN) write-only admin unlock node
 *                             with constant-time SHA-256 verification, strict length validation
 *                             (rejects oversized input with -EINVAL; never truncates), and
 *                             monotonic exponential brute-force lockout.
 *   - liubendou_should_block_flash_reboot() : exported GPL helper symbol for optional
 *                             in-tree kernel/reboot.c integration (see reboot_hook.patch).
 *                             NOTE: Flashing the Magisk/KSU ZIP alone does NOT activate this
 *                             reboot hook; custom kernel builders must wire the call into
 *                             kernel/reboot.c.
 *
 * Generate your own `lbd_secret.h` before compiling:
 *   python3 tools/gen_kernel_secret_header.py
 */

#include <linux/module.h>
#include <linux/kernel.h>
#include <linux/init.h>
#include <linux/version.h>
#include <linux/slab.h>
#include <linux/proc_fs.h>
#include <linux/seq_file.h>
#include <linux/miscdevice.h>
#include <linux/uaccess.h>
#include <linux/ktime.h>
#include <linux/timekeeping.h>
#include <linux/reboot.h>
#include <linux/atomic.h>
#include <linux/mutex.h>
#include <linux/capability.h>
#include <linux/string.h>
#include <crypto/hash.h>
#include <crypto/algapi.h>

#if defined(__has_include)
#if __has_include("lbd_secret.h")
#include "lbd_secret.h"
#else
#include "lbd_secret_example.h"
#endif
#else
#include "lbd_secret_example.h"
#endif

#define LBD_PROC_NAME           "liubendou_guard"
#define LBD_DEV_NAME            "lbd_guard"
#define LBD_MAX_SECRET_LEN      64
#define LBD_MAX_WRITE_LEN       (LBD_MAX_SECRET_LEN + 2) /* allow trailing \r\n only */
#define LBD_BACKOFF_THRESHOLD   3

static DEFINE_MUTEX(lbd_guard_lock);
static atomic_t lbd_admin_unlocked = ATOMIC_INIT(0);
static atomic_t lbd_reboot_blocked_cnt = ATOMIC_INIT(0);
static u32 lbd_failed_attempts;
static long long lbd_lockout_until_sec;

bool liubendou_should_block_flash_reboot(const char *cmd_arg)
{
    if (atomic_read(&lbd_admin_unlocked) != 0)
        return false;
    if (!cmd_arg)
        return false;

    if (strstr(cmd_arg, "bootloader") ||
        strstr(cmd_arg, "recovery") ||
        strstr(cmd_arg, "fastboot") ||
        strstr(cmd_arg, "edl")) {
        atomic_inc(&lbd_reboot_blocked_cnt);
        pr_warn_ratelimited("LIUBENDOU-OS: Blocked flash reboot target while locked: %s\n", cmd_arg);
        return true;
    }
    return false;
}
EXPORT_SYMBOL_GPL(liubendou_should_block_flash_reboot);

static bool lbd_verify_sha256(const char *input, size_t len)
{
    struct crypto_shash *tfm;
    struct shash_desc *desc;
    u8 digest[32];
    int ret;
    bool ok = false;

    tfm = crypto_alloc_shash("sha256", 0, 0);
    if (IS_ERR(tfm))
        return false;

    desc = kzalloc(sizeof(*desc) + crypto_shash_descsize(tfm), GFP_KERNEL);
    if (!desc) {
        crypto_free_shash(tfm);
        return false;
    }

    desc->tfm = tfm;
#if LINUX_VERSION_CODE < KERNEL_VERSION(5, 2, 0)
    desc->flags = 0;
#endif
    ret = crypto_shash_digest(desc, (const u8 *)input, len, digest);
    if (ret == 0)
        ok = (crypto_memneq(digest, lbd_admin_sha256, 32) == 0);

    memzero_explicit(digest, sizeof(digest));
    kfree(desc);
    crypto_free_shash(tfm);
    return ok;
}

static long long lbd_get_uptime_seconds(void)
{
#if LINUX_VERSION_CODE >= KERNEL_VERSION(4, 18, 0)
    struct timespec64 ts;
    ktime_get_boottime_ts64(&ts);
    return (long long)ts.tv_sec;
#else
    struct timespec ts;
    get_monotonic_boottime(&ts);
    return (long long)ts.tv_sec;
#endif
}

static long long lbd_backoff_seconds(u32 failures)
{
    if (failures < LBD_BACKOFF_THRESHOLD)
        return 0;
    switch (failures) {
    case 3:
        return 5;
    case 4:
        return 15;
    case 5:
        return 60;
    default:
        return 300;
    }
}

static int lbd_proc_show(struct seq_file *m, void *v)
{
    long long uptime_sec = lbd_get_uptime_seconds();
    u32 failed_cnt;
    long long rem_lock = 0;

    mutex_lock(&lbd_guard_lock);
    failed_cnt = lbd_failed_attempts;
    if (lbd_lockout_until_sec > uptime_sec)
        rem_lock = lbd_lockout_until_sec - uptime_sec;
    mutex_unlock(&lbd_guard_lock);

    seq_puts(m, "============================================================\n");
    seq_puts(m, "  LIUBENDOU OS  ·  KERNEL GUARD INTERFACE\n");
    seq_puts(m, "============================================================\n");
    seq_printf(m, "Kernel Uptime  : %lld seconds\n", uptime_sec);
    seq_printf(m, "Guard State    : %s\n", atomic_read(&lbd_admin_unlocked) ? "UNLOCKED" : "LOCKED");
    seq_printf(m, "Blocked Reboot : %d attempts\n", atomic_read(&lbd_reboot_blocked_cnt));
    seq_printf(m, "Failed Unlocks : %u (lockout remaining: %lld s)\n", failed_cnt, rem_lock);
    seq_puts(m, "Unlock Node    : /dev/lbd_guard (0200, CAP_SYS_ADMIN)\n");
    return 0;
}

static int lbd_proc_open(struct inode *inode, struct file *file)
{
    return single_open(file, lbd_proc_show, NULL);
}

#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 6, 0)
static const struct proc_ops lbd_proc_fops = {
    .proc_open    = lbd_proc_open,
    .proc_read    = seq_read,
    .proc_lseek   = seq_lseek,
    .proc_release = single_release,
};
#else
static const struct file_operations lbd_proc_fops = {
    .owner   = THIS_MODULE,
    .open    = lbd_proc_open,
    .read    = seq_read,
    .llseek  = seq_lseek,
    .release = single_release,
};
#endif

static ssize_t lbd_dev_write(struct file *file, const char __user *ubuf,
                             size_t count, loff_t *ppos)
{
    char kbuf[LBD_MAX_WRITE_LEN + 1];
    size_t secret_len;
    long long now_sec;
    bool ok;

    if (!capable(CAP_SYS_ADMIN))
        return -EPERM;

    /* Strictly reject empty or oversized input; never silently truncate prefixes. */
    if (count == 0 || count > LBD_MAX_WRITE_LEN)
        return -EINVAL;

    if (copy_from_user(kbuf, ubuf, count)) {
        memzero_explicit(kbuf, sizeof(kbuf));
        return -EFAULT;
    }

    secret_len = count;
    kbuf[secret_len] = '\0';
    if (secret_len > 0 && kbuf[secret_len - 1] == '\n')
        kbuf[--secret_len] = '\0';
    if (secret_len > 0 && kbuf[secret_len - 1] == '\r')
        kbuf[--secret_len] = '\0';

    if (secret_len == 0 || secret_len > LBD_MAX_SECRET_LEN) {
        memzero_explicit(kbuf, sizeof(kbuf));
        return -EINVAL;
    }

    mutex_lock(&lbd_guard_lock);
    now_sec = lbd_get_uptime_seconds();
    if (now_sec < lbd_lockout_until_sec) {
        mutex_unlock(&lbd_guard_lock);
        memzero_explicit(kbuf, sizeof(kbuf));
        return -EBUSY;
    }

    ok = lbd_verify_sha256(kbuf, secret_len);
    memzero_explicit(kbuf, sizeof(kbuf));

    if (ok) {
        lbd_failed_attempts = 0;
        lbd_lockout_until_sec = 0;
        atomic_set(&lbd_admin_unlocked, 1);
        mutex_unlock(&lbd_guard_lock);
        pr_info("LIUBENDOU-OS: Admin secret verified; flash reboot guard unlocked.\n");
        return count;
    }

    if (lbd_failed_attempts < U32_MAX)
        lbd_failed_attempts++;
    {
        long long backoff = lbd_backoff_seconds(lbd_failed_attempts);
        if (backoff > 0) {
            lbd_lockout_until_sec = now_sec + backoff;
            pr_warn_ratelimited("LIUBENDOU-OS: Invalid admin secret (attempt %u); locked for %lld s.\n",
                                lbd_failed_attempts, backoff);
        }
    }
    mutex_unlock(&lbd_guard_lock);
    return -EACCES;
}

static const struct file_operations lbd_dev_fops = {
    .owner = THIS_MODULE,
    .write = lbd_dev_write,
};

static struct miscdevice lbd_misc_dev = {
    .minor = MISC_DYNAMIC_MINOR,
    .name  = LBD_DEV_NAME,
    .fops  = &lbd_dev_fops,
    .mode  = 0200,
};

static int __init liubendou_guard_init(void)
{
    struct proc_dir_entry *proc_entry;
    int ret;

    pr_info("====================================================\n");
    pr_info("  L I U B E N D O U   O S   K E R N E L   G U A R D\n");
    pr_info("====================================================\n");

    proc_entry = proc_create(LBD_PROC_NAME, 0444, NULL, &lbd_proc_fops);
    if (!proc_entry) {
        pr_err("LIUBENDOU-OS: Failed to create /proc/%s\n", LBD_PROC_NAME);
        return -ENOMEM;
    }

    ret = misc_register(&lbd_misc_dev);
    if (ret) {
        remove_proc_entry(LBD_PROC_NAME, NULL);
        return ret;
    }
    return 0;
}

static void __exit liubendou_guard_exit(void)
{
    misc_deregister(&lbd_misc_dev);
    remove_proc_entry(LBD_PROC_NAME, NULL);
}

module_init(liubendou_guard_init);
module_exit(liubendou_guard_exit);

MODULE_LICENSE("GPL");
MODULE_AUTHOR("LIUBENDOU Open Source Contributors");
MODULE_DESCRIPTION("LiubendouOS Optional Hardened Kernel Guard Module (Linux 4.4 - 6.12+)");
