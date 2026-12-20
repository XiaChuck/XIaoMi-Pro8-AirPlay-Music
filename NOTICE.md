# 来源与授权

本项目改编自 [LX04Cast](https://github.com/zoujiayu/LX04Cast/tree/fd762bd13c145d6ac5221352b4ed6c6a6e7c94f3)，应用代码沿用 GPL-3.0-or-later，见 LICENSE。

音频接收依赖 [CastBay v1.9.0](https://github.com/weenas/castbay/releases/tag/v1.9.0)（[对应版本源代码](https://github.com/weenas/castbay/tree/v1.9.0)）。源码目录不含上游预编译库。发布的 APK 内置 ARMv7 运行库 `libcastbay_protocol.so` 和 `libc++_shared.so`。本地构建请按 README 从上游发布包准备运行库。上游协议库自身的依赖、许可证以及声明应以其源码与发布包为准。相关项目包括 UxPlay、OpenSSL、libplist 和 ALAC。

应用会访问发送端提供的局域网媒体地址。歌词查询使用酷狗、LRCLIB、lyrics.ovh，部分 DLNA 歌曲会使用网易云音乐歌词接口。歌词、封面和媒体流属于各自权利人，不因播放器源码开源而获得额外分发许可。

“小米”“小爱”“AirPlay”用于说明适配对象和协议，不代表任何官方背书。演示截图使用虚构曲目。
