<div align="center">
  <h1>LiubendouOS (六本豆)</h1>
  <p><strong>全机型 Android 8–16 安全加固、自适应多核内核调优与零延迟 LSPosed/Vector 应用门禁 — 单个 4.8 MB Magisk / KernelSU / APatch 模块搞定</strong></p>

  <p>
    <a href="LICENSE"><img src="https://img.shields.io/badge/License-Apache--2.0%20%2F%20GPL--2.0-111111" alt="License"></a>
    <a href=".github/workflows/build.yml"><img src="https://img.shields.io/badge/Android-8.0%20--%2016%20(API%2026--36)-111111" alt="Android 8-16"></a>
    <a href="skills/liubendou-os/SKILL.md"><img src="https://img.shields.io/badge/Agent%20Skill%20%2B%20MCP-Ready-111111" alt="Agent Skill & MCP"></a>
    <a href="README.md">English</a>
  </p>

  <img src="docs/previews/boot_animation_preview.gif" alt="LiubendouOS 瑞士极简动态开机动画" width="220" />
</div>

**LiubendouOS** 是一个用 Java、POSIX Shell、C 和 Python 开发的开源 Android 全机型系统加固、多核调优与应用口令门禁套件，用于解决非 Pixel 安卓机难以获得统一轻量加固方案、以及传统多模块拼凑易冲突卡顿的问题。实测整包仅 **4.80 MB**（编译后 `classes.dex` 仅 **65.2 KB**、申请 **0** 项网络权限），内置 **9** 类主流厂商电池充电节点自动探测与 **0 ms** 框架层预拦截（SELinux Enforcing 兼容 `ContentProvider` IPC），并原生支持 **Claude Code**、**Cursor**、**Codex**、**Antigravity**、**OpenClaw** 与 **MCP** 自动化构建部署。

---

## 15 秒前后对比（不用 vs 用了）

| 不用 LiubendouOS（Before） | 装上 LiubendouOS 后（After） |
| :--- | :--- |
| 东拼西凑装 4+ 个模块（ACC + ZRAM 脚本 + sysctl + 悬浮窗应用锁），换台手机就得手改核心号与频率表 | **1 个 4.80 MB 通用包通刷** — 动态遍历 `cpufreq/policy*`、UtilClamp/SchedTune 与 **9 类 OEM 充电节点** |
| 传统无障碍应用锁先闪现 ~140 ms 画面，且 Android 12–16 上用 `Settings.Global` 通信频繁报权限异常 | **LSPosed / Vector `ActivityStarter` 0 ms 预拦截** + UID 鉴权 `ContentProvider` 通信（100% SELinux 合规） |
| 开机后再执行 `swapoff` 重建 ZRAM，已有脏页时极易卡顿 | `post-fs-data.sh` 在 Zygote 启动前毫秒级初始化 `zstd`/`lz4` ZRAM，零卡顿 |
| 手动敲 ADB 查机型、调分辨率、打包推送 | 支持 **Agent Skill (`npx skills add`)**、`--json --yes` 命令行与零依赖 **MCP Server**，让 AI 一键完成构建部署 |

---

## 最懒安装法：直接让你的 AI 帮你装

复制下面这句话发给你的 **Claude Code / Cursor / Codex / Antigravity**：

> 帮我安装并配置 `https://github.com/liubendou/LiubendouOS`，先运行 `benchmarks/run_benchmarks.py --json` 校验环境，再按我连接的手机编译打包通用 Magisk/KernelSU/APatch 模块。

或者手动一行命令接入：

```bash
# 方式 A：作为 Agent Skill 安装（进 skills.sh 生态）
npx skills add liubendou/LiubendouOS

# 方式 B：安装 Python CLI 与零依赖 MCP Server
pip install git+https://github.com/liubendou/LiubendouOS.git
liubendou-os --help
```

> **手机端直接体验**：从 Release 下载 `LiubendouOS_Universal_Module.zip` 在 **Magisk / KernelSU / KernelSU-Next / APatch** 中刷入并重启；未 Root 手机也可直接安装 `LiubendouVault.apk` 使用硬件加密笔记金库、无障碍门禁与 NFC 实体钥匙。

---

## 为什么选 LiubendouOS？（与主流方案实测对比）

> 所有体积、Opus 解码与脚本安全指标均可通过 [`benchmarks/run_benchmarks.py`](./benchmarks/run_benchmarks.py) 本地一键复现（`python3 benchmarks/run_benchmarks.py --json`）。

