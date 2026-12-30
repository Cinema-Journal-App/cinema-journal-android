<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="https://raw.githubusercontent.com/Cinema-Journal-App/.github/main/profile/images/AppIcon-Dark.png">
    <img src="https://raw.githubusercontent.com/Cinema-Journal-App/.github/main/profile/images/AppIcon.png" width="76" alt="影见">
  </picture>
</p>
<h1 align="center">影见 · Cinema Journal for Android</h1>
<p align="center"><em>A personal cinema journal built with Kotlin and Jetpack Compose.</em></p>
<p align="center">
  <a href="https://beetya.ng/cinemajournal">官网</a> ·
  <a href="https://github.com/Cinema-Journal-App">全平台</a> ·
  <a href="https://github.com/Cinema-Journal-App/cinema-journal-core">共享核心</a> ·
  <a href="docs/development.md">开发与测试</a> ·
  <a href="https://beetya.ng/movie/privacy-android">隐私政策</a>
</p>

在影院门口拍下票根，散场后给这次观影留一句话。首页可以在海报墙和票根之间切换，点进一场电影，左右翻页就能回看同一次搜索里的其他场次。

<p align="center">
  <img src="https://raw.githubusercontent.com/Cinema-Journal-App/.github/main/profile/images/android-records.webp" width="18%" alt="手机上《银河漫游》和《雾港来信》的票根，附影院、座位与票价">
  &nbsp;
  <img src="https://raw.githubusercontent.com/Cinema-Journal-App/.github/main/profile/images/android-fold.webp" width="36.7%" alt="折叠屏展开后的深色片库，一行并排展示五张海报">
  &nbsp;
  <img src="https://raw.githubusercontent.com/Cinema-Journal-App/.github/main/profile/images/android-cover.webp" width="33.8%" alt="小折叠外屏票夹里的《银河漫游》海报和观影日期">
</p>
<p align="center"><sub>手机票根　 /　 折叠屏海报墙　 /　 外屏票夹</sub></p>

- **记录**　手动录入，或从相机、相册、剪贴板和系统分享接收票根。默认用 ML Kit 在本机识别。启用云端识别后，每次发送前都可以确认或取消。
- **自定义栏**　在新增或编辑记录时填写同行人、票类等信息。同名栏可重复添加，支持按栏名和内容搜索。分享票根时默认隐藏，点「显示自定义栏」逐项选择。
- **回看**　按影院、城市、时间和制式筛选。沿地图查看去过的影院，按年比较花费、观影日历和重看次数。
- **海报墙**　在首页「更多 → 海报列数」选择自动排版或指定列数。窄屏和宽屏分开记忆，可以在折叠屏合上时看大海报，展开后每行多看几部。
- **外屏票夹**　从「更多 → 外屏票夹」进入，左右滑动切换场次，轻点海报翻看票根。点空白处可快扫片库。小米 MIX Flip 2 上，合盖打开影见默认进入票夹，点镜头旁的「影见」可浏览主页，在票夹中展开手机可查看当前场次详情。
- **迁移**　导入 JSON、CSV 或完整备份。可连接自己的 WebDAV 网盘进行加密同步。

## 从源码构建

支持 Android 7.0（API 24）起的 arm64-v8a 和 x86_64 设备。主应用包名为 `app.yingjian.android`。

macOS 上准备 JDK 21、Android SDK Platform 36 和 37.2、Build Tools 36、NDK 及 Rust stable。SDK 不在默认位置时设置 `ANDROID_HOME`。两个仓库放在同一父目录，保留下列本地目录名。

```sh
git clone https://github.com/Cinema-Journal-App/cinema-journal-core.git yingjian-core
git clone https://github.com/Cinema-Journal-App/cinema-journal-android.git yingjian-android
cd yingjian-android
scripts/build.sh
```

