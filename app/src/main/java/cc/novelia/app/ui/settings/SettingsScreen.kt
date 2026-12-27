@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, coil.annotation.ExperimentalCoilApi::class)

package cc.novelia.app.ui.settings

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import cc.novelia.app.ui.components.documents.DocumentPickerTypes
import cc.novelia.app.ui.components.documents.rememberOpenDocumentPicker
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import cc.novelia.app.data.model.settingsBackup
import cc.novelia.app.data.model.requireValid
import cc.novelia.app.data.model.applyTo
import cc.novelia.app.data.model.SettingsBackup
import cc.novelia.app.data.model.DOWNLOAD_CONCURRENCY_RANGE
import cc.novelia.app.data.model.APP_THEME_MODES
import cc.novelia.app.data.model.MONOCHROME_APP_THEME
import cc.novelia.app.data.storage.appJson
import cc.novelia.app.data.library.withAutoReadingStatus
import cc.novelia.app.data.library.withAutomaticReadingStatus
import cc.novelia.app.data.updates.UpdateWorker
import cc.novelia.app.ui.components.base.AppSheet
import cc.novelia.app.ui.account.ProfileChoiceRow
import cc.novelia.app.data.model.ShelfGridDensity
import cc.novelia.app.data.model.ShelfGridStyle
import cc.novelia.app.data.model.SquareCornerTarget
import cc.novelia.app.ui.components.base.ConfirmDialog
import cc.novelia.app.ui.account.ProfileMenuRow
import cc.novelia.app.ui.account.ProfileSummary
import cc.novelia.app.ui.account.ProfileDetailScreen
import cc.novelia.app.ui.account.ProfileDetailList
import cc.novelia.app.ui.account.ProfileSectionTitle
import cc.novelia.app.ui.account.ProfileToggle
import cc.novelia.app.ui.components.documents.readDocument
import cc.novelia.app.ui.markdown.format
import cc.novelia.app.ui.feedback.Sticker
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.reader.ReaderPreferences
import cc.novelia.app.ui.reader.readerAvailableWidth
import cc.novelia.app.ui.reader.rememberReaderPreferencesState
import cc.novelia.app.ui.theme.appPageEnterTransition
import cc.novelia.app.ui.theme.appPageExitTransition
import cc.novelia.app.ui.theme.appReducedMotion
import coil.imageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString

internal enum class SettingsSection(val title: String, val summary: String) {
    READING("阅读与朗读", "排版、配色与电子纸"),
    APPEARANCE("外观与操作", "主题、图标与动效"),
    LIBRARY("书架与下载", "收藏、更新与文件清理"),
    NETWORK("网络与同步", "同步状态、WebDAV 与书源线路"),
    CONTENT("内容与屏蔽", "评论显示、收藏过滤与屏蔽名单"),
    KEYWORDS("标签与词库", "标签分类、容量与词表迁移"),
    STORAGE("存储与备份", "缓存清理、设置迁移与资料备份")
}

@Composable fun SettingsScreen(c: AppController, initialSection: String? = null) {
    val history = c.recentSettings
    CompositionLocalProvider(LocalRecentSettings provides history) {
        SettingsContent(c, initialSection, history)
    }
}

