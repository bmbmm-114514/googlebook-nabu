# Googlebook OS 1.6 × Linux 6.18.39（小米平板 5 / nabu）刷机与使用指南

> 适用设备：Xiaomi Pad 5（`nabu`，Snapdragon 860 / SM8150，CSOT NT36523 双 DSI C-PHY 120Hz 屏）  
> 系统基线：Googlebook OS `1.6`（Android 17 Desktop，`17068098_CL3B.260622.301.R2`）  
> 内核版本：**`6.18.39-4k-android17-20261227-bm #9`**（基于 Google `android17-6.18-2026-12` GKI）  
> 开源仓库：
> - **Linux 6.18.39 内核源码**：https://github.com/bmbmm-114514/android_kernel_xiaomi_nabu_6.18 （分支：`nabu-6.18.39`）
> - **系统移植、汉化、魔改终端与文档**：https://github.com/bmbmm-114514/googlebook-nabu （分支：`nabu-6.18`）

---

## 1. 本版核心特性与修复一览

### 内核与硬件层（Linux 6.18.39）
- **彻底解决运行期 900E（`NOC_ERROR`）**：通过二分法排除 UFS 并锁死 SM8150 GPU / GMU / Adreno SMMU 运行时休眠为根因，已在内核驱动层永久 `pm_runtime_forbid()`，日常使用与待机 **0 次 900E**。
- **120Hz 显示与音频/相机全通**：修复 6.18 C-PHY `DSICLK_SEL(3)` 黑屏、MDSS SMMU 刷屏风暴、`qcom_q6v5_pas` 声卡/Wi-Fi 命名冲突、6.18 `qcom-camss` 前后置摄像头及 `usb_f_uvcb`（`UVCG` 线程标记 `KTW_FREEZABLE`）。
- **20W 固定 9V PD 稳充 + PPS 快充门控**：`qcom_smb5` 自动读取 TCPM 协商的 `CURRENT_MAX` 并将输入限流封顶在 `CURRENT_MAX - 200mA`（20W 头锁定 `9V / 2.00A` 18W 稳充、0 断充）；`LN8000` 电荷泵严格限制仅在 `PD_PPS` 协议下开启。
- **Linux 容器与游戏特性全开**：内置 `CONFIG_NTSYNC=y`（`/dev/ntsync`）、`USER_NS` / `PID_NS` / `SYSVIPC`、WireGuard / TUN / TPROXY，Droidspaces `check` **36/36 全绿**。

### 系统、桌面与 Linux 生态
- **纯净内核 + BakaSU LKM Root**：基础内核保持 `CONFIG_KSU=n`，搭配本机精确编译的无签名 `kernelsu-6.18.39.ko` LKM。
- **Xposed 框架（Vector v2.2 HSUM 适配版）**：针对 Googlebook OS 的 HSUM（无头系统用户模式，桌面应用运行在 **User 10**）适配开源 **JingMatrix/Vector v2.2 (3080, API 102)**，桌面管理器原生显示 **已激活**。
- **全面简体中文汉化 & 魔改终端（`GbosPenStatus.apk` v2.6.17）**：
  - 开机向导、平板设置、无线投屏（`GbosCast`）、快捷磁贴全汉化；
  - 内置 xterm.js 终端默认搭载 **MapleMono-NF-CN v7.9**（WOFF2 缓存加速，完美渲染 `fish` / Powerline / Nerd Font 图标与中文）；
  - 配套 `gbos-ds-pty` 自动读取容器 `/etc/passwd` 登录首个普通用户（无硬编码用户名），支持多标签同时连接不同容器与本机 Root Shell。
- **Anland 6 独立原生桌面窗口（120Hz 零拷贝）**：
  - `AnlandShell` 与 `AnlandWayland` 已内置固化进 `super.img`；
  - `waylandbridge` 升级至 `zwp_linux_dmabuf_v1` v4，支持 Freedreno `FD640` 硬件渲染 + `minigbm` 零拷贝 `SCANOUT`；
  - 容器与安卓双向文件互通（容器内 `~/Android` 直通安卓内部存储、安卓「文件」侧边栏支持 SAF「Linux 容器文件」）、全局浏览器桥接、剪贴板与 `127.0.0.1` 网络共享。
- **细节打磨**：
  - **高清无小字开机动画**：原生 2560×1600 60fps 锐化版，仅保留居中 `Googlebook` 大字；
  - **开机登录页横屏锁定**：`gbos-nabu.rc` 自动锁定 User 0 `user_rotation=1` 与关闭 User 0 自动亮度，消除登录页从 270° 转回 0° 及开机亮度掉半问题。

---

## 2. 刷机镜像清单与 SHA256 校验

镜像目录：`work/out-images-6.18.39/`

