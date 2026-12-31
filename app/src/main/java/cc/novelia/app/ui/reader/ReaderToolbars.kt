@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package cc.novelia.app.ui.reader

import cc.novelia.app.ui.components.base.AppTextField
import cc.novelia.app.ui.components.base.searchClearIcon
import cc.novelia.app.ui.components.base.appTextFieldColors
import cc.novelia.app.ui.components.base.AppTextButton
import cc.novelia.app.ui.components.base.AppOutlinedButton
import cc.novelia.app.ui.components.base.AppIconButton
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.*
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cc.novelia.app.data.model.ReaderSettings
import cc.novelia.app.reader.*
import cc.novelia.app.ui.feedback.Sticker
import cc.novelia.app.ui.feedback.StickerAccent
import cc.novelia.app.ui.theme.AppMotion
import cc.novelia.app.ui.theme.appControlShape
import cc.novelia.app.ui.theme.isMonochromeTheme
import cc.novelia.app.ui.theme.monochromeDivider


internal data class ReaderTopToolbarState(
    val title: String,
    val localBook: Boolean,
    val leaving: Boolean,
    val translationUpdated: Boolean,
    val showReturnPoint: Boolean,
    val returnEnabled: Boolean,
    val speechStatus: String,
)

internal data class ReaderChapterSearchState(
    val visible: Boolean,
    val query: String,
    val finding: Boolean,
    val matchIndex: Int,
    val matchCount: Int,
)

@Composable private fun ReaderTopOverlay(
    menu: Boolean, reducedMotion: Boolean, modifier: Modifier,
    toolbarBackground: Color, foreground: Color, tag: String,
    content: @Composable () -> Unit,
) {
    ReaderOverlayVisibility(menu, modifier,
        enter = if(reducedMotion) EnterTransition.None else fadeIn(tween(AppMotion.Quick)) +
            slideInVertically(tween(AppMotion.Standard)) { -it },
        exit = if(reducedMotion) ExitTransition.None else fadeOut(tween(AppMotion.Exit)) +
            slideOutVertically(tween(AppMotion.Release)) { -it }) {
        Surface(Modifier.monochromeDivider(color = foreground).testTag(tag),
            color = toolbarBackground, contentColor = foreground, content = content)
    }
}

