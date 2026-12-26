# Xiaomi Pad 5 (nabu) Googlebook OS 6.18.39 — LKM Root 维护与防踩坑指南

> 适用内核：`6.18.39-4k-android17-20261225-bm`（`CONFIG_KSU=n`，纯净无内置 Root 本体）  
> 已实测验证版本：`BakaSU v1.0.0`（`Work mode: LKM`，`kernelsu-6.18.39.ko`）  
> 最后更新：2026-12-25

---

## 一、为什么不能直接照搬网上的“一键在线修补”？（3 个必踩坑总结）

| 坑位 | 表现症状 | 真正原因 | 正确做法 |
| --- | --- | --- | --- |
| **坑 1：`/init.real` 撞名覆盖** | 刷入后无限重启/黑屏进不去系统 | Googlebook OS 原版 `boot.img` 里已有 `/init`（预启动脚本，末尾写 `exec /init.real`）和 `/init.real`（2.97MB 真正的 Android 17 `init`）。管理器修补时固定执行 `mv /init /init.real`，会直接把真正的 Android `init` 覆盖掉导致死循环 | **永远只用我们的防冲突纯净底包** `work/out-images-6.18.39/boot.img`（已把真正 Android `init` 挪到 `/init.android`，预启动脚本改为 `exec /init.android`），不要拿上游原版 `boot.img` 去修补 |
| **坑 2：在线下载的通用 LKM 结构体错位** | 能正常开机，但 BakaSU 管理器显示「未安装」，logcat 报 `blocked by seccomp` | 管理器在线拉取的 `kernelsu.ko` 是按原版 `6.18.65` GKI 编的；而我们这颗 `6.18.39` 为了 Droidspaces 开了 `USER_NS`/`PID_NS`/`SYSVIPC` 等选项，`task_struct`/`seccomp` 偏移不同，导致钩子全偏 | 升级管理器/更换 KSU 分支时，**用本机内核头文件重新编译配套 `kernelsu.ko`**（10 秒编完），用管理器的「自定义 LKM」修补或按本文第三节直接打包 |
| **坑 3：给 `kernelsu.ko` 签名导致拒加载** | 能开机但无 Root，`ksuinit` 报 `Key was rejected by service (os error 129)` | 开机时 `ksuinit` 需要在内存里改写 `kernelsu.ko` 的符号表（通过 `/proc/kallsyms` 解析未导出符号）。如果文件末尾带 PKCS#7 签名，内核验签会直接返回 `EKEYREJECTED` 拒绝加载 | **`kernelsu.ko` 必须保持无签名**（只做 `llvm-strip --strip-debug`，**绝不要**对它运行 `sign-file`；因为内核未开启 `CONFIG_MODULE_SIG_FORCE`，无签名模块可直接放行加载） |

---

## 二、当前纯净启动链与关键文件清单

### 1. 防冲突三段式启动链（已固化在 `boot.img` 与 `boot-6.18.39-lkm.img` 中）

```text
/init          (BakaSU 的 ksuinit，612 KB)  ──→ 读取 /proc/kallsyms 并加载 /kernelsu.ko
  ↓ exec /init.real
/init.real     (Googlebook 预启动脚本，747 B) ──→ 提前加载 SM8150 基础驱动（rpmh/gcc/smmu/usb）
  ↓ exec /init.android
/init.android  (Android 17 真正的 init，2.97 MB) ──→ 正常启动 Android 桌面系统
```

### 2. 电脑本地关键文件（`work/out-images-6.18.39/`）

| 文件 | 用途 | 备注 |
| --- | --- | --- |
| `boot.img` | **纯净无 Root 底包**（已做好 `/init.android` 防冲突） | 以后任何管理器修补都以它为输入；刷它可瞬间还原无 Root 状态 |
| `kernelsu-6.18.39.ko` | **本机 6.18.39 配套无签名 LKM**（`536 KB`） | `vermagic` 和 248/248 符号 100% 匹配本机 `System.map` |
| `boot-6.18.39-lkm.img` | **可直接刷入 `boot_b` 的完整 LKM 镜像** | 内含纯净 `Image` + `ksuinit` + `kernelsu-6.18.39.ko` + 完整 `dev/*` 节点 |
| `vendor_boot.img` | **配套 395 个已签名硬件驱动模块 + DTB** | 内含 Adreno 640 防 900E 修复版 `msm.ko`，更换 LKM 时无需动它 |

---

## 三、以后更新管理器 / 重编 LKM 的标准操作流程

### 场景 A：只更新了 BakaSU / ReSukiSU Manager APK（内核驱动版本没变）
- 直接在平板上覆盖安装新版管理器 APK 即可，**不需要重新修补 `boot.img`**。

### 场景 B：管理器升级了大版本，提示需要更新 LKM 驱动（`kernelsu.ko`）

