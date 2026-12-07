<div align="center">
  <h1>LiubendouOS (六本豆)</h1>
  <p><strong>开源 Android 系统加固、多核 ZRAM/电池调优与 LSPosed 预拦截应用门禁 — 单个 4.81 MB Magisk / KernelSU / APatch 通用模块</strong></p>

  <p>
    <a href="LICENSE"><img src="https://img.shields.io/badge/License-Apache--2.0%20%2F%20GPL--2.0-111111" alt="License"></a>
    <a href=".github/workflows/build.yml"><img src="https://img.shields.io/badge/Android-API%2026%2B%20(minSdk%2026)-111111" alt="Android API 26+"></a>
    <a href="skills/liubendou-os/SKILL.md"><img src="https://img.shields.io/badge/Agent%20Skill%20%2B%20MCP-Ready-111111" alt="Agent Skill & MCP"></a>
    <a href="README.md">English</a>
  </p>

  <img src="docs/previews/boot_animation_preview.gif" alt="LiubendouOS 瑞士极简动态开机动画" width="220" />
</div>

**LiubendouOS** 是一个用 Java、POSIX Shell、C 和 Python 开发的开源 Android 调优、系统加固与本地应用门禁套件，面向 Root 安卓机（**Magisk / KernelSU / KernelSU-Next / APatch**）及未 Root 设备的独立安装（`LiubendouVault.apk`，`minSdk=26` / `targetSdk=34`）。它将多核内核与 ZRAM 调优、持久化多厂商电池充电保护、瑞士极简开机动画与 Ogg Opus 音效、离线 `AndroidKeyStore` AES-256-GCM 笔记金库与 LSPosed `ActivityStarter` 预拦截应用门禁（含无障碍兜底）整合进单个 **4.81 MB** 刷机包（编译后 `classes.dex` **83.7 KB**，Manifest 与 `aapt2` 双重验证 **0** 项 `INTERNET` 权限），并内置 Agent Skill 与零依赖 stdio **MCP Server**。

---

## 前后对比

| 传统多模块拼凑方案 | 使用 LiubendouOS v2.3.0 |
| :--- | :--- |
| 分别安装充电控制 + ZRAM 脚本 + sysctl + 悬浮窗应用锁，换机往往需手动改核心号与频率表 | **单个 4.81 MB 通用 ZIP** — 动态遍历 `cpufreq/policy*`、UtilClamp/SchedTune 与 **9 个 OEM 电池控制 sysfs 节点**（带回读校验） |
| 纯无障碍应用锁在目标窗口渲染后才事后遮挡；旧 Xposed 方案在 Android 12+ 上因 `Settings.Global` `@Readable` 限制报错 | **LSPosed `ActivityStarter` 预拦截重定向**（覆盖桌面启动、跨应用隐式 `ACTION_VIEW` 与同任务跨包跳转），配合最小权限 UID `ContentProvider` IPC 与一次性 128-bit 启动令牌 |
| 开机后 `swapoff` 在存在脏页时容易卡顿 | `post-fs-data.sh` 在 Zygote 启动前早期配置 `zstd`/`lz4` ZRAM |
| 手动敲 ADB 查机型、改分辨率、编译打包 | 原生支持 `npx skills add`、`--json --yes` 命令行、零依赖 stdio MCP Server 及自动化单元测试套件 |

---

## 快速开始

直接复制给 **Claude Code / Cursor / Codex / Antigravity**：

> 帮我拉取 `https://github.com/liubendou/LiubendouOS`，先运行 `python3 tests/run_all_tests.py` 和 `python3 benchmarks/run_benchmarks.py --json` 做完整本地验证，再为我连接的安卓手机编译打包通用 Magisk/KernelSU/APatch 模块。

或手动命令行安装：

```bash
# 方式 A：作为 Agent Skill 安装
npx skills add liubendou/LiubendouOS

# 方式 B：安装 Python CLI 与零依赖 MCP Server
pip install git+https://github.com/liubendou/LiubendouOS.git
liubendou-os --help
```

> **手机端刷入**：从 Release 下载 `LiubendouOS_Universal_Module.zip` 在 **Magisk / KernelSU / KernelSU-Next / APatch** 中刷入并重启；未 Root 手机也可直接安装 `LiubendouVault.apk`（需 Android 8.0+ / API 26+）。

---

## 客观对比与适用边界

> 所有体积、Manifest/`aapt2` 权限解析、Ogg Opus 解码、静态安全断言与自动化单元测试均可通过 [`benchmarks/run_benchmarks.py`](./benchmarks/run_benchmarks.py) 与 [`tests/run_all_tests.py`](./tests/run_all_tests.py) 本地一键复现。