@Composable internal fun BookMatchNavigation(
    state: BookSearchSession, enabled: Boolean, menu: Boolean, reducedMotion: Boolean,
    toolbarBackground: Color, foreground: Color, modifier: Modifier, onHeightChanged: (Int) -> Unit,
    onOpen: (Int) -> Unit, onResults: () -> Unit, onReturn: (() -> Unit)?, onClose: () -> Unit,
) {
    val count = state.result?.matches?.size ?: return
    val index = state.selected
    ReaderTopOverlay(menu, reducedMotion, modifier, toolbarBackground, foreground, "book-match-navigation") {
        BoxWithConstraints(Modifier.fillMaxWidth().onSizeChanged { onHeightChanged(it.height) }
            .windowInsetsPadding(TopAppBarDefaults.windowInsets).padding(horizontal = 4.dp)) {
            val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
            val showTitle = maxWidth >= 256.dp + 108.dp * scale
            val showReturnText = maxWidth >= 256.dp + 270.dp * scale
            val colors = IconButtonDefaults.iconButtonColors(contentColor = foreground,
                disabledContentColor = foreground.copy(alpha = .38f))
            val mono = isMonochromeTheme()
            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIconButton(onClick = onResults, enabled = enabled, colors = colors) {
                    Icon(Icons.AutoMirrored.Outlined.FormatListBulleted, "返回搜索结果")
                }
                if(showTitle) Column(Modifier.weight(1f).padding(start = 4.dp, end = 12.dp)) {
                    Text(state.query.trim(), style = MaterialTheme.typography.titleMedium, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                    Text("整本搜索", style = MaterialTheme.typography.labelSmall, maxLines = 1,
                        color = foreground.copy(alpha = if(mono) 1f else .72f))
                }
                Surface(modifier = if(showTitle) Modifier else Modifier.weight(1f),
                    shape = appControlShape(CircleShape), contentColor = foreground,
                    color = if(mono) Color.Transparent else foreground.copy(alpha = .08f),
                    border = if(mono) BorderStroke(1.dp, foreground) else null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                        AppIconButton(onClick = { onOpen(index - 1) }, enabled = enabled && index > 0, colors = colors) {
                            Icon(Icons.Outlined.ChevronLeft, "全书上一处")
                        }
                        Text("${index + 1} / $count", style = MaterialTheme.typography.labelLarge,
                            modifier = if(showTitle) Modifier else Modifier.weight(1f, fill = false),
                            textAlign = TextAlign.Center, maxLines = 2)
                        AppIconButton(onClick = { onOpen(index + 1) }, enabled = enabled && index < count - 1, colors = colors) {
                            Icon(Icons.Outlined.ChevronRight, "全书下一处")
                        }
                    }
                }
                if(onReturn != null) {
                    val returnTag = Modifier.testTag("reader-return-to-reading")
                    if(showReturnText) AppTextButton(onClick = onReturn, modifier = returnTag.padding(start = 8.dp),
                        enabled = enabled, colors = ButtonDefaults.textButtonColors(contentColor = foreground)) {
                        Icon(Icons.AutoMirrored.Outlined.Undo, null, Modifier.size(18.dp))
                        Text("回到刚才阅读处", Modifier.padding(start = 6.dp))
                    } else AppIconButton(onClick = onReturn, modifier = returnTag, enabled = enabled, colors = colors) {
                        Icon(Icons.AutoMirrored.Outlined.Undo, "回到刚才阅读处")
                    }
                }
                AppIconButton(onClick = onClose, colors = colors) {
                    Icon(Icons.Outlined.Close, "退出结果浏览")
                }
            }
        }
    }
}

