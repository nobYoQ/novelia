# 测试与验收

[质量目录](README.md) · [文档首页](../README.md)

按改动选择验证层次。纯逻辑用 JVM 测试，Android 生命周期和排版用设备测试，服务端兼容用显式联调。[Preview APK](../../.github/workflows/preview-apk.yml) 自动构建 Release 预览包及其依赖的 Go 单元测试，包含 AGP 内置的致命问题 Lint 检查，不运行 JVM 单元测试、完整 Lint 或设备测试。PR 需要写明实际运行结果，不能把测试文件存在或默认跳过当成通过。

## 常用命令

以下在仓库根目录的 PowerShell 7 执行，环境见[构建指南](../development/getting-started.md)。

```powershell
# Debug 构建、JVM 单元测试、Lint，并归档 APK
./scripts/build-debug.ps1 -Verify

# Release 构建、JVM 单元测试和 Lint。未签名 APK 不能直接安装
./scripts/build-release.ps1 -Unsigned -Verify

# 持有项目共用预览签名时可改用此命令，构建会校验证书指纹
./scripts/build-release.ps1 -Verify

# 聚焦一个逻辑测试
./build.ps1 -Tasks @(':app:testDebugUnitTest', '--tests', 'cc.novelia.app.data.network.ApiContractTest')

# Go 原生包及本地解析器依赖测试
./build.ps1 -Tasks @(':app:testEchNative')
```

`-Verify` 不运行设备测试。修改依赖、资源、序列化、反射、混淆或发行配置时需要 Release 检查。普通构建可能首次下载工具/依赖，已有完整缓存时才加 `-Offline`。

验证 Preview 覆盖升级时，在专用设备上用旧版保存一本本地书和阅读进度，再用 `adb -s $serial install -r $apk` 覆盖安装同签名的 **Release** 包。从桌面图标冷启动，等加载页退出并确认书架仍可操作，再打开原章节、返回并重新冷启动。仅凭安装成功或启动命令返回 `Status: ok` 无法排除加载后闪退。若遇到 `VerifyError`，用该次发布的 `Novelia-preview-mapping.zip` 还原崩溃栈，并在映射里核对报错方法。R8 可能将多个源文件的方法合并到同一个类中。

| 报告 | 位置 |
| --- | --- |
| JVM HTML / XML | `app/build/reports/tests/testDebugUnitTest/` / `app/build/test-results/testDebugUnitTest/` |
| Lint | `app/build/reports/lint-results-debug.html` |
| Gradle 设备报告 | `app/build/reports/androidTests/connected/` |
| 脚本日志 | `outputs/logs/` |

Release 报告对应替换变体名。警告、失败和跳过分别记录。

## 按功能选测试

下表省略统一前缀 `cc.novelia.app.`，类名以各文件 package 为准。