调试包位于 `app/build/outputs/apk/debug/app-debug.apk`。首次构建会生成包含 Kotlin 绑定和两种 ABI 的 AAR。构建 0.2 时，客户端和 `yingjian-core` 都使用对应的 0.2 分支。切换分支或修改 Rust 后，在 `yingjian-core` 内运行 `scripts/build-android.sh` 重新生成 AAR，再构建客户端。

## 从哪里读代码

| 入口 | 负责内容 |
| --- | --- |
| [MainActivity](app/src/main/kotlin/app/yingjian/android/MainActivity.kt) · [JournalModel](app/src/main/kotlin/app/yingjian/android/JournalModel.kt) | 页面导航、片库状态、编辑和撤销 |
| [Home](app/src/main/kotlin/app/yingjian/android/Home.kt) · [Detail](app/src/main/kotlin/app/yingjian/android/Detail.kt) · [DetailExit](app/src/main/kotlin/app/yingjian/android/DetailExit.kt) | 海报墙、票根、翻页和手势返回 |
| [TicketReader](app/src/main/kotlin/app/yingjian/android/TicketReader.kt) · [TicketPhotos](app/src/main/kotlin/app/yingjian/android/TicketPhotos.kt) | 识票、条码处理和原图留档 |
| [Library](app/src/main/kotlin/app/yingjian/android/Library.kt) · [Accounts](app/src/main/kotlin/app/yingjian/android/Accounts.kt) | 本地快照、Android Keystore 和安全凭据 |
| [仪器测试](app/src/androidTest/kotlin/app/yingjian/android) | 独立测试包、样票、模拟网络及预测性返回验证 |

连接一台测试设备后，可执行 `scripts/build.sh :app:connectedUitestAndroidTest`。测试包使用独立包名 `app.yingjian.android.uitest`。详见[设备测试、性能采样和分享验证](docs/development.md)。

## 预测性返回

从屏幕左侧或右侧慢慢滑入，观影统计会露出下方的首页，影片详情中的海报会向原来的位置收拢。平板双栏布局会按海报两侧的留白限制横移，避免预览时裁掉海报。拖回边缘可取消，松手后由系统决定是否返回。

- **OPPO · ColorOS 17**　部分设备首次打开页面时收不到连续的返回进度，松手后页面才开始动。[JournalActivity](app/src/main/kotlin/app/yingjian/android/MainActivity.kt) 在每个 OPPO 窗口首次获得焦点时将原有窗口参数重新提交一次，恢复系统的进度回调。
- **小米、Redmi、POCO · HyperOS**　MIX Flip 2 内屏和小米平板 7 Ultra 上，手指只滑出一小段，页面就已接近退完。Android 14 及以上版本先由系统注册首页返回桌面的回调，再由 [XiaomiBackDispatcher](app/src/main/kotlin/app/yingjian/android/BackMotion.kt) 根据手指水平位移限制应用内超前的预览进度。窄屏随手指等距移动，平板、横屏和分屏按当前窗口宽度计算，超过 412 dp 的长距离拖动逐渐放缓。小折叠外屏沿用系统行为。

## 数据与隐私

自定义栏随记录导出和同步。含自定义栏的完整备份和 WebDAV 快照采用 schema 6。多端同步前，请先把各端更新到支持自定义栏的版本。没有自定义栏时沿用 schema 3–5。

记录可离线编辑。完整备份可能包含明文 TMDB 和 OMDb 密钥，票根原图只保存在本机。提交问题时请使用[示例片库](https://github.com/Cinema-Journal-App/cinema-journal-core/blob/main/docs/p1/sample.json)，避免上传个人票根和凭据。

## 素材与许可

离线地图使用 [Natural Earth](https://www.naturalearthdata.com/) 数据，街道底图来自 [© OpenStreetMap contributors](https://www.openstreetmap.org/copyright)。影见图标、院线与制式标志、影片海报和服务商商标归各自权利人所有。详见[素材与许可说明](https://github.com/Cinema-Journal-App/.github/blob/main/ASSETS.md)。

本仓库未附通用代码许可证。第三方依赖遵循各自的许可。