@Composable private fun SettingsContent(c: AppController, initialSection: String?, history: RecentSettings) {
    var sectionName by rememberSaveable { mutableStateOf(initialSection?.takeIf { name -> SettingsSection.entries.any { it.name == name } }) }
    val selectedSection = SettingsSection.entries.firstOrNull { it.name == sectionName }
    BackHandler(selectedSection != null) { sectionName = null }
    val reducedMotion = appReducedMotion()
    val travel = with(LocalDensity.current) { 24.dp.roundToPx() }
    val pageState = remember { SeekableTransitionState(selectedSection) }
    val pageTransition = rememberTransition(pageState, label = "settings page")
    LaunchedEffect(selectedSection, reducedMotion) {
        // 动画途中切换电子纸/减少动效时直接结束，保留当前页的记忆状态。
        if(reducedMotion) pageState.snapTo(selectedSection) else pageState.animateTo(selectedSection)
    }
    val state by c.store.state.collectAsStateWithLifecycle(); var reader by remember { mutableStateOf(false) }; var clear by remember { mutableStateOf(false) }; var size by remember { mutableStateOf<Long?>(null) }
    var clearing by remember { mutableStateOf(false) }
    val preferenceState = rememberReaderPreferencesState(reader)
    var searchTarget by remember { mutableStateOf<SettingTarget?>(null) }
    fun openSetting(result: SettingTarget) {
        searchTarget = result
        sectionName = result.section.name
        reader = result.tab != null || result.key == "preferences"
    }
    val targetKey = searchTarget?.takeIf { it.section == selectedSection && it.tab == null }?.key
    val keywordTransfer = rememberKeywordTransfer(c, selectedSection == SettingsSection.KEYWORDS)
    val keywordLibrary by c.app.keywords.state.collectAsStateWithLifecycle()
    val cacheRevision by c.store.chapterCacheRevision.collectAsStateWithLifecycle()
    var storageRefresh by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { storageRefresh++ }
    LaunchedEffect(c, selectedSection, cacheRevision, storageRefresh) { if(selectedSection == SettingsSection.STORAGE) size = withContext(Dispatchers.IO) { c.store.cacheSize() + (c.app.imageLoader.diskCache?.size ?: 0L) } }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> c.message(if(granted) "已允许通知" else "可在系统设置中开启通知") }
    val exportSettings = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) c.action("设置已导出") {
            withContext(Dispatchers.IO) {
                val backup = c.store.state.value.settingsBackup()
                c.app.contentResolver.openOutputStream(uri)?.use { it.write(appJson.encodeToString(backup).toByteArray(Charsets.UTF_8)) }
                    ?: error("无法写入文件")
            }
        }
    }
    val importSettings = rememberOpenDocumentPicker(DocumentPickerTypes.Json, c.snackbar, fallbackEnabled = selectedSection == SettingsSection.STORAGE) { uri ->
        if (uri != null) c.action {
            val missingImages = c.store.customThemes.change {
                val backup = appJson.decodeFromString<SettingsBackup>(readDocument(c, uri).second.toString(Charsets.UTF_8))
                backup.requireValid()
                val themes = backup.themePresets?.let(c.store.customThemes::withAvailableImages)
                val restored = backup.copy(themePresets = themes)
                c.store.update(restored::applyTo)
                themes != backup.themePresets
            }
            if (missingImages) c.message("设置已导入，缺少背景图片的主题已改用纯色")
            else c.celebrate("设置已导入", Sticker.Celebrate)
        }
    }
    pageTransition.AnimatedContent(Modifier.fillMaxSize().clipToBounds(), transitionSpec = {
        val back = targetState == null
        val enter = if(reducedMotion) EnterTransition.None else appPageEnterTransition(travel, back)
        val exit = if(reducedMotion) ExitTransition.None else appPageExitTransition(travel, back)
        (enter togetherWith exit).using(null)
    }) { section ->
    Box(Modifier.fillMaxSize().testTag("settings-page-${section?.name ?: "index"}")
        .then(if(section == selectedSection) Modifier else Modifier.clearAndSetSemantics { })) {
    if(section == SettingsSection.NETWORK) NetworkSyncScreen(c, searchTarget = targetKey, onBack = { sectionName = null })
    else ProfileDetailScreen(section?.title ?: "设置", { if(section != null) sectionName = null else c.back() }) { padding ->
    if(section == null) {
        Column(Modifier.fillMaxSize().padding(padding)) {
            SettingsSearch(state.reader, onSelect = ::openSetting) {
                ProfileDetailList {
                    if(history.items.isNotEmpty()) item(key = "recent-settings") {
                        RecentSettingShortcuts(history) { target ->
                            history.record(target.key)
                            openSetting(target)
                        }
                    }
                    SettingsSection.entries.forEach { group -> item {
                        val icon = when(group) {
                            SettingsSection.READING -> Icons.Outlined.TextFields
                            SettingsSection.APPEARANCE -> Icons.Outlined.Palette
                            SettingsSection.LIBRARY -> Icons.Outlined.LibraryBooks
                            SettingsSection.NETWORK -> Icons.Outlined.Sync
                            SettingsSection.CONTENT -> Icons.Outlined.FilterAlt
                            SettingsSection.KEYWORDS -> Icons.Outlined.Label
                            SettingsSection.STORAGE -> Icons.Outlined.Backup
                        }
                        ProfileMenuRow(group.title, group.summary, icon, { searchTarget = null; sectionName = group.name }, trailing = { Icon(Icons.Outlined.ChevronRight, null) })
                    } }
                }
            }
        }
    } else key(section) { SearchableSettingsList(Modifier.padding(padding), targetKey) {
        if(section == SettingsSection.READING) {
        item { ProfileSectionTitle("排版与显示") }
        item(key = "preferences") { ProfileMenuRow("默认阅读偏好", "字号、排版、自定义配色、翻译与朗读", Icons.Outlined.TextFields, { reader = true }) }
        item(key = "status") { ProfileToggle("阅读时隐藏状态栏", "阅读时自动隐藏顶部系统状态栏，退出后恢复", state.reader.hideStatusBar) { value -> c.store.update { it.copy(reader = it.reader.copy(hideStatusBar = value)) } } }
        item { ProfileSectionTitle("电子纸与翻屏") }
        item(key = "eink") { ProfileToggle("电子纸阅读模式", "全应用按屏翻动，关闭滚动惯性和动画，使用按钮调整分卷顺序", state.reader.eInkMode) { value -> c.store.update { it.copy(reader = it.reader.withEInkMode(value)) } } }
        item(key = "paging-buttons") { ProfileToggle("列表与面板翻屏按钮", "电子纸模式下显示上一屏、下一屏，关闭后仍可滑动翻屏", state.reader.showEInkScreenButtons) { value -> c.store.update { it.copy(reader = it.reader.copy(showEInkScreenButtons = value)) } } }
        item { ProfileSectionTitle("朗读") }
        item(key = "engine") { ProfileMenuRow("系统朗读引擎", "选择已安装引擎，配置第三方语音服务", Icons.Outlined.RecordVoiceOver, { c.go("tts-settings") }) }
        item(key = "notifications") { ProfileMenuRow("朗读通知", "允许在通知栏控制朗读", Icons.Outlined.Notifications, { if(Build.VERSION.SDK_INT >= 33) notifications.launch(android.Manifest.permission.POST_NOTIFICATIONS) else c.message("当前系统无需申请通知权限") }) }
        }
        if(section == SettingsSection.APPEARANCE) {
        item { ProfileSectionTitle("字体") }
        item(key = "interface-font") { cc.novelia.app.ui.reader.InterfaceFontPreference(state.interfaceFonts) { fonts ->
            c.store.update { it.copy(interfaceFonts = fonts) }
        } }
        item(key = "fonts") { cc.novelia.app.ui.reader.RecommendedFontPreference(c.app, state.interfaceFonts) }
        item { ProfileSectionTitle("主题与配色") }
        item(key = "theme") { ProfileChoiceRow("应用主题", APP_THEME_MODES.values.toList(), APP_THEME_MODES.keys.indexOf(state.theme)) { index ->
            c.store.update { it.copy(theme = APP_THEME_MODES.keys.elementAt(index)) }
        } }
        item(key = "custom") { ProfileMenuRow("自定义主题", if (state.theme == MONOCHROME_APP_THEME) "黑白外观" else state.themePresets.active?.name ?: "默认外观",
            Icons.Outlined.Palette, { c.go("custom-themes") }) }
        item(key = "black") { ProfileToggle("纯黑显示模式", "深色主题使用纯黑底色，卡片与弹层保留层次", state.amoledBlack) { value -> c.store.update { it.copy(amoledBlack = value) } } }
        item { ProfileSectionTitle("图标与贴纸") }
        item(key = "icon") { LauncherIconPreference(c.app.launcherIcons) }
        item(key = "sticker") { StickerPackPreference(c.app.stickerPacks, state.stickerPackId) { c.go("sticker-packs") } }
        item { ProfileSectionTitle("形状与动效") }
        item(key = "motion") { ProfileToggle("减少动态效果", "关闭页面转场、输入框文字和控件动效", state.reducedMotion) { value -> c.store.update { it.copy(reducedMotion = value) } } }
        item(key = "corners") { ProfileToggle("fuck 圆角", "为选中的界面元素使用直角", state.squareCorners) { value -> c.store.update { it.copy(squareCorners = value) } } }
        if(state.squareCorners) {
            item { ProfileSectionTitle("应用直角的元素") }
            SquareCornerTarget.entries.forEach { target ->
                item(key = target) {
                    ProfileToggle(target.label, target.description, target in state.squareCornerTargets) { enabled ->
                        history.record("corners")
                        c.store.update {
                            it.copy(squareCornerTargets = if(enabled) it.squareCornerTargets + target else it.squareCornerTargets - target)
                        }
                    }
                }
            }
        }
        item { ProfileSectionTitle("快捷操作与搜索") }
        item(key = "edge") { ProfileMenuRow("边缘工具栏", "快捷入口、圆点位置与闲置半隐藏", Icons.Outlined.Widgets, { c.go("edge-toolbar", replaceTop = true) }) }
        item(key = "clipboard") { ProfileToggle("剪贴板链接提示", "返回应用时识别原站链接，点击提示后打开", state.clipboardLinkHints) { value -> c.store.update { it.copy(clipboardLinkHints = value) } } }
        item(key = "saved-page") { ProfileToggle("记住保存搜索的页码", "自动记录每套搜索浏览的页码，再次应用时恢复", state.rememberSavedSearchPage) { value -> c.store.update { it.copy(rememberSavedSearchPage = value) } } }
        }
        if(section == SettingsSection.LIBRARY) {
        item { ProfileSectionTitle("书架布局与打开方式") }
        item(key = "grid") {
            ProfileChoiceRow("书架网格样式", ShelfGridStyle.entries.map { it.label }, state.shelfGridStyle.ordinal) { index ->
                c.store.update { it.copy(shelfGridStyle = ShelfGridStyle.entries[index]) }
            }
        }
        item(key = "columns") {
            ProfileChoiceRow("书架网格列数", ShelfGridDensity.entries.map { it.label }, state.shelfGridDensity.ordinal) { index ->
                c.store.update { it.copy(shelfGridDensity = ShelfGridDensity.entries[index]) }
            }
        }
        item(key = "resume") { ProfileToggle("点击书架列表直接续读", "书架和云端收藏列表：点封面打开详情，点其余区域从本机进度续读；无进度或网格模式保持原行为", state.shelfTapToRead) { value -> c.store.update { it.copy(shelfTapToRead = value) } } }
        item(key = "folder") { ProfileToggle("记住上次打开的收藏夹", "重新打开应用时恢复上次的书架分区和收藏夹", state.rememberLastShelfFolder) { value -> c.store.update { it.copy(rememberLastShelfFolder = value) } } }
        item { ProfileSectionTitle("阅读状态与更新提醒") }
        item(key = "reading-status") { ProfileToggle("自动记录阅读状态", "开始阅读标记在读，读到末尾标记读完；手动设置和旧版状态受保护，可单独或批量恢复自动管理", state.autoReadingStatus) { value -> c.store.update { it.withAutoReadingStatus(value) } } }
        if(state.books.any { it.readingStatusControl?.automatic != true }) item {
            ProfileMenuRow("将已有书籍恢复自动管理", "重新判断所有手动设置和旧版保留状态，不改变阅读位置", Icons.Outlined.Sync, {
                history.record("reading-status")
                c.store.update { it.withAutomaticReadingStatus(it.books.filter { book -> book.readingStatusControl?.automatic != true }.map { book -> book.book.ref.key }.toSet()) }
            })
        }
        item(key = "updates") { ProfileToggle("书架更新提醒", "约每 6 小时检查，系统调度可能延后", state.updateNotifications) { value -> c.store.update { it.copy(updateNotifications = value) }; UpdateWorker.schedule(c.app, value); if(value && Build.VERSION.SDK_INT >= 33) notifications.launch(android.Manifest.permission.POST_NOTIFICATIONS) } }
        item { ProfileSectionTitle("本地与云端收藏") }
        item(key = "local") { ProfileToggle("云端收藏同时保存到本地", "新增本地副本时优先放入同名收藏夹，没有则放入默认收藏；已有本地收藏不移动", state.autoSaveCloudFavoritesLocally) { value -> c.store.update { it.copy(autoSaveCloudFavoritesLocally = value) } } }
        item(key = "cloud") { ProfileToggle("本地收藏同时保存到云端", "登录后收藏网络或文库小说时，优先保存到云端同名收藏夹，没有则放入默认收藏夹；已有云端收藏不移动", state.autoSaveLocalFavoritesToCloud) { value -> c.store.update { it.copy(autoSaveLocalFavoritesToCloud = value) } } }
        item { ProfileSectionTitle("下载条件") }
        item(key = "concurrent") {
            val counts = DOWNLOAD_CONCURRENCY_RANGE
            ProfileChoiceRow("同时下载的书籍数", counts.map { "${it} 本" }, counts.indexOf(state.downloadConcurrency.coerceIn(counts))) { index ->
                c.store.update { it.copy(downloadConcurrency = counts.first + index) }
            }
        }
        item(key = "wifi") { ProfileToggle("仅在 Wi-Fi 下载", "新建下载任务等待非计费网络", state.wifiOnly) { value -> c.store.update { it.copy(wifiOnly = value) } } }
        item { ProfileSectionTitle("自动清理文件") }
        item(key = "delete-download") { ProfileToggle("导入书架后删除下载", "成功导入并保存本地副本后，删除下载管理中的任务和下载文件", state.deleteDownloadAfterImport) { value -> c.store.update { it.copy(deleteDownloadAfterImport = value) } } }
        item(key = "delete-local") { ProfileToggle("移出书架时删除本地副本", "仅删除本地小说或分卷的导入副本，原文件不受影响；删除后无法撤销", state.deleteLocalCopyOnShelfRemoval) { value -> c.store.update { it.copy(deleteLocalCopyOnShelfRemoval = value) } } }
        }
        if(section == SettingsSection.CONTENT) {
        item { ProfileSectionTitle("屏蔽名单") }
        item(key = "blocked") { ProfileMenuRow("屏蔽管理", "管理作品、标签、作者与用户屏蔽", Icons.Outlined.Block, { c.go("blocked") }) }
        item { ProfileSectionTitle("已收藏作品过滤") }
        item { ProfileSummary("自动屏蔽已收藏书籍", "在发现、搜索结果和排行榜中自动过滤已收藏作品，本地与云端分别控制。") }
        item(key = "hide-local") { ProfileToggle("屏蔽本地已收藏书籍", "根据本地书架过滤，移出本地收藏后重新显示", state.hideLocalFavorites) { value -> c.store.update { it.copy(hideLocalFavorites = value) } } }
        item(key = "hide-cloud") { ProfileToggle("屏蔽云端已收藏书籍", "根据当前登录账号的云端收藏过滤，包含待同步的收藏变更", state.hideCloudFavorites) { value -> c.store.update { it.copy(hideCloudFavorites = value) } } }
        item { ProfileSectionTitle("评论显示") }
        item(key = "comments") { ProfileToggle("隐藏小说评论", "论坛文章评论仍然显示", state.hideNovelComments) { value -> c.store.update { it.copy(hideNovelComments = value) } } }
        item(key = "unavailable") { ProfileToggle("不显示已删除或已隐藏的评论", "适用于小说与论坛讨论；一级评论被过滤后，其回复也不显示", state.hideUnavailableComments) { value -> c.store.update { it.copy(hideUnavailableComments = value) } } }
        }
        if(section == SettingsSection.KEYWORDS) {
        item { ProfileSectionTitle("标签管理") }
        item(key = "tags") { ProfileMenuRow("标签库与分类", "搜索全部本地标签，管理译名与分类", Icons.Outlined.Label, { c.go("keywords") }) }
        item(key = "limit") { KeywordLimitPreference(state.keywordLimit, keywordLibrary.entries.size) { value ->
            history.record("limit")
            c.store.update { it.copy(keywordLimit = value) }
        } }
        item { ProfileSectionTitle("标签库导入与导出") }
        item(key = "transfer") { KeywordTransferControls(keywordTransfer) }
        }
        if(section == SettingsSection.STORAGE) {
        item { ProfileSectionTitle("缓存管理") }
        item(key = "chapters") { ProfileMenuRow("书籍章节缓存", "查看每本书的缓存章节和占用空间，按书清理", Icons.Outlined.AutoStories, { c.go("chapter-cache") }) }
        item(key = "cache") { ProfileMenuRow("阅读与图片缓存", if(clearing) "正在清理…" else size?.let { "已使用 ${"%.1f".format(it / 1024.0 / 1024.0)} MB · 点击清理" } ?: "正在计算缓存大小…", Icons.Outlined.Storage, { if (!clearing) clear = true }) }
        item { ProfileSectionTitle("书架与阅读资料") }
        item(key = "backup") { ProfileMenuRow("备份与恢复阅读资料", "迁移书架、阅读进度、笔记和本地小说", Icons.Outlined.Backup, { c.go("backup") }) }
        item { ProfileSectionTitle("应用设置导入与导出") }
        item(key = "export") { ProfileMenuRow("导出普通设置", "阅读偏好、外观与屏蔽名单，不含账号会话", Icons.Outlined.IosShare, { exportSettings.launch("novelia-settings.json") }) }
        item(key = "import") { ProfileMenuRow("导入普通设置", "从 Novelia 设置文件恢复偏好", Icons.Outlined.FileOpen, { importSettings.launch() }) }
        item { ProfileSectionTitle("本地数据与卸载") }
        item(key = "uninstall") { ProfileSummary("卸载时保留应用数据", if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            "已启用系统保留选项。卸载时请在系统确认框中勾选“保留应用数据”；不勾选会删除应用数据。选项是否显示及默认勾选状态由系统决定。重新安装相同签名的应用可继续使用保留的数据；卸载前仍建议导出阅读资料备份。"
            else "当前 Android 版本不支持卸载时保留应用数据。卸载会删除应用数据，请先导出阅读资料备份，重新安装后导入恢复。") }
        item(key = "data") { ProfileSummary("本地数据", "小说文件、书签和偏好保存在此设备。系统文件选择器负责导入和导出，无需申请全部存储空间权限。换机或更换安装包签名前，请先导出需要保留的阅读资料。") }
        }
    } } }
    }
    }
    if(reader) {
        LaunchedEffect(preferenceState) {
            searchTarget?.takeIf { it.tab != null }?.let { preferenceState.locate(it, state.reader) }
            searchTarget = null
        }
        val readingWidth = readerAvailableWidth()
        AppSheet(onDismissRequest = { reader = false }) {
            ReaderPreferences(state.reader, state = preferenceState, readingWidth = readingWidth) { value -> c.store.update { it.copy(reader = value) } }
        }
    }
    if(clear) ConfirmDialog("清理阅读与图片缓存？", "已缓存的网络章节、详情和图片会被删除，之后需要联网加载。本地导入的小说和下载文件不受影响。", { clear = false }, confirmLabel = "清理缓存") {
        clearing = true
        c.action("缓存已清理") {
            try {
                size = withContext(Dispatchers.IO) {
                    c.store.clearCache()
                    c.app.imageLoader.memoryCache?.clear()
                    c.app.imageLoader.diskCache?.clear()
                    c.store.cacheSize() + (c.app.imageLoader.diskCache?.size ?: 0L)
                }
            } finally { clearing = false }
        }
    }
}
