# googlebook-nabu (Linux 6.18.39)

小米平板 5（`nabu` / 骁龙 860）自用魔改版 **Googlebook OS**（Android 17 `17068098_CL3B.260622.301.R2`）。

基于 [`Giovix64/googlebook-nabu`](https://github.com/Giovix64/googlebook-nabu) 修改，把内核从上游的 GKI 6.12 升到了 **Linux 6.18.39**，顺手把平时自己用着不爽的 900E、快充断充、汉化、终端字体、容器互通等问题都修了。

配套内核源码在这里：[`bmbmm-114514/android_kernel_xiaomi_nabu_6.18`](https://github.com/bmbmm-114514/android_kernel_xiaomi_nabu_6.18)（分支 `nabu-6.18.39`）。

> 本仓库只放脚本、补丁、文档和自改工具，不含 Google 专有镜像。刷机前记得先备份原机分区。

## 改了什么

- **内核升到 Linux 6.18.39（GKI 4K）**
  - 内核版本 `6.18.39-4k-android17-20261227-bm`，全部 GKI 和 `nabu` 模块自签名。
  - 开启 `USER_NS` / `PID_NS` / `SYSVIPC`、`WireGuard`、`TUN`、`TPROXY`、`/dev/ntsync`。
  - 集成 **BakaSU LKM**（注意不要用管理器在线更新覆盖自定义 `kernelsu.ko`）。
  - 120Hz 屏幕（CSOT/NT36523）、触控笔、四扬声器/麦、Wi-Fi/蓝牙、前后摄像头（30fps）均已调通。
- **修掉了日常莫名其妙掉 900E（`NOC_ERROR`）**
  - 排查下来是 GPU / GMU / Adreno SMMU 运行时休眠导致的，已对这三个设备禁用 runtime suspend，同时给 `UVCG` 加上 `KTW_FREEZABLE`，保留 `pstore/ramoops`。日常用下来目前 0 次 900E，排查记录见 [`docs/NOC_ERROR_900E_INVESTIGATION.md`](docs/NOC_ERROR_900E_INVESTIGATION.md)。
- **修掉了 20W 固定 9V PD 头反复断充**
  - `qcom_smb5` 按 TCPM 协商的 `CURRENT_MAX - 200mA` 封顶限流，`LN8000` 仅在真正的 `PD_PPS` 挡位开启。实测 20W PD 头稳定 9V 2A（~18W）不掉电。
- **系统体验小修**
  - 系统设置、开机向导、投屏等做了简体汉化，去掉了 4KB 页开机弹窗。
  - 修复登录界面（User 0）自动转回 `0°` 和开机亮度掉一半的问题，顺手换了去小字的 `2560×1600` 高清开机动画。
  - Googlebook OS 的前台桌面跑在 HSUM User 10，闭源 LSPosed 不太好使，改成了开源的 [`JingMatrix/Vector`](https://github.com/JingMatrix/Vector) v2.2（已适配 User 10）。
- **Droidspaces 容器与内置终端**
  - 内置终端（`GbosPenStatus.apk` v2.6.17）塞进了 [MapleMono-NF-CN](https://github.com/subframe7536/maple-font) 字体（连其他机器的 `fish` 不会乱码），动态识别容器普通用户登录，不硬编码用户名。
  - 支持 Anland 6（120Hz 独立窗口）、容器 `~/Android` 双向免 root 读写、安卓文件管理器 SAF 侧边栏、浏览器 `xdg-open` 桥接和原生 Dropbear SSH。

## 刷机与文档

具体刷机步骤、镜像校验、Vector 和容器配置直接看 [`docs/RELEASE_AND_FLASH_GUIDE.md`](docs/RELEASE_AND_FLASH_GUIDE.md)。

Fastboot 刷入大概就这几条（以 B 槽为例，全新安装记得先 `erase userdata` 和 `erase metadata`）：

```bash
fastboot -s <SERIAL> flash boot_b boot-6.18.39-lkm.img
fastboot -s <SERIAL> flash vendor_boot_b vendor_boot.img
fastboot -s <SERIAL> flash super super.img
fastboot -s <SERIAL> reboot
```

其他文档：
- [`docs/PROJECT_STATUS_6.18.md`](docs/PROJECT_STATUS_6.18.md) — 6.18.39 完整改动流水账
- [`docs/NOC_ERROR_900E_INVESTIGATION.md`](docs/NOC_ERROR_900E_INVESTIGATION.md) — 900E 排查过程
- [`docs/LKM_ROOT_GUIDE.md`](docs/LKM_ROOT_GUIDE.md) — BakaSU LKM 说明
- [`docs/ANLAND6_INTEGRATION_PLAN.md`](docs/ANLAND6_INTEGRATION_PLAN.md) — Anland 6 与互通记录

## 致谢

感谢上游 [`Giovix64/googlebook-nabu`](https://github.com/Giovix64/googlebook-nabu)，以及 [BakaSU](https://github.com/Baka-SU/BakaSU)、[Droidspaces-OSS](https://github.com/ravindu644/Droidspaces-OSS)、[JingMatrix/Vector](https://github.com/JingMatrix/Vector)、[MapleMono-NF-CN](https://github.com/subframe7536/maple-font)、[sm8150-mainline](https://github.com/sm8150-mainline)、[postmarketOS](https://postmarketos.org)、[Mesa](https://mesa3d.org) 等项目。