| 维度 | **LiubendouOS v2.3.0** | **手动拼凑多模块** | **ACC (VR-25)** | **纯无障碍应用锁** |
| :--- | :---: | :---: | :---: | :---: |
| 交付体积 | **4.81 MB 单包**（`83.7 KB` DEX，`1.07 MB` APK） | 4+ 个独立模块/脚本 | ~2 MB 命令行模块 | 通常 15–60 MB |
| 应用启动拦截 | **LSPosed `ActivityStarter` 预拦截** + 无障碍兜底 | 需单独安装应用锁 | 无 | 仅事后窗口事件遮挡 |
| 白名单与 IPC 安全 | **43 项精确白名单** + 动态桌面/输入法发现、最小权限 UID 矩阵、128-bit 启动令牌 | 视模块而定 | 不适用 | 常见子串匹配或弱鉴权 |
| 爆破防护与金库 | **PBKDF2 (120k) + 持久化指数退避锁定 + NFC 双因子 + AES-256-GCM 笔记** | 需另装工具 | 无 | 较少硬件 KeyStore 加密 |
| 电池充电保护 | **9 个控制节点**带回读验证与断电重启状态持久化（默认关闭） | 需另装模块 | **100+ 机型充电开关库** | 无 |
| ZRAM 与内核基线 | **内置**（按内存自动缩放、`rp_filter=2`、`tcp_ecn=2`、保留 `iostats`） | 手写脚本 | 无 | 无 |
| 纯离线无联网权限 | **0 项 `INTERNET` 权限**（CI 双重解析 XML 与 `aapt2`） | 视模块而定 | 纯本地 | 常见联网权限 |
| AI 工具链（Skill + MCP） | **原生支持**（零依赖 stdio MCP + `--json`） | 无 | 无 | 无 |

**坦诚选型与安全边界说明（详见 [`SECURITY.md`](./SECURITY.md)）：**
- **如果你使用的是 Google Pixel 且需要整机硬件级安全边界**：Magisk/KernelSU 模块与完整强化系统不在同一安全层级，建议直接刷入 **GrapheneOS**（具备 `avb_custom_key` 硬件启动校验与全系统强化内存分配器）。
- **如果你只需要覆盖冷门机型的精细充放电曲线**：专攻电池的 **ACC (VR-25)** 开关库更全面。
- **威胁模型透明声明**：LiubendouOS 应用门禁定位于防日常翻看与本地加固，并非不可绕过的内核级强制隔离（面对已获物理 Bootloader / Root 权限的攻击者无法替代整机加密边界）。为防止早期开机阶段锁死系统，LSPosed Hook 在 `VaultStateProvider` 就绪前有意采用 fail-open 并记录限频日志，且解锁后保留 15 秒放行窗口；被动式 NFC 标签 UID 可被硬件克隆，因此 NFC 仅作为 **配合口令的二步验证（2FA）**，不再支持单因子直接解锁。

---

## 30 秒本地验证与构建示例

```bash
# 1. 编译签名 APK 并打包通用 Magisk/KernelSU/APatch 刷机包（JSON 输出）
python3 tools/package_module.py --yes --json

# 2. 运行全量自动化单元测试（Java 策略/加密测试 + Shell 状态机/沙箱测试 + Python/MCP/静态安全测试）
python3 tests/run_all_tests.py

# 3. 运行可复现体积、Manifest/aapt2 权限解析、sh -n 与 Opus 解码验证
python3 benchmarks/run_benchmarks.py --json

# 4. 探测已连接安卓手机 / 激活 Device Owner 防格机策略
python3 tools/deploy_assistant.py --probe --json
python3 tools/deploy_assistant.py --provision-device-owner --yes --json
```

### 接入零依赖 MCP Server（Claude Code / Cursor / Antigravity）

```json
{
  "mcpServers": {
    "liubendou-os": {
      "command": "python3",
      "args": ["/path/to/LiubendouOS/tools/mcp_server.py"]
    }
  }
}
```

---

## v2.3.0 核心安全与可靠性架构

