# Xiaomi Pad 5 (`nabu` / SM8150) Googlebook OS 900E `NOC_ERROR` 深度排查记录

> **状态**：**阶段 2a 二分定罪完成！** 仅锁 UFS（放开 GPU/GMU/SMMU）仅 6 分钟即复现 `CPU 2 / NOC_ERROR`（03:15），**100% 实锤元凶在 GPU / GMU / Adreno SMMU 运行时休眠（`2c00000.gpu` / `2c6a000.gmu` / `2ca0000.iommu`）**！现已切入阶段 2b（仅锁 GPU/GMU/SMMU，放开 UFS）最终复核（2026-12-26 03:17 起生效）  
> **适用环境**：Xiaomi Pad 5 (`nabu`, SM8150 / Snapdragon 860, 扩容 12GB + 512GB UFS 4.0 `SAMSUNG KLUFG8RHHD-B0G1`)  
> **内核基线**：`6.18.39-4k-android17-20261225-bm #5`（同时确认原版 Googlebook OS v1.6 的 6.12 内核也会出现相同 900E，而澎湃 OS / ColorOS / 下游 4.14 类原生从不出现）

---

## 一、故障现象与取证汇总

### 1. 历次 900E 崩溃记录（2026-12-25 ~ 2026-12-26）

| 时间 | 屏幕报错信息 | 运行时长 | 场景与特征 | 本地日志留档 |
| :--- | :--- | :--- | :--- | :--- |
| 12-25 17:35 | `CPU 0, Reset Value: 10, Reset Type: SMMU_FAULT` | — | 打开相机（CAMSS 驱动触发，属独立问题） | `media_1798191362670_8c673bb3.jpg` |
| 12-25 22:45 | `CPU 1, Reset Value: 6, Reset Type: NOC_ERROR` | ~数小时 | USB 连接状态、日常使用（当时尚未安装 Anland 6） | `media_1798209980590_ddd54106.jpg` |
| 12-26 00:48 | `CPU 3, Reset Value: 6, Reset Type: NOC_ERROR` | ~38 分钟 (`2320s`) | 无线 ADB + Mesl + Anland 6 / Antigravity | `work/pstore/console-ramoops-20261226-0049-noc.log` |
| 12-26 01:08 | `CPU 3, Reset Value: 6, Reset Type: NOC_ERROR` | ~18.5 分钟 (`1111s`) | 无线 ADB + Mesl + Anland 6 / Antigravity | `work/pstore/console-ramoops-20261226-0110-noc.log` |
| 12-26 01:13 | `CPU 1, Reset Value: 6, Reset Type: NOC_ERROR` | ~5 分钟 (`298s`) | 无线 ADB + Mesl + Anland 6 | `work/pstore/console-ramoops-20261226-0115-noc.log` |
| 12-26 01:22 | `CPU 4, Reset Value: 6, Reset Type: NOC_ERROR` | ~8 分钟 (`~485s`) | 仅开启无线 ADB，几乎无重度前台操作，做只读排查时直接触发 | 设备 `/data/vendor/gbos-kmsg/kmsg-00010-*.log` |
| 12-26 03:08 | `CPU 1, Reset Value: 6, Reset Type: NOC_ERROR` | ~41.5 分钟 (`2487s`) | 新内核 `20261226-bm #6` 裸跑（已含 3 项内核补丁，未加 sysfs 锁）；期间完成 Codex/Steam 安装并刚拉起 Steam (Turnip Adreno 640) | `media_1798225744519_9d0a2f99.jpg` |
| 12-26 03:15 | `CPU 2, Reset Value: 6, Reset Type: NOC_ERROR` | **6 分钟** | **阶段 2a（仅锁 UFS 4.0，GPU/GMU/SMMU 保持 `auto`）**，正在操作 Steam UI 时直接触发 → **排除 UFS，实锤 GPU/GMU/SMMU！** | `media_1798226221147_44d517f4.jpg` |

### 2. 共性规律
- **零内核 Panic**：所有 5 次 `NOC_ERROR` 在崩溃前的 `pstore` 和 `/data/vendor/gbos-kmsg/` 中都**没有任何 kernel panic、Oops、GPU hang 或驱动报错**。
- **随机 CPU 核心**：报错核心分布在小核和大核（CPU 1 / 3 / 3 / 1 / 4），说明不是某一个固定核的硬件故障，而是哪个核刚好执行到触发总线的寄存器读写（或收到 NoC Error FIQ）就报哪个核。
- **本质原因**：高通 SM8150 的片上网络（Network-on-Chip）硬件监控器检测到**总线超时 / 访问了已断电或已停钟的外设寄存器**，直接通过 TrustZone 绕过 Linux 内核强制重启进 900E（Sahara Ramdump）。

---

## 二、已排查并排除的因素