/** 工具栏只展示页面投影并发出事件；搜索任务、导航和保存仍由阅读会话持有。 */
@Composable internal fun ReaderTopToolbar(
    state: ReaderTopToolbarState, search: ReaderChapterSearchState,
    menu: Boolean, reducedMotion: Boolean, toolbarBackground: Color, foreground: Color,
    modifier: Modifier, onHeightChanged: (Int) -> Unit,
    onBack: () -> Unit, onRefresh: () -> Unit, onToggleSearch: () -> Unit,
    onSpeech: () -> Unit, onAutoRead: () -> Unit, onReturnToReading: () -> Unit,
    onQueryChange: (String) -> Unit, onFind: (Int) -> Unit, onBookSearch: () -> Unit,
) {
    val monochrome = isMonochromeTheme()
    ReaderTopOverlay(menu, reducedMotion, modifier, toolbarBackground, foreground, "reader-top-toolbar") {
        // 此高度仅用于把搜索结果放在浮层下方。
        Column(Modifier.onSizeChanged { onHeightChanged(it.height) }) {
            TopAppBar(title = { Text(state.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium) }, navigationIcon = {
                AppIconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回") }
            }, actions = {
                if(!state.localBook) AppIconButton(onClick = onRefresh, enabled = !state.leaving) { Icon(Icons.Outlined.Refresh, "刷新本章译文") }
                AppIconButton(onClick = onToggleSearch) { Icon(Icons.Outlined.Search, "搜索本章") }
                AppIconButton(onClick = onAutoRead) { Icon(Icons.Outlined.PlayArrow, "自动阅读") }
                AppIconButton(onClick = onSpeech) {
                    if(state.speechStatus == ReadAloudService.SLEEP_TIMER_FINISHED) StickerAccent(Sticker.Sleep, state.speechStatus, Modifier.size(40.dp).semantics { contentDescription = "朗读定时已结束，打开朗读设置" })
                    else Icon(Icons.Outlined.VolumeUp, "朗读本章")
                }
            }, colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent, scrolledContainerColor = Color.Transparent, titleContentColor = foreground, actionIconContentColor = foreground, navigationIconContentColor = foreground))
            if(state.translationUpdated) AppTextButton(onClick = onRefresh, enabled = !state.leaving, colors = ButtonDefaults.textButtonColors(contentColor = foreground)) { Text("本书有新的译文，可刷新本章") }
            if(state.showReturnPoint && !search.visible) AppTextButton(onClick = onReturnToReading, enabled = state.returnEnabled,
                colors = ButtonDefaults.textButtonColors(contentColor = foreground), modifier = Modifier.testTag("reader-return-to-reading")) {
                Icon(Icons.AutoMirrored.Outlined.Undo, null, Modifier.size(18.dp)); Text("回到刚才阅读处", Modifier.padding(start = 6.dp))
            }
            AnimatedVisibility(search.visible,
                enter = if(reducedMotion) EnterTransition.None else fadeIn(tween(AppMotion.Quick)) + expandVertically(tween(AppMotion.Standard), expandFrom = Alignment.Top),
                exit = if(reducedMotion) ExitTransition.None else fadeOut(tween(AppMotion.Exit)) + shrinkVertically(tween(AppMotion.Release), shrinkTowards = Alignment.Top)
            ) {
                Column {
                Row(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    AppTextField(search.query, onQueryChange, label = { Text("搜索本章段落") }, singleLine = true, modifier = Modifier.weight(1f), enabled = search.visible,
                        trailingIcon = searchClearIcon(search.query, { onQueryChange("") }, enabled = search.visible),
                        colors = appTextFieldColors().copy(
                            focusedTrailingIconColor = foreground, unfocusedTrailingIconColor = foreground,
                            focusedTextColor = foreground, unfocusedTextColor = foreground,
                            focusedContainerColor = foreground.copy(alpha = .14f),
                            unfocusedContainerColor = foreground.copy(alpha = .07f),
                            focusedIndicatorColor = if (monochrome) foreground else Color.Transparent,
                            unfocusedIndicatorColor = if (monochrome) foreground else Color.Transparent,
                            focusedLabelColor = foreground,
                            unfocusedLabelColor = foreground.copy(alpha = if (monochrome) 1f else .78f),
                            cursorColor = foreground,
                        ))
                    AppTextButton(onClick = { onFind(1) }, enabled = search.visible && search.query.isNotBlank() && !search.finding,
                        colors = ButtonDefaults.textButtonColors(contentColor = foreground, disabledContentColor = foreground.copy(alpha = .38f))) { Text(if(search.finding) "查找中" else "查找") }
                }
                if(search.matchCount > 0) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${(search.matchIndex + 1).coerceAtLeast(0)} / ${search.matchCount}${if(search.matchCount == 2000) "+" else ""}", style = MaterialTheme.typography.labelMedium, color = foreground)
                    AppTextButton(onClick = { onFind(-1) }, enabled = !search.finding, colors = ButtonDefaults.textButtonColors(contentColor = foreground)) { Text("上一处") }
                    AppTextButton(onClick = { onFind(1) }, enabled = !search.finding, colors = ButtonDefaults.textButtonColors(contentColor = foreground)) { Text("下一处") }
                }
                AppTextButton(onClick = onBookSearch, modifier = Modifier.padding(horizontal = 12.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = foreground)) { Text("整本搜索（本地 / 已缓存章节）") }
                }
            }
        }
    }
}

/** 章末要能滑到菜单上方。用相同的控件尺寸计算留白，避免菜单收起时滚动范围变短。 */
internal object ReaderMenuLayout {
    val controlSize = 48.dp
    val seekPadding = 8.dp
    val singleRowWidth = controlSize * 6