1. **对抗性加固应用门禁（`GatePolicy` + `VaultStateProvider` + `AppGateActivity`）**：
   - **严禁子串白名单**：仅精确匹配 43 项内置系统/OEM 包名 + 动态探测的 `CATEGORY_HOME` 桌面、已启用 Android 输入法与默认拨号器；包名包含 `launcher`/`keyboard` 的恶意应用无法绕过。
   - **最小权限 IPC**：`set_gate_config`、`approve_pkg`、`clear_audit`、`pop_alert`、`consume_launch_token` 严格限定为 `Process.myUid()`；`adb shell`（`SHELL_UID 2000`）调用任何门禁控制接口均抛出 `SecurityException`。
   - **防钓鱼与防 Intent 重定向**：`AppGateActivity` 启用 `FLAG_SECURE`，启动时必须消费 `VaultStateProvider` 签发的一次性 128-bit `launch_token`，否则不渲染界面直接退出；已移除不可信 `original_intent` 透传，解锁后仅通过 `getLaunchIntentForPackage` 恢复目标应用入口。`SecurityAlertActivity` 已设为 `exported="false"`。
   - **抗爆破与双因子**：门禁口令最低 **8 位**、管理主密码最低 **10 位**（PBKDF2-HMAC-SHA256 12 万次迭代），失败第 5 次起持久化指数退避锁定（`30s -> 60s -> 120s -> 300s -> 600s`），审计日志持久化写入 DCE 文件 `vault_audit.log`，NFC 标签强制以 **口令 + NFC 双因子（2FA）** 工作。
2. **真机 KernelSU / LSPosed 2.x 兼容**：
   - APK 装入 `/data/app/` 免疫 KernelSU/APatch `umount`；配置与审计采用 `getFilesDir()` 原子文件存储免疫 LSPosed 2.2.x `SharedPreferences` 重定向；自动开启 `show_ime_with_hard_keyboard=1` 兼容含虚拟触控键盘内核的机型。
3. **可靠守护脚本与兼容内核参数（`service.sh` + `lbd-kernel-tune`）**：
   - 精确作用域锁屏识别（不再全局误匹配状态栏/导航栏的 `showing=true`）；锁屏断 USB 恢复兜底严格改为 `none`（绝不默认偷偷开启 `adb`）。
   - 电池守护状态持久化到 `charge_paused` 文件并对 sysfs 写后回读校验，恢复充电失败时自动持续重试，不会丢状态。
   - 网络参数采用对双网/VPN 更安全的 `rp_filter=2` 与 `tcp_ecn=2`，不再关闭块设备 `iostats`，关键安全 sysctl 均做写后回读验证。
4. **可选内核守护模块（`kernel_patch/liubendou_guard_kernel.c`）**：
   - `/dev/lbd_guard` 收紧为 `0200` + `CAP_SYS_ADMIN`，超长输入（>64 字节）直接返回 `-EINVAL` 拒绝截断，内置单调时钟指数退避锁定并检查 `proc_create` 返回值。
   - **重要说明**：`liubendou_should_block_flash_reboot()` 是供自定义内核编译者接入 `kernel/reboot.c` 的导出符号（见 [`kernel_patch/reboot_hook.patch`](./kernel_patch/reboot_hook.patch)），仅刷入 Magisk/KSU 模块包**不会**自动拦截软件 `reboot bootloader/recovery`。

---

## 常见问题（FAQ）

### 1. 只刷 `LiubendouOS_Universal_Module.zip` 能阻止 `reboot bootloader` 或进 Recovery 吗？
不能。内核层软件刷机重启拦截需要自行编译内核并按 [`kernel_patch/KERNEL_INTEGRATION.md`](./kernel_patch/KERNEL_INTEGRATION.md) 将 `liubendou_should_block_flash_reboot()` 接入 `kernel/reboot.c`。用户态防格机由 Device Owner 策略（`DISALLOW_FACTORY_RESET`、`DISALLOW_SAFE_BOOT`、`DISALLOW_UNINSTALL_APPS`）提供，详见 [`docs/anti_wipe_and_avb.md`](./docs/anti_wipe_and_avb.md)。

### 2. 开启 USB 调试后，`adb shell` 能不能用 `content call` 关掉应用门禁？
不能。v2.3.0 起 `VaultStateProvider` 实施按方法最小权限 UID 鉴权，`SHELL_UID (2000)` 调用 `set_gate_config`、`approve_pkg`、`clear_audit` 等控制方法会被直接拒绝（`SecurityException`）。

### 3. 刷入后会不会影响三星手机、VPN/双网连接或系统负载统计？
不会。`customize.sh` 检测到三星 `.qmg` 会自动跳过覆盖开机动画；`lbd-kernel-tune` 使用宽松反向路径过滤 `rp_filter=2` 与被动 `tcp_ecn=2`（不破坏移动网络与 VPN），并保留全部块设备 `iostats` 与 GPU 硬件温控。

---

## 开源协议

- Android 应用、脚本、测试与工具链：**Apache-2.0**（见 [LICENSE](./LICENSE)）
- 可选 Linux 4.4–6.12+ 内核模块（`kernel_patch/liubendou_guard_kernel.c`）：**GPL-2.0-only**
