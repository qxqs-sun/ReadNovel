# ReadNovel

> 只读，不打扰。面向 Android 13 / OPPO A58x（PHJ110）的纯净本地阅读器。

ReadNovel 是一个完全离线的本地电子书阅读器：导入你自己的 TXT / EPUB，安静地读。没有广告、没有账号、没有推荐、没有统计 SDK；**Release APK 不声明任何权限，也没有联网能力**。

- 技术方案：[docs/技术方案.md](docs/技术方案.md)
- 源码仓库：[github.com/qxqs-sun/ReadNovel](https://github.com/qxqs-sun/ReadNovel)
- v1.0 实现说明：[docs/v1.0-实现说明.md](docs/v1.0-实现说明.md)
- v1.1 实现说明：[docs/v1.1-实现说明.md](docs/v1.1-实现说明.md)
- v1.2 实现说明：[docs/v1.2-实现说明.md](docs/v1.2-实现说明.md)
- PHJ110 真机验收清单：[docs/PHJ110-验收清单.md](docs/PHJ110-验收清单.md)
- 更新记录：[CHANGELOG.md](CHANGELOG.md)
- 许可证：[GPL-3.0-or-later](LICENSE)

---

## v1.2.3 已实现

| 模块 | 能力 |
|---|---|
| 导航 | 底部三页，启动默认进入 **书桌**：**书桌**（最近翻开的书，左起第一个标签）、**书房**（全部藏书，即原书架页）、**书柜**（自定义分类）；阅读页、设置页与书柜详情全屏显示 |
| 导入 | 书房右上角 `+`：系统文件选择器多选、分享给本应用、文件夹批量导入；TXT / EPUB 魔数识别；重复文件提示；失败原因可读；中断后自动清理临时文件 |
| 格式 | TXT（UTF-8 / UTF-16 LE/BE / GB18030 自动识别；章节正则；无标题自动分节；长行拆分；100 MB 级文件流式导入）；EPUB 2 / 3 重排（OPF / Spine / Nav / NCX、封面、图片、简单 CSS 子集；拒绝 DRM 加密正文） |
| 书房 | 封面（EPUB 提取或自动生成）、标题、作者、进度；网格 / 列表；按最近阅读 / 导入时间 / 书名 / 作者排序；全部 / 在读 / 未读 / 已读完筛选；删除（同时删除进度与书签） |
| 书桌 | 按最后打开时间倒序保留最近 **12** 本翻开过的书；顶部“继续阅读”大卡片（封面、作者、上次读到的摘录、进度、章节数），下面“最近翻过”网格；没有记录时有引导空状态 |
| 书柜 | 新建 / 重命名 / 删除自定义书柜（名称 1–20 字、不区分大小写去重）；一本书可同时放进多个书柜；书柜详情页可“管理书籍”批量勾选或逐本移出；书封菜单“加入书柜”可多选并就地新建书柜；内置“未分类”视图展示尚未归类的书；删除书柜不删书 |
| 阅读方式 | **上下滚动（默认）**：连续拖动/惯性滚动阅读，带右侧细滚动条；**章节切换以手动为准**——滚到章末出现“下一章”按钮、下拉到章首出现“上一章”按钮，点击才换章（滚动 / 惯性 / 下拉都不会自动跳章），换章时带 320 ms 连续滑动过渡；**左右翻页**：点击左右区域或左右滑动翻页，覆盖翻页（280 ms 缓动、边缘投影、底层渐暗，方向可调）或直接切换 |
| 阅读 | 自研 `StaticLayout` 排版；中间点击菜单；**手势标记书签**（左右翻页模式：任意位置下滑；上下滚动模式：向左滑动；同一页重复操作只提示“本页已有书签”）；上下滚动模式章末 / 章首有内嵌“下一章 / 上一章”按钮且侧边点击区可用；沉浸式全屏；**页眉右侧显示电池图标、电量百分比与时间**（充电显示闪电、≤15% 变红）；章节内页码与全书百分比；页眉页脚；目录跳转；进度滑块；自动保存阅读位置 |
| 自动翻页 | 阅读菜单一键开启；**上下滚动模式下为连续自动向下滚动**（速度 = 每 N 秒滚一屏，菜单显示“自动滚动 / 停止滚动”，页眉显示“自动滚动中”）；**左右翻页模式下每 N 秒翻一页**；页眉右侧显示自动状态（翻页模式为倒计时），屏幕底边显示进度条；间隔 / 速度 3–120 秒可调（默认 15 秒）；滚到本章末尾自动暂停并提示“已到本章末尾，点“下一章”继续”，**不会自动跳章**；点击屏幕中央 / 打开菜单、搜索、目录、排版面板时停止 |
| 排版 | 阅读方式（上下滚动 / 左右翻页）、翻页动画与覆盖方向（旧页滑出 / 新页覆盖）、自动翻页间隔；字号 12–36 sp；行距 1.2–2.2；段间距 0–1.5 em；首行缩进 0–4 em；页边距 8–40 dp；5 套主题（纸质 / 羊皮纸 / 护眼绿 / 夜间 / 纯黑）；导入 TTF / OTF 字体；应用内亮度；暖色叠加 |
| 标注 | 书签添加 / 取消 / 列表 / 跳转 / 删除 |
| 搜索 | 本书全文即时搜索（中文、英文大小写不敏感），结果跳转并**高亮命中文字** |
| 备份 | 导出 / 恢复 ZIP + JSON：书目信息、阅读进度、书签、**书柜与归类**、排版设置；不包含书籍正文；恢复时找不到原书的先建“待重新导入”占位，重新导入同一文件后自动合并进度与书签；`allowBackup=false` 且排除系统云备份 / 设备迁移；兼容 v1.0 的旧备份 |
| 纯净 | 零权限；无 `INTERNET`；无广告 / 统计 / 推送 / 崩溃上报 SDK；无 GMS 依赖；release 构建由 `verifyPureRelease` 门禁校验 |
| 无障碍 | 页面文本通过 `contentDescription` 暴露给 TalkBack；自动翻页时附“自动翻页中”状态；系统字体缩放；清晰对比度；保留系统“减弱动画”语义 |

**Release 产物**：`dist/ReadNovel-v1.2.3.apk`（versionCode 7，签名 v2，约 2.00 MB，2,098,881 字节，SHA-256 `9d8531b3c7bdb3a2e8ad58832c538dd98d2821c9fb8e8991f90e660215522625`）。历史安装包 `ReadNovel-v1.2.2.apk`、`ReadNovel-v1.2.1.apk`、`ReadNovel-v1.2.0.apk`、`ReadNovel-v1.1.1.apk`、`ReadNovel-v1.1.0.apk`、`ReadNovel-v1.0.0.apk` 仍保留在 `dist/` 中。

## 升级说明（v1.0.0 / v1.1.x / v1.2.x → v1.2.3）

- 直接覆盖安装即可保留全部书、进度、书签、书柜、排版设置：数据库版本 1 → 2 仅新增 `shelves` 与 `book_shelves` 两张表，不动旧表；v1.1.1 起（含 v1.2.0、v1.2.1、v1.2.2、v1.2.3）都没有数据库结构变化。
- 旧备份（`schemaVersion = 1`）仍可导入；v1.1 备份新增 `shelves.json`（`schemaVersion = 2`），旧版本应用无法读取新备份。
- 从 v1.0.0 升级后：原来的书架页即“书房”；“书桌”会直接显示升级前最后打开过的书（升级前从未打开过书则为空状态）；书柜为空（需要先新建）。
- v1.1.1 起应用启动默认停在“书桌”；原来在“书房”的导入、设置继续保留在“书房”右上角。
- v1.2.0 起默认阅读方式为“上下滚动”，旧版本保存的设置中没有该字段会自动采用新默认值；习惯翻页的可在“排版与主题 → 阅读方式”切回“左右翻页”。
- v1.2.1 只调整滚动模式下“章首下拉”的行为（改为回到上一章，不再加书签），设置与数据格式不变，可从 v1.2.0 直接覆盖安装。
- v1.2.2 让滚动模式跨章切换带连续滑动过渡，并把滚动模式的书签手势改为**左滑**。
- v1.2.3 把滚动模式换章改为**纯手动**：滚到章末 / 章首只显示“下一章 / 上一章”按钮，不再因滚动或下拉自动换章；滚动模式自动翻页改为连续自动向下滚动并在章末暂停。设置与数据格式不变，可从任意旧版本直接覆盖安装。

## 后续路线

- 高亮 / 批注 / 笔记导出、系统 TTS 听书（前台服务 + MediaSession）、纵向滚动模式、PDF / CBZ、自定义主题配色、FTS4 索引、详细阅读统计；
- 再往后：MOBI / AZW3（无 DRM）、FB2、固定版式 EPUB、全库搜索、`plus` 变体 WebDAV 同步。

> 这些能力没有偷偷做一半，留给后续版本；当前版本聚焦“导入 → 找书 → 阅读”的纯净闭环。

## 安装

要求 Android 8.0+（API 26+），目标 SDK 36；主力适配 OPPO A58x（PHJ110）Android 13 / ColorOS 13.0.1。

```bash
adb install -r dist/ReadNovel-v1.2.3.apk
```

或者把 APK 传到手机，用文件管理器点击安装（ColorOS 首次会提示允许安装未知来源应用）。应用包名为 `com.readnovel.app`，debug 构建使用 `.debug` 后缀，可与 release 并存。

**卸载或换机前请先导出备份**：设置 → 数据与备份 → 导出备份。系统自动备份已主动关闭；备份不包含书籍文件，请保留原始书文件。

## 使用说明

1. **书桌**（底部第一个标签，**启动默认页**）：翻开过的书会自动留在这里，最多 12 本，最近打开的在最上面。顶部大卡片直接“继续阅读”，下面的“最近翻过”网格方便在几本同时在读的小说之间切换；没有记录时可点“去书房导入 / 去书房挑一本”。
2. **书房**：全部书都在这里。右上角 `+` 选择“选择文件”（可多选）或“导入文件夹”，齿轮进入设置；也可以从文件管理器 / 微信等“分享 / 用其他应用打开”给 ReadNovel。文件夹导入会跳过不支持的格式。
3. **书柜**：在“书柜”页点右上角 `+` 或空状态按钮新建书柜；点书柜进入详情，点右上角 `+` 勾选要放进来的书；在书房 / 书桌 / 书柜详情里点书封右上角 `⋮` → “加入书柜”可以给单本书勾选多个书柜或就地新建；点书柜卡片右上角 `⋮` 可重命名或删除书柜（书不会被删）。尚未放进任何书柜的书会出现在“未分类”卡片里。
4. **上下滚动阅读（默认）**：上下拖动正文即可连续滚动，松手有惯性；右侧有细滚动条。**换章是手动的**：滚到一章末尾继续上拉，底部会出现“下一章”按钮，点击后平滑滚入下一章；在章首继续下拉，顶部会出现“上一章”按钮，点击后平滑滚回上一章末尾。滚动、惯性、快速上拉 / 下拉都**不会**自动跳章。**向左滑动给当前页加书签**（向右滑与上下拖动不触发）。点右侧 / 左侧区域会向下 / 向上平滑滚一屏，点中间呼出菜单。页眉右侧显示电池电量与时间。
5. **左右翻页**：在“排版与主题 → 阅读方式”切到“左右翻页”。点屏幕左 / 右侧翻页，左滑下一页、右滑上一页；**向下滑动可给当前页加书签**（向上滑动不翻页）。菜单底部滑块可在全书范围跳转。
6. **翻页动画方向**：“排版与主题 → 覆盖方向”可切换——默认“旧页滑出”（前进时当前页沿阅读方向向左滑走，露出下一页；后退时上一页从左侧滑入），也可改为“新页覆盖”（前进时下一页从右侧覆盖到当前页上）。另有“无动画”开关。
7. **自动翻页**：阅读时点屏幕中央 → 菜单里点“自动翻页”即开始（菜单会自动收起）；滚动模式每 N 秒平滑向下滚一屏，翻页模式每 N 秒翻一页；页眉右侧以强调色显示“自动翻页 Ns”（右边仍是电池与时间），屏幕最底边有倒计时细条；点一下屏幕中央打开菜单即暂停。间隔在“排版与主题 → 自动翻页间隔”里调整（3–120 秒）。
8. **菜单**：返回、书签、目录（含书签页签）、搜索本书、排版与主题、自动翻页、进度滑块。
9. **排版**：阅读方式、翻页动画与方向、自动翻页间隔、字号、行距、段间距、缩进、页边距、主题、字体、亮度、暖色均在“排版与主题”面板里即时生效并自动保存。
10. **占位书籍**：从备份恢复但本机没有原文件的书会标为“待导入原书”，点击后重新导入同一文件即可恢复进度和书签。

## 纯净与权限

`app/src/main/AndroidManifest.xml` 中没有任何 `<uses-permission>`；仅移除了 AndroidX Core 自动合入的签名级动态广播权限。没有 `<queries>`、没有 Service、没有静态广播接收器。唯一的导出组件是 `MainActivity`，以及 AndroidX ProfileInstaller 自带、受 `android.permission.DUMP`（系统签名级）保护的 `ProfileInstallReceiver`。

```bash
./gradlew :app:verifyPureRelease
```

门禁会检查：

- 合并后 Release Manifest：零 `uses-permission` / `permission` / `<queries>`；`allowBackup=false`；`usesCleartextTraffic=false`；非 debuggable；导出组件仅允许 `MainActivity` + DUMP 保护的 `ProfileInstallReceiver`；
- Release 依赖图：不得出现 Firebase / GMS / 广告 / 统计 / 推送 / OkHttp / Retrofit / ExoPlayer / Media3 等；
- 实际 APK：体积 ≤ 12 MiB；原生 `.so` 仅允许 AndroidX 自带的 `libandroidx.graphics.path.so` 与 `libdatastore_shared_counter.so`。

当前基线（2026-12-30，v1.2.3）：

```text
verifyPureRelease OK: zero permissions, zero <queries>, allowBackup=false,
exportedComponents=2, APK=2098881 bytes, no forbidden SDKs/native libs
```

## 从源码构建

环境：JDK 17、Android SDK Platform 36、Build-Tools 36.0.0。Gradle Wrapper 已附带（`gradle-wrapper.properties` 指向腾讯镜像并带 SHA-256 校验；如网络可直连官方源可自行替换）。

```bash
git clone https://github.com/qxqs-sun/ReadNovel.git
cd ReadNovel

# 1. 安装 SDK 组件（若尚未安装）
sdkmanager "platforms;android-36" "build-tools;36.0.0" "platform-tools"

# 2. 写 local.properties（或设置 ANDROID_HOME）
#    sdk.dir=/path/to/android-sdk

# 3. Debug 构建 + 测试
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest

# 4. 配置签名（release 必须，否则产出未签名 APK）
#    在仓库根目录创建 keystore.properties：
#      storeFile=keystore/your-release.jks
#      storePassword=...
#      keyAlias=...
#      keyPassword=...
./gradlew :app:assembleRelease :app:verifyPureRelease
```

- `keystore.properties` 与 `keystore/` 已在 `.gitignore` 中，**不要**提交签名密钥。`dist/` 中的 APK 使用本地生成的测试发布密钥签名；如果你要长期维护这个应用，请换成你自己的密钥并妥善离线备份（丢失密钥将无法覆盖升级）。
- Robolectric 测试在 Windows 上使用 `SQLiteMode.LEGACY` 运行；`robolectric-deps/` 可放置离线 `android-all-instrumented-13-robolectric-9030017-i7.jar` 以规避 Maven Central 下载缓慢，该目录已被忽略。CI（Linux）会按 Robolectric 默认方式自动下载。
- 如果 Windows 用户名包含中文，Gradle 测试 worker 的 `@argfile` 可能因编码问题无法启动；把 `GRADLE_USER_HOME` 指向纯英文路径（例如 `F:/gradle-home`）即可，本项目开发环境即如此运行。
- Compose 的 `AlertDialog` 内不要用 `fillMaxWidth()` 的 `OutlinedTextField`（会触发无限测量）；对话框里的输入框使用固定宽度（如 248 dp），否则界面会卡死，详见 `docs/v1.1-实现说明.md`。

## 测试

当前共 **33** 个测试：

| 测试 | 数量 | 覆盖 |
|---|---|---|
| `TxtParserTest` | 7 | 编码识别（UTF-8 / GB18030 / UTF-16LE）、章节切分、合成分节、前言、长行拆分、规范化文本 |
| `EpubParserTest` | 4 | OPF / Spine / Nav / NCX、封面（含嵌套 OPF）、CSS 简单规则、隐藏元素、图片 / 表格 / 列表、字体混淆 vs 正文加密、损坏 ZIP |
| `PaginationTest`（Robolectric） | 3 | 分页结构不变量（行不丢不重、页面不超高）、偏移映射、空章节 |
| `RepositoryTest`（Robolectric） | 1 | 章节文件读写、Room 提交、中文 / 英文大小写不敏感搜索、DataStore 设置更新 |
| `MigrationTest`（Robolectric） | 1 | 手工构造的 v1 数据库经 `MIGRATION_1_2` 升级到 v2：旧书 / 章节 / 进度 / 书签保留，新书柜表可用 |
| `ShelfRepositoryTest`（Robolectric） | 2 | 书柜创建 / 重命名 / 删除、名称校验、去重、多对多归类、`observeLibrary` 携带归类、删除级联；ZIP 备份导出 / 恢复书柜与归类 |
| `AppSmokeTest`（Robolectric + Compose） | 1 | 启动默认停在书桌并显示空状态引导、切换书房 / 书柜、进入设置页、文案与权限承诺 |
| `ShelfFlowTest`（Robolectric + Compose） | 1 | 书桌按打开时间排序且不显示未打开的书；新建书柜、重名拦截、书柜详情添加书籍、返回列表计数、“未分类”提示、书房书籍菜单“加入书柜”多选归类、全部归类后“未分类”清空 |
| `ReaderFlowTest`（Robolectric + Compose） | 9 | 从书房打开书、页面中央点击呼出菜单、目录跳章并落盘进度、左右点击区翻页、翻页模式上滑不翻页/下滑标记书签、上下滚动模式章首下拉只揭示“上一章”按钮且不自动换章、点击“上一章”按钮手动返回、滚到章末不自动换章且点击“下一章”按钮才进入下一章、滚动模式左滑标记书签（重复不重复添加、不滚动内容）、书内搜索跳转、书签增删、排版设置持久化、自动翻页在翻页模式翻页与滚动模式连续自动滚动并在章末暂停不跳章 |
| `ReaderPageViewTest`（Robolectric） | 4 | 页眉电量（充电 / 低电 / 未知）、自动翻页指示、长标题省略、旧页滑出 / 新页覆盖两种方向的前进与后退动画帧、无动画切换、滚动模式绘制；翻页模式触摸（点击区、左右滑动、下滑书签、上滑忽略）；滚动模式手势（左滑书签、右滑忽略、拖动换页、章首下拉只揭示“上一章”面板、滚动到底只揭示“下一章”面板且不触发回调、点击两个面板按钮才触发手动换章）；滚动模式跨章过渡（前进 / 后退各帧绘制、同章重排不触发、触摸中断） |

像素级断行、自动翻页的真实节拍与真机性能（首屏、翻页帧率、PSS、耗电、ColorOS 后台行为）**尚未在 PHJ110 实机上测量**——请在真机上按 [docs/PHJ110-验收清单.md](docs/PHJ110-验收清单.md) 走一遍。本环境没有可用的硬件加速模拟器与连接的实机，这一点在实现说明中有记录。

## 项目结构

```text
app/src/main/java/com/readnovel/app/
├── ReadNovelApp.kt            Application + AppContainer（手写依赖装配）
├── MainActivity.kt            单 Activity、edge-to-edge、分享 / 打开 Intent 入口
├── core/model/                纯 Kotlin 模型：IR、ReadingSettings（含自动翻页间隔）、主题、书柜、搜索命中
├── core/util/                 文本规范化、SHA-256、摘录、文件名处理
├── format/                    TxtParser、EpubParser（含受限 CSS 解析与安全上限）
├── data/
│   ├── db/                    Room Entity / DAO / AppDatabase（WAL；v2 含 shelves、book_shelves 与 MIGRATION_1_2）
│   ├── LibraryRepository.kt   书房查询、章节 IR 读写、进度、书签、搜索、书柜与归类
│   ├── BookImporter.kt        私有目录复制、解析、原子提交、占位书合并
│   ├── ImportManager.kt       导入队列与汇总提示
│   ├── BackupManager.kt       ZIP + JSON 备份 / 恢复（含书柜，兼容旧备份）
│   ├── SettingsRepository.kt  DataStore 设置
│   └── FontManager.kt         字体导入与加载
├── reader/
│   ├── Pagination.kt          StaticLayout 分页、几何与 ReaderStyle
│   ├── ReaderPageView.kt      自定义绘制 View（正文、插图、书签标记、搜索高亮、连续滚动 / 翻页两种模式、跨章连续滚动过渡、左滑书签手势、带阴影的两种方向翻页动画、自动翻页指示、页眉电量）
│   ├── ReaderStyleFactory.kt  设置 → 绘制参数唯一映射
│   └── ReaderViewModel.kt     阅读会话：定位、重排、翻页 / 滚动换页、进度、书签（含下滑手势）、搜索、自动翻页计时、消息
└── ui/                        Compose 界面
    ├── AppNav.kt              路由与底部导航（书桌 / 书房 / 书柜，默认书桌）
    ├── LibraryScreen.kt       书房
    ├── DeskScreen.kt          书桌（最近阅读）
    ├── ShelvesScreen.kt       书柜列表
    ├── ShelfDetailScreen.kt   书柜详情与管理书籍
    ├── BookWidgets.kt         封面卡片、列表行、书籍菜单、加入书柜 / 书柜命名等对话框
    ├── ReaderScreen.kt        阅读页、菜单、目录 / 书签、排版与主题、搜索
    ├── SettingsScreen.kt      设置、备份、许可
    └── theme/Theme.kt         应用主题
```

## 许可证

ReadNovel 以 **GNU General Public License v3.0 or later** 发布。你可以自由使用、研究、修改和再分发；再分发修改版本时须以相同许可开放源代码。详见 [LICENSE](LICENSE) 与 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。

本应用不包含任何书籍内容或书源。请只导入你合法拥有的文件，并遵守你所在地区的版权法律。
