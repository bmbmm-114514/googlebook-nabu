# Googlebook OS on Xiaomi Pad 5 (nabu) — Linux 6.18.39 移植项目现状记录

> 更新时间：2026-12-27 01:12 (+08:00)  
> 当前状态：**最终固化版 `6.18.39-4k-android17-20261227-bm` 全套刷机镜像（`boot.img` / `boot-6.18.39-lkm.img` / `vendor_boot.img` / `super.img`）已全部编译打包就绪！已包含：900E 运行期彻底根修、20W PD 18W 稳充 + LN8000 仅限 PPS 开启、`uvc_video` freezable + `hung_task_panic=0`、开机登录页 User 0 横屏锁定、高清无底部小字 2560×1600 开机动画、`gbos-torch.sh` 刷屏清理、最新版 `GbosPenStatus.apk` v2.6.17（MapleMono-NF-CN 字体 + 自动非 root 用户 `gbos-ds-pty`）与 Anland 6（`AnlandShell` + `AnlandWayland`）内置固化。源码已开源至 GitHub。**

---

## 1. 目标设备与系统概览

| 项目 | 详情 |
| --- | --- |
| **设备** | Xiaomi Pad 5 (`nabu`, SM8150 / Snapdragon 860)，扩容版 **12GB RAM + 512GB UFS** |
| **序列号 / 常用连接** | USB `fd85b529`；无线 ADB 优先 Tailscale `100.64.0.6:5555`（局域网 `192.168.3.66:5555`） |
| **屏幕面板** | `dsi_k82_42_02_0a_dual_cphy_vid_display`（CSOT/NT36523 双 DSI C-PHY，`2560×1600 @ 120Hz`） |
| **系统基线** | Googlebook OS `1.6`（官方 STABLE `17068098_CL3B.260622.301.R2`，Android 17 Desktop，HSUM 无头系统用户模式：前台 **User 10**，后台 **User 0**） |
| **当前最新构建内核** | **`6.18.39-4k-android17-20261227-bm`**（基于 Google `android17-6.18-2026-12` GKI，4KB 页，源码已开源：`https://github.com/bmbmm-114514/android_kernel_xiaomi_nabu_6.18`） |
| **开源仓库** | 内核：`https://github.com/bmbmm-114514/android_kernel_xiaomi_nabu_6.18`（分支 `nabu-6.18.39`）；移植与工具链 Fork：`https://github.com/bmbmm-114514/googlebook-nabu` |
| **槽位与分区** | **B 槽**（`boot_b` / `vendor_boot_b` / `super`）；512GB 单系统，单一 `sda31 (userdata)`（`464.35 GiB`，系统内可用 ~`440 GiB`） |
| **Root 与 Xposed** | 纯净内核（`CONFIG_KSU=n`）+ **BakaSU LKM**（`kernelsu-6.18.39.ko`，248/248 符号全匹配）+ **Zygisk Next 1.5.3** + **Vector v2.2 (3080, API 102)**（HSUM User 10 适配版，已激活）。*注：SuSFS 源码已在内核树中，但 LKM 模式下未启用 `CONFIG_KSU_SUSFS`，已确认暂保持 LKM 路线。* |
| **内核特性** | `CONFIG_WIREGUARD=y`、`CONFIG_TUN=y`、`CONFIG_NETFILTER_XT_TARGET_TPROXY=y`、`CONFIG_NTSYNC=y`（`/dev/ntsync` 权限 `0666`） |
| **关键备份** | 完整保存在 `backups/fd85b529_20261225/`（原机关键分区与 GPT 备份） |

---

## 2. 硬件与核心功能实测状态

