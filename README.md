# ReadNovel

> 只读，不打扰。面向 Android 13 / OPPO A58x（PHJ110）的纯净本地阅读器。

ReadNovel 是一个完全离线的本地电子书阅读器：导入你自己的 TXT / EPUB，安静地读。没有广告、没有账号、没有推荐、没有统计 SDK；**v1.0 的 Release APK 不声明任何权限，也没有联网能力**。

- 技术方案：[docs/技术方案.md](docs/技术方案.md)
- v1.0 实现说明与偏差：[docs/v1.0-实现说明.md](docs/v1.0-实现说明.md)
- PHJ110 真机验收清单：[docs/PHJ110-验收清单.md](docs/PHJ110-验收清单.md)
- 更新记录：[CHANGELOG.md](CHANGELOG.md)
- 许可证：[GPL-3.0-or-later](LICENSE)

---

## v1.0.0 已实现

| 模块 | 能力 |
|---|---|
| 导入 | 系统文件选择器多选、分享给本应用、文件夹批量导入；TXT / EPUB 魔数识别；重复文件提示；失败原因可读；中断后自动清理临时文件 |
| 格式 | TXT（UTF-8 / UTF-16 LE/BE / GB18030 自动识别；章节正则；无标题自动分节；长行拆分；100 MB 级文件流式导入）；EPUB 2 / 3 重排（OPF / Spine / Nav / NCX、封面、图片、简单 CSS 子集；拒绝 DRM 加密正文） |
| 书架 | 封面（EPUB 提取或自动生成）、标题、作者、进度；网格 / 列表；按最近阅读 / 导入时间 / 书名 / 作者排序；全部 / 在读 / 未读 / 已读完筛选；删除（同时删除进度与书签） |
| 阅读 | 自研 `StaticLayout` 分页；覆盖翻页 / 无动画；左右点击区翻页、水平滑动、中间点击菜单；沉浸式全屏；章节内页码与全书百分比；页眉页脚；目录跳转；进度滑块；自动保存阅读位置 |
| 排版 | 字号 12–36 sp；行距 1.2–2.2；段间距 0–1.5 em；首行缩进 0–4 em；页边距 8–40 dp；5 套主题（纸质 / 羊皮纸 / 护眼绿 / 夜间 / 纯黑）；导入 TTF / OTF 字体；应用内亮度；暖色叠加 |
| 标注 | 书签添加 / 取消 / 列表 / 跳转 / 删除 |
| 搜索 | 本书全文即时搜索（中文、英文大小写不敏感），结果跳转并**高亮命中文字** |
| 备份 | 导出 / 恢复 ZIP + JSON：书目信息、阅读进度、书签、排版设置；不包含书籍正文；恢复时找不到原书的先建“待重新导入”占位，重新导入同一文件后自动合并进度与书签；`allowBackup=false` 且排除系统云备份 / 设备迁移 |
| 纯净 | 零权限；无 `INTERNET`；无广告 / 统计 / 推送 / 崩溃上报 SDK；无 GMS 依赖；release 构建由 `verifyPureRelease` 门禁校验 |
| 无障碍 | 页面文本通过 `contentDescription` 暴露给 TalkBack；系统字体缩放；清晰对比度；保留系统“减弱动画”语义（ValueAnimator 遵循系统动画缩放） |

**Release 产物**：`dist/ReadNovel-v1.0.0.apk`（签名 v2，约 1.94 MB）。哈希见 `dist/ReadNovel-v1.0.0.apk.sha256`。

## v1.0.0 未包含（路线图）

- **v1.1**：高亮 / 批注 / 笔记导出、系统 TTS 听书（前台服务 + MediaSession）、纵向滚动模式、PDF / CBZ、自定义分组、自定义主题配色、FTS4 索引、详细阅读统计；
- **v1.2**：MOBI / AZW3（无 DRM）、FB2、固定版式 EPUB、全库搜索、`plus` 变体 WebDAV 同步。