#### 第 1 步：更新 BakaSU 源码并 10 秒编出配套无签名 `kernelsu.ko`

```bash
# 1. 确保内核源码和构建目录已挂载（路径无空格，避免 kbuild 报错）
WS="/home/bm/AI agent/Antigravity/rom/Android/GooglebookOS"
K=/mnt/gbos-src
O=/mnt/gbos-out
mountpoint -q "$K" || sudo mount --bind "$WS/kernel/common-6.18" "$K"
mountpoint -q "$O" || sudo mount --bind "$WS/work/out-6.18" "$O"

# 2. 如果要拉取最新 BakaSU 源码，更新到临时目录（不污染干净内核树）
rm -rf /tmp/ksu_lkm_build
cp -a "$K/KernelSU" /tmp/ksu_lkm_build
# （若需升级上游新版 BakaSU：git -C /tmp/ksu_lkm_build pull）

# 3. 针对本机 6.18.39-4k-android17-20261225-bm 精确头文件编译 LKM
# 注意：必须带 KBUILD_MODPOST_WARN=1（未导出符号由 ksuinit 开机从 /proc/kallsyms 解析）
make -C "$O" M=/tmp/ksu_lkm_build/kernel ARCH=arm64 LLVM=1 LLVM_IAS=1 CC="ccache clang" \
  LOCALVERSION="-android17-20261225-bm" \
  CONFIG_KSU=m CONFIG_KSU_TRACEPOINT_HOOK=y CONFIG_KSU_MULTI_MANAGER_SUPPORT=y \
  KBUILD_MODPOST_WARN=1 -j"$(nproc)" modules

# 4. 只去调试信息，绝对不要用 sign-file 签名！
OUT="$WS/work/out-images-6.18.39"
cp -f /tmp/ksu_lkm_build/kernel/kernelsu.ko "$OUT/kernelsu-6.18.39.ko"
llvm-strip --strip-debug "$OUT/kernelsu-6.18.39.ko"

# 5. 核验 vermagic 与无签名状态（输出中不应出现 sig_id）
modinfo "$OUT/kernelsu-6.18.39.ko" | grep -E "^(filename|vermagic|sig_id|description):"
```

#### 第 2 步：核验 248 个未导出/导出符号 100% 命中本机 `System.map`

```bash
python3 - /mnt/gbos-out/System.map "$OUT/kernelsu-6.18.39.ko" <<'PY'
import subprocess, sys
smap = {l.split()[2] for l in open(sys.argv[1]) if len(l.split()) >= 3}
undef = [l.split()[-1] for l in subprocess.check_output(['llvm-nm', '-u', sys.argv[2]], text=True).splitlines() if l.strip()]
missing = [s for s in undef if s not in smap]
print(f"总引用符号={len(undef)}，命中={len(undef)-len(missing)}，缺失={len(missing)}")
assert not missing, f"缺失符号: {missing}"
PY
```

#### 第 3 步：制作新的 LKM `boot` 镜像（两种方式任选）

- **方式 1（推荐，在平板管理器里直接选自定义 LKM 修补）**：
  1. 把防冲突纯净底包 `work/out-images-6.18.39/boot.img` 和新编好的 `kernelsu-6.18.39.ko` 传到平板的 **用户 10 下载目录**（注意不是用户 0！）：
     ```bash
     adb -s fd85b529 push "$OUT/boot.img" /data/local/tmp/boot-clean.img
     adb -s fd85b529 push "$OUT/kernelsu-6.18.39.ko" /data/local/tmp/kernelsu-6.18.39.ko
     adb -s fd85b529 shell 'su -c "
       cp -f /data/local/tmp/boot-clean.img /data/media/10/Download/boot-6.18.39-clean.img
       cp -f /data/local/tmp/kernelsu-6.18.39.ko /data/media/10/Download/kernelsu-6.18.39.ko
       chown media_rw:media_rw /data/media/10/Download/boot-6.18.39-clean.img /data/media/10/Download/kernelsu-6.18.39.ko
       chmod 664 /data/media/10/Download/boot-6.18.39-clean.img /data/media/10/Download/kernelsu-6.18.39.ko
       rm -f /data/local/tmp/boot-clean.img /data/local/tmp/kernelsu-6.18.39.ko
     "'
     ```
  2. 在平板上打开 BakaSU 管理器 → 安装 → 选择并修补文件 → 选 `boot-6.18.39-clean.img`（若支持指定自定义 LKM，选 `kernelsu-6.18.39.ko`）。
  3. **修补后如果管理器依然把 `/init` 覆盖到 `/init.real`**：没关系！因为我们的 `boot-6.18.39-clean.img` 已经把真正的 Android `init` 放在 `/init.android`，`/init` 移到 `/init.real` 后末尾执行的仍是 `exec /init.android`，**不会再撞名死循环**！
  4. 唯一要注意的是：如果管理器没有自定义 LKM 选项、还是塞了网上下载的 `6.18.65` `.ko`，只需按下面**方式 2** 把 ramdisk 里的 `kernelsu.ko` 替换成我们刚编好的 `kernelsu-6.18.39.ko` 即可。

