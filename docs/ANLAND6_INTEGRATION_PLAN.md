# Anland 6 + anland-shell 系统内置集成计划（小米平板 5 · Googlebook OS 6.18.39）

> 制定时间：2026-12-25  
> 目标设备：Xiaomi Pad 5 (`nabu`, SM8150 / Adreno 640, 12GB+512GB, `fd85b529`)  
> 基础环境：Googlebook OS `1.6` (Android 17 Desktop) + Linux `6.18.39-4k-android17-20261225-bm` + BakaSU + Droidspaces `v7.6.0`

---

## 1. 最终目标

让 Droidspaces 容器中的 Linux 桌面应用（特别是 **桌面版 Antigravity / AGY**、VS Code、浏览器等），能够像谷歌官方桌面版应用一样：
- 在 Googlebook OS 平板桌面上以 **原生独立 Android 窗口** 运行（支持任务栏显示、自由拖拽缩放、分屏、中文输入法光标跟随、最小化暂停省电）；
- 通过 **`anland-shell` 应用图标网格** 统一管理容器内的 `.desktop` 桌面应用，并支持将常用 Linux 应用**直接固定为平板桌面快捷图标**（一键拉起容器 + 弹出独立窗口）；
- 将 `anland-shell` 与 Anland 6 运行时 **直接从源码/产物编译并内置固化进 `super.img`**，做到开箱即用。

---

## 2. 整体架构设计

```mermaid
flowchart LR
    subgraph DS["Droidspaces Linux 容器 (Debian / Ubuntu / Arch)"]
        AGY["桌面版 AGY / VS Code / 其他 GUI 应用"]
        AX["anlandx 会话<br/>rootless Xwayland + D-Bus + 缩放"]
    end

    subgraph SYS["Googlebook OS 系统分区 (super.img 内置)"]
        WB["waylandbridge 守护进程<br/>Wayland 协议 + EGL/AHardwareBuffer 渲染"]
        AW["AnlandWayland.apk<br/>(com.anlandnext · 逐窗口 Activity 宿主)"]
        AS["AnlandShell.apk<br/>(com.anland.shell · 应用网格 & 桌面快捷方式)"]
        DH["GbosPenStatus.apk<br/>(平板设置 & 魔改 Droidspaces 终端)"]
    end

    AS -- "su + droidspaces 启动/扫描 .desktop" --> DS
    DH -- "平板设置一键跳转 & 终端直连" --> AS
    AGY --> AX
    AX -- "Wayland Socket / dma-buf" --> WB
    WB -- "Binder + Surface + 输入法 + 音频" --> AW
```

### 各组件在系统中的位置规划
| 组件 | 包名 / 产物 | 内置路径（固化阶段） | 来源与构建方式 |
| --- | --- | --- | --- |
| **应用网格与启动器** | `com.anland.shell` (`AnlandShell.apk`) | `/system_ext/app/AnlandShell/AnlandShell.apk` | 从 `SuperTurtleDev/anland-shell` 纯 Java 源码，使用本机 ARM64 Android SDK 35 编译签名（可顺手润色中文与图标） |
| **独立窗口宿主** | `com.anlandnext` (`AnlandWayland.apk`) | `/system_ext/app/AnlandWayland/AnlandWayland.apk` | 来自 `SuperTurtleDev/anland` 6.x (`main` 分支 / Release `6.2+`) |
| **Wayland 桥接守护进程** | `waylandbridge` + SELinux 配置 | 阶段二先以 BakaSU 模块 `anland-awl.zip` 验证；阶段三按稳定性决定固化进 `/vendor/bin/` 或保留自启模块 | 来自 `SuperTurtleDev/anland` 6.x |
| **容器内会话包** | `anlandx.tar.gz` | `/system_ext/etc/anland/anlandx.tar.gz` | 内置一份到系统分区，方便新建任意 Droidspaces 容器后一键注入 |
| **平板设置联动** | `com.gbos.devicehelper` (`GbosPenStatus.apk`) | `/system_ext/priv-app/GbosPenStatus/GbosPenStatus.apk` | 在「平板设置 → Linux」新增「打开 Linux 应用网格 (`AnlandShell`)」与「一键初始化容器 `anlandx`」按钮 |

---

## 3. 分阶段实施路线（先验证、再固化，零翻车）

### 阶段 0：刷入当前已就绪的 `6.18.39-4k-android17-20261225-bm` 基线
- [x] 已完成 B 槽纯净 `6.18.39-4k-android17-20261225-bm #5`（`CONFIG_KSU=n`）+ 自编译无签名 BakaSU LKM（`kernelsu-6.18.39.ko`）+ 900E GPU 修复刷入与全项核验。

### 阶段 1：本地源码拉取与编译准备
- [x] 将 `SuperTurtleDev/anland-shell` 克隆到 `work/anland/anland-shell/`，并移除了 `DsCli.java` 中会与主线 DRM 冲突的 `kgsl` 强制环境变量。
- [x] 编写无 Gradle ARM64 构建脚本 `work/anland/build_anland_shell.sh`，零报错产出签名版 `work/anland/out/AnlandShell.apk`（53 KB，自带中文）。
- [x] 拉取 `SuperTurtleDev/anland` 6.2 发布包（`anland-wayland.apk`、`anland-awl.zip`、`anlandx.tar.gz`）及 `main` 分支免 metamodule `mount-contexts.sh` 至 `work/anland/release/`。