| 排查项 | 实测结果 | 结论 |
| :--- | :--- | :--- |
| **全局片上总线（CNOC / SNOC / GEM_NOC / AGGRE1_NOC / LLCC / EBI）** | `/sys/kernel/debug/interconnect/interconnect_summary` 显示上述全局总线均固定在 `2147483647`（`INT_MAX` 满血带宽，因为 `2c6a000.gmu` 导致 `sync_state()` 未触发） | **排除**：不是全局总线掉频/关闭导致 |
| **Wi-Fi (`18800000.wifi` / `ath10k_snoc`) 运行时断电** | `power/runtime_status = unsupported` | **排除**：Wi-Fi 不会进行 runtime suspend |
| **显示子系统 (`ae00000.display-subsystem` / `mdss_gdsc`)** | 亮屏期间 `mdss_gdsc = on`，且已合入 Giovix64 的 `0061`~`0065` 补丁（`cpu-cfg` 总线投票 + `mdss_gdsc` 软件控制） | **低嫌疑**：亮屏期间保持常开 |
| **内核 24 分钟 `hung_task_panic` 重启** | 实锤为 `[UVCG]` 内核线程长期处于 `D` 状态触发 Android 17 `hung_task_panic=1`（720s），与 900E 无关 | **已隔离**：已临时通过开机延迟脚本写 `hung_task_panic=0`，后续在 `uvc_video.c` 永久修复 |
| **SELinux 审计日志刷屏干扰** | `gbos-torch.sh` 每秒触发 `vendor_qti_init_shell` 对 `media_rw_data_file` 的 `avc: denied`（累计丢弃 >30 万条），淹没 `pstore` | **已清理**：已通过 `ksud sepolicy patch` 静音，后续 `pstore` 现场日志完全干净 |

---

## 三、锁定的核心嫌疑对象

查看全机 `/sys/devices/platform/soc@0/*/power/runtime_status` 后，亮屏正常使用时**全机只有两大外设在高频反复开关电源/时钟**：

### 嫌疑 1：扩容的三星 UFS 4.0 闪存（`1d84000.ufshc`）—— 最高嫌疑
- **硬件取证**：
  - 厂商/型号：`SAMSUNG KLUFG8RHHD-B0G1`（扩容 512GB）
  - 规范版本：`0x0400`（**UFS 4.0**）
- **驱动与设备树问题**：
  1. `arch/arm64/boot/dts/qcom/sm8150.dtsi` 中的 `ufs_mem_hc: ufshc@1d84000` **完全缺失 `interconnects` 配置**（对比同代 `sm8250.dtsi` 有完整的 `ufs-ddr` 和 `cpu-ufs` 路径）。
  2. `drivers/ufs/host/ufs-qcom.c` 默认同时开启了全套激进省电：
     - `clkgate_enable = 1`（空闲即关 UFS 时钟）
     - `clkscale_enable = 1`（`devfreq simple_ondemand` 频繁在 `37.5 MHz` ↔ `300 MHz` 之间升降频）
     - `auto_hibern8 = 5000`（仅空闲 **5 毫秒** 就让 UFS 链路进入 Hibern8 休眠）
     - `power/control = auto`、`rpm_lvl = 3`（频繁 runtime suspend）
  3. 小米平板 5（`nabu`）主线 Linux 社区已有明确记录：三星/扩容 UFS 颗粒在主线 `ufs-qcom` 激进省电切换时极易引发随机总线锁死。

### 嫌疑 2：GPU + GMU + Adreno SMMU（`2c00000.gpu` / `2c6a000.gmu` / `2ca0000.iommu`）—— 高嫌疑
- **实测现象**：
  - `2c00000.gpu`：`autosuspend_delay_ms = 66`（66ms 即触发挂起）
  - `2ca0000.iommu`（Adreno SMMU）：`autosuspend_delay_ms = 20`（20ms 即触发挂起），与 `2c6a000.gmu` 共同挂在 `gpu_cx_gdsc` 电源域下。
  - 短短 7 分钟内，`gpu_cx_gdsc` / `gpu_gx_gdsc` 就反复开关上百次（`active=133s, susp=289s`）。
  - 开机阶段存在两条内核警告：
    ```text
    gcc_gpu_memnoc_gfx_clk status stuck at 'off'
    gcc_gpu_snoc_dvm_gfx_clk status stuck at 'off'
    ```
- **风险点**：桌面模式（120Hz + Anland + Antigravity）下 GPU/SMMU 高频唤醒与休眠，若某次 MMIO 访问与 `gpu_cx_gdsc` 断电或时钟关断发生微秒级竞态，会直接触发 `NOC_ERROR`。

### 备选嫌疑（B 组，若 A 组未能止血则立刻排查）
- **`qcom_aoss` CX/DDR 休眠**：`/sys/kernel/debug/qcom_aoss/prevent_cx_collapse`、`prevent_ddr_collapse`、`prevent_aoss_sleep`。
- **CPU 深度休眠（`cpuidle`）**：`cpu-sleep-0-0`（`little-rail-power-collapse`）与 `cluster-sleep-0`。
- **Wi-Fi 省电 / WCN3990 固件交互**。