| 修改范围 | JVM 入口 |
| --- | --- |
| 请求、账号和书源 | `data.network.ApiContractTest`、`data.auth.SessionIsolationTest`、`data.network.BookSourceTest` |
| ECH 和日志 | `data.network.EchInterceptorTest`、`EchApiContractTest`、`EchDiagnosticsTest`、`NetworkLoggingTest`（后三者也在 data.network） |
| 网络切换与请求代次 | `data.network.NetworkChangesTest`、`NetworkConnectionsTest`；Go `network_test.go` |
| 网络恢复、预算和代理 | `data.network.RequestRecoveryTest`、`RequestRecoveryApiTest`、`SystemEchProxyTest`；Go `proxy_test.go`、`connect_test.go`、解析器 `resolver_transport_test.go` |
| 下载中断与范围校验 | `files.downloads.ResumableDownloadTest`、`DownloadFilesTest` |
| 论坛协议与回复 | `data.community.ForumApiContractTest`、`ForumAccountApiTest`、`ForumBlacklistApiTest`、`ForumCommunityRulesTest`、`ForumRulesTest`、`ForumReplyPageCacheTest`（均在 data.community） |
| 原站队列 | `data.sync.CloudMutationQueueTest`、`CloudSyncPolicyTest`、`BoundCloudSyncTest`（均在 data.sync） |
| WebDAV | `data.webdav.WebDavMergeTest`、`WebDavProjectionTest`、`WebDavExchangeTest`、`WebDavClientTest`（均在 data.webdav） |
| 持久化和恢复 | `data.storage.StatePersistenceTest`、`data.storage.LibraryStateCodecTest`、`data.backup.LibraryBackupTest` |
| 边缘工具栏偏好、同步与定位 | `ui.toolbar.EdgeToolbarSettingsTest`、`ui.toolbar.EdgeToolbarGeometryTest` |
| 贴纸集映射、导入、草稿与保存 | `ui.feedback.StickerPacksTest`、`data.stickers.StickerPackStoreTest`、`data.stickers.StickerImageAssignmentTest`、`data.model.StickerPackSettingsTest`、`data.storage.LibraryStateCodecTest` |
| 导入、下载、导出 | `files.FileImportRegressionTest`、`files.importing.DocumentImportBatchTest`、`files.importing.DocumentImportNameTest`、`files.downloads.DownloadFilesTest`、`files.exporting.PendingExportFilesTest` |
| 阅读投影、分页、定位 | `reader.ReaderProjectionTest`、`reader.ReaderExactSearchTest`、`reader.StaticPaginationTest`、`ui.reader.ReaderChapterLoadTest` |
| 角色速查与词条助手 | `reader.ReferenceSearchTest`、`reader.ReferenceTimelineTest`、`reader.ReferenceAi*Test`、`reader.InlineReferenceIndexTest`、`data.referenceai.ReferenceAiClientTest`，设备测试见 `ui.reader.ReferenceAiUiTest`、`ui.reader.ReferenceAiReviewUiTest` 和 `ReaderAdaptiveUiTest.swipingDownKeepsAiRunningAndRestoresTheSameReviewFromBothEntrances` |
| EPUB 注音、强调、脚注与文字范围 | `files.EpubInlineTest`、`reader.InlinePreparationTest`、`data.storage.LocalEpubReadingTest` |
| 位置、历史、更新 | `data.library.ReadingProgressUpdatesTest`、`AutomaticReadingStatusTest`、`data.webdav.ReadingStatusSyncTest`、`data.storage.LocalReadingProgressTest`、`data.updates.BookUpdateStateTest` |
| 应用版本与下载 | `data.appupdate.AppReleaseTest`、`AppReleaseDownloadCoordinatorTest`、`AppUpdateSettingsTest`（均在 data.appupdate） |
| 搜索和标签 | `data.catalog.SearchExpressionBoundaryTest`、`NovelLocalFilterTest`、`KeywordLibraryTest`、`SavedSearchPresetTest`（均在 data.catalog） |
| Markdown 和草稿 | `ui.markdown.SiteMarkdownTest`、`data.markdown.MarkdownLinkPasteTest`、`ui.markdown.EditorStateRegressionTest`、`ui.community.ArticleDraftsTest` |
| 旧 Worker 兼容 | `data.compat.LegacyWorkerCompatibilityTest` |

完整文件在 [JVM 测试目录](../../app/src/test/java/cc/novelia/app)。新用例应复现真实故障或保护不变量，例如换号后旧响应不能写回、损坏备份不能覆盖资料、重排后定位同一原文段。

## 设备测试

部分测试修改应用书架、设置、草稿、Cookie 或文件，使用专用模拟器/设备。先确认序列号，再选择相关类：

```powershell
adb devices
$env:ANDROID_SERIAL = '<专用测试设备序列号>'
./build.ps1 -Tasks @(':app:connectedDebugAndroidTest', '-Pandroid.testInstrumentationRunnerArguments.class=cc.novelia.app.ui.reader.AppFlowTest')
```

全量任务为 `:app:connectedDebugAndroidTest`，包含较耗时的场景；只编译测试包用 `:app:assembleDebugAndroidTest`。编译成功不代表设备测试已运行。

设备测试按 [ui](../../app/src/androidTest/java/cc/novelia/app/ui)、[data](../../app/src/androidTest/java/cc/novelia/app/data)、[files](../../app/src/androidTest/java/cc/novelia/app/files)、[integration](../../app/src/androidTest/java/cc/novelia/app/integration) 和 [performance](../../app/src/androidTest/java/cc/novelia/app/performance) 等职责组织。重点入口包括：

