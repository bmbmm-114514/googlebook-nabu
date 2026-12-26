package com.gbos.penstatus;

import android.content.Context;
import java.util.HashMap;

/** Simplified Chinese (zh) localization table for GbosPenStatus / Settings for tablet / Device helper. */
final class ZhLoc {
    private static final HashMap<String, String> M = new HashMap<>();
    static {
        // SetupActivity
        M.put("Windows like on a computer", "电脑般的自由窗口体验");
        M.put("Linux apps and Flathub", "Linux 应用与 Flathub 商店");
        M.put("Pen shortcuts and Gemini", "手写笔快捷操作与 Gemini");

        // TabletSettingsActivity — title & nav
        M.put("Settings for tablet", "平板设置");
        M.put("Display", "屏幕显示");
        M.put("Battery", "电池");
        M.put("Pen", "手写笔");
        M.put("Cover and sensors", "皮套与传感器");
        M.put("Microphone", "麦克风");
        M.put("System", "系统与信息");

        // Display
        M.put("Text and app size", "文字与界面大小");
        M.put("Reset", "重置");
        M.put("Apply", "应用");
        M.put("Refresh rate", "屏幕刷新率");
        M.put("120 Hz is smoother, 60 Hz saves battery.", "120 Hz 更流畅顺滑，60 Hz 更省电。");
        M.put(" · default", " · 默认");
        M.put(" · current", " · 当前");
        M.put("Applying display size…", "正在应用显示大小…");

        // Battery & Power
        M.put("Power mode", "性能模式");
        M.put("Performance", "性能模式");
        M.put("Always at full speed. Best with the charger plugged in.", "始终保持满频全速运行，建议插电时使用。");
        M.put("Balanced", "均衡模式");
        M.put("Fast when needed, light when idle. Recommended.", "按需提速、空闲省电，推荐日常使用。");
        M.put("Battery saver", "省电模式");
        M.put("A calmer processor to last all day.", "限制处理器高频以换取全天长续航。");
        M.put("Standby", "待机模式");
        M.put("Light standby", "浅度待机");
        M.put("Turn on only if the tablet restarts by itself with the screen off: it skips deep sleep, but uses more battery.",
              "仅在平板息屏后偶发自动重启时开启：会跳过深度休眠，但待机耗电会增加。");

        // Pen
        M.put("Pen buttons", "手写笔按键");
        M.put("A shortcut for a press and one for a long press of each button.", "可分别为每个按键设置「短按」和「长按」快捷操作。");
        M.put("Lower", "下键");
        M.put("Upper", "上键");
        M.put("Press", "短按");
        M.put("Long press", "长按");
        M.put("Shortcuts", "快捷操作");
        M.put("Hold the pen here and press a button to try it", "将手写笔靠近此处并按下按键即可测试");
        M.put("Lower button", "下键");
        M.put("Upper button", "上键");
        M.put("press", "短按");
        M.put("long press", "长按");
        M.put("Magic Pointer", "魔法光标");
        M.put("Circle to Search", "画圈搜索");
        M.put("Quick note", "速记笔记");
        M.put("Screenshot", "截屏");
        M.put("Back", "返回");
        M.put("App default", "应用默认");
        M.put("Nothing", "无操作");
        M.put("Point to ask Gemini", "指向屏幕向 Gemini 提问");
        M.put("Search what you see", "搜索屏幕上的内容");
        M.put("Talk or type to Gemini", "语音或文字与 Gemini 对话");
        M.put("Capture the screen", "截取当前屏幕画面");
        M.put("Open a new note", "快速新建一条笔记");
        M.put("Go back one step", "返回上一级");
        M.put("Page down / up, e.g. for slides", "向下/向上翻页（适用于演示文稿等）");
        M.put("The button does nothing", "按下按键不执行任何操作");

        // Cover & sensors
        M.put("Lock when the cover is closed", "合上皮套自动锁屏");
        M.put("Closing the keyboard cover turns off the screen and locks the tablet. Opening it wakes it up.",
              "合上键盘保护套时自动息屏并锁屏，翻开保护套自动唤醒。");
        M.put("Auto-rotate screen", "自动旋转屏幕");
        M.put("Turns the screen when you rotate the tablet. Lying flat, it keeps the current orientation.",
              "旋转平板时自动切换横竖屏，平放在桌面时保持当前方向。");
        M.put("Auto-brightness", "自动调节亮度");
        M.put("Adjusts the brightness to the light around you. The brightness bar still works until the light changes.",
              "根据环境光线自动调节亮度，在光线变化前手动拖动亮度条仍然生效。");

        // Microphone
        M.put("Check the microphones", "检测麦克风");
        M.put("See whether the built-in microphones work in this startup.", "检测本次开机后内置麦克风是否工作正常。");
        M.put("Restart now", "立即重启");
        M.put("Restarting…", "正在重启…");
        M.put("Check", "检测");
        M.put("The microphone is working.", "麦克风工作正常。");
        M.put("The sound system is still starting. Try again in a minute.", "音频子系统仍在初始化中，请稍候一分钟再试。");
        M.put("The microphone isn't available in this startup: the sound system was slow to start. Restart the tablet to turn it on.",
              "本次启动中麦克风暂不可用（音频子系统启动较慢），请重启平板以恢复。");

        // Linux dev environment
        M.put("Linux development environment", "Linux 开发环境");
        M.put("Debian is running.", "Debian 容器正在运行。");
        M.put("Debian is installed. It starts when you open the Terminal or a Linux app.", "Debian 已安装，打开终端或 Linux 应用时会自动启动。");
        M.put("Debian is being installed…", "正在安装 Debian…");
        M.put("Linux is being removed…", "正在卸载 Linux…");
        M.put("Setting up Linux failed. Reinstall it, or open the Terminal to try again.", "Linux 配置失败，请重新安装或打开终端重试。");
        M.put("Debian Linux with a terminal, developer tools and Flathub apps, next to Android.", "在 Android 旁运行 Debian Linux，支持终端、开发工具和 Flathub 桌面应用。");
        M.put("Removing Linux", "正在卸载 Linux");
        M.put("Log", "日志");
        M.put("Remove", "卸载");
        M.put("Reinstall", "重装");
        M.put("Stop", "停止");
        M.put("Set up", "配置");
        M.put("Open Terminal", "打开终端");
        M.put("Stopping Debian…", "正在停止 Debian…");
        M.put("Remove Linux and all the files in it? Your Download folder is not touched.", "确定要卸载 Linux 及其中的所有文件吗？您的「Download」文件夹不会受影响。");
        M.put("Yes, remove", "确认卸载");
        M.put("Removing Linux…", "正在卸载 Linux…");
        M.put("Yes, reinstall", "确认重装");
        M.put("Reinstalling Linux…", "正在重装 Linux…");
        M.put("Reinstall Linux from scratch? Everything inside Linux is deleted (apps, settings, files in the Linux home) and a clean Debian is set up. Your Download folder is not touched.",
              "确定要从零重装 Linux 吗？容器内的应用、设置和主目录文件都将被清空并重新安装纯净 Debian，您的「Download」文件夹不受影响。");
        M.put("Installed", "已安装");
        M.put("Install", "安装");
        M.put("GNOME Software with Flathub: find it in your app list as Software.", "带 Flathub 的 GNOME 软件中心：请在应用列表中打开「Software」。");
        M.put("Installing… it takes a few minutes. You can keep using the tablet.", "正在安装…大约需要几分钟，期间可继续正常使用平板。");
        M.put("The installation didn't work: check the internet connection and try again.", "安装失败：请检查网络连接后重试。");
        M.put("Needs a newer Googlebook OS: update from System update.", "需要更新版本的 Googlebook OS：请前往「系统更新」升级。");
        M.put("GNOME Software with Flathub, to find and install thousands of Linux apps.", "内置 Flathub 的 GNOME 软件中心，可搜索安装数千款 Linux 应用。");
        M.put("Linux app store", "Linux 应用商店");

        // System & Root
        M.put("Open", "打开");
        M.put("System update", "系统更新");
        M.put("Android security update", "Android 安全更新");
        M.put("Device", "设备信息");
        M.put("Restart the tablet to apply the change.", "请重启平板以应用更改。");
        M.put("The change could not be applied.", "无法应用该更改。");
        M.put("KernelSU Next. Install the KernelSU Next Manager app below to manage root access. Some apps (banking, Google Wallet) may stop working.",
              "当前 6.18.39 内核已内置 BakaSU，请直接使用桌面上的 BakaSU 管理器管理 Root 权限（请勿切换旧版 KernelSU 开关）。");
        M.put("Root access", "Root 权限");
        M.put("Restart the tablet to apply", "重启平板后生效");
        M.put("Download", "下载");
        M.put("Restart required", "需要重启");

        // PenService & MainActivity
        M.put("Pen status", "手写笔状态");
        M.put("Pen monitor", "手写笔监测");
        M.put("Watching the stylus dock", "正在监测手写笔磁吸槽");
        M.put("Camera status", "摄像头状态");
        M.put("Camera starting", "正在启动摄像头");
        M.put("The cameras will be ready in a few seconds", "摄像头将在几秒后准备就绪");
        M.put("Camera not available", "摄像头不可用");
        M.put("The cameras could not be started; restart the tablet", "摄像头启动失败，请重启平板重试");
        M.put("Pen attached", "手写笔已吸附");
        M.put("Pen detached", "手写笔已取下");
        M.put("Connected", "已连接");
        M.put("Pen removed from the dock", "手写笔已离开磁吸充电槽");
        M.put("Your system is up to date", "您的系统已是最新版本");
        M.put("Check for update", "检查更新");
        M.put("Checking…", "正在检查…");
        M.put("Check for the latest version of Googlebook OS for your tablet.", "检查适用于小米平板 5 的最新 Googlebook OS 版本。");
        M.put("System update available", "发现系统更新");
        M.put("Installing system update", "正在安装系统更新");
        M.put("Downloading", "正在下载");
        M.put("Finishing…", "即将完成…");
        M.put("Finishing installation…", "正在完成安装…");
        M.put("Ready to restart", "准备重启");
        M.put("Restart to finish installing", "重启以完成安装");
        M.put("Something went wrong", "发生错误");
        M.put("No versions in this channel yet", "此通道暂无可用版本");
        M.put("Offline?", "未联网？");
        M.put("Couldn't check for updates", "无法检查更新");
        M.put("Update channel", "更新通道");
        M.put("Stable", "稳定版");
        M.put("Experimental", "实验版");
        M.put("Not tested", "未测试版");
        M.put("Cancel", "取消");
        M.put("Later", "稍后");
        M.put("Close", "关闭");
        M.put("Try again", "重试");
        M.put("Download and install", "下载并安装");
        M.put("Restart", "重启");
        M.put("Restart now?", "立即重启？");
        M.put("Your tablet restarts into the new version. Save your work first.", "平板将重启并进入新版本，请先保存您的工作。");
        M.put("How to install", "如何安装");
        M.put("Starting…", "正在启动…");
        M.put("This update brings the latest fixes and improvements for your tablet.", "此更新为您的平板带来最新的问题修复与体验改进。");
        M.put("Fixed in this version", "此版本已修复的问题");
        M.put("Known problems in this version", "此版本已知问题");
        M.put("Fixed", "已修复");
        M.put("Serious", "严重");
        M.put("Important", "重要");
        M.put("Minor", "轻微");
        M.put("Tested versions. Recommended for everyday use.", "经过测试的稳定版本，推荐日常使用。");
        M.put("New fixes and features, tried briefly by the developer. May still have known problems.", "包含新修复与新特性，经开发者简要测试，可能仍存在已知问题。");
        M.put("Built minutes ago, never tried on a tablet. Only if you can reinstall it from a computer.", "刚刚自动构建，未经真机验证。仅建议具备电脑救砖能力的用户尝试。");
        M.put("OK", "确定");
        M.put("The update didn't start", "更新未能启动");
        M.put("The system updater didn't respond. Restart the tablet and try again.", "系统更新服务未响应，请重启平板后重试。");
        M.put("Open release page", "打开发布页");
        M.put("System updates", "系统更新");
        M.put("Could not reach the update server", "无法连接更新服务器");
        M.put("Update server not configured in this build", "此版本未配置更新服务器");
        M.put("Update info is not signed correctly: ignored", "更新信息签名校验失败，已忽略");
    }

    static boolean isZh(Context c) {
        if (c == null) return false;
        String lang = c.getResources().getConfiguration().getLocales().get(0).getLanguage();
        return "zh".equals(lang);
    }

    static String get(Context c, String en) {
        if (!isZh(c) || en == null) return en;
        String v = M.get(en);
        if (v != null) return v;
        if (en.startsWith("Setup · ") && en.contains(" of ")) {
            return en.replace("Setup · ", "初始设置 · 第 ").replace(" of ", " / ") + " 步";
        }
        if (en.startsWith("Version ") && en.endsWith(" (official, from GitHub)")) {
            return en.replace("Version ", "版本 ").replace(" (official, from GitHub)", "（GitHub 官方发布）");
        }
        if (en.startsWith("Charging · ")) return en.replace("Charging · ", "正在充电 · ");
        if (en.startsWith("Charged · ")) return en.replace("Charged · ", "已充满 · ");
        if (en.startsWith("Battery · ")) return en.replace("Battery · ", "剩余电量 · ");
        return en;
    }
}