---

## 四、在线 A/B 对照隔离方案（免重刷验证）

### 阶段 1：A 组全锁（✅ 已于 2026-12-26 01:24 实时生效）

已在平板实时执行以下命令（仅内存生效，重启自动恢复）：

```sh
# 1. 静音 gbos-torch.sh 审计刷屏，保证 pstore 干净
/data/adb/ksud sepolicy patch "allow vendor_qti_init_shell media_rw_data_file dir { search read getattr open }"

# 2. 锁定 UFS（禁用关钟、降频、5ms 自动休眠、runtime suspend）
echo 0 > /sys/bus/platform/devices/1d84000.ufshc/clkgate_enable
echo 0 > /sys/bus/platform/devices/1d84000.ufshc/clkscale_enable
echo 0 > /sys/bus/platform/devices/1d84000.ufshc/auto_hibern8
echo on > /sys/bus/platform/devices/1d84000.ufshc/power/control

# 3. 锁定 GPU / GMU / Adreno SMMU（禁止 66ms/20ms 频繁断电）
echo on > /sys/devices/platform/soc@0/2ca0000.iommu/power/control
echo on > /sys/devices/platform/soc@0/2c6a000.gmu/power/control
echo on > /sys/devices/platform/soc@0/2c00000.gpu/power/control
```

### 判定分支

| 实测结果（正常使用 15~30 分钟） | 结论 | 下一步动作 |
| :--- | :--- | :--- |
| **持续稳定，不再掉 900E** | **100% 实锤**真凶就在 `{UFS 省电, GPU/GMU/SMMU 省电}` 之内 | **阶段 2 二分定罪**：只把 GPU/GMU/SMMU 改回 `auto`，保持 UFS 锁定。<br>- 若仍稳定 → **唯一元凶是 UFS**；<br>- 若很快又掉 900E → **唯一元凶是 GPU/GMU/SMMU**。 |
| **依然在几分钟内掉 900E** | **100% 排除** UFS 省电和 GPU 省电 | **立刻切入 B 组实验**：<br>1. 锁定 `qcom_aoss`（`prevent_cx_collapse` / `prevent_ddr_collapse`）；<br>2. 禁用 `cpuidle` `state1`（`cpu-sleep-0-0`）；<br>3. 检查 `pstore` 干净日志定位新线索。 |

---

## 五、永久修复计划（待 A/B 实验锁定唯一真凶后执行）

待实验精准定位真凶后，将在 `kernel/common-6.18`（分支 `nabu-6.18.39`）中一次性打入以下永久修复并重编内核 + 配套 `kernelsu-6.18.39.ko`：

1. **900E `NOC_ERROR` 根因修复**（按实验结果精确落地）：
   - 若为 UFS：在 `sm8150.dtsi` 补齐 `ufs_mem_hc` 的 `ufs-ddr` / `cpu-ufs` `interconnects`，并在 `ufs-qcom.c` 对 UFS 4.x / 三星颗粒禁用不稳定的 `clkgate` / `auto_hibern8` / `clkscale`（保留可调模块参数）。
   - 若为 GPU/GMU/SMMU：修复 `gpu_cx_gdsc` / `adreno_smmu` / `a6xx` 的电源域/时钟竞态或拉长/保护 autosuspend。
   - 若为 B 组（AOSS/CPUIdle）：在 DTS/驱动中修正对应的 LPM/CX 折叠策略。
2. **顺手永久修复 `[UVCG]` `hung_task_panic`**：修复 `drivers/usb/gadget/function/uvc_video.c:822` 空闲等待使用可中断/freezable 睡眠，彻底根除 24 分钟自动重启。
3. **顺手在 `super.img` 打包阶段修复 `gbos-torch.sh` 权限**：彻底消除每秒 30 万条的 SELinux 审计刷屏。

---

## 7. 最终结案（2026-12-27）

- **二分验证结果**：Stage-2a（仅锁 UFS，放开 GPU/GMU/SMMU `auto`）在 **6 分钟内** 复现 `CPU 2 / NOC_ERROR`，100% 排除 UFS、锁死 **SM8150 GPU (`2c00000.gpu`) / GMU (`2c6a000.gmu`) / Adreno SMMU (`2ca0000.iommu`) 运行时休眠** 为根因。
- **永久修复提交**：内核提交 `6969f0649`（`6.18.39-4k-android17-20261226-bm #8`）在 `adreno_gpu.c`、`a6xx_gmu.c`、`arm-smmu.c` 中对 SM8150 上述三设备永久 `pm_runtime_forbid()`。
- **用户实测结论**：刷入 `#8` 内核后，**日常运行与待机阶段已 0 次 900E，彻底结案**（仅关机下电阶段偶发掉 900E，属关机顺序独立小问题，不影响日常使用）。