- 导航和双栏：`RootNavigationTest`、`AdaptiveLibraryTest`。
- 边缘工具栏：`EdgeToolbarTest`，覆盖闲置后单击展开、拖动保存、跨页面及临时隐藏时保留位置和闲置计时、显隐中间帧与快速反向切换、静态模式即时显隐、电子纸松手定位和拖动取消；`ReaderToolbarOverlayTest` 额外验证阅读菜单、系统状态栏和历史页切换不挪动圆点，以及单书电子纸设置对工具栏显隐和拖动的作用。
- 正文和手势：`ReaderAdaptiveUiTest`、`ReaderToolbarOverlayTest`、`ReaderTapNavigationTest`、`ReaderSpacingTest`；位置恢复与阅读返回另看 `ReadingContinuityUiTest`、`ReaderCompletionFlowTest`。阅读器组件拆分仍需覆盖工具栏开关不改变正文视口、滚动/分页互换保留锚点、后台再前台及段落测量。
- 夜间阅读和亮度：JVM `data.model.ReaderNightSettingsTest`、`data.webdav.ReaderNightSyncTest` 及 `data.backup.LibraryBackupTest` 覆盖普通配置隔离、重置、备份和同步兼容；设备 `ReaderNightPreferencesTest`、`RowPagedReaderUiTest` 覆盖常用页入口、重置撤销、主题切换保留面板、弹窗亮度恢复及字距重排。光线感应需在支持光线传感器的真机上检查明暗环境切换、短暂遮挡、后台恢复和亮度上下限；无传感器设备应显示固定亮度回退提示。
- 论坛与编辑：`ForumEditorUiTest`、`ForumAccountUiTest`、`ForumCommentThreadTest`、`ForumLayoutUiTest`、`EditorDraftLifecycleTest`；原生链接粘贴与撤销另见 `ui.markdown.MarkdownLinkPasteTest`。
- 会话：`NativeLoginSessionTest`、`MirrorSessionTest`、`ForumMirrorSessionTest`、`ForumSessionIsolationTest`、`ForumSharedAuthTest`；原生登录界面另见 `integration.AuthPageTest`、`ui.account.ForumMirrorLoginTest` 和 `ui.settings.BookSourceNavigationTest`。
- Android 平台解析：`ForumCommunityRulesParserAndroidTest`。
- 文件/恢复：`BookExportUiTest`、`LibraryBackupFlowTest`、`files.downloads.BookFileActionsTest`、`files.importing.DownloadImportCleanupTest`；书架移除时的持久化清理仍由 `data.storage.ShelfCopyCleanupTest` 覆盖。
- 系统文件打开与分享：`files.importing.SharedDocumentIntentsTest` 检查“打开方式”、分享菜单的类型匹配、网页深链隔离和附件读取；`ui.shelf.SharedDocumentImportTest` 检查冷启动、运行中再次打开或分享、ClipData 多文件、旋转恢复、重复文件和不支持格式。可以使用 `-PisolatedLibraryTests=true` 构建独立测试包。
- 不限时朗读：`SpeechSleepTimerTest` 验证定时切换、旧设置兼容与备份恢复，`ReaderAnnotationSyncTest` 验证设置同步。设备测试 `ReaderSpeechControlsTest` 检查“不限时”入口，真实 TTS 的长时间播放仍需设备验收。
- 自定义缩进：`ReaderIndentTest` 验证自定义格数的搜索/进度锚点、旧设置兼容与备份恢复，`ReaderAnnotationSyncTest` 验证设置同步。设备测试 `ReaderIndentPreferenceTest` 检查输入校验和分页文本。
- 静态交互：`EInkReaderFlowTest`、`ReducedMotionSheetTest`、`PanelSessionTest`。`EInkReaderFlowTest` 同时覆盖物理按键、滚动/分页锚点互换、搜索与重新进入阅读；离开阅读器后按现有“阅读与朗读”“外观与操作”分类检查设置。
- 贴纸集：`ui.settings.StickerPackPickerTest` 检查候选集切换与未知 ID 回退；`ui.settings.StickerPackEditorTest` 检查编辑输入恢复、必需常态图和保存；`ui.settings.StickerPackLayoutTest` 走通列表、预览、图片操作面板、名称、选色和保存路径，检查长名称与窄屏大字号，并保存浅色、深色和电子纸布局截图；`data.stickers.StickerPackImagesTest` 检查真实图片校验、导出再导入和损坏图片拒绝；`ui.feedback.StickerPackRenderingTest` 检查已显示的插画、默认封面、动态icon和提示随贴纸集即时刷新。原有动效与静态模式另见 `StickerCompanionTest`、`StickerFallbackTest`。
- 收藏夹列表：`ShelfBatchUiTest` 使用 40 个自建收藏夹检查普通滚动和电子纸翻屏。
- 独立阅读配置：`ReaderPreferencesTest` 检查两套完整阅读配置的切换、旧数据兼容和备份恢复；`WebDavProjectionTest` 检查模式配置同步、冲突处理及本机字体保留。
- 点击分区浮层：`ReaderToolbarOverlayTest` 检查普通分页、电子纸分页和连续滚动下，分区编辑与教程不叠显阅读控件，关闭后恢复布局及位置。
- EPUB 富文本：`ReaderEpubInlineTest` 检查三个独立开关及重开保留、不同字号下的注音行高、分页底文完整性、脚注坐标命中、两种模式中点击脚注不翻页、关闭脚注恢复普通点击及长按选择，输出 `epub-preferences.png`、`epub-inline-*.png` 和 `epub-footnote-*.png` 供视觉验收。
- 设置分类转场：`SettingsMotionTest` 覆盖七个分类的进入/返回中间帧、快速系统返回、电子纸与减少动效直接切换、途中关闭动画及保留滚动位置；`SettingsCategoriesTest` 验证分类、评论/收藏过滤开关的独立性与重建恢复。评论状态过滤另见 `CommentVisibilityTest`、`ForumCommentThreadTest`，收藏过滤与迁移见 `BookVisibilityTest`、`ContentVisibilitySettingsTest`、`WebDavProjectionTest`。