    fun actionsPerRow(width: Dp) = if (width < singleRowWidth) 3 else 6

    fun endClearance(width: Dp, showProgressBar: Boolean): Dp {
        val actions = controlSize * (6 / actionsPerRow(width))
        return if (showProgressBar) actions + seekPadding + controlSize * 2 else actions
    }
}

internal data class ReaderBottomToolbarState(
    val previousPageEnabled: Boolean,
    val nextPageEnabled: Boolean,
    val seekEnabled: Boolean,
    val previousChapterEnabled: Boolean,
    val nextChapterEnabled: Boolean,
    val nextIsVolume: Boolean,
    val reading: ReaderBarState,
    val wide: Boolean,
    val seekOrigin: Float? = null,
)

@Composable internal fun ReaderBottomToolbar(
    state: ReaderBottomToolbarState, settings: ReaderSettings, menu: Boolean, reducedMotion: Boolean,
    toolbarBackground: Color, foreground: Color, readingStatusBarHeight: androidx.compose.ui.unit.Dp, statusColumns: Int, devices: ReaderBarDevices,
    modifier: Modifier, onHeightChanged: (Int) -> Unit,
    onPage: (Int) -> Unit, onSeek: (Float) -> Unit, onSeekFocusChanged: (Boolean) -> Unit,
    onPreviousChapter: () -> Unit, onNextChapter: () -> Unit, onToc: () -> Unit,
    onBookmark: () -> Unit, onReferences: () -> Unit, onPreferences: () -> Unit,
    speechControls: (@Composable () -> Unit)? = null, onSpeechHeightChanged: (Int) -> Unit = {},
    onChapterTitle: () -> Unit = {},
    onPageButtonsHeightChanged: (Int) -> Unit = {}, onUndoSeek: (() -> Unit)? = null,
    seekExcerpt: ((Float) -> String)? = null,
) {
    Column(modifier.testTag("reader-bottom-toolbar").onSizeChanged { onHeightChanged(it.height) }) {
        val persistentControls = speechControls != null || settings.showPageButtons || settings.visibleReadingStatusItems.isNotEmpty()
        Box(Modifier.fillMaxWidth().onSizeChanged { onSpeechHeightChanged(it.height) }) { speechControls?.invoke() }
        if(settings.showPageButtons) Row(Modifier.fillMaxWidth().testTag("reader-page-buttons")
            .onSizeChanged { onPageButtonsHeightChanged(it.height) }
            .background(toolbarBackground).monochromeDivider(atTop = true, color = foreground).padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
            val directions = if(settings.rightToLeftPageTurn) 1 downTo -1 step 2 else -1..1 step 2
            val unit = if(settings.staticPagination) "页" else "屏"
            for(direction in directions) {
                val previous = direction < 0
                AppOutlinedButton(onClick = { onPage(direction) },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = foreground, disabledContentColor = foreground.copy(alpha = .38f)),
                    enabled = if(previous) state.previousPageEnabled else state.nextPageEnabled) {
                    Text(if(previous) "上一$unit" else "下一$unit")
                }
            }
        }
        ReaderOverlayVisibility(menu, Modifier, enter = if(reducedMotion) EnterTransition.None else fadeIn(tween(AppMotion.Quick)) + slideInVertically(tween(AppMotion.Standard)) { it }, exit = if(reducedMotion) ExitTransition.None else fadeOut(tween(AppMotion.Exit)) + slideOutVertically(tween(AppMotion.Release)) { it }) {
            Surface(Modifier.monochromeDivider(atTop = true, color = foreground), color = toolbarBackground, contentColor = foreground) {
                Column(if(persistentControls) Modifier else Modifier.navigationBarsPadding()) {
                    if(settings.showProgressBar) ReaderSeekBar(state.reading.progress(),
                        pageCount = if(settings.staticPagination && state.reading.pageReady) state.reading.pageCount else null,
                        enabled = state.seekEnabled,
                        foreground = foreground, onSeek = onSeek, onUndoSeek = onUndoSeek,
                        originFraction = state.seekOrigin, trackBackground = toolbarBackground,
                        chapterTitle = state.reading.chapterTitle, seekExcerpt = seekExcerpt,
                        lastPage = settings.staticPagination && !settings.rowPagination && state.reading.pageReady &&
                            state.reading.pageCount > 0 && state.reading.pageIndex + state.reading.visiblePageCount >= state.reading.pageCount,
                        modifier = Modifier.padding(top = ReaderMenuLayout.seekPadding).onFocusChanged { onSeekFocusChanged(it.hasFocus) })
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        // 优先保留六个操作的触控区域，窄屏仅收紧间距和省略目录文字。
                        val closeToc = state.wide && settings.showWideToc
                        val tocLabel = if(closeToc) "收起目录" else "目录"
                        val labelWidth = with(LocalDensity.current) { (if(closeToc) 60.sp else 30.sp).toDp() }
                        val buttonWidth = ReaderMenuLayout.controlSize
                        val button = Modifier.size(buttonWidth)
                        val minimumWidth = ReaderMenuLayout.singleRowWidth
                        val inset = ((maxWidth - minimumWidth) / 2).coerceIn(0.dp, 12.dp)
                        val showTocLabel = maxWidth - inset * 2 >= buttonWidth * 5 + 44.dp + labelWidth
                        FlowRow(Modifier.fillMaxWidth().padding(horizontal = inset), maxItemsInEachRow = ReaderMenuLayout.actionsPerRow(maxWidth),
                            horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
                            AppIconButton(onClick = onPreviousChapter, modifier = button, enabled = state.previousChapterEnabled) { Icon(Icons.Outlined.SkipPrevious, "上一章") }
                            if(showTocLabel) AppTextButton(onClick = onToc, contentPadding = PaddingValues(horizontal = 8.dp), colors = ButtonDefaults.textButtonColors(contentColor = foreground)) {
                                Icon(Icons.AutoMirrored.Outlined.FormatListBulleted, null, Modifier.size(18.dp))
                                Text(" $tocLabel", maxLines = 1)
                            } else AppIconButton(onClick = onToc, modifier = button) { Icon(Icons.AutoMirrored.Outlined.FormatListBulleted, tocLabel) }
                            AppIconButton(onClick = onBookmark, modifier = button) { Icon(Icons.Outlined.Bookmarks, "本书书签与批注") }
                            AppIconButton(onClick = onReferences, modifier = button) { Icon(Icons.Outlined.Badge, "角色与术语速查") }
                            AppIconButton(onClick = onPreferences, modifier = button) { Icon(Icons.Outlined.TextFields, "阅读设置") }
                            AppIconButton(onClick = onNextChapter, modifier = button, enabled = state.nextChapterEnabled) { Icon(Icons.Outlined.SkipNext, if(state.nextIsVolume) "下一分卷" else "下一章") }
                        }
                    }
                }
            }
        }
        if(settings.visibleReadingStatusItems.isNotEmpty()) ReaderReadingStatusBar(state.reading, settings, statusColumns, foreground,
            Modifier.fillMaxWidth().background(toolbarBackground)
                .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal))
                .height(readingStatusBarHeight), devices = devices, onChapterTitle = onChapterTitle)
        if(persistentControls) Spacer(Modifier.fillMaxWidth().background(toolbarBackground).navigationBarsPadding())
    }
}

// 浮层显隐独立于外层自适应 Row 中会影响尺寸的扩展函数。
@Composable private fun ReaderOverlayVisibility(
    visible: Boolean,
    modifier: Modifier,
    enter: EnterTransition,
    exit: ExitTransition,
    content: @Composable androidx.compose.animation.AnimatedVisibilityScope.() -> Unit
) { AnimatedVisibility(visible, modifier, enter, exit, content = content) }
