# Android 开发与验证

[返回项目首页](../README.md) · [共享核心](https://github.com/Cinema-Journal-App/cinema-journal-core)

## 安装调试包

在项目根目录运行。安装前请确认设备中的同包名应用与调试包签名一致。需要保留现有正式版时，使用独立模拟器或下文的 `uitest` 变体。

```sh
scripts/build.sh
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

`scripts/build-internal.sh` 用本机调试证书签署启用压缩的包，输出到 `app/build/outputs/apk/internal/yingjian-internal.apk`。正式分发使用独立的签名环境，日常编译和测试无需发行凭据。

## 隐私政策

应用内「设置 → 关于 → 隐私政策」读取 `app/src/main/assets/privacy.json`。对应的[网页](https://beetya.ng/movie/privacy-android)使用相同内容。将 [Web 仓库](https://github.com/Cinema-Journal-App/cinema-journal-web)检出到同级目录 `movie-tracker` 后，在 Android 项目中生成静态页面。

```sh
python3 scripts/render-privacy.py > ../movie-tracker/public/privacy-android.html
```

## 实现

- `SystemBars.kt` 按窗口切换系统栏图标和放映全屏状态。首页、详情和地图的背景延伸到边缘，交互控件避开挖孔和系统栏。滚动区把底部留白放在内容末尾，软键盘由导航容器统一避让。
- `app/src/main/kotlin/app/yingjian/android` 中，`MainActivity` 使用 Navigation 3 和生命周期感知的 StateFlow。`JournalModel` 持有浏览范围、编辑草稿和 6 秒撤销状态。`LibraryStore` 在后台准备片库，先写应用私有目录的 `files/snapshot.json`，成功后更新界面。
- 首页、搜索结果、统计中的场次和影院详情共用 `RecordGrid`。避开系统栏和挖孔后，可用宽度达到 600 dp 时使用宽屏偏好。外观、首页布局和宽窄屏各自的海报列数保存在本机 `journal` 偏好中。分屏或放大字号时，列数按可用空间收紧，空间足够后恢复。`HomeFeed` 按列数组行，用场次 ID 定位换列前的记录。
- `Hero` 渲染当日推荐，`Tickets` 绘制文字海报、横票与票根。`Detail` 以进入时的 ID 序列翻页，`Editor` 接受草稿、历史建议和重复提示。
- `JournalMenu` 支持轻点展开和按住滑选。菜单在入口下方或上方展开，手指停在列表边缘时自动滚动，滑出后松手取消。`MenuSlide` 用屏幕坐标连接入口和弹窗，滑选与轻点共用同一项操作。
- `StatsScreen` 固定年份菜单与摘要，横滑切换趋势、偏好和账单。`Statistics` 在后台调用 Rust 的 `computeStats`。`Charts` 支持点选和长按扫查，`StatsPreferences` 按制式、影院或重看影片进入场次，`StatsLedger` 按票价或公历日期打开票根。
- `ShareArt` 用 Android Canvas 绘制 1200 像素宽的票根和年报。`SharePreview` 默认跟随应用外观，浅色对应「纸质」，深色对应「深色」。手动选择只在本次预览生效，切换年份或版式时保留。保存和分享使用同一张 PNG。Android 10 起写入 `Pictures/影见`，旧版使用系统另存为。FileProvider 仅对外提供 `cache/cards` 下的分享图。
- `Screening` 支持按年放映、全库随机和从当前场次播放，前台才计时并保持亮屏。`TicketMotion` 按来源页与场次 ID 连接海报，支持系统减少动画设置。
- `DetailMotion` 管理一次影片浏览的进场、侧滑、下拉与返回。进场被打断时从当前画面收回，取消时继续展开。影片与来源列表共用导航场景，提交返回后首页立即接收触摸，再次打开时独立计算新场次的动画。
- `DetailClick` 和 `DetailExit` 按来源海报的实际位置和尺寸归位。票根封面与整页共用收束进度，裁切随票根宽高变化。片名、票面和页码随进度淡入淡出。`BackMotion` 处理其他页面的转场，退出编辑或分享时影片保持原位。
- `Toolbar` 在普通切页时固定顶栏按钮，返回手势期间让顶栏随页面移动。`BarSlot` 保留每页的控件，窗口和页面共用同一个显示位置开关。宽屏首页和地图用 `frostedHeader` 从状态栏到按钮下方渐变虚化，背景铺到窗口边缘。按钮在这层磨砂上叠加着色和高光。
- OPPO 设备首次获得窗口焦点时重新提交窗口参数，恢复 ColorOS 17 的连续返回进度。左右边缘全部由系统处理。`systemEdgeMovesWholeDetailBeforeRelease` 在手势导航下从屏幕边缘注入触摸，检查松手前的详情页宽度。
- Android 14 及以上的小米、Redmi、POCO 设备上，`XiaomiBackDispatcher` 在侧滑开始时记录触点和当前窗口尺寸，跳过小折叠外屏。以手指位移计算预览进度上限。窗口宽度不超过 412 dp 时按宽度等比计算，更宽的窗口按 Android `BackTouchTracker` 的曲线逐渐减速。取消和提交由系统决定。`XiaomiBackTest` 检查厂商、品牌、平板横屏、分屏及回弹。`xiaomiPreviewFollowsTravelWhenSystemProgressSaturates` 用 MIX Flip 2 内屏的实测坐标覆盖两侧拖动、取消后换边和详情海报归位。
- `JournalActivity` 在 `super.onCreate` 返回后才接入小米的进度修正。[Activity.onCreate](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/app/Activity.java#1898) 需要通过原始窗口注册系统默认返回回调，AndroidX 在随后的 `ON_CREATE` 注册应用内回调。`systemBackLeavesHomeAfterReturningFromStats` 连续注入两次系统边缘手势，检查统计页先回到首页，再由系统将影见移出前台。
- `Search` 复用首页布局。`SearchSession` 保存组合条件和结果，详情按进入时的 ID 顺序翻页。点首页「部电影」进入 `TitleFixes`，可预览统一片名、手动改名和恢复已忽略的提示。
- 点首页「家影院」打开 `Cinemas`，按城市与院线交叉筛选，进详情改名、调整城市或并入同城影院。点「座城市」进入 `Footprints`。地图列表支持收起、半屏和展开，横屏可用宽度达到 640 dp 时放在地图右侧。底图延伸到列表圆角下方，为顶栏提供磨砂取样。
- `MapViewport` 按标记范围取景，避开顶栏、切图按钮和署名。手动平移或缩放后，新增定位只更新标记，点「显示全部」重新取景。`MapMarkers` 为城市标签留出间距，聚合相邻影院，点聚合标记可选分店。
- 总览使用本地 Natural Earth 地形与中文地名。更新地名时，运行 `python3 scripts/map-labels.py` 读取共享核心导出地图时缓存的 `10m_populated_places.zip`，也可在命令末尾指定压缩包路径。街道图由 [MapLibre Native](https://maplibre.org/maplibre-native/android/examples/) 按需加载 [OpenStreetMap](https://operations.osmfoundation.org/policies/tiles/) 瓦片。地点查询使用 [Photon](https://github.com/komoot/photon)，未能自动匹配的候选在本次浏览中供手动确认。应用无需设备定位权限，断网可查看列表、手动落点或输入经纬度。
- `FilmSection` 展示资料、评分及换图入口。`FilmCatalog` 分开缓存影片资料、外部评分和三种尺寸的海报。`PosterMatcher` 最多并发 3 次自动搜索，写入时用最新快照检查手选结果。
- `Settings` 提供同步设置、文件预览、完整备份、识票和影片服务 Key、外观与版本信息。`CredentialStore` 使用 Tink 调用 [Android Keystore](https://developer.android.com/privacy-and-security/keystore)，凭据密文保存在 `noBackupFilesDir/journal.accounts`。普通偏好仅保存非敏感设置与上次同步时间。
- 网络请求在片库写锁外执行。`JournalModel` 在提交时合并期间的本机改动，处理配置变更、自动同步和待上传状态。长按首页同步按钮进入设置，配置好后可轻点或在列表顶部下拉同步。
- `TicketScanner` 支持系统选图、[CameraX 拍摄](https://developer.android.com/media/camera/camerax/take-photo)和主动粘贴。长按首页加号可直达选图或拍摄。`MainActivity` 在首次启动和 `onNewIntent` 接收单图分享，`JournalModel` 排队处理，保留正在输入的草稿。
- `TicketReader` 使用随包安装的 ML Kit 中文识别与条码扫描。本机模式离线运行。设置云端识别后，应用会为每张票显示接收方，用户可以选择仅在本机识别。只有用户确认发送并成功完成票码遮盖处理，才将图片副本和识别文字交给云端。`TicketPhotos` 在 `noBackupFilesDir/TicketPhotos` 保存独立的原图副本。原图默认留档，可在核对时关闭，也可在编辑页更换或移除。

## 外屏票夹

首页「更多 → 外屏票夹」可直接打开票夹。在「设置 → 外屏票夹」打开「显示独立桌面图标」，可从桌面单独启动。小米 MIX Flip 2 在系统「设置 → 外屏 → 应用管理」添加影见即可。普通启动图标和 `miui.fliphome.default` 都支持折叠态直达。OPPO 小应用使用 `oplus.intent.action.MINI_LAUNCHER_MAIN`，moto 使用 CLI 默认显示模式。

`CoverFlowActivity` 使用独立任务，只读本地快照，和主界面共享海报缓存。首次定位到最近已看的场次，再次进入按场次 ID 和正反面恢复。横滑切换场次，点中央海报翻票，点空白显示进度条和翻票按钮。背面返回先翻回正面，正面返回退出。票夹遵循系统息屏时间。票夹和普通放映共用背景渐变，按海报位移混合两场的底色，模糊图交叉淡化。

舞台按窗口和安全区排版。侧边有大块挖孔时，通过 `DisplayCutout` 读取镜头组的边界，在同侧剩余空间展示日期、影厅和座位。点「影见」进入同一主任务的首页，镜头旁可点「票夹」返回或点「新增」记一场电影。按钮随镜头方向换边。可用宽度不足 320 dp 时，首页收紧推荐卡、海报间距与票根尺寸，详情首屏保留片名。

在小米竖折屏的票夹中展开手机，通过场次 ID 打开主任务的详情。已有编辑表单时，等表单关闭后再接续。切屏引起的页面重建保留当前页面与编辑内容。

## 测试

连接一台模拟器或测试设备。验证返回动效时打开手势导航，把开发者选项中的「动画程序时长缩放」设为 1×。关闭动画会跳过依赖手势进度和中间帧的用例。首次进入放映时，如系统显示全屏手势说明，点「知道了」后再测键盘快捷键。

在项目目录执行

```sh
scripts/build.sh :app:connectedUitestAndroidTest
scripts/build.sh :app:lintDebug :app:assembleRelease
```

仪器测试只写 `app.yingjian.android.uitest`。`JournalTest` 覆盖离线片库、场次编辑、按月直达与无障碍焦点。`DataTest` 使用系统密钥库、文件和 Compose 表单验证导入、恢复、模型选择与下拉同步。`SyncTest` 用本机 MockWebServer 模拟条件写入、连续冲突、只读、凭据错误、切账号、前台节流、同步期间录入和远端删除。样例来自 [36 场片库](https://github.com/Cinema-Journal-App/cinema-journal-core/blob/main/docs/p1/sample.json) 和 [坐标回读样本](https://github.com/Cinema-Journal-App/cinema-journal-core/blob/main/fixtures/library_coordinates.json)。

`PredictiveBackTest` 覆盖双侧返回、中途反向、取消与提交、海报行定位、编辑和设置草稿、地图层级、翻票与对话框。逐帧检查顶栏、片名淡入淡出、票根封面的四边与裁切，以及从编辑和分享页返回时海报是否留在原位。连续开关测试从窗口坐标点击同一场次和相邻场次，验证退场期间的实际触摸响应。设备复测时，在放映页从屏幕中央滑动切片，再从边缘滑动返回。全屏时保留[系统手势](https://developer.android.com/reference/androidx/core/view/WindowInsetsControllerCompat)，票根背面先翻回海报。

```sh
scripts/build.sh :app:connectedUitestAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=app.yingjian.android.PredictiveBackTest
```

`CinemaTest` 验证同城并入、跨城同名保护、补填影院、地图与场次联动、重启、四城校正和 WebDAV 上传。地图用例覆盖面板圆角与拖动、六城标签避让、从标记起手平移、显示全部、同址分店选择、断网重试与手动校正。`SyncTest` 还会读回鸿蒙清除北京校正的密文。`uitest` 的地点查询使用固定候选，街道图与在线地点服务在 Debug 包复测。

`DiscoveryTest` 验证多条件交集、排序与详情范围、日期编辑后的滚动位置、原图筛选、手选海报优先、过期缓存、错误 Key 复测和改名。仅 `uitest` 变体将影片服务及图片请求分发到[本机样本](https://github.com/Cinema-Journal-App/cinema-journal-core/tree/main/fixtures/discovery)。Debug 与 Release 使用 `src/online` 的 OkHttp 客户端。

```sh
scripts/build.sh :app:connectedUitestAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=app.yingjian.android.DiscoveryTest
```

`TicketTest` 使用[带码样票](https://github.com/Cinema-Journal-App/cinema-journal-core/tree/main/fixtures/tickets)和 MockWebServer 检验离线识别、旋转、分享排队、剪贴板、补全、别名、遮码、逐张发送确认、拒绝后本机识别、云端失败、取消和原图重试。仅运行识票测试可将上述类名换成 `app.yingjian.android.TicketTest`。

`CoverFlowTest` 覆盖空片库、单场、已删除场次、手动翻片、翻票返回、长影厅名与入口布局、独立图标、两种首页布局、编辑中重建和冷暖启动接续。背景测试对票夹和普通放映逐帧取色，验证中间色与反向切片的落点。真机上将镜头分别朝上和朝下，在同一场次检查日期和座位是否避开镜头，再展开核对详情。可直接启动独立测试包的票夹。

```sh
adb shell am start -n app.yingjian.android.uitest/app.yingjian.android.CoverFlowActivity
```

`ReviewTest` 覆盖全部和年度统计、币种与同比、制式筛选和趋势扫查、影院与重看收藏下钻、月份未知日、六种分享图、长备注、海报上限、列表边界与按钮避让、放映时隐藏系统栏和退出后恢复、前后台计时。仅运行这组设备测试可执行

```sh
scripts/build.sh :app:connectedUitestAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=app.yingjian.android.ReviewTest
```

## 性能采样

使用 Android 12（API 31）及以上的独立测试设备，保持前台亮屏。Android 15（API 35）起另采集进程冷启动至列表可操作的时间。选择序列号后执行

```sh
adb devices
python3 scripts/measure.py "替换为测试设备序列号" --output build/measure.json
```

脚本安装 `app.yingjian.android.benchmark`，测量结束后卸载。该包使用 Release 的编译和压缩设置，只读取合成片库和样票，无网络、相机权限。1,000 场和 5,000 场各冷启动三次，记录海报墙与票根滚动、布局切换、组合搜索、年度长图的帧耗时和进程 PSS。另用系统密钥库回读测试配置，离线识别一张样票。详细口径见[内测报告](https://github.com/Cinema-Journal-App/cinema-journal-core/blob/main/docs/p1.7/README.md)。

## 系统分享与设备能力

```sh
scripts/build.sh :sender:assembleDebug :probe:assembleDebug
adb install -r probe/build/outputs/apk/debug/probe-debug.apk
adb install -r sender/build/outputs/apk/debug/sender-debug.apk
adb shell am start -n app.yingjian.android.sender/.Sender
```

开启飞行模式，在系统分享面板选「影见」，核对《星海归途》。保持表单打开，回到样票应用再分享一次，取消第一张后应自动出现下一张。单独测试底层能力时选「影见 · 设备验证」。用合成票确认两处码框、行框和票面信息，离线地图应显示 4 个点。恢复网络后点「加载 MapLibre 演示底图」。调试包可用 `adb shell run-as app.yingjian.android.probe cat files/result.json` 读取结果。验证包只使用合成样票，结果文件会包含识别文字。

[P2.0 界面与交互](https://github.com/Cinema-Journal-App/cinema-journal-core/blob/main/docs/p2.0/README.md) · [P1.7 双端内测](https://github.com/Cinema-Journal-App/cinema-journal-core/blob/main/docs/p1.7/README.md) · [P1.6 统计、分享与放映](https://github.com/Cinema-Journal-App/cinema-journal-core/blob/main/docs/p1.6/README.md) · [P1.5 影院与观影地图](https://github.com/Cinema-Journal-App/cinema-journal-core/blob/main/docs/p1.5/README.md) · [P1.4 识票与原图留档](https://github.com/Cinema-Journal-App/cinema-journal-core/blob/main/docs/p1.4/README.md) · [P1.3 查找与资料](https://github.com/Cinema-Journal-App/cinema-journal-core/blob/main/docs/p1.3/README.md) · [P1.2 数据接入与四端互通](https://github.com/Cinema-Journal-App/cinema-journal-core/blob/main/docs/p1.2/README.md) · [P1.1 离线片库与性能](https://github.com/Cinema-Journal-App/cinema-journal-core/blob/main/docs/p1.1/README.md)
