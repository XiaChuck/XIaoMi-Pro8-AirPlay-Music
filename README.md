# PRO 8 音乐

把小米小爱触屏音箱 Pro 8（X08A）变成一块能看歌词的音乐屏。手机还用自己熟悉的播放器，声音投到音箱，屏幕上留给封面、歌词和几个够大的按钮。

这是一个独立的 Android 项目，基于 [LX04Cast](https://github.com/zoujiayu/LX04Cast/tree/fd762bd13c145d6ac5221352b4ed6c6a6e7c94f3) 适配，不是小米或苹果的官方应用，也不替换音箱桌面。

## 界面预览

![PRO 8 音乐：左侧是封面和播放控制，右侧是滚动歌词](docs/pro8-player.png)

演示画面：《潮汐来信》，1280 × 800 横屏。

## 能做什么

- **AirPlay 音频**：在同一局域网，从 iPhone 的音频输出列表选择音箱。不要从「屏幕镜像」入口投送。
- **DLNA 音频**：用支持 DLNA 的播放器投送。如果发送端提供下一首，音箱可以切换并在播完时续播；只投一首的应用不一定有队列。
- **封面、歌词和大按钮**：显示发送端提供的信息；缺歌词时可按曲目信息请求公共歌词接口，能否匹配取决于曲目和接口。AirPlay 上一首／下一首是否生效取决于发送端有没有提供控制。
- **小爱唤醒不会把 iPhone 暂停**：对已验证的 AirPlay 场景，唤醒时只临时静音音箱，之后恢复。同一台 X08A 上，小爱的「下一首」仍会发给小米自带的播放器；请用屏幕上的按钮或手机切歌。

## 兼容范围

| 环境 | 当前状态 |
| --- | --- |
| 小米小爱触屏音箱 Pro 8（X08A，Android 9，横屏 1280 × 800） | 实机验证 AirPlay 播放、系统媒体键切歌及 DLNA 队列、暂停和续播。 |
| 其他 8 英寸 Android 平板 | 未逐台验证。界面按 1280 × 800 的设计稿等比缩放，不是任意比例布局；优先尝试 16:10 横屏。需 Android 8.0+ 且支持运行 32 位 ARM 应用，不能仅凭屏幕尺寸判断兼容性。 |
| 屏幕镜像、视频投送、多房间 AirPlay 2 | 不在当前支持范围。 |

## 构建和安装

1. 安装 JDK 17 和 Android SDK 35。
2. 从 [CastBay v1.9.0 官方发布](https://github.com/weenas/castbay/releases/tag/v1.9.0) 下载 `CastBay-1.9.0.apk`。仓库不分发上游预编译二进制。
3. 在 Windows PowerShell 运行 `.\tools\Prepare-Native.ps1 -Apk C:\path\CastBay-1.9.0.apk`。脚本核对官方 SHA-256，并且只准备 APK 中的两个 ARMv7 运行库，不安装上游 APK。
4. 运行 `.\gradlew.bat assembleDebug`（macOS/Linux 可用 Gradle wrapper；按同样目录结构准备依赖），然后用已授权的 ADB 安装 `app\build\outputs\apk\debug\app-debug.apk`。不同证书签名的 APK 不能互相覆盖。
5. 手机和音箱接入同一局域网。在音箱打开「PRO 8 音乐」。如果同一台设备还有其他 AirPlay 接收器，先停掉不使用的那个，避免重名或端口冲突。

不需要刷固件。本项目无需登录 Apple Music 或小米账号来接收投送。歌词不是本地生成：查找时会向外部歌词服务发送曲目信息。第三方来源、授权和网络行为见 [NOTICE.md](NOTICE.md)。本仓库应用代码沿用 GPL-3.0-or-later。

## 反馈

欢迎在 Issues 分享机型、系统版本、屏幕分辨率、投送 App 和复现步骤。贴日志前请去掉账号、局域网地址、媒体地址和令牌。