### 阶段 2：真机实测与关键兼容性排障（已完成核心验证）
- [x] 在 BakaSU 中安装 `anland-awl`（合入 `mount-contexts.sh` 实现免 metamodule 实时重载 `plat_service_contexts` 与 `anland.host` Binder 服务），实测开机自启全绿：`waylandbridge` 与 Android PulseAudio（`module-sles-sink`）均自动就绪，配置 `auto_attach=1`。
- [x] 安装 `AnlandWayland.apk`（`com.anlandnext`）与自编译主线 DRM 版 `AnlandShell.apk`（`com.anland.shell`）。
- [x] 为 `nabu-arch` 开启 `enable_gpu_mode=1` + 3 路绑定挂载（`/run/anland`、`/mnt/android`、`/mnt/android-apps:ro`），创建桌面用户 `bm`（加入 `droidspaces-gpu` 组并开启 `linger`），安装 Mesa 26.3 Freedreno / Vulkan Turnip / Xwayland / `foot` / `gtk3` / 中文字体，移除 `anland-session` 中主线冲突的 `kgsl` 变量并启动 `anland-session.service`。
- [x] **真机实测通过**：
  - Freedreno `FD640`（Adreno 640）在容器内就绪；
  - 启动原生 Wayland 窗口（`foot`）206ms 秒开独立 Android 17 `AwlWindowActivity`（`SC backend: sdk=37`），双向剪贴板同步与 Gboard 中文输入法自动激活均通过！