> v1.0 聚焦“可长期使用的最小纯净闭环”：导入、书架、排版、分页、目录、进度、书签、搜索、备份。PDF / TTS / 批注没有偷偷做一半，留给 v1.1。

## 安装

要求 Android 8.0+（API 26+），目标 SDK 36；主力适配 OPPO A58x（PHJ110）Android 13 / ColorOS 13.0.1。

```bash
adb install -r dist/ReadNovel-v1.0.0.apk
```

或者把 APK 传到手机，用文件管理器点击安装（ColorOS 首次会提示允许安装未知来源应用）。应用包名为 `com.readnovel.app`，debug 构建使用 `.debug` 后缀，可与 release 并存。

**卸载或换机前请先导出备份**：设置 → 数据与备份 → 导出备份。系统自动备份已主动关闭；备份不包含书籍文件，请保留原始书文件。

## 使用说明

1. **导入**：书架右上角 `+` 菜单选择“选择文件”（可多选）或“导入文件夹”；也可以从文件管理器 / 微信等“分享 / 用其他应用打开”给 ReadNovel。文件夹导入会跳过不支持的格式。
2. **阅读**：点屏幕左 / 右侧翻页，中间呼出菜单；水平滑动也可翻页；菜单底部滑块可在全书范围跳转。
3. **菜单**：返回、书签、目录（含书签页签）、搜索本书、排版与主题、进度滑块。
4. **排版**：字号、行距、段间距、缩进、页边距、主题、翻页动画、字体、亮度、暖色均在“排版与主题”面板里即时生效并自动保存。
5. **占位书籍**：从备份恢复但本机没有原文件的书会标为“待导入原书”，点击后重新导入同一文件即可恢复进度和书签。

## 纯净与权限

`app/src/main/AndroidManifest.xml` 中没有任何 `<uses-permission>`；仅移除了 AndroidX Core 自动合入的签名级动态广播权限。没有 `<queries>`、没有 Service、没有静态广播接收器。唯一的导出组件是 `MainActivity`，以及 AndroidX ProfileInstaller 自带、受 `android.permission.DUMP`（系统签名级）保护的 `ProfileInstallReceiver`。

```bash
./gradlew :app:verifyPureRelease
```

门禁会检查：

- 合并后 Release Manifest：零 `uses-permission` / `permission` / `<queries>`；`allowBackup=false`；`usesCleartextTraffic=false`；非 debuggable；导出组件仅允许 `MainActivity` + DUMP 保护的 `ProfileInstallReceiver`；
- Release 依赖图：不得出现 Firebase / GMS / 广告 / 统计 / 推送 / OkHttp / Retrofit / ExoPlayer / Media3 等；
- 实际 APK：体积 ≤ 12 MiB；原生 `.so` 仅允许 AndroidX 自带的 `libandroidx.graphics.path.so` 与 `libdatastore_shared_counter.so`。

当前基线（2026-12-28）：

```text
verifyPureRelease OK: zero permissions, zero <queries>, allowBackup=false,
exportedComponents=2, APK=2029521 bytes, no forbidden SDKs/native libs
```

## 从源码构建

环境：JDK 17、Android SDK Platform 36、Build-Tools 36.0.0。Gradle Wrapper 已附带（`gradle-wrapper.properties` 指向腾讯镜像并带 SHA-256 校验；如网络可直连官方源可自行替换）。