| 文件 | 刷入分区 | 大小 | SHA256 |
| --- | --- | --- | --- |
| `boot-6.18.39-lkm.img` | `boot_b` | `21 MiB` | `97e0978d60a144d57ae209e8e1a6a527949d732cc30d855322dd72ccc58b1b82` |
| `boot.img`（备用无 Root 纯净版） | `boot_b`（可选） | `21 MiB` | `8864481a2b81b2c4fc8ae0b060119bd85a955d3057a387bc120d0e7ba296b402` |
| `vendor_boot.img` | `vendor_boot_b` | `18 MiB` | `2eb69808cb0ea324f9425215fe49033b292b62a8d4c6375fd71ea3afb621afac` |
| `super.img` | `super` | `3.8 GiB` | `dff54131f1646110706ddbcfd7668f81fa8a66186054910bd1ed150833c3a943` |
| `kernelsu-6.18.39.ko`（独立 LKM 备份） | — | `536 KiB` | `6f50226bdc8a2e44b7b15946eecfc04c83f6d96d8e5167f9707b02dd527beddf` |

配套可选模块：`work/vector-hsum/Vector-v2.2-3080-HSUM-User10.zip`（SHA256：`a73da23325d37d00c497a1b1befeba493ebb8f003cc2d29e2d365587cfaff343`）

---

## 3. 刷机步骤（以 B 槽为例）

> ⚠️ 建议首次刷机前备份关键分区（`boot_a/b`、`vendor_boot_a/b`、`dtbo_a/b`、`persist`、`efs` 等）与 GPT 分区表。

### 场景 A：已在 Googlebook OS 1.6（B 槽）上的无损升级（保留全部数据）
1. 将平板关机，按住 **音量下 + 电源键** 进入 Fastboot 模式并连接电脑。
2. 确认设备与当前槽位（将 `<SERIAL>` 替换为你的设备序列号，例如 `fd85b529`）：
   ```bash
   fastboot devices
   fastboot -s <SERIAL> getvar current-slot   # 确认显示 b；若为 a 可先 --set-active=b
   ```
3. 依次无损刷入三个镜像（**不要**执行 `fastboot -w` 或格式化 `userdata`）：
   ```bash
   fastboot -s <SERIAL> flash boot_b boot-6.18.39-lkm.img
   fastboot -s <SERIAL> flash vendor_boot_b vendor_boot.img
   fastboot -s <SERIAL> flash super super.img
   fastboot -s <SERIAL> reboot
   ```
4. 开机后验证内核版本应为 `6.18.39-4k-android17-20261227-bm`，BakaSU 显示 `Work mode: LKM`。

### 场景 B：全新安装（清除旧数据）
在完成上述第 3 步刷入后、重启前执行一次清除数据：
```bash
fastboot -s <SERIAL> erase userdata
fastboot -s <SERIAL> erase metadata
fastboot -s <SERIAL> reboot
```

---

## 4. 常用配置与注意事项

1. **安装 Xposed 框架（Vector v2.2 HSUM 适配版）**：
   - 先在 BakaSU 刷入 **Zygisk Next**，再刷入 `Vector-v2.2-3080-HSUM-User10.zip`；
   - 配套管理器 `manager.apk` 需同时安装在 **User 0 和 User 10**（`pm install -r --user 0` 与 `--user 10`），重启后桌面打开 **Vector** 即可看到 **已激活**。
2. **容器与安卓文件双向互通**：
   - 将容器内普通用户加入安卓 `media_rw` 组（`groupadd -g 1023 android_media_rw && usermod -aG 1023 <user>`），并建软链接 `ln -s /mnt/android ~/Android`，即可免 Root 双向读写安卓内部存储。
3. **Tailscale 防 DNS 劫持**：
   - 若使用 `magisk-tailscaled`，建议执行 `tailscale set --accept-dns=false` 关闭 MagicDNS 接管，避免 UDP 53 端口被重定向到 `100.100.100.100` 导致 Wi-Fi 无法解析域名。
4. **关于 BakaSU 管理器后续更新**：
   - 切勿直接用 BakaSU 管理器在线下载的官方 GKI `kernelsu.ko` 覆盖本机 LKM（会因自定义内核版本与符号差异导致失效），详见 [LKM_ROOT_GUIDE.md](file:///home/bm/AI%20agent/Antigravity/rom/Android/GooglebookOS/docs/LKM_ROOT_GUIDE.md)。

---

## 5. 相关专题文档
- 实时状态与完整内核提交记录：[PROJECT_STATUS.md](file:///home/bm/AI%20agent/Antigravity/rom/Android/GooglebookOS/PROJECT_STATUS.md)
- BakaSU LKM 维护与防踩坑指南：[docs/LKM_ROOT_GUIDE.md](file:///home/bm/AI%20agent/Antigravity/rom/Android/GooglebookOS/docs/LKM_ROOT_GUIDE.md)
- Anland 6 独立窗口与双向文件互通方案：[docs/ANLAND6_INTEGRATION_PLAN.md](file:///home/bm/AI%20agent/Antigravity/rom/Android/GooglebookOS/docs/ANLAND6_INTEGRATION_PLAN.md)
- SM8150 900E（`NOC_ERROR`）根因排查与结案记录：[docs/NOC_ERROR_900E_INVESTIGATION.md](file:///home/bm/AI%20agent/Antigravity/rom/Android/GooglebookOS/docs/NOC_ERROR_900E_INVESTIGATION.md)