| 维度 | **LiubendouOS v2.2.0** | **GrapheneOS** | **ACC (VR-25)** | **传统拼凑方案 / 悬浮窗应用锁** |
| :--- | :---: | :---: | :---: | :---: |
| 支持机型范围 | **全机型 Android 8–16（高通 / 联发科 / Tensor / Exynos）** | 仅限 Google Pixel | 任意 Root 安卓机 | 任意安卓机 |
| 交付体积与字节码 | **4.80 MB 单包**（`65.2 KB` DEX，`1.06 MB` APK） | 完整系统镜像（~1.5 GB） | ~2 MB 命令行模块 | 15–60 MB（常含第三方 SDK） |
| 应用启动拦截机制 | **LSPosed/Vector 0 ms 预拦截** + 无障碍兜底 | 多用户隔离空间 | 无 | 仅悬浮窗遮挡（~140 ms 闪屏） |
| 硬件级本地加密金库 | **AndroidKeyStore AES-256-GCM** + PBKDF2-HMAC-SHA256 | 系统级 FBE | 无 | 多数为软加密或云同步 |
| 电池防鼓包充电保护 | 自动探测 **9 类主流厂商节点**（默认关闭按需开启） | Pixel 原生充电优化 | **100+ 机型充电开关库** | 需另装模块 |
| 开机前自适应 ZRAM 与加固 | **内置**（2 GB–24 GB+ 内存自动缩放） | 内置于系统内核 | 无 | 需另装多套脚本 |
| AI 助手自动化（Skill + MCP + `--json`） | **原生支持**（Claude Code / Cursor / Codex / Antigravity） | 无 | 无 | 无 |
| 纯离线零联网权限 | **0 项网络权限** | 完整系统 | 纯本地脚本 | 常见联网与统计权限 |

**坦诚选型建议**：
- 如果你主力机是 **Google Pixel** 且追求硬件级 `avb_custom_key` 回锁与全系统强化内存分配器，直接刷 **GrapheneOS** 是最稳妥的选择；
- 如果你只关心极精细的电压/电流/温控充电曲线，专攻充电的 **ACC (VR-25)** 开关库更全；
- 如果你使用的是 **非 Pixel 机型**（小米、一加、OPPO、三星、Nothing、索尼、摩托罗拉、联发科等），希望用一个纯离线开源包一次性获得 **LSPosed/Vector 零延迟应用门禁 + TEE 硬件加密笔记金库 + 开机前无卡顿 ZRAM/内核安全基线 + 电池保护 + AI Agent 自动化工具链**，选 **LiubendouOS**。

---

## 30 秒最小可运行示例

```bash
# 1. 一键编译签名 APK 并打包通用 Magisk/KernelSU/APatch 刷机包（支持非交互 JSON 输出）
python3 tools/package_module.py --yes --json

# 2. 运行可复现体积、POSIX 脚本与 RFC 7845 Opus 音频基准校验
python3 benchmarks/run_benchmarks.py --json

# 3. 探测已连接安卓手机 / 一键激活 Device Owner 防格机策略（刚格机零账号时可用）
python3 tools/deploy_assistant.py --probe --json
python3 tools/deploy_assistant.py --provision-device-owner --yes --json
```

> **v2.2.0 真机实测加固更新**：已在 Android 15 + KernelSU + LSPosed 2.2.x 实机验证——APK 自动装入 `/data/app/` 免疫 KernelSU `umount`、原子 JSON 存储免疫 LSPosed `SharedPreferences` 重定向、门禁页自动拉起软键盘、Toybox `swapon` 参数修正，详见 [防格机三道防线与 AVB 回锁指南](./docs/anti_wipe_and_avb.md)。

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

## 常见问题（FAQ）

### 1. LiubendouOS 和 GrapheneOS、传统应用锁最大的区别是什么？
GrapheneOS 仅支持 Google Pixel 整机刷入，而 LiubendouOS 以 4.80 MB 单模块兼容任意 Android 8–16 机型；相比先弹出应用画面再遮挡的传统悬浮窗应用锁，LiubendouOS 在 `system_server` 的 `ActivityStarter` 阶段通过 LSPosed/Vector 零延迟重定向，并采用 UID 鉴权的 `ContentProvider` 通信，完全规避 Android 12–16 权限报错。

### 2. 支持 Claude Code / Cursor / Codex / Antigravity / MCP 吗？
原生支持。可通过 `npx skills add liubendou/LiubendouOS` 安装对外 Agent Skill，也可直接配置根目录的 `tools/mcp_server.py`（纯 Python 标准库零依赖），所有核心命令行工具均支持 `--json` 和 `--yes`。

### 3. 刷入后会不会影响三星手机、各品牌相机或 Vulkan 渲染？
不会。`customize.sh` 遇到三星 `.qmg` 开机动画会自动跳过覆盖；`system.prop` 不修改 `ro.product.*` 也不强制 `skiagl`；`lbd-kernel-tune` 保留所有硬件温控机制。

---

## 开源协议

- Android 应用、脚本与工具链：**Apache-2.0**（见 [LICENSE](./LICENSE)）
- 可选 Linux 4.4–6.12+ 内核模块（`kernel_patch/liubendou_guard_kernel.c`）：**GPL-2.0-only**