```bash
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

- `keystore.properties` 与 `keystore/` 已在 `.gitignore` 中，**不要**提交签名密钥。`dist/` 中的 v1.0.0 APK 使用本地生成的测试发布密钥签名；如果你要长期维护这个应用，请换成你自己的密钥并妥善离线备份（丢失密钥将无法覆盖升级）。
- Robolectric 测试在 Windows 上使用 `SQLiteMode.LEGACY` 运行；`robolectric-deps/` 可放置离线 `android-all-instrumented-13-robolectric-9030017-i7.jar` 以规避 Maven Central 下载缓慢，该目录已被忽略。CI（Linux）会按 Robolectric 默认方式自动下载。
- 如果 Windows 用户名包含中文，Gradle 测试 worker 的 `@argfile` 可能因编码问题无法启动；把 `GRADLE_USER_HOME` 指向纯英文路径（例如 `F:/gradle-home`）即可，本项目开发环境即如此运行。

## 测试

当前共 **20** 个测试：

| 测试 | 数量 | 覆盖 |
|---|---|---|
| `TxtParserTest` | 7 | 编码识别（UTF-8 / GB18030 / UTF-16LE）、章节切分、合成分节、前言、长行拆分、规范化文本 |
| `EpubParserTest` | 4 | OPF / Spine / Nav / NCX、封面（含嵌套 OPF）、CSS 简单规则、隐藏元素、图片 / 表格 / 列表、字体混淆 vs 正文加密、损坏 ZIP |
| `PaginationTest`（Robolectric） | 3 | 分页结构不变量（行不丢不重、页面不超高）、偏移映射、空章节 |
| `RepositoryTest`（Robolectric） | 1 | 章节文件读写、Room 提交、中文 / 英文大小写不敏感搜索、DataStore 设置更新 |
| `AppSmokeTest`（Robolectric + Compose） | 1 | 启动、空书架、进入设置页、文案与权限承诺 |
| `ReaderFlowTest`（Robolectric + Compose） | 4 | 打开书、页面中央点击呼出菜单、目录跳章并落盘进度、左右点击区翻页、书内搜索跳转、书签增删、排版设置持久化 |

像素级断行与真机性能（首屏、翻页帧率、PSS、耗电、ColorOS 后台行为）**尚未在 PHJ110 实机上测量**——请在真机上按 [docs/PHJ110-验收清单.md](docs/PHJ110-验收清单.md) 走一遍。本环境没有可用的硬件加速模拟器与连接的实机，这一点在 `docs/v1.0-实现说明.md` 中有记录。

## 项目结构

```text
app/src/main/java/com/readnovel/app/
├── ReadNovelApp.kt            Application + AppContainer（手写依赖装配）
├── MainActivity.kt            单 Activity、edge-to-edge、分享 / 打开 Intent 入口
├── core/model/                纯 Kotlin 模型：IR、Locator 概念、ReadingSettings、主题、搜索命中
├── core/util/                 文本规范化、SHA-256、摘录、文件名处理
├── format/                    TxtParser、EpubParser（含受限 CSS 解析与安全上限）
├── data/
│   ├── db/                    Room Entity / DAO / AppDatabase（WAL）
│   ├── LibraryRepository.kt   书架、章节 IR 读写、进度、书签、搜索
│   ├── BookImporter.kt        私有目录复制、解析、原子提交、占位书合并
│   ├── ImportManager.kt       导入队列与汇总提示
│   ├── BackupManager.kt       ZIP + JSON 备份 / 恢复
│   ├── SettingsRepository.kt  DataStore 设置
│   └── FontManager.kt         字体导入与加载
├── reader/
│   ├── Pagination.kt          StaticLayout 分页、几何与 ReaderStyle
│   ├── ReaderPageView.kt      自定义绘制 View（正文、插图、书签标记、搜索高亮、覆盖翻页动画）
│   ├── ReaderStyleFactory.kt  设置 → 绘制参数唯一映射
│   └── ReaderViewModel.kt     阅读会话：定位、重排、翻页、进度、书签、搜索、消息
└── ui/                        Compose 界面：书架、阅读器、设置、主题、组件
```

## 许可证

ReadNovel 以 **GNU General Public License v3.0 or later** 发布。你可以自由使用、研究、修改和再分发；再分发修改版本时须以相同许可开放源代码。详见 [LICENSE](LICENSE) 与 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。

本应用不包含任何书籍内容或书源。请只导入你合法拥有的文件，并遵守你所在地区的版权法律。