- [x] **桌面版 AGY（Antigravity App `2.43.1`）端到端安装实测**：
  - 官方 Linux ARM64 `.tar.gz` 已部署至 `nabu-arch` `/opt/antigravity-app/`，提取官方 PNG 图标至 `/usr/share/icons/hicolor/256x256/apps/antigravity-app.png`，注册 `/usr/share/applications/antigravity-app.desktop`（可在 `Anland Shell` 应用网格直接启动并固定到平板桌面）。
  - 实测主线 6.18.39 使用 `minigbm` gralloc，Electron 走 Wayland 会被 `anland-rd` 拒收 `dmabuf` 或不提交 `wl_shm` 帧导致黑屏；已在包装脚本 `/usr/local/bin/antigravity-app` 中改为 XWayland 模式（`--ozone-platform=x11 --disable-gpu --no-sandbox`），经 `Xwayland` 转 `EGL_SHM (wl_shm)` 渲染，截图实测已完美显示 **Welcome to Antigravity** 主界面。
  - 已修复上游 `anland-shell` `DsCli.java` 对 Droidspaces v7.6.0 的 2 处 CLI 兼容 bug（`show --format` → `--json show`、`--config` → `-C`），实测 `Anland Shell` 正确显示 `nabu-arch 运行中` 并可正常启停容器与应用。
  - 已从 `SuperTurtleDev/anland` `6.2` 源码重编 [AnlandWayland.apk](file:///home/bm/AI%20agent/Antigravity/rom/Android/GooglebookOS/work/anland/out/AnlandWayland.apk)（`v0.2-gbos-touchfix`，构建脚本 `work/anland/build_anland_wayland.sh`），在 `AwlWindowActivity` 的 `dispatchTouchEvent` 与 `onGenericMotionEvent` 中减去 `sv.getLocationInWindow(svOffset)`，彻底消除 Android 17 桌面自由窗口 63px 标题栏触控/鼠标偏移。
  - 已搭建容器 `xdg-open` → 平板 Chrome URL 桥接（`/data/adb/modules/anland-awl/url-bridge.sh` + `/run/anland/open-url.fifo` + `/usr/local/bin/xdg-open`），并在 `/usr/local/bin/antigravity-app` 中加入安全回收后台挂起实例，解决关闭窗口后无法重开的问题。

### 阶段 2.5：系统原生「Linux 容器文件」双向互通与自动挂载开关（已真机实测通过！）

#### 1. 双向互通架构总览
| 方向 | 场景 | 方案 | 体验效果 |
| --- | --- | --- | --- |
| **容器 → 安卓** | 用系统「文件」App 全盘浏览/读写任意容器（替代 MT + SFTP） | 系统内置 SAF `DocumentsProvider`（`DroidspacesDocumentsProvider`） | 系统「文件」左侧栏直接出现 **「Linux 容器文件」** 盘符，按容器列出根目录与 `/home`，不伤 Linux 权限、不扫相册 |
| **安卓 → 容器（普通存储）** | 容器内读写平板「下载/文档/`Android/data`」 | 自动写入 `container.config` 绑定挂载 | 双向实时同步，自动适配 `User $USER_ID`（桌面为 `10`），零延迟 |
| **安卓 → 容器（应用私有数据）** | 抓包/逆向分析 App 数据库与配置 | 自动写入只读绑定挂载（`:ro`，可选切读写） | 容器内直接 `sqlite3`/Python 分析，零风险不弄坏 App |

#### 2. 内置自动识别与一键开关实现（已编入 `GbosPenStatus.apk` v2.6.16 并实机验通）
- [x] **自动变量识别**：`DroidspacesBridge.currentUserId()` 运行时自动读取当前桌面用户号 `$USER_ID`（桌面为 `10`）并扫描 `/data/local/Droidspaces/Containers/*/container.config`。
- [x] **真机确认 `container.config` 字段格式**：Droidspaces v7.6.0 使用 `enable_gpu_mode=1` 与逗号分隔的 `bind_mounts=SRC:DEST[:ro],...`。
- [x] **SAF `DroidspacesDocumentsProvider` 已上线实测**：`content://com.gbos.devicehelper.droidspaces.documents` 实测返回「Linux 容器文件」盘符、`nabu-arch` 下的 `主目录 (/home)` 与 `系统根目录 (/)`、完整目录列表及文件读写（写回采用 `cat > target` 保留原 Linux 权限属主）。
- [x] **「平板设置 → Linux」每容器一键开关 + 全局默认模板**：已上线「打开 Linux 应用网格」「容器文件」「新容器自动套用默认挂载模板」以及每容器的 Anland+GPU / 平板存储 / 应用私有目录（支持 `:ro`/读写切换 + 一键 `restorecon` 修复标签）/ 系统文件侧边栏显示 4 项开关与「重启生效」按钮。
- [ ] **抓包 / 抓数据容器 3 项要点备忘**：
  1. 保持**特权容器**（不勾 `--unprivileged`），以便读取 `/data/user/$USER_ID` 下 `0700` 私有目录；
  2. 网络模式选 **`host`（`--net=host`）**，容器内 `tcpdump` / `Wireshark` / `mitmproxy` 可直接抓取真实 `wlan0` / `tun0` 流量；
  3. 配合 `/mnt/android`（存 `.pcap`、读写 `Android/data`）与 `/mnt/android-apps:ro`（拆库分析），单容器闭环调试。

### 阶段 3：系统级内置固化进 `super.img`
- [ ] 仅在阶段 2 全部验收通过后执行。
- [ ] 将 `AnlandShell.apk`、`AnlandWayland.apk` 与 `anlandx.tar.gz` 注入 `work/repack/system_ext/`，补齐正确的 EROFS 元数据（`uid=0`, `gid=0`, `security.selinux=u:object_r:system_file:s0`）。
- [ ] 更新 `GbosPenStatus.apk` 的「平板设置 → Linux」页：新增「打开 Linux 应用网格」按钮与容器 `anlandx` 一键配置入口。
- [ ] 评估 `waylandbridge` 守护进程固化方式：
  - **方案 A（推荐，最便于跟随 Anland 6 上游迭代）**：`AnlandShell` + `AnlandWayland` + `anlandx.tar.gz` 固化进 `super.img`，`waylandbridge` 保留为可热更新的 BakaSU 模块（官方已做到免 metamodule 且兼容 OTA）。
  - **方案 B（彻底全内置，免模块）**：将 `waylandbridge` 与 SELinux 启动脚本一并内置进 `vendor_b`（`/vendor/bin/` + `/vendor/etc/init/`），彻底不依赖任何 Root 模块。
- [ ] 重新打包 `super.img` 并无损刷入 B 槽，复测冷启动后开箱即用。

---

## 4. 已知风险点与应对预案

| 风险点 | 说明 | 应对预案 |
| --- | --- | --- |
| **Android 17 SELinux / Binder 上下文差异** | Anland 6 的 `anland-awl` 通过 `nsenter` 动态拼接 `service_contexts`，Android 17 路径或标签格式若有细微变化可能启动失败 | 阶段 2 首查 `/data/local/tmp/awl_service.log`，必要时按 Googlebook OS Android 17 的实际 `*_service_contexts` 路径做精准适配补丁 |
| **主线 DRM vs 下游 KGSL 差异** | Anland 6 文档提到 Xwayland 针对 Adreno `kgsl/turnip` 做了补丁，而本机 6.18.39 是主线 DRM (`/dev/dri/renderD128`) | 优先走标准 Mesa Freedreno/Turnip DRM 后端 + `dma-buf`；若某应用 GL 上下文异常可单应用回退 `wl_shm` / 软件渲染验证定位 |
| **Android Desktop 多用户 (User 10) 权限** | Googlebook OS 桌面运行在 `user 10`（UID `101xxxx`），部分 Root 工具或桌面快捷方式 API 需确认多用户行为 | 实测 `AnlandShell` 在 User 10 下的 `su` 调用与 `PinShortcut` 兼容性，必要时改用 `am start` / 系统级 `Shortcuts` 适配 |
| **Anland 6 仍在活跃开发期** | 6.x 分支迭代快，若把守护进程写死进 `super.img` 后续升级略繁琐 | 阶段 3 优先考虑把稳定的 UI 层（`AnlandShell` / `AnlandWayland`）内置进 `super.img`，守护进程按用户偏好决定内置或模块化 |
