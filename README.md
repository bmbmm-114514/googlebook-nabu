# Googlebook OS on Xiaomi Pad 5 (nabu) — Linux 6.18.39

将 Google 的 **Googlebook OS**（Android 17 桌面系统，官方 STABLE 基线 `17068098_CL3B.260622.301.R2`）移植到 **小米平板 5**（`nabu`，Snapdragon 860 / SM8150），并从上游 GKI 6.12 全面升级至 **GKI Linux 6.18.39**（`6.18.39-4k-android17-20261227-bm`）。

本仓库基于上游 **[`Giovix64/googlebook-nabu`](https://github.com/Giovix64/googlebook-nabu)** 进行二次开发与适配（分支：`nabu-6.18`），配套开源内核源码仓库为 **[`bmbmm-114514/android_kernel_xiaomi_nabu_6.18`](https://github.com/bmbmm-114514/android_kernel_xiaomi_nabu_6.18)**（分支：`nabu-6.18.39`）。

> 本项目为社区实验性移植项目，与 Google、Dell 或小米无任何关联，刷机风险自负。
> Googlebook OS 为 Google 专有软件：本仓库仅存放移植脚本、补丁、汉化/魔改工具与文档，不包含预编译专有系统镜像。

---

## 核心亮点与实机已验证修复

以下内容均已在真机 **Xiaomi Pad 5 (`nabu`, SM8150, 12GB + 512GB 扩容版, CSOT/NT36523 双 DSI C-PHY 2560×1600 @ 120Hz)** 上实测点亮并通过验证。

### 1. Linux 6.18.39 GKI 内核
- **基线版本**：基于 Google `android17-6.18-2026-12` GKI（4KB 页面），定制内核版本号 `6.18.39-4k-android17-20261227-bm`。
- **容器与桌面生态**：开启 `USER_NS` / `PID_NS` / `SYSVIPC`（满足 Flathub / Linux 桌面与 Droidspaces 需求）、`CONFIG_WIREGUARD=y`、`CONFIG_TUN=y`、`CONFIG_NETFILTER_XT_TARGET_TPROXY=y` 以及 `CONFIG_NTSYNC=y`（`/dev/ntsync` 权限 `0666`）。
- **模块签名与 Root**：全量自签名 GKI + `nabu` 内核模块（`vendor_boot` 内 397 个自签名模块）；基础内核保持纯净 `CONFIG_KSU=n`，采用精确匹配的 **BakaSU LKM**（`kernelsu-6.18.39.ko`）实现 Root。
- **硬件外设全通**：120Hz 显示（修复 6.18 C-PHY `DSICLK_SEL(3)` 黑屏与 MDSS SMMU 刷屏风暴）、触屏与小米灵感触控笔、四扬声器与麦克风（修复 `qcom_q6v5_pas` remoteproc 命名冲突）、Wi-Fi / 蓝牙 / Tailscale、前后置摄像头（修复 6.18 `qcom-camss` 3 处移植问题，30 FPS 可出画面）。

### 2. 运行期 900E（`NOC_ERROR`）根因查明与修复
- 通过二分法排除 UFS 并定位到 SM8150 **GPU / GMU / Adreno SMMU 运行时休眠** 为运行期 `NOC_ERROR`（高通 900E Crashdump）根因。
- 在驱动层对 GPU（`2c00000.gpu`）、GMU（`2c6a000.gmu`）、Adreno SMMU（`2ca0000.iommu`）永久执行 `pm_runtime_forbid()`，并同步将 `UVCG` 工作线程标记为 `KTW_FREEZABLE`。
- 完整保留 `pstore/ramoops` 现场日志；日常运行与待机已实现 **0 次 900E**。详见 [`docs/NOC_ERROR_900E_INVESTIGATION.md`](docs/NOC_ERROR_900E_INVESTIGATION.md)。

### 3. 充电与电源修复
- **修复 20W 固定 9V PD 过流断充循环**：在 `qcom_smb5` 中新增 `smb_tcpm_icl_cap_ua()`，自动读取 TCPM 协商的 `CURRENT_MAX` 并将输入限流封顶在 `CURRENT_MAX - 200mA`（拔线回落 `1.5A` 安全基线）。
- **严格门控 `LN8000` 电荷泵**：在 `qcom_bms` 中限制 `LN8000` 仅在 `POWER_SUPPLY_USB_TYPE_PD_PPS` 且 `>= 8.5V` 时启用，固定 9V PD 头不再误触发 OCP。
- 实测 20W 固定 9V PD 充电头稳定在 **`9V / 2.00A`（~18W 输入）**，连续充电 0 断充。

### 4. 系统、UI 定制与 Xposed
- **中文界面与细节打磨**：开机向导、平板设置、无线投屏（`GbosCast`）与快捷磁贴简体中文化；消除 4KB 页面开机弹窗（`Enable16KBootReceiver` / `PageAgnosticWarningActivity`）。
- **User 0 登录页横屏锁定与亮度/手电筒守护**：`gbos-nabu.rc` 自动锁定 User 0 `user_rotation=1`（解决开机登录页 `270°` 异常旋转）并关闭 User 0 自动亮度（防止开机亮度掉半）；包含 `gbos-torch.sh` 修复。
- **高清去小字开机动画**：原生 `2560×1600` 60fps 锐化版 `bootanimation.zip`，去除冗余小字，画面简洁清晰。
- **Vector v2.2（HSUM 适配版）**：由于闭源 LSPosed 在 Googlebook OS 的 HSUM（无头系统用户模式，前台桌面为 **User 10**）下存在限制，已替换为开源 **[`JingMatrix/Vector`](https://github.com/JingMatrix/Vector) v2.2（3080, API 102）** 并完成 User 10 适配，桌面管理器原生显示 **✓ Vector 已激活**。

### 5. Droidspaces 容器、魔改终端与 Anland 6
- **Droidspaces 容器**：`droidspaces` `check` **36/36 全绿**，内置支持原生 Freedreno `FD640` + `minigbm` 零拷贝 120Hz 窗口的 **Anland 6**（`waylandbridge` 升级至 `zwp_linux_dmabuf_v1` v4）。
- **内置魔改终端（`GbosPenStatus.apk` v2.6.17）**：
  - 内置 **[MapleMono-NF-CN v7.9](https://github.com/subframe7536/maple-font)**（Nerd Font + 中文等宽字体，WOFF2 缓存加速，完整支持 `fish` / Powerline 图标）；
  - 配套动态非 root `gbos-ds-pty`，自动读取容器 `/etc/passwd` 登录首个普通用户（零硬编码用户名）。
- **容器 ↔ 安卓互通**：容器普通用户加入 `android_media_rw`（GID `1023`）即可通过 `~/Android`（`/mnt/android`）双向免 Root 读写安卓内部存储，安卓「文件」侧边栏支持 SAF「Linux 容器文件」；支持 `xdg-open` 桥接安卓浏览器、剪贴板互通与 `net_mode=host` 共享 `127.0.0.1`。
- **原生 Android ARM64 Dropbear SSH**：支持通过 `ssh` / `scp` 直接连接和管理设备。

---

## 仓库结构与专题文档

| 路径 | 说明 |
| --- | --- |
| [`docs/RELEASE_AND_FLASH_GUIDE.md`](docs/RELEASE_AND_FLASH_GUIDE.md) | 刷机步骤、镜像 SHA256 校验、Vector/容器/Tailscale 常用配置指南 |
| [`docs/NOC_ERROR_900E_INVESTIGATION.md`](docs/NOC_ERROR_900E_INVESTIGATION.md) | SM8150 900E（`NOC_ERROR`）根因排查、二分取证与修复结案记录 |
| [`docs/PROJECT_STATUS_6.18.md`](docs/PROJECT_STATUS_6.18.md) | Linux 6.18.39 移植项目实时进度、内核提交记录与成品镜像清单 |
| [`docs/LKM_ROOT_GUIDE.md`](docs/LKM_ROOT_GUIDE.md) | BakaSU LKM Root 维护与防踩坑指南 |
| [`docs/ANLAND6_INTEGRATION_PLAN.md`](docs/ANLAND6_INTEGRATION_PLAN.md) | Anland 6 独立桌面窗口与双向文件互通方案 |
| [`bmbmm-114514/android_kernel_xiaomi_nabu_6.18`](https://github.com/bmbmm-114514/android_kernel_xiaomi_nabu_6.18) | 配套开源 Linux 6.18.39 内核源码（分支 `nabu-6.18.39`） |
| `scripts/` / `patches/` / `apps/` | 镜像构建脚本、上游与自研补丁、设备助手（`penstatus`）等源码 |

---

## 快速刷机概要与安全提示

> ⚠️ **安全提示**：首次刷机前，请务必先备份关键分区（`boot_a/b`、`vendor_boot_a/b`、`dtbo_a/b`、`persist`、`efs` 等）与 GPT 分区表，并核对镜像 SHA256。所有 `fastboot` 命令建议显式携带 `-s <SERIAL>`。切勿用管理器在线下载的官方 GKI `kernelsu.ko` 覆盖本机定制 LKM。

在平板进入 Fastboot 模式并确认当前槽位（以下以 **B 槽**为例）后：

```bash
fastboot -s <SERIAL> flash boot_b boot-6.18.39-lkm.img
fastboot -s <SERIAL> flash vendor_boot_b vendor_boot.img
fastboot -s <SERIAL> flash super super.img

# 无损升级直接重启（保留数据）；全新安装请先执行 erase userdata / erase metadata
fastboot -s <SERIAL> reboot
```

完整的 SHA256 清单、无损升级/全新安装步骤及安装后配置（Vector v2.2、容器互通、Tailscale 防 DNS 劫持等），请阅读 **[`docs/RELEASE_AND_FLASH_GUIDE.md`](docs/RELEASE_AND_FLASH_GUIDE.md)**。

---

## 致谢（Credits）

本项目的完成离不开以下上游与开源社区的工作：

- **[`Giovix64/googlebook-nabu`](https://github.com/Giovix64/googlebook-nabu)** — 上游 Googlebook OS `nabu` 移植项目（GKI 6.12 基线、驱动适配、构建脚本与设备助手框架）。
- **Google Android GKI** — `android17-6.18` 通用内核源码基线。
- **[BakaSU](https://github.com/Baka-SU/BakaSU)** — 内核态 LKM Root 方案。
- **[Droidspaces-OSS](https://github.com/ravindu644/Droidspaces-OSS)** — 安卓上的轻量级 Linux 容器运行时。
- **[JingMatrix/Vector](https://github.com/JingMatrix/Vector)** — 开源 Xposed 框架实现（HSUM User 10 适配基础）。
- **[MapleMono-NF-CN](https://github.com/subframe7536/maple-font)** — 内置终端所采用的等宽 Nerd Font + 中文字体。
- 同时感谢上游致谢中的社区贡献者：[sm8150-mainline](https://github.com/sm8150-mainline)、[postmarketOS](https://postmarketos.org)、[atria0/linux-xiaomi-nabu](https://github.com/atria0/linux-xiaomi-nabu)、[CFM880](https://github.com/CFM880)、[dev-harsh1998](https://github.com/dev-harsh1998)、[linux-msm](https://github.com/linux-msm)、[libcamera](https://libcamera.org) 与 [Mesa](https://mesa3d.org)（Turnip）。
