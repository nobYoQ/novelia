@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package cc.novelia.app.ui.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.graphics.vector.ImageVector
import cc.novelia.app.ui.theme.appRoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.*
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.model.ReaderSettings
import cc.novelia.app.data.model.ReaderTypographyDp
import cc.novelia.app.data.model.readingAppearance
import cc.novelia.app.data.model.withReadingAppearance
import cc.novelia.app.reader.*
import cc.novelia.app.ui.components.base.AppPrimaryTabRow
import cc.novelia.app.ui.components.base.AppScrollColumn
import cc.novelia.app.ui.components.base.AppSwitch
import cc.novelia.app.ui.components.base.ConfirmDialog
import cc.novelia.app.ui.components.base.AppTextButton
import cc.novelia.app.ui.components.base.ChoiceRow
import cc.novelia.app.ui.components.base.TogglePreference
import cc.novelia.app.ui.components.base.preferenceChange
import cc.novelia.app.ui.components.base.preferenceClick
import cc.novelia.app.ui.settings.BOOK_SCOPE_KEY
import cc.novelia.app.ui.settings.LocalRecentSettings
import cc.novelia.app.ui.settings.SettingTarget
import cc.novelia.app.ui.settings.SettingsSearch
import cc.novelia.app.ui.settings.SettingActions
import cc.novelia.app.ui.settings.preferenceTabs
import cc.novelia.app.ui.settings.settingHighlight
import cc.novelia.app.ui.markdown.format
import cc.novelia.app.ui.theme.AppMotion
import cc.novelia.app.ui.theme.LocalEInkMode
import cc.novelia.app.ui.theme.appReducedMotion
import cc.novelia.app.ui.theme.motionClickable
import kotlin.math.roundToInt

/** 状态由弹层外部持有，避免对话框与底部弹层切换重建组合时丢失。 */
@Stable class ReaderPreferencesState internal constructor(internal val openSpeech: Boolean = false) {
    internal val tab = mutableIntStateOf(if(openSpeech) 3 else 0)
    internal val expandedGroup = mutableStateOf(if(openSpeech) "speech" else "")
    internal val scrollStates = List(4) { ScrollState(0) }
    internal var locateSpeech by mutableStateOf(openSpeech)
    internal var target by mutableStateOf<String?>(null)
    internal var origin: LayoutCoordinates? = null

    internal fun locate(item: SettingTarget, reader: ReaderSettings) {
        // 单书开关固定在页签上方，定位它时保留原来的页签和展开分组。
        item.tab?.let {
            tab.intValue = it
            expandedGroup.value = item.group
        }
        locateSpeech = false
        target = item.destination(reader)
    }
}

private val LocalPreferenceSearch = compositionLocalOf<ReaderPreferencesState?> { null }

@Composable private fun PreferenceTarget(key: String, content: @Composable () -> Unit) {
    val state = LocalPreferenceSearch.current
    val active = state != null && state.target == key
    var offset by remember { mutableStateOf<Int?>(null) }
    val position = if(active) Modifier.onGloballyPositioned { child ->
        val origin = state?.origin
        if(origin != null && origin.isAttached) offset = origin.localPositionOf(child, Offset.Zero).y.roundToInt()
    } else Modifier
    Column(Modifier.fillMaxWidth().then(position).settingHighlight(key.takeIf { active })) { SettingActions(key, content) }
    if(active) {
        val scroll = state.scrollStates[state.tab.intValue]
        val inset = with(LocalDensity.current) { 8.dp.roundToPx() }
        LaunchedEffect(offset, scroll.maxValue) {
            offset?.let { scroll.scrollTo((it - inset).coerceAtLeast(0)) }
        }
    }
}

@Composable fun rememberReaderPreferencesState(open: Boolean = true): ReaderPreferencesState = remember(open) {
    ReaderPreferencesState()
}

@Composable fun ReaderPreferences(value: ReaderSettings, perBook: Boolean? = null, onPerBook: (Boolean) -> Unit = {},
    state: ReaderPreferencesState = rememberReaderPreferencesState(), modifier: Modifier = Modifier,
    headerActions: @Composable RowScope.() -> Unit = {}, livePreview: Boolean = false,
    defaultSettings: ReaderSettings? = null, readingWidth: Dp = readerAvailableWidth(),
    onEditTapZones: (() -> Unit)? = null, onShowTapTutorial: (() -> Unit)? = null,
    onTextReplacements: (() -> Unit)? = null,
    epubTocIncludeUnlisted: Boolean? = null, onEpubTocIncludeUnlisted: (Boolean) -> Unit = {},
    epubTocByReadingOrder: Boolean? = null, onEpubTocByReadingOrder: (Boolean) -> Unit = {},
    onChange: (ReaderSettings) -> Unit) {
    val density = LocalDensity.current
    val dpValue = remember(value, density) { value.inDp(density) }
    val latestChange by rememberUpdatedState(onChange)
    LaunchedEffect(value, dpValue) { if(value != dpValue) latestChange(dpValue) }
    ReaderPreferencesContent(dpValue.readingAppearance(), perBook, onPerBook, state, modifier, headerActions,
        livePreview, readingWidth, defaultSettings?.inDp(density)?.copy(nightReading = dpValue.nightReading)?.readingAppearance(),
        onEditTapZones, onShowTapTutorial, onTextReplacements, dpValue, onChange, epubTocIncludeUnlisted, onEpubTocIncludeUnlisted,
        epubTocByReadingOrder, onEpubTocByReadingOrder) { edited ->
        onChange(dpValue.withReadingAppearance(edited))
    }
}