直接使用 instrumentation 时 runner 为 `cc.novelia.app.test/androidx.test.runner.AndroidJUnitRunner`。测试中止、`INSTRUMENTATION_FAILED` 和跳过都不能记作通过。

## 可选真实网络验证

默认关闭，仅在需要核对外部服务时显式选择测试与开关：

| 测试 | 开关 | 范围 |
| --- | --- | --- |
| `integration.LiveReadOnlyTest` | `live=true` | 公开小说列表、详情、章节 |
| `integration.ForumLiveReadOnlyTest` | `live=true` | 论坛公开读取 |
| `integration.ForumLinksLiveTest` | `live=true` | 公开文章中的链接解析 |
| `integration.DownloadLiveTest` | `live=true` | 生成、下载、解析已有译文文件 |
| `ui.web.SiteWebNavigationTest` | `liveSite=true` | 部分站内网页用例 |
| `integration.EchNativeTest` | `echLive=true` | Android 原生 ECH 联网与桥接 |
| Go `ech_live_test.go` | 环境变量 `NOVELIA_ECH_LIVE=1` | Go 公网检查 |

例如：

```powershell
./build.ps1 -Tasks @(':app:connectedDebugAndroidTest', '-Pandroid.testInstrumentationRunnerArguments.class=cc.novelia.app.integration.LiveReadOnlyTest', '-Pandroid.testInstrumentationRunnerArguments.live=true')
```

下载联调会访问服务并写测试文件；“只读”不等于没有本地副作用。真实发帖、上传、修改和删除需要单独授权及专用账号，不属于普通联调。

## 提交前如何说明结果

记录提交、命令、变体、报告位置，以及设备测试的型号/API。只列实际执行的结果，说明未验证项；历史记录中的固定测试数量不作为当前门禁。

UI 检查普通/电子纸/减少动效、深浅主题、大字号、窄屏/横屏、键盘和返回栈。迁移检查区分新装、同签名覆盖升级和换签名备份恢复。真实性能结论按[性能指南](performance.md)测量。

纯文档修改核对源码依据、相对链接、标题锚点、命令语法和编码即可，通常无需重跑应用构建。