| 模块 | 状态 | 备注 |
| --- | --- | --- |
| 显示（120Hz / 2560×1600） | ✅ 正常 | 已修 6.18 C-PHY `DSICLK_SEL(3)` 黑屏、MDSS SMMU 刷屏风暴与 User 0 自动亮度掉半问题（已固定 User 0 `screen_brightness_mode=0`, `screen_brightness=255`） |
| 触屏 & 小米灵感触控笔 | ✅ 正常 | `nt36523_ts.ko` + `spi-geni-qcom.ko` 位于 `vendor_dlkm` |
| 四扬声器音频 & 麦克风 | ✅ 正常 | 已修 6.18 `qcom_q6v5_pas` remoteproc 命名冲突，4× CS35L41 独立调音生效 |
| Wi-Fi & 蓝牙 & Tailscale | ✅ 正常 | 已永久关闭 Tailscale 接管系统 DNS（`tailscale set --accept-dns=false`，修复 `100.100.100.100:53 SERVFAIL` 导致 Wi-Fi 无法解析域名问题） |
| 充电（20W 固定 9V PD） | ✅ 稳充（18W） | `qcom_smb5.c` 新增 TCPM PD `CURRENT_MAX - 200mA` 动态输入限流（`fb43d71c3`），20W PD 头锁定 `9V / 2.00A`（18W 输入，亮屏净入电池 ~11–12.4W），实测连续充电 0 断充；`ln8000_charger` 暂由开机脚本卸载以避免固定 9V 触发 OCP |
| 900E（`NOC_ERROR`）稳定性 | ✅ 运行中已彻底解决 | 二分实测 100% 锁死 SM8150 GPU/GMU/Adreno SMMU 运行时休眠为根因；`#8` 内核永久 `pm_runtime_forbid()` 后日常运行/待机 **0 次 900E**（仅关机阶段偶发掉 900E，属关机下电顺序小尾巴，不影响日常使用） |
| 前/后摄像头（OV8856 / OV13B10） | ✅ 可出画面（30 FPS） | 已修 6.18 `qcom-camss` 3 处移植 bug 并重编 `usb_f_uvcb.ko` |
| BakaSU LKM & Vector v2.2 | ✅ 已激活 | 闭源 LSPosed v2.2.3 在 HSUM User 10 下受限于目录防篡改与 UID 校验；已切换至开源 **JingMatrix/Vector v2.2 (3080)** 并打 1 行 `ConfigCache.isManager` User 10 适配补丁，桌面显示 **✓ Vector 已激活（API 102）** |
| Droidspaces & Anland 6 | ✅ 实测通过 | `droidspaces` v7.6.0（36/36 全绿）；`waylandbridge` 已升级 `zwp_linux_dmabuf_v1` v4，原生 Freedreno `FD640` + `minigbm` 零拷贝 `SCANOUT` 120Hz；已部署 Antigravity 与 OpenAI Codex 桌面版（Steam 已按需彻底清理） |
| 容器 ↔ 安卓互通 | ✅ 实测通过 | **文件**：容器 `bm` 已加入 `android_media_rw`（GID `1023`），`~/Android`（`/mnt/android`）实测双向读写 `RW_OK`，安卓「文件」侧边栏支持 SAF「Linux 容器文件」；**浏览器**：全局 `xdg-open` 桥接安卓默认浏览器；**网络**：`net_mode=host` 共享 `127.0.0.1` 与代理；**剪贴板**：Wayland 桥接互通 |
| 全面汉化 & 魔改终端 | ✅ 实测通过 | `GbosPenStatus.apk` v2.6.17 内置 **MapleMono-NF-CN v7.9**（6.1MB WOFF2，缓存加速，完整支持 `fish`/Nerd Font/中文）；`gbos-ds-pty` 动态读取 `/etc/passwd` 自动登录容器首个普通用户（零硬编码） |
| 4KB 页面开机弹窗 | ✅ 已永久消除 | 已禁用 User 0/10 的 `Enable16KBootReceiver` 与 `PageAgnosticWarningActivity` |

---

## 3. Linux 6.18.39 内核关键提交记录

源码仓库：`kernel/common-6.18`（分支 `nabu-6.18.39`，最新提交 `fb43d71c3`）：

1. **`a0286f20e` — 显示黑屏、SMMU 刷屏风暴与音频/Wi-Fi 卡死修复**：
   - `dsi_phy_7nm.c` C-PHY 模式恢复 `DSICLK_SEL(3)`；`sm8150.dtsi` + DPU 补齐 `mdss` `resets` 与 `cpu-cfg` interconnect；`qcom_q6v5_pas.c` 恢复 `dev_name(&pdev->dev)`。
2. **`d6864afb8` & `4f403098f` — 6.18 相机驱动无画面 & 异常卡顿修复**：
   - 修复 `camss-vfe.c`、`camss-csiphy-3ph-1-0.c` 与 `camss.c`（`csiphy_res_sm8150` `.id` 及 PHY 供电）。
3. **`64a151903` — Adreno 640 GPU 恢复加固**：
   - 合入 `CVE-2026-100077` / `CVE-2026-93059`，新增 `msm.capture_gpu_state=0` 与 `a6xx_progress()` 电源域守卫。
4. **`ca4bd8ca7` — 移植 `qcom_bms` 充电框架**：
   - 移植 Kumar-Jy `qcom_bms` / `qcom_smb5` / `ln8000_charger` / `qcom_fg` / `ds28e16` 及 SM8150 UFS/GMU 修复。
5. **`6969f0649` — 900E 永久修复 + NTSYNC + 3A PMIC FCC（当前刷入 `#8` 基线）**：
   - `adreno_gpu.c`、`a6xx_gmu.c`、`arm-smmu.c`：对 SM8150 GPU (`2c00000.gpu`)、GMU (`2c6a000.gmu`)、Adreno SMMU (`2ca0000.iommu`) 永久 `pm_runtime_forbid()`；
   - 开启 `CONFIG_NTSYNC=y`；
   - `qcom_smb5.c` 电池快充电流 `FAST_CHARGE_CURRENT_CFG` 提升至 `3.0A`；`ln8000_charger.c` / `qcom_bms.c` 恢复 `iin-reg` 与 `>=8.5V` 门控。
6. **`fb43d71c3` — 修复 20W 固定 9V PD 过流断充循环**：
   - `drivers/power/supply/qcom_bms/qcom_smb5.c`：新增 `smb_tcpm_icl_cap_ua()`，读取 TCPM 协商的 `CURRENT_MAX` 并将 `USBIN_CURRENT_LIMIT_CFG` 封顶在 `CURRENT_MAX - 200mA`（拔线回落 `1.5A` 安全基线），彻底消除 20W PD 过流断充循环。