- **方式 2（在电脑 3 秒直接替换 ramdisk 里的 `kernelsu.ko`，最稳）**：
  > **重要**：解包和重打 ramdisk **必须用 `sudo cpio`**，否则 `dev/console`、`dev/kmsg`、`dev/null`、`dev/urandom` 四个设备节点会被跳过，导致 `ksuinit` 无法读取 `/dev/kmsg`！

  ```bash
  WS="/home/bm/AI agent/Antigravity/rom/Android/GooglebookOS"
  REF="/home/bm/AI agent/Antigravity/rom/Android/googlebook-nabu-v1.6"
  W="$WS/work/repack"
  OUT="$WS/work/out-images-6.18.39"

  sudo rm -rf /tmp/rd_lkm && sudo mkdir -p /tmp/rd_lkm
  # 从当前已验证的 LKM ramdisk 解包（保留 ksuinit + init.real + init.android + dev/*）
  sudo sh -c "cd /tmp/rd_lkm && gzip -dc '$W/bootk/ramdisk_lkm_v3.gz' | cpio -idmu --no-absolute-filenames"
  # 替换为新编译的无签名 kernelsu-6.18.39.ko
  sudo install -m 755 "$OUT/kernelsu-6.18.39.ko" /tmp/rd_lkm/kernelsu.ko
  # 核验 dev 节点和三段 init 链都在
  sudo sh -c "cd /tmp/rd_lkm && find . | sort | cpio -o -H newc 2>/dev/null | gzip -9 -n" > "$W/bootk/ramdisk_lkm_new.gz"
  gzip -dc "$W/bootk/ramdisk_lkm_new.gz" | cpio -tv 2>/dev/null | grep -E " (dev/|init|kernelsu\.ko)"

  eval "BKARGS=($(unpack_bootimg --boot_img "$REF/boot.img" --out "$W/bootk" --format=mkbootimg))"
  for k in "${!BKARGS[@]}"; do
    [ "${BKARGS[$k]}" = --kernel ] && BKARGS[$((k + 1))]="$W/bootk/Image.gz"
    [ "${BKARGS[$k]}" = --ramdisk ] && BKARGS[$((k + 1))]="$W/bootk/ramdisk_lkm_new.gz"
  done
  mkbootimg "${BKARGS[@]}" -o "$OUT/boot-6.18.39-lkm.img"
  sudo rm -rf /tmp/rd_lkm
  ```

---

## 四、刷入与快速回退（全程不清数据）

1. **进 Fastboot 的安全姿势**：手动长按 **电源键 + 音量减** 进入 Fastboot（不要用 `adb reboot bootloader`，SM8150 偶发触发 900E `SMMU_FAULT`）。
2. **仅刷 `boot_b`（不到 1 秒）**：
   ```bash
   fastboot -s fd85b529 flash boot_b "work/out-images-6.18.39/boot-6.18.39-lkm.img"
   fastboot -s fd85b529 set_active b
   fastboot -s fd85b529 reboot
   ```
3. **紧急回退无 Root 纯净内核**（如果某次试验新 LKM 翻车）：
   ```bash
   fastboot -s fd85b529 flash boot_b "work/out-images-6.18.39/boot.img"
   fastboot -s fd85b529 set_active b
   fastboot -s fd85b529 reboot
   ```
4. **开机核验命令**：
   ```bash
   adb -s fd85b529 shell 'su -c "id; dmesg | grep -E \"Work mode|Crowning manager\""'
   ```
   看到 `Work mode: LKM` 与 `Crowning manager: com.resukisu.resukisu` 即 100% 正常。

---

## 五、额外注意事项（备忘）

1. **以后如果重编了内核本体 `Image`**（例如改动了内核 `.config` 或升级了 6.18.xx 小版本）：
   - 先用 `/mnt/gbos-out/Module.symvers` 比对符号表；只要内核本体升级，**必须按第三节重新编一次 `kernelsu-6.18.39.ko`**（10 秒），再打包进 `boot-6.18.39-lkm.img`。
2. **Googlebook OS 多用户路径**：
   - 平板桌面实际运行在 **用户 10**，下载目录是 `/storage/emulated/10/Download/`（底层真实路径 `/data/media/10/Download/`），而 `adb push /sdcard/Download/` 默认写入的是用户 0，平板「文件」里是看不到的！
3. **如果想改用 APatch / Magisk**：
   - 直接用防冲突纯净底包 `work/out-images-6.18.39/boot.img` 修补即可（内核已开启 `CONFIG_KALLSYMS=y`、`CONFIG_KPROBES=y`、`CONFIG_OVERLAY_FS=y`，天然兼容）。