@Composable private fun ReaderPreferencesContent(value: ReaderSettings, perBook: Boolean?, onPerBook: (Boolean) -> Unit,
    state: ReaderPreferencesState, modifier: Modifier, headerActions: @Composable RowScope.() -> Unit,
    livePreview: Boolean, readingWidth: Dp, defaultSettings: ReaderSettings?, onEditTapZones: (() -> Unit)?,
    onShowTapTutorial: (() -> Unit)?, onTextReplacements: (() -> Unit)?, storedValue: ReaderSettings,
    onStoredChange: (ReaderSettings) -> Unit, epubTocIncludeUnlisted: Boolean?, onEpubTocIncludeUnlisted: (Boolean) -> Unit,
    epubTocByReadingOrder: Boolean?, onEpubTocByReadingOrder: (Boolean) -> Unit,
    onChange: (ReaderSettings) -> Unit) {
    val defaults = defaultSettings.takeIf { perBook == true }
    val history = LocalRecentSettings.current
    val typography = requireNotNull(value.typographyDp)
    val defaultTypography = defaults?.typographyDp
    var tab by state.tab
    var previewZones by remember { mutableStateOf(false) }
    var expandedBar by rememberSaveable { mutableStateOf("") }
    var nightEditorOpen by rememberSaveable { mutableStateOf(false) }
    var nightEditorTab by rememberSaveable { mutableIntStateOf(0) }
    fun editNight(tab: Int = 0) { nightEditorTab = tab; nightEditorOpen = true }
    if(nightEditorOpen) ReaderNightPresetEditor(storedValue, perBook == true, initialTab = nightEditorTab,
        onDismiss = { nightEditorOpen = false }, onSave = { preset, brightness ->
            onStoredChange(storedValue.copy(nightPreset = preset, nightBrightness = brightness))
            nightEditorOpen = false
        })
    if(previewZones) ReaderTapZonePreview(value, onSave = {
        history?.record("tap")
        onChange(value.withTapZoneMap(it))
        previewZones = false
    }, onDismiss = { previewZones = false })
    Column(modifier) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("阅读偏好", Modifier.weight(1f).padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 12.dp), style = MaterialTheme.typography.titleLarge)
            headerActions()
        }
        SettingsSearch(storedValue, readerOnly = true, perBook = perBook,
            replacements = onTextReplacements != null, unlisted = epubTocIncludeUnlisted != null,
            readingOrder = epubTocByReadingOrder != null, onSelect = { state.locate(it, storedValue) }) {
        Row(Modifier.fillMaxWidth().settingHighlight(state.target?.takeIf { it == BOOK_SCOPE_KEY })
            .padding(horizontal = 20.dp).heightIn(min = 48.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if(perBook == true) "仅修改本书" else "正在修改默认设置", Modifier.weight(1f).testTag("reader-preference-scope"),
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            if(perBook != null) {
                val ruleCount = remember(storedValue, perBook) {
                    if(perBook) storedValue.bookReplacementCount() else 0
                }
                var confirmReset by remember(perBook) { mutableStateOf(false) }
                if(confirmReset) ConfirmDialog("恢复默认阅读设置？",
                    "将清除本书的独立阅读设置，包括普通和电子纸模式下的 $ruleCount 条文字替换规则。此操作无法撤销。",
                    { confirmReset = false }, "清除并恢复默认") { onPerBook(false) }
                Row(Modifier.toggleable(perBook, role = Role.Switch, onValueChange = { enabled ->
                    if(!enabled && ruleCount > 0) confirmReset = true else onPerBook(enabled)
                }).heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("仅应用于这本书", style = MaterialTheme.typography.labelSmall)
                    AppSwitch(perBook, onCheckedChange = null)
                }
            }
        }
        AppPrimaryTabRow(tab) {
            preferenceTabs.forEachIndexed { index, title ->
                Tab(tab == index, { tab = index }, modifier = Modifier.heightIn(min = 48.dp), text = { Text(title) })
            }
        }
        LaunchedEffect(state.target) {
            if(state.target != null) {
                kotlinx.coroutines.delay(2200)
                state.target = null
            }
        }
        key(tab) { CompositionLocalProvider(LocalPreferenceSearch provides state) {
            val scrollState = state.scrollStates[tab]
            AppScrollColumn(modifier = Modifier.weight(1f, fill = false), state = scrollState,
                contentModifier = Modifier.onGloballyPositioned { state.origin = it }.padding(bottom = 20.dp)) {
                if(defaults != null) Text("点击滑条默认进度或浅色选项可恢复",
                    Modifier.padding(horizontal = 20.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                when(tab) {
                    0 -> {
                        ReaderPreferenceSection("语言与译文", "显示语言、优先译文与繁体显示", Icons.Outlined.Translate) {
                            PreferenceTarget("language") {
                                ChoiceRow("显示语言", listOf("中文", "日文", "中日", "日中"), listOf("zh", "jp", "zh-jp", "jp-zh").indexOf(value.mode),
                                    defaultSelected = defaults?.let { listOf("zh", "jp", "zh-jp", "jp-zh").indexOf(it.mode) }) { onChange(value.copy(mode = listOf("zh", "jp", "zh-jp", "jp-zh")[it])) }
                            }
                            PreferenceTarget("translation") {
                                ChoiceRow("优先译文", listOf("Sakura", "GPT", "有道"), listOf("sakura", "gpt", "youdao").indexOf(value.engines.firstOrNull()),
                                    defaultSelected = defaults?.let { listOf("sakura", "gpt", "youdao").indexOf(it.engines.firstOrNull()) }) { val engine = listOf("sakura", "gpt", "youdao")[it]; onChange(value.copy(engines = if(defaults?.engines?.firstOrNull() == engine) defaults.engines else listOf(engine) + value.engines.filterNot { e -> e == engine })) }
                            }
                            PreferenceTarget("parallel") {
                                TogglePreference("并列展示译文", "关闭时按优先顺序回退", value.parallel, defaultValue = defaults?.parallel) { onChange(value.copy(parallel = it)) }
                            }
                            PreferenceTarget("auto-refresh-translations") {
                                TogglePreference("自动刷新译文", "原站译文更新时，联网刷新当前章",
                                    value.autoRefreshTranslations, defaultValue = defaults?.autoRefreshTranslations) {
                                    onChange(value.copy(autoRefreshTranslations = it))
                                }
                            }
                            PreferenceTarget("traditional") {
                                TogglePreference("繁体显示", "将简体译文转换为繁体", value.traditional, defaultValue = defaults?.traditional) { onChange(value.copy(traditional = it)) }
                            }
                        }
                        if(!storedValue.nightReading) ReaderPreferenceSection("文字与主题", "普通阅读的字体、间距与配色", Icons.Outlined.TextFields) {
                            PreferenceTarget("font-size") {
                                ReaderSlider("字号 ${formatReaderDp(typography.fontSize)} dp", typography.fontSize, ReaderTypographyDp.FONT_SIZE_RANGE,
                                    modifier = Modifier.testTag("reader-font-size"), defaultValue = defaultTypography?.fontSize, livePreviewStep = if(livePreview) .5f else null,
                                    eInkStep = 1f, eInkCoarseStep = 10f) { onChange(value.copy(typographyDp = typography.copy(fontSize = it))) }
                            }
                            PreferenceTarget("font") {
                                ReaderFontPreference(value, defaults, onChange)
                            }
                            PreferenceTarget("reader-theme") {
                                ChoiceRow("阅读主题", listOf("跟随应用", "纸张", "浅色", "深色", "黑白", "自定义"), ReaderSettings.THEMES.indexOf(value.resolvedTheme),
                                    defaultSelected = defaults?.let { ReaderSettings.THEMES.indexOf(it.resolvedTheme) }) { onChange(value.withTheme(ReaderSettings.THEMES[it])) }
                            }
                            if(value.resolvedTheme == "custom") SettingActions("reader-theme") {
                                ReaderThemeEditor(value, defaults, preferenceChange(onChange))
                            }
                            PreferenceTarget("line") {
                                ReaderSlider("行距 ${formatReaderDp(typography.lineSpacing)} dp", typography.lineSpacing, ReaderTypographyDp.LINE_SPACING_RANGE,
                                    modifier = Modifier.testTag("reader-line-height"), defaultValue = defaultTypography?.lineSpacing, livePreviewStep = if(livePreview) 1f else null,
                                    eInkStep = 1f, eInkCoarseStep = 10f) { onChange(value.copy(typographyDp = typography.copy(lineSpacing = it))) }
                            }
                            PreferenceTarget("letter") {
                                ReaderSlider("字距 ${formatReaderDp(typography.letterSpacing)} dp", typography.letterSpacing, ReaderTypographyDp.LETTER_SPACING_RANGE,
                                    modifier = Modifier.testTag("reader-letter-spacing"), defaultValue = defaultTypography?.letterSpacing,
                                    eInkStep = .1f, eInkCoarseStep = 1f) { onChange(value.copy(typographyDp = typography.copy(letterSpacing = it))) }
                            }
                            PreferenceTarget("paragraph") {
                                ReaderSlider("段距 ${value.resolvedParagraphSpacing.roundToInt()} dp", value.resolvedParagraphSpacing, ReaderSettings.PARAGRAPH_SPACING_RANGE,
                                    modifier = Modifier.testTag("reader-paragraph-spacing"), defaultValue = defaults?.resolvedParagraphSpacing, livePreviewStep = if(livePreview) 1f else null,
                                    eInkStep = 1f, eInkCoarseStep = 10f) { onChange(value.copy(paragraphSpacing = it)) }
                            }
                        }
                        PreferenceTarget("night") {
                            key(perBook) { ReaderNightPreferences(storedValue, preferenceClick { editNight() }, preferenceChange(onStoredChange)) }
                        }
                    }
                    1 -> {
                        ReaderPreferenceSection("阅读模式", "选择适合屏幕的阅读方式", Icons.Outlined.AutoStories) {
                            PreferenceTarget("reader-eink") {
                                TogglePreference("电子纸阅读模式", if(perBook == true) "仅影响当前阅读器；与普通模式分别保存阅读配置" else "全应用按屏翻动；与普通模式分别保存阅读配置", value.eInkMode, defaultValue = defaults?.eInkMode) { onStoredChange(storedValue.withEInkMode(it)) }
                            }
                            Text("首次开启继承当前配置，并使用横向分页、不透明工具栏；再次切换恢复该模式的设置。",
                                Modifier.padding(horizontal = 20.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        ReaderPreferenceSection("正文翻页", "选择分页方式", Icons.Outlined.Swipe) {
                            PreferenceTarget("pagination") {
                                ChoiceRow("分页模式", ReaderSettings.PAGINATION_LABELS, ReaderSettings.PAGINATION_MODES.indexOf(value.paginationMode).coerceAtLeast(0),
                                    defaultSelected = defaults?.let { ReaderSettings.PAGINATION_MODES.indexOf(it.paginationMode).coerceAtLeast(0) }) { onChange(value.withPaginationMode(ReaderSettings.PAGINATION_MODES[it])) }
                            }
                            ReaderPagingModeOptions(value, defaults, readingWidth, onChange)
                        }
                        ReaderPreferenceSection("通用翻页设置", "适用于三种分页方式", Icons.Outlined.TouchApp) {
                            PreferenceTarget("tap") {
                                TogglePreference("点击区域翻页", if(value.tapPageTurn) "在正文覆盖层调整区域大小，分别设置单击和双击动作" else "开启后可配置区域大小，以及翻页、目录和工具栏等点击动作",
                                    value.tapPageTurn, defaultValue = defaults?.tapPageTurn) { onChange(value.copy(tapPageTurn = it)) }
                            }
                            if(value.tapPageTurn) {
                                val eInk = LocalEInkMode.current
                                PreferenceTarget("tap-highlight") {
                                    TogglePreference("点击翻页高亮", "点击翻页时短暂显示所点区域",
                                        value.tapPageTurnFeedbackEnabled(value.eInkMode || eInk),
                                        defaultValue = defaults?.let { it.tapPageTurnFeedbackEnabled(it.eInkMode || eInk) }) {
                                        onChange(value.copy(tapPageTurnFeedback = it))
                                    }
                                }
                                val currentMap = value.resolvedTapZoneMap
                                AppTextButton(onClick = { if(onEditTapZones != null) onEditTapZones() else previewZones = true },
                                    modifier = Modifier.padding(horizontal = 12.dp).testTag("tap-zone-open-editor")) {
                                    Text(if(onEditTapZones != null) "在正文上配置点击区域" else "在示例正文上配置点击区域")
                                }
                                Text(currentMap.describe(), Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if(onShowTapTutorial != null) AppTextButton(onClick = onShowTapTutorial,
                                    modifier = Modifier.padding(horizontal = 12.dp)) { Text("查看点击分区教程") }
                            }
                            PreferenceTarget("page-buttons") {
                                TogglePreference("显示翻页按钮", if(value.staticPagination) "显示上一页、下一页按钮" else "显示上一屏、下一屏，每次移动约一屏正文", value.showPageButtons, defaultValue = defaults?.showPageButtons) { onChange(value.copy(showPageButtons = it)) }
                            }
                            PreferenceTarget("reader-paging-buttons") {
                                TogglePreference("列表与面板翻屏按钮", "电子纸模式下显示目录、设置等面板的上一屏／下一屏；关闭后仍可滑动翻屏", value.showEInkScreenButtons, defaultValue = defaults?.showEInkScreenButtons) { onChange(value.copy(showEInkScreenButtons = it)) }
                            }
                            PreferenceTarget("volume") {
                                TogglePreference("音量键翻页", "音量键控制阅读位置", value.volumeKeys, defaultValue = defaults?.volumeKeys) { onChange(value.copy(volumeKeys = it)) }
                            }
                        }
                    }
                    2 -> {
                        ReaderPreferenceSection("屏幕", "阅读方向与屏幕常亮", Icons.Outlined.ScreenRotation) {
                            PreferenceTarget("orientation") {
                                ChoiceRow("阅读方向", listOf("跟随系统", "竖屏", "横屏"), ReaderSettings.ORIENTATIONS.indexOf(value.resolvedOrientation),
                                    defaultSelected = defaults?.let { ReaderSettings.ORIENTATIONS.indexOf(it.resolvedOrientation) }) { onChange(value.copy(orientation = ReaderSettings.ORIENTATIONS[it])) }
                            }
                            Text("仅在阅读器中锁定方向，退出阅读后恢复跟随系统。", Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.bodySmall)
                            PreferenceTarget("awake") {
                                TogglePreference("屏幕常亮", "仅在阅读器中生效", value.keepScreenOn, defaultValue = defaults?.keepScreenOn) { onChange(value.copy(keepScreenOn = it)) }
                            }
                        }
                        PreferenceTarget("brightness") {
                            key(perBook) { ReaderBrightnessPreferences(storedValue, preferenceChange(onStoredChange)) }
                        }
                        ReaderPreferenceSection("目录", "宽屏目录与 EPUB 目录显示", Icons.AutoMirrored.Outlined.List) {
                            PreferenceTarget("toc") {
                                TogglePreference("宽屏显示目录", "平板和横屏时在正文旁显示目录，可随时收起", value.showWideToc,
                                    defaultValue = defaults?.showWideToc) { onChange(value.copy(showWideToc = it)) }
                            }
                            PreferenceTarget("unlisted") {
                                if(epubTocIncludeUnlisted != null) TogglePreference("显示原书目录之外的条目",
                                    "仅对本书生效。额外条目可能是插图或正文续页。", epubTocIncludeUnlisted, onChange = onEpubTocIncludeUnlisted)
                            }
                            PreferenceTarget("reading-order") {
                                if(epubTocByReadingOrder != null) TogglePreference("按实际阅读顺序排序",
                                    "仅对本书生效。关闭时按原书目录顺序显示。", epubTocByReadingOrder, onChange = onEpubTocByReadingOrder)
                            }
                        }
                        ReaderPreferenceSection("工具栏", "顶底栏信息、进度与透明度", Icons.Outlined.Tune) {
                            PreferenceTarget("bars") {
                                for(top in listOf(true, false)) {
                                    val edge = if(top) "顶" else "底"
                                    val enabled = if(top) value.showTopReadingStatusBar else value.showReadingStatusBar
                                    TogglePreference("${edge}部阅读信息", "", enabled, defaultValue = defaults?.let { if(top) it.showTopReadingStatusBar else it.showReadingStatusBar }) {
                                        onChange(if(top) value.copy(showTopReadingStatusBar = it) else value.copy(showReadingStatusBar = it))
                                    }
                                    if(enabled) {
                                        val items = if(top) value.resolvedTopReadingStatusItems else value.resolvedReadingStatusItems
                                        ReaderPreferenceGroup("${edge}栏内容与顺序", items.joinToString(" · ") { cc.novelia.app.data.model.ReaderStatusItems.labels.getValue(it) }.ifEmpty { "无" },
                                            expandedBar == edge, preferenceClick { expandedBar = if(expandedBar == edge) "" else edge }) {
                                            ReaderStatusBarPreferences(value, top, defaults) { onChange(if(top) value.copy(topReadingStatusItems = it) else value.copy(readingStatusItems = it)) }
                                        }
                                    }
                                }
                            }
                            PreferenceTarget("reader-status") {
                                TogglePreference("阅读时隐藏状态栏", "隐藏顶部时间、电量和 Wi-Fi 等图标；从顶部下滑可临时显示，退出阅读后恢复", value.hideStatusBar, defaultValue = defaults?.hideStatusBar) { onChange(value.copy(hideStatusBar = it)) }
                            }
                            PreferenceTarget("progress") {
                                TogglePreference("阅读进度条", "展开工具栏时显示，可快速跳转本章位置", value.showProgressBar, defaultValue = defaults?.showProgressBar) { onChange(value.copy(showProgressBar = it)) }
                            }
                            PreferenceTarget("toolbar") {
                                if(storedValue.nightReading) AppTextButton(onClick = preferenceClick { editNight(1) }, modifier = Modifier.padding(horizontal = 12.dp)) {
                                    Text("在夜间预设中调整工具栏外观")
                                }
                                else {
                                ReaderSlider("工具栏透明度 ${(value.resolvedToolbarTransparency * 100).roundToInt()}%", value.resolvedToolbarTransparency, 0f..1f,
                                    modifier = Modifier.testTag("reader-toolbar-transparency"), defaultValue = defaults?.resolvedToolbarTransparency) { onChange(value.copy(toolbarTransparency = it)) }
                                Text("0% 为不透明，100% 为背景完全透明；文字和图标保持清晰。工具栏覆盖正文，显示或收起不会改变排版。",
                                    Modifier.padding(horizontal = 20.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    else -> {
                        var expanded by state.expandedGroup
                        PreferenceTarget("reference-marks") {
                            TogglePreference("正文词条速查", "用稍淡的字色标记已收录的名称和别名，轻点查看简介",
                                value.showReferenceMarks, defaultValue = defaults?.showReferenceMarks) {
                                onChange(value.copy(showReferenceMarks = it))
                            }
                        }
                        ReaderPreferenceGroup("EPUB 附加显示", "假名注音、脚注弹窗与原书强调样式", expanded == "epub", { expanded = if (expanded == "epub") "" else "epub" }) {
                            PreferenceTarget("ruby") {
                                TogglePreference("显示假名注音", "在汉字上方显示原书提供的读音", value.showEpubRuby, defaultValue = defaults?.showEpubRuby) { onChange(value.copy(showEpubRuby = it)) }
                            }
                            PreferenceTarget("note") {
                                TogglePreference("点击脚注弹窗", "点击脚注引用查看说明；关闭后仍保留脚注文字", value.epubFootnotePopup, defaultValue = defaults?.epubFootnotePopup) { onChange(value.copy(epubFootnotePopup = it)) }
                            }
                            PreferenceTarget("styles") {
                                TogglePreference("显示原书强调样式", "保留加粗、斜体、下划线和删除线", value.showEpubStyles, defaultValue = defaults?.showEpubStyles) { onChange(value.copy(showEpubStyles = it)) }
                            }
                        }
                        PreferenceTarget("replace") {
                            if(onTextReplacements != null) Surface(onClick = onTextReplacements,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                                shape = appRoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                                Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Icon(Icons.Outlined.FindReplace, null)
                                    Column(Modifier.weight(1f)) {
                                        Text("本书文字替换 · ${value.textReplacements.size} 条", style = MaterialTheme.typography.titleSmall)
                                        Text("调整本书中的词句显示", style = MaterialTheme.typography.bodySmall)
                                    }
                                    Icon(Icons.Outlined.ChevronRight, null)
                                }
                            }
                        }
                        ReaderPreferenceGroup("离线预读", "提前缓存后续章节与网络限制", expanded == "offline", { expanded = if(expanded == "offline") "" else "offline" }) {
                            PreferenceTarget("prefetch") {
                                ChoiceRow("自动预读后续章节", listOf("关闭", "1 章", "3 章", "5 章"), listOf(0, 1, 3, 5).indexOf(value.prefetchChapters).coerceAtLeast(0),
                                    defaultSelected = defaults?.let { listOf(0, 1, 3, 5).indexOf(it.prefetchChapters) }) { onChange(value.copy(prefetchChapters = listOf(0, 1, 3, 5)[it])) }
                            }
                            PreferenceTarget("prefetch-wifi") {
                                if(value.prefetchChapters > 0) TogglePreference("仅 Wi-Fi 自动预读", "退出阅读或清理缓存时停止预读", value.prefetchWifiOnly, defaultValue = defaults?.prefetchWifiOnly) { onChange(value.copy(prefetchWifiOnly = it)) }
                            }
                        }
                        ReaderPreferenceGroup("进阶排版", "内容宽度、缩进与双语样式", expanded == "layout", { expanded = if(expanded == "layout") "" else "layout" }) {
                            PreferenceTarget("width") {
                                ReaderSlider("内容宽度 ${value.width.toInt()} dp", value.width, 300f..900f, defaultValue = defaults?.width,
                                    eInkStep = 20f, eInkCoarseStep = 100f) { onChange(value.copy(width = it)) }
                            }
                            PreferenceTarget("margin-x") {
                                ReaderSlider("左右页边距 ${value.resolvedHorizontalMargin.toInt()} dp", value.resolvedHorizontalMargin, 0f..64f,
                                    modifier = Modifier.testTag("reader-horizontal-margin"), defaultValue = defaults?.resolvedHorizontalMargin,
                                    eInkStep = 1f, eInkCoarseStep = 10f) { onChange(value.copy(horizontalMargin = it)) }
                            }
                            PreferenceTarget("margin-y") {
                                ReaderSlider("上下页边距 ${value.resolvedVerticalMargin.toInt()} dp", value.resolvedVerticalMargin, 0f..64f,
                                    modifier = Modifier.testTag("reader-vertical-margin"), defaultValue = defaults?.resolvedVerticalMargin,
                                    eInkStep = 1f, eInkCoarseStep = 10f) { onChange(value.copy(verticalMargin = it)) }
                            }
                            PreferenceTarget("alpha") {
                                if(storedValue.nightReading) AppTextButton(onClick = { editNight(2) }, modifier = Modifier.padding(horizontal = 12.dp)) {
                                    Text("在夜间预设中调整字体与文字外观")
                                }
                                else {
                                    ReaderSlider("辅文本不透明度 ${(value.secondaryAlpha * 100).toInt()}%", value.secondaryAlpha, .45f..1f, defaultValue = defaults?.secondaryAlpha) { onChange(value.copy(secondaryAlpha = it)) }
                                }
                            }
                            PreferenceTarget("indent") {
                                ReaderIndentPreference(value.resolvedIndentSize, defaults?.resolvedIndentSize ?: 2) {
                                    onChange(value.copy(indent = it > 0, indentSize = it))
                                }
                            }
                            PreferenceTarget("underline") {
                                TogglePreference("辅文本下划线", "用于双语对照", value.underline, defaultValue = defaults?.underline) { onChange(value.copy(underline = it)) }
                            }
                        }
                        var speechTop by remember { mutableStateOf<Int?>(null) }
                        val speechAnchor = if(state.locateSpeech) Modifier.onGloballyPositioned {
                            speechTop = it.positionInParent().y.roundToInt()
                        } else Modifier
                        LaunchedEffect(state, speechTop) {
                            val top = speechTop
                            if(state.locateSpeech && top != null) {
                                scrollState.scrollTo(top)
                                state.locateSpeech = false
                            }
                        }
                        ReaderPreferenceGroup("朗读", "语速、语言、定时停止与连续听书", expanded == "speech",
                            { expanded = if(expanded == "speech") "" else "speech" }, modifier = speechAnchor) {
                            PreferenceTarget("speech-language") {
                                ChoiceRow("朗读语言", listOf("随显示模式", "中文", "日文"), listOf("auto", "zh", "jp").indexOf(value.speechLanguage),
                                    defaultSelected = defaults?.let { listOf("auto", "zh", "jp").indexOf(it.speechLanguage) }) { onChange(value.copy(speechLanguage = listOf("auto", "zh", "jp")[it])) }
                            }
                            PreferenceTarget("continue") {
                                TogglePreference("连续听书", "本章结束后自动进入下一章，定时停止不会重新计时", value.speechContinueChapters, defaultValue = defaults?.speechContinueChapters) { onChange(value.copy(speechContinueChapters = it)) }
                            }
                            PreferenceTarget("speech-net") {
                                if(value.speechContinueChapters) TogglePreference("允许联网续章", "优先读取本地和缓存；关闭后遇到未缓存章节暂停", value.speechNetworkContinuation, defaultValue = defaults?.speechNetworkContinuation) { onChange(value.copy(speechNetworkContinuation = it)) }
                            }
                            PreferenceTarget("speed") {
                                ReaderSlider("朗读速度 ${ReaderSettings.speechRateLabel(value.resolvedSpeechRate)}", value.resolvedSpeechRate,
                                    ReaderSettings.SPEECH_RATE_RANGE, defaultValue = defaults?.resolvedSpeechRate,
                                    valueFormatter = ReaderSettings::speechRateLabel) {
                                    onChange(value.copy(speechRate = (it * 100).roundToInt() / 100f))
                                }
                            }
                            PreferenceTarget("sleep") {
                                ChoiceRow("朗读定时停止", ReaderSettings.SPEECH_TIMER_OPTIONS.map { ReaderSettings.speechTimerLabel(it) }, ReaderSettings.SPEECH_TIMER_OPTIONS.indexOf(value.resolvedSpeechMinutes),
                                    defaultSelected = defaults?.let { ReaderSettings.SPEECH_TIMER_OPTIONS.indexOf(it.resolvedSpeechMinutes) }) { onChange(value.copy(speechMinutes = ReaderSettings.SPEECH_TIMER_OPTIONS[it])) }
                            }
                        }
                    }
                }
            }
        } }
        }
    }
}

@Composable private fun ReaderPagingModeOptions(
    value: ReaderSettings, defaults: ReaderSettings?, readingWidth: Dp, onChange: (ReaderSettings) -> Unit,
) {
    val modeLabel = ReaderSettings.PAGINATION_LABELS[ReaderSettings.PAGINATION_MODES.indexOf(value.paginationMode).coerceAtLeast(0)]
    HorizontalDivider(Modifier.padding(horizontal = 20.dp))
    Column(Modifier.testTag("reader-pagination-options")) {
        Text("${modeLabel}设置", Modifier.padding(start = 20.dp, top = 12.dp).semantics { heading() },
            style = MaterialTheme.typography.titleSmall)
        Text(when {
            value.rowPagination -> "上下自由滑动，松手对齐文字行；左右从当前屏继续翻页，往回翻可回到上一屏起点。"
            value.staticPagination -> "按屏幕大小排成固定页面，仅左右滑动翻页；上下滑动不移动正文。"
            else -> "整章连续排列，上下滑动浏览，不提前拆成独立页面。"
        },
            Modifier.padding(horizontal = 20.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if(value.staticPagination) {
            val hint = if(value.rightToLeftPageTurn) "向右滑动下一页，向左滑动上一页" else "向左滑动下一页，向右滑动上一页"
            PreferenceTarget("horizontal") {
                TogglePreference("左右翻页", hint, value.horizontalPageTurn, defaultValue = defaults?.horizontalPageTurn) { onChange(value.copy(horizontalPageTurn = it)) }
            }
        }
        if(value.staticPagination) {
            PreferenceTarget("direction") {
                ChoiceRow("翻页方向", ReaderSettings.PAGE_DIRECTION_LABELS, if(value.rightToLeftPageTurn) 1 else 0,
                    defaultSelected = defaults?.let {
                        val rightToLeft = if(value.rowPagination) it.rowRightToLeft else it.horizontalRightToLeft
                        if(rightToLeft) 1 else 0
                    }) { index ->
                    val rightToLeft = index == 1
                    onChange(if(value.rowPagination) value.copy(rowRightToLeft = rightToLeft)
                        else value.copy(horizontalRightToLeft = rightToLeft))
                }
            }
        }
        if(value.paginationMode == "auto") {
            PreferenceTarget("dual") {
                Box(Modifier.testTag("reader-dual-page-toggle")) {
                    TogglePreference("宽屏双页", "当前阅读区宽度 ${readingWidth.value.toInt()} dp。达到最小宽度时并排显示两页，每次翻过两页。",
                        value.horizontalDualPage, defaultValue = defaults?.horizontalDualPage) { onChange(value.copy(horizontalDualPage = it)) }
                }
            }
            if(value.horizontalDualPage) {
                PreferenceTarget("dual-width") {
                    val range = ReaderSettings.DUAL_PAGE_MIN_WIDTH_RANGE
                    val minWidth = value.resolvedDualPageMinWidthDp
                    var draftWidth by remember(minWidth) { mutableIntStateOf(minWidth) }
                    ReaderSlider("双页最小宽度 $draftWidth dp", minWidth.toFloat(),
                        range.first.toFloat()..range.last.toFloat(), modifier = Modifier.testTag("reader-dual-page-min-width"),
                        defaultValue = (defaults?.resolvedDualPageMinWidthDp ?: ReaderSettings.DEFAULT_DUAL_PAGE_MIN_WIDTH_DP).toFloat(),
                        onPreview = { draftWidth = it.roundToInt() }, eInkStep = 1f, eInkCoarseStep = 50f) {
                        draftWidth = it.roundToInt()
                        onChange(value.copy(dualPageMinWidthDp = draftWidth))
                    }
                }
            }
        }
        if(value.rowPagination) {
            PreferenceTarget("partial") {
                TogglePreference("显示底部不完整行", "开启时保持连续滚动的观感；关闭后静止与横向翻页只显示底部完整行，可能留有空白。上下滚动中始终显示局部行。",
                    value.rowShowPartialLines, defaultValue = defaults?.rowShowPartialLines) { onChange(value.copy(rowShowPartialLines = it)) }
            }
        }
        PreferenceTarget("continuous") {
            if(!value.staticPagination) TogglePreference("跨章连续阅读", "接近章末时自动加载下一章，向下滚动即可接着读",
                value.continuousChapters, defaultValue = defaults?.continuousChapters) { onChange(value.copy(continuousChapters = it)) }
        }
        if((!value.staticPagination && !value.continuousChapters) || value.rowPagination) {
            PreferenceTarget("pull") {
                TogglePreference("上拉加载下一章", "读到章末后继续上拉，松手进入下一章；关闭后可使用章末按钮或工具栏切章",
                    value.pullToNextChapter, defaultValue = defaults?.pullToNextChapter) { onChange(value.copy(pullToNextChapter = it)) }
            }
        }
        if(!value.staticPagination || value.rowPagination) {
            val hint = if(!value.staticPagination && value.continuousChapters) "在末章显示下一分卷或返回目录的按钮"
                else "在章末显示下一章、下一分卷或返回目录的按钮"
            PreferenceTarget("buttons") {
                TogglePreference("章节末尾按钮", hint, value.showScrollPageButtons, defaultValue = defaults?.showScrollPageButtons) { onChange(value.copy(showScrollPageButtons = it)) }
            }
        }
    }
}

@Composable internal fun ReaderPreferenceSection(title: String, summary: String, icon: ImageVector, content: @Composable () -> Unit) {
    Surface(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        shape = appRoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .6f))) {
        Column(Modifier.padding(bottom = 8.dp)) {
            Row(Modifier.fillMaxWidth().padding(20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = appRoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                    Icon(icon, null, Modifier.padding(10.dp).size(22.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
                    Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            content()
        }
    }
}

@Composable private fun ReaderPreferenceGroup(title: String, summary: String, expanded: Boolean, onToggle: () -> Unit,
    modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val reduced = appReducedMotion() || LocalPreferenceSearch.current?.target != null
    Surface(modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), shape = appRoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .6f))) {
        Column {
            Row(Modifier.fillMaxWidth().heightIn(min = 80.dp).semantics { stateDescription = if(expanded) "已展开" else "已收起" }
                .motionClickable(onClick = onToggle).padding(20.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
                    Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(if(expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null,
                    tint = MaterialTheme.colorScheme.primary)
            }
            AnimatedVisibility(expanded,
                enter = if(reduced) EnterTransition.None else expandVertically(tween(AppMotion.Standard)) + fadeIn(),
                exit = if(reduced) ExitTransition.None else shrinkVertically(tween(AppMotion.Standard)) + fadeOut()) {
                Column(Modifier.padding(bottom = 8.dp)) {
                    HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    content()
                }
            }
        }
    }
}