7. **`0a2e2471b` — `LN8000` 仅限 `PD_PPS` 门控 + `UVCG` 线程 `KTW_FREEZABLE`**：
   - `drivers/power/supply/qcom_bms/qcom_bms.c`：严格限制 `LN8000` 电荷泵仅在 `POWER_SUPPLY_USB_TYPE_PD_PPS` 且 `>= 8.5V` 时启用，固定 9V 头不再触发 LN8000；
   - `drivers/usb/gadget/function/uvc_video.c`（同步 `usb_f_uvcb`）：将 `UVCG` 工作线程标记为 `KTW_FREEZABLE`。

---

## 4. 最终固化刷机产物清单与 SHA256（`6.18.39-4k-android17-20261227-bm`）

| 文件 | 路径 | 大小 | SHA256 | 说明 |
| --- | --- | --- | --- | --- |
| 纯净内核镜像 | `work/out-images-6.18.39/boot.img` | `21 MiB` | `8864481a2b81b2c4fc8ae0b060119bd85a955d3057a387bc120d0e7ba296b402` | 纯净无内置 Root 内核（`CONFIG_KSU=n`） |
| LKM 启动镜像 | `work/out-images-6.18.39/boot-6.18.39-lkm.img` | `21 MiB` | `97e0978d60a144d57ae209e8e1a6a527949d732cc30d855322dd72ccc58b1b82` | **刷入 `boot_b`**：`20261227-bm` + `ksuinit` + 精确匹配无签名 `kernelsu-6.18.39.ko` |
| BakaSU LKM | `work/out-images-6.18.39/kernelsu-6.18.39.ko` | `536 KiB` | `6f50226bdc8a2e44b7b15946eecfc04c83f6d96d8e5167f9707b02dd527beddf` | `20261227-bm` 配套无签名 LKM |
| 厂商启动镜像 | `work/out-images-6.18.39/vendor_boot.img` | `18 MiB` | `2eb69808cb0ea324f9425215fe49033b292b62a8d4c6375fd71ea3afb621afac` | **刷入 `vendor_boot_b`**：397 个自签名模块（含 `qcom_smb5` PD 限流、`qcom_bms` PPS 门控、900E 修复、NTSYNC）+ `nabu` DTB |
| 全量固化系统镜像 | `work/out-images-6.18.39/super.img` | `3.8 GiB` | `dff54131f1646110706ddbcfd7668f81fa8a66186054910bd1ed150833c3a943` | **刷入 `super`**：含高清去小字 2560×1600 开机动画、`GbosPenStatus.apk` v2.6.17（MapleMono-NF-CN + 新版 `gbos-ds-pty`）、`GbosCast.apk`、`AnlandShell`、`AnlandWayland`、`gbos-nabu.rc`（User 0 横屏/亮度/`hung_task_panic=0`）、`gbos-torch.sh` 修复及最新相机/dlkm 模块 |
| Vector HSUM 模块 | `work/vector-hsum/Vector-v2.2-3080-HSUM-User10.zip` | `9.0 MiB` | `a73da23325d37d00c497a1b1befeba493ebb8f003cc2d29e2d365587cfaff343` | 开源 JingMatrix/Vector v2.2（User 10 HSUM 适配版） |

---

## 5. 待办与后续收尾清单

1. **两处内核源码根修（替代当前开机脚本兜底）**：
   - `drivers/usb/gadget/function/uvc_video.c`：根修 `[UVCG]` 内核线程闲置 D 状态触发 `hung_task_panic`（目前由开机脚本 `echo 0 > /proc/sys/kernel/hung_task_panic` 兜底）；
   - `drivers/power/supply/qcom_bms/qcom_bms.c`：将 `LN8000` 启用条件收紧为仅在 `POWER_SUPPLY_USB_TYPE_PD_PPS` 时开启（目前由 `/data/adb/service.d/91-gbos-chg-ntsync.sh` 中 `rmmod ln8000_charger` 规避）；
   - *（可选）* 排查关机阶段偶发 900E 的下电顺序问题（运行期已 0 复发）。
2. **最终镜像固化（发包/双清前执行）**：
   - 将 `fb43d71c3`（`qcom_smb5.ko`）及上述两处根修编入新版 `vendor_boot.img` / `boot-6.18.39-lkm.img`；
   - 将最新 `GbosPenStatus.apk`（v2.6.17，含 MapleMono-NF-CN）、`gbos-ds-pty`、`AnlandShell.apk`、`AnlandWayland.apk`、`waylandbridge`（dmabuf v4）与 `anlandx` 一并固化进最终 `super.img`。
3. **相关专题文档**：
   - LKM 维护与防踩坑指南：`docs/LKM_ROOT_GUIDE.md`
   - Anland 6 与双向文件互通方案：`docs/ANLAND6_INTEGRATION_PLAN.md`
   - 900E (`NOC_ERROR`) 排查与二分取证记录：`docs/NOC_ERROR_900E_INVESTIGATION.md`
