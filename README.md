# 小爱触屏音响AIrPlay服务

把小米小爱触屏音箱 Pro 8（X08A）变成一块能看歌词的音乐屏。手机还用自己熟悉的播放器，声音投到音箱，屏幕上留给封面、歌词和几个够大的按钮。

这是一个独立的 Android 项目，基于 [LX04Cast](https://github.com/zoujiayu/LX04Cast/tree/fd762bd13c145d6ac5221352b4ed6c6a6e7c94f3) 适配，不是小米或苹果的官方应用，也不替换音箱桌面。

## 下载安装

[下载 pro8.11 APK](https://github.com/XiaChuck/XIaoMi-Pro8-AirPlay-Music/releases/download/v0.1.10-pro8.11/PRO8-Music-0.1.10-pro8.11.apk) · [版本说明和 SHA-256 校验文件](https://github.com/XiaChuck/XIaoMi-Pro8-AirPlay-Music/releases/tag/v0.1.10-pro8.11)

用 ADB 连接音箱后，在下载目录运行以下命令。覆盖安装要求新旧版本签名相同，安装时会中断投送。

```sh
adb install -r PRO8-Music-0.1.10-pro8.11.apk
```

打开「小爱触屏音响AIrPlay服务」，让手机和音箱接入同一局域网。在 iPhone 控制中心打开音频输出列表，选择「小爱触屏音箱PRO 8」。普通投送无需读取系统日志。首次使用语音控制前，请阅读下方的权限说明。

## 界面预览

![PRO 8 音乐：左侧是封面和播放控制，右侧是滚动歌词](docs/pro8-player.png)

演示画面：《潮汐来信》，1280 × 800 横屏。

## 能做什么

- **AirPlay 音频**：在同一局域网，从 iPhone 的音频输出列表选择音箱。不要从「屏幕镜像」入口投送。
- **DLNA 音频**：用支持 DLNA 的播放器投送。如果发送端提供下一首，音箱可以切换并在播完时续播；只投一首的应用不一定有队列。
- **封面、歌词和大按钮**：显示发送端提供的信息；缺歌词时可按曲目信息请求公共歌词接口，能否匹配取决于曲目和接口。AirPlay 上一首／下一首是否生效取决于发送端有没有提供控制。
- **小爱语音控制**。在 X08A 上用 iPhone QQ 音乐投送，实测「下一首」和「暂停」生效。「上一首」收到手机成功响应。「继续播放」尚未实机验证。
- **自动返回播放界面**。系统退回桌面后，恢复播放或切换曲目可重新打开播放器。手动返回后，同一次投送会留在后台，直到你重新打开播放器或发起新投送。

## 在 X08A 上启用语音播放控制（可选）

从 pro8.11 起，轻点播放器右上角「⋯」，在「接收设置」里切换 **小爱语音控制**。关闭后停止查询语音指令并注销小米语音回调，触屏和系统媒体键仍可用。开关状态会保留，关闭开关不会撤销系统权限。

![接收设置中的小爱语音控制开关](docs/pro8-settings.png)

已授予日志权限的用户升级后默认开启。未授权时默认关闭。初次使用请先确认屏幕上的切歌按钮可用，再按下面的步骤授权并检查开关。

Android 的 [READ_LOGS 权限](https://developer.android.com/reference/android/Manifest.permission#READ_LOGS) 可以读取系统日志，范围比切歌所需的事件更广。只向信任的安装包授权。用已连接该音箱的 ADB 执行一次以下命令，随后重新打开播放器。

```sh
adb shell pm grant com.plx.lx04cast.pro8 android.permission.READ_LOGS
```

投送期间，小爱临时占用音频并归还后，播放器只查询本次占用末尾最多 10 秒的小米桌面控制事件。只有同一线程依次出现播放控制、具体操作和原厂播放器目标，才补发一次请求。应用不保存或上传读取到的日志，无需电脑或 NAS 常驻。系统升级后如果事件格式改变，这个功能可能失效。

如需彻底撤销日志权限，执行以下命令并重新打开播放器。撤销权限可能中断当前播放。

```sh
adb shell pm revoke com.plx.lx04cast.pro8 android.permission.READ_LOGS
```

## 兼容范围

| 环境 | 当前状态 |
| --- | --- |
| 小米小爱触屏音箱 Pro 8（X08A，Android 9，横屏 1280 × 800） | 实机验证 AirPlay 播放、系统媒体键切歌及 DLNA 队列、暂停和续播。 |
| 其他 8 英寸 Android 平板 | 未逐台验证。界面按 1280 × 800 的设计稿等比缩放，不是任意比例布局；优先尝试 16:10 横屏。需 Android 8.0+ 且支持运行 32 位 ARM 应用，不能仅凭屏幕尺寸判断兼容性。 |
| 屏幕镜像、视频投送、多房间 AirPlay 2 | 不在当前支持范围。 |

## 从源码构建

1. 安装 JDK 17 和 Android SDK 35。
2. 从 [CastBay v1.9.0 官方发布](https://github.com/weenas/castbay/releases/tag/v1.9.0) 下载 `CastBay-1.9.0.apk`。源码目录不包含上游预编译库，发布的 APK 已内置运行库。
3. 在 Windows PowerShell 运行 `.\tools\Prepare-Native.ps1 -Apk C:\path\CastBay-1.9.0.apk`。脚本核对官方 SHA-256，并且只准备 APK 中的两个 ARMv7 运行库，不安装上游 APK。
4. 运行 `.\gradlew.bat assembleDebug`（macOS/Linux 可用 Gradle wrapper；按同样目录结构准备依赖），然后用已授权的 ADB 安装 `app\build\outputs\apk\debug\app-debug.apk`。不同证书签名的 APK 不能互相覆盖。
5. 手机和音箱接入同一局域网。在音箱打开「小爱触屏音响AIrPlay服务」。如果同一台设备还有其他 AirPlay 接收器，先停掉不使用的那个，避免重名或端口冲突。

不需要刷固件。本项目无需登录 Apple Music 或小米账号来接收投送。查找歌词时会向外部歌词服务发送曲目信息。从 pro8.10 开始，按歌名和歌手搜索同步歌词时，如果两端都提供了时长，超过 4 秒的差异会被拒绝。QQ 音乐通过 AirPlay 发送实时歌词时，播放器会优先在时间附近匹配当前句。第三方来源、授权和网络行为见 [NOTICE.md](NOTICE.md)。本仓库应用代码沿用 GPL-3.0-or-later。

## 反馈

欢迎在 Issues 分享机型、系统版本、屏幕分辨率、投送 App 和复现步骤。贴日志前请去掉账号、局域网地址、媒体地址和令牌。
