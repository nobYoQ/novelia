@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package cc.novelia.app.ui.reader

import cc.novelia.app.ui.notes.ink

import cc.novelia.app.ui.theme.LanguageFontFaces
import cc.novelia.app.data.model.FontLanguage
import cc.novelia.app.ui.components.base.AppTextButton
import android.animation.ValueAnimator
import android.graphics.Typeface
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.CharacterStyle
import android.text.style.UnderlineSpan
import android.text.style.UpdateAppearance
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.model.Page
import cc.novelia.app.data.model.Position
import cc.novelia.app.data.model.ReaderSettings
import cc.novelia.app.reader.*
import cc.novelia.app.ui.components.media.IllustrationViewer
import cc.novelia.app.ui.components.media.IllustrationLoadError
import cc.novelia.app.ui.theme.AppMotion
import cc.novelia.app.ui.theme.LocalEInkMode
import cc.novelia.app.ui.theme.LocalReducedMotion
import cc.novelia.app.ui.components.media.RecoveringAsyncImage as AsyncImage
import coil.request.ImageRequest
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.launch
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.runtime.mutableFloatStateOf

/**
 * 静态分页的位置状态，适用于普通屏幕和电子纸。页码是测量结果，持久定位使用段落及字符锚点。
 * install 在字体/视口变化后重新找页，move 才把锚点推进到用户实际翻到的页首，
 * 避免连续多次中间测量把位置逐步向前“吸附”。ready 为 false 时禁止按旧页表翻页。
 */
@Stable internal class EInkPageState(initial: Position?) : ReaderPager {
    // 渲染器将此列表实例绑定到已测量文本快照；即使新测量的行值相等，
    // 也须替换旧列表实例，避免关联到旧快照。
    override var pages by mutableStateOf<List<StaticPage>>(emptyList(), referentialEqualityPolicy())
        private set
    override var pageIndex by mutableIntStateOf(0)
        private set
    override var ready by mutableStateOf(false)
        private set
    override var visiblePageCount by mutableIntStateOf(1)
        private set
    private var anchorParagraph = ((initial?.index ?: 0) - 1).coerceAtLeast(CHAPTER_HEADING_PARAGRAPH)
    private var anchorOffset = initial?.textOffset ?: 0
    private var sourceParagraph: Int? = null
    private var content = emptyList<ReadingParagraph>()
    val current get() = pages.getOrNull(pageIndex)
    override val paragraph get() = current?.lines?.firstOrNull()?.paragraph ?: anchorParagraph
    override val textOffset get() = current?.lines?.firstOrNull()?.start ?: anchorOffset
    override val sourceIndex get() = content.getOrNull(paragraph)?.index ?: sourceParagraph
    /** 保存、切换模式和刷新使用请求的字符锚点；页首只用于当前页的显示与交互。 */
    override val anchor get() = ReadingRestoreAnchor(anchorParagraph, sourceParagraph, anchorOffset)
    override val canGoBack get() = pageIndex > 0
    override val canGoForward get() = pageIndex + visiblePageCount < pages.size

    fun install(next: List<StaticPage>, paragraphs: List<ReadingParagraph> = content, columns: Int = 1) {
        val previousParagraph = content.getOrNull(anchorParagraph)
        sourceParagraph?.let { source ->
            anchorParagraph = paragraphs.indexOfFirst { it.index >= source }.takeIf { it >= 0 }
                ?: paragraphs.lastIndex.coerceAtLeast(0)
        }
        // 语言顺序变化后，拼接文本中的字符偏移含义也会变化；
        // 此时恢复整个原始段落，避免译文与原文分离。
        if(previousParagraph != null && previousParagraph.parts != paragraphs.getOrNull(anchorParagraph)?.parts) anchorOffset = 0
        content = paragraphs
        sourceParagraph = paragraphs.getOrNull(anchorParagraph)?.index
        pages = next
        visiblePageCount = columns.coerceIn(1, 2)
        // 视口连续测量期间始终保留请求的字符位置；
        // 若每次对齐到临时页首，会逐步丢失原来的阅读位置。
        pageIndex = spreadStart(pageForAnchor(next, anchorParagraph, anchorOffset), next.size, visiblePageCount)
        // 章末入口、缺失的独立标题等没有对应段落时，才回退到实际页首。
        if(anchorParagraph !in paragraphs.indices &&
            !(anchorParagraph == CHAPTER_HEADING_PARAGRAPH && next.firstOrNull()?.lines?.firstOrNull()?.paragraph == CHAPTER_HEADING_PARAGRAPH)) {
            val first = current?.lines?.firstOrNull()
            anchorParagraph = first?.paragraph ?: CHAPTER_HEADING_PARAGRAPH
            anchorOffset = first?.start ?: 0
            sourceParagraph = paragraphs.getOrNull(anchorParagraph)?.index
        }
        ready = true
    }
    override fun invalidate() { ready = false }
    /** 极快的纯插图测量可能早于上一帧的失效副作用完成；只确认当前显示的同一份页表。 */
    fun confirm(pages: List<StaticPage>) { if (this.pages === pages) ready = true }
    override fun move(direction: Int) {
        if (ready && pages.isNotEmpty()) {
            pageIndex = spreadStart(pageIndex + direction * visiblePageCount, pages.size, visiblePageCount)
            anchorParagraph = paragraph
            anchorOffset = textOffset
            sourceParagraph = content.getOrNull(anchorParagraph)?.index
        }
    }
    override fun seekPage(index: Int) {
        if(!ready || pages.isEmpty()) return
        pageIndex = spreadStart(index, pages.size, visiblePageCount)
        anchorParagraph = paragraph
        anchorOffset = textOffset
        sourceParagraph = content.getOrNull(anchorParagraph)?.index
    }
    override fun find(paragraph: Int, offset: Int, source: Int?) {
        anchorParagraph = paragraph
        anchorOffset = offset.coerceAtLeast(0)
        sourceParagraph = source ?: content.getOrNull(paragraph)?.index
        pageIndex = spreadStart(pageForAnchor(pages, paragraph, anchorOffset), pages.size, visiblePageCount)
    }
}

internal data class MeasuredEInkChapter(val paragraphs: List<ReadingParagraph>, val layouts: Map<Int, StaticLayout>, val pages: List<StaticPage>)
internal class MeasuredChapterLines(val layouts: Map<Int, StaticLayout>, val lines: List<PageLine>)
private data class EInkMeasureInput(val paragraphs: List<ReadingParagraph>, val title: String, val typography: List<Any>, val width: Int, val height: Int, val density: Float, val fontScale: Float, val columns: Int)
private data class EInkMeasurement(val input: EInkMeasureInput, val chapter: MeasuredEInkChapter)

/** 在当前主题画笔上应用辅文本透明度，不保存固定颜色。 */
private class SecondaryOpacity(private val alpha: Float) : CharacterStyle(), UpdateAppearance {
    override fun updateDrawState(paint: TextPaint) { paint.alpha = (paint.alpha * alpha).toInt().coerceIn(0, 255) }
}

/**
 * 用 Android StaticLayout 一次测量整章，再把不可分的行交给纯分页算法。
 * width/height 为像素，字号沿用 Compose 的 sp 换算，保留系统非线性字体缩放；段距使用 dp。
 * 拼接标签、缩进和语言分隔符的顺序必须与 paragraphPartStarts 一致，才能复用搜索字符锚点。
 * 返回的段落、布局与页表属于同一测量快照，显示时不能与新一轮内容混用。
 */
internal suspend fun measurePagedChapter(paragraphs: List<ReadingParagraph>, settings: ReaderSettings, width: Int, height: Int, density: Density,
    readerTypeface: Typeface = Typeface.SANS_SERIF, title: String = "", faces: LanguageFontFaces = LanguageFontFaces.uniform(readerTypeface),
    titleLanguage: FontLanguage? = null, checkCancelled: () -> Unit = {}): MeasuredEInkChapter {
    val measured = measureChapterLines(paragraphs, settings, width, height, density, faces, title, titleLanguage, checkCancelled)
    val paired = paragraphs.indices.filterTo(mutableSetOf()) { paragraphs[it].parts.size > 1 }
    val gap = with(density) { settings.resolvedParagraphSpacing.dp.roundToPx() }
    return MeasuredEInkChapter(paragraphs, measured.layouts, paginateLines(measured.lines, height, gap, paired, checkCancelled))
}

/** 长章按连续段落分组。画笔和文本只在各自任务内创建，按原顺序合并后再统一分页。 */
internal suspend fun measureChapterLines(paragraphs: List<ReadingParagraph>, settings: ReaderSettings, width: Int, height: Int,
    density: Density, faces: LanguageFontFaces, title: String, titleLanguage: FontLanguage?, checkCancelled: () -> Unit,
    maxWorkers: Int = Runtime.getRuntime().availableProcessors().coerceIn(1, 3)): MeasuredChapterLines {
    val workers = if(paragraphs.size < 32 || maxWorkers <= 1) 1 else {
        val characters = paragraphs.sumOf { paragraph -> paragraph.parts.sumOf { it.text.length.toLong() } }
        (characters / 32_000).coerceIn(1L, maxWorkers.toLong()).toInt()
    }
    if(workers == 1) return measureChapterRange(paragraphs, paragraphs.indices, settings, width, height, density,
        faces, title, titleLanguage, checkCancelled)
    return coroutineScope {
        val chunks = (0 until workers).map { worker ->
            async(Dispatchers.Default) {
                val range = worker * paragraphs.size / workers until (worker + 1) * paragraphs.size / workers
                val task = currentCoroutineContext()
                measureChapterRange(paragraphs, range, settings, width, height, density, faces, title, titleLanguage) {
                    task.ensureActive()
                    checkCancelled()
                }
            }
        }.awaitAll()
        val layouts = LinkedHashMap<Int, StaticLayout>(paragraphs.size)
        val lines = ArrayList<PageLine>(chunks.sumOf { it.lines.size })
        for(chunk in chunks) {
            checkCancelled()
            layouts.putAll(chunk.layouts)
            lines.addAll(chunk.lines)
        }
        MeasuredChapterLines(layouts, lines)
    }
}

private fun measureChapterRange(paragraphs: List<ReadingParagraph>, range: IntRange, settings: ReaderSettings, width: Int,
    height: Int, density: Density, faces: LanguageFontFaces, title: String, titleLanguage: FontLanguage?,
    checkCancelled: () -> Unit): MeasuredChapterLines {
    val layouts = mutableMapOf<Int, StaticLayout>()
    val typography = settings.readerTypography(density)
    val lineSpacingPx = with(density) { typography.lineSpacing.dp.toPx() }
    val letterSpacingPx = with(density) { typography.letterSpacing.dp.toPx() }
    val lines = mutableListOf<PageLine>()
    if(range.first == 0) chapterHeading(title, paragraphs)?.let { heading ->
        checkCancelled()
        val paint = TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textSize = with(density) { (typography.fontSize * 1.25f).dp.toPx() }
            letterSpacing = letterSpacingPx / textSize
            color = android.graphics.Color.BLACK
            typeface = Typeface.create(faces.baseTypeface, Typeface.BOLD)
        }
        val layout = readerNativeLayout(SpannableStringBuilder(heading).apply { faces.applyTo(this, hint = titleLanguage, emphasis = Typeface.BOLD) }, paint, width, lineSpacingPx)
        layouts[CHAPTER_HEADING_PARAGRAPH] = layout
        for(line in 0 until layout.lineCount) {
            checkCancelled()
            lines += PageLine(CHAPTER_HEADING_PARAGRAPH, layout.getLineStart(line), layout.getLineEnd(line),
                layout.getLineBottom(line) - layout.getLineTop(line))
        }
    }
    for(index in range) {
        checkCancelled()
        val paragraph = paragraphs[index]
        if (paragraph.imageUrl != null || paragraph.localImageId != null) {
            lines += PageLine(index, 0, 0, height, image = true)
        } else {
            val text = SpannableStringBuilder()
            paragraph.parts.forEachIndexed { partIndex, part ->
                checkCancelled()
                if (partIndex > 0) text.append(READING_PART_SEPARATOR)
                val partStart = text.length
                if (settings.parallel && part.source in listOf("sakura", "gpt", "youdao")) text.append(part.source.uppercase()).append("\n")
                val start = text.length
                text.append(settings.indentText)
                val bodyStart = text.length
                text.append(part.text)
                val styledPart = if(part.inline.isEmpty()) part else part.withInlinePreferences(settings)
                if(styledPart.inline.isNotEmpty()) text.addReaderInline(styledPart, bodyStart, width, faces)
                faces.applyTo(text, partStart, text.length, part.fontLanguage)
                if (part.secondary) {
                    text.setSpan(SecondaryOpacity(settings.secondaryAlpha), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    text.setSpan(ReaderTextSizeSpan(with(density) { typography.partFontSize(true).dp.toPx() }, letterSpacingPx), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    if (settings.underline) text.setSpan(UnderlineSpan(), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                if(text.length > partStart) text.setSpan(ReaderLineHeightSpan(
                    readerLineHeightPx(with(density) { typography.partFontSize(part.secondary).dp.toPx() }, lineSpacingPx),
                    styledPart.inline.any { it.kind == cc.novelia.app.data.model.InlineKind.Ruby }),
                    partStart, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            if (text.isEmpty()) text.append(" ")
            val paint = TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                textSize = with(density) { typography.fontSize.dp.toPx() }
                letterSpacing = letterSpacingPx / textSize
                color = android.graphics.Color.BLACK
                typeface = faces.baseTypeface
            }
            val layout = readerNativeLayout(text, paint, width, lineSpacingPx)
            layouts[index] = layout
            for (line in 0 until layout.lineCount) {
                if (line % 32 == 0) checkCancelled()
                lines += PageLine(index, layout.getLineStart(line), layout.getLineEnd(line), layout.getLineBottom(line) - layout.getLineTop(line))
            }
        }
    }
    return MeasuredChapterLines(layouts, lines)
}

/**
 * 绘制预先测量的完整行，翻页复用布局，手势在释放时最多提交一次翻页。
 * 字体、内容或视口变化才重新测量；电子纸与减少动效模式直接切页，普通模式可使用短过渡。
 * Canvas 只裁切当前页片段，同时提供可访问性文本、搜索高亮与段落长按入口。
 */
@Composable internal fun EInkPage(
    paragraphs: List<ReadingParagraph>, settings: ReaderSettings, state: EInkPageState,
    modifier: Modifier = Modifier, imageModel: (ReadingParagraph) -> Any?,
    onToggleMenu: () -> Unit, onSelect: (ReadingParagraph) -> Unit, onPage: (Int) -> Unit,
    background: Color = Color.White, foreground: Color = Color.Black,
    activeMatch: ReadingTextMatch? = null,
    annotations: List<ReaderAnnotation> = emptyList(),
    highlightLayers: List<ReaderHighlightLayer> = listOfNotNull(activeMatch?.let { ReaderHighlightLayer(it, 1f) }),
    interactionEnabled: Boolean = true, contentPadding: PaddingValues = PaddingValues(0.dp), onNavigate: () -> Unit = {},
    onNote: (String) -> Unit = {}, chapterTitle: String = "", titleLanguage: FontLanguage? = null, onLink: (String) -> Unit = {},
    pageColumns: Int = 1, verticalFolds: List<IntRect> = emptyList(),
    onOpenImage: ((ReadingParagraph) -> Unit)? = null,
) {
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val pageTurnAxis = settings.pageTurnAxis
    val columns = pageColumns.coerceIn(1, 2)
    val horizontalPadding = contentPadding.calculateLeftPadding(layoutDirection) + contentPadding.calculateRightPadding(layoutDirection)
    val trackFold = columns == 2 && verticalFolds.isNotEmpty()
    var windowPosition by remember(trackFold) { mutableStateOf<IntOffset?>(null) }
    val pageWidthModifier = if(columns == 1) Modifier.wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = settings.width.dp)
        else Modifier
    val foldPositionModifier = if(trackFold) Modifier.onGloballyPositioned { coordinates ->
        val position = coordinates.positionInWindow()
        windowPosition = IntOffset(position.x.roundToInt(), position.y.roundToInt())
    } else Modifier
    val context = LocalContext.current
    val font = rememberReaderFont(settings)
    var expandedImage by remember { mutableStateOf<Pair<Any, String?>?>(null) }
    val animate = !settings.eInkMode && !LocalEInkMode.current && !LocalReducedMotion.current && ValueAnimator.areAnimatorsEnabled()
    val turnDuration = if(columns == 2) AppMotion.Quick else AppMotion.Standard
    // 旧页的图层可能比页码提交晚一帧退出。让它保留终点位移，新页从零开始。
    val pageShift = remember(state, state.pageIndex, columns) { mutableFloatStateOf(0f) }
    var pageOffset by pageShift
    var dragAxis by remember { mutableIntStateOf(0) }
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    var transitionJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var previousPageIndex by remember(state.pages) { mutableIntStateOf(state.pageIndex) }
    var incomingOffset by remember { mutableFloatStateOf(0f) }
    var outgoingPageIndex by remember { mutableStateOf<Int?>(null) }
    var gestureTarget by remember { mutableStateOf<Int?>(null) }
    val dragScope = rememberCoroutineScope()
    val latestPage by rememberUpdatedState(onPage)
    val canInteract = interactionEnabled && expandedImage == null
    // 页码、排版或交互状态改变后，不允许旧动画继续提交到新页面。
    LaunchedEffect(state.pages, state.pageIndex, columns, animate, canInteract, pageTurnAxis) {
        val from = previousPageIndex
        val direction = (state.pageIndex - from).coerceIn(-1, 1) * pageTurnAxis
        val gestureCommitted = gestureTarget == state.pageIndex
        gestureTarget = null
        previousPageIndex = state.pageIndex
        transitionJob?.cancel()
        pageOffset = 0f
        outgoingPageIndex = null
        incomingOffset = 0f
        // 朗读、音量键和翻页按钮直接改变页码时，也走与手势一致的页面过渡。
        if(animate && canInteract && !gestureCommitted && abs(state.pageIndex - from) == state.visiblePageCount && state.pages.getOrNull(from) != null) {
            dragAxis = 0
            incomingOffset = direction.toFloat()
            outgoingPageIndex = from
            try {
                androidx.compose.animation.core.animate(direction.toFloat(), 0f,
                    animationSpec = tween(turnDuration, easing = FastOutSlowInEasing)) { value, _ -> incomingOffset = value }
            } finally { outgoingPageIndex = null; incomingOffset = 0f }
        }
    }
    val settle: (Int) -> Unit = { direction ->
        transitionJob?.cancel()
        val hasNeighbor = if(direction > 0) state.canGoForward else if(direction < 0) state.canGoBack else true
        if (!animate || (direction != 0 && !hasNeighbor)) {
            pageOffset = 0f
            if (direction != 0) latestPage(direction)
        } else {
            val start = pageOffset
            val target = (-direction * pageTurnAxis).toFloat()
            transitionJob = dragScope.launch {
                androidx.compose.animation.core.animate(start, target,
                    animationSpec = tween(if(direction == 0) AppMotion.Quick else turnDuration,
                        easing = FastOutSlowInEasing)) { value, _ -> pageOffset = value }
                if(direction != 0) {
                    gestureTarget = state.pageIndex + direction * state.visiblePageCount
                    latestPage(direction)
                    if(gestureTarget != state.pageIndex) {
                        gestureTarget = null
                        pageOffset = 0f
                    }
                }
            }
        }
    }
    val latestSettle by rememberUpdatedState(settle)
    val eInk = settings.eInkMode || LocalEInkMode.current
    val tapNavigation = rememberReaderTapNavigation(settings.tapPageTurn, canInteract, onToggleMenu, { direction ->
        if(transitionJob?.isActive != true) {
            dragAxis = 0
            pageOffset = 0f
            settle(direction)
        }
    }, settings.resolvedTapZoneMap, onNavigate, showFeedback = settings.tapPageTurnFeedbackEnabled(eInk))
    BoxWithConstraints(
        modifier.background(background).clipToBounds()
            .readerTapFeedback(tapNavigation, foreground, eInk)
            .readerTapNavigation(tapNavigation)
            .pointerInput(settings.horizontalPageTurn, pageShift, animate, canInteract, pageTurnAxis) {
                if(!canInteract || !settings.horizontalPageTurn) return@pointerInput
                var total = androidx.compose.ui.geometry.Offset.Zero
                var axisLocked = false
                val velocity = androidx.compose.ui.input.pointer.util.VelocityTracker()
                detectDragGestures(
                    onDragStart = {
                        transitionJob?.cancel()
                        total = androidx.compose.ui.geometry.Offset.Zero
                        axisLocked = false
                        velocity.resetTracking()
                    },
                    onDragCancel = { latestSettle(0) },
                    onDragEnd = {
                        val enabled = dragAxis == 0 && settings.horizontalPageTurn
                        val distance = if(dragAxis == 0) total.x else total.y
                        val speed = velocity.calculateVelocity().let { if(dragAxis == 0) it.x else it.y }
                        val fling = abs(speed) >= 750.dp.toPx() && abs(distance) >= viewConfiguration.touchSlop && speed * distance > 0f
                        val passed = abs(distance) >= 40.dp.toPx() || fling
                        val direction = swipePageDirection(if(fling) speed else distance, pageTurnAxis)
                        latestSettle(if(enabled && tapNavigation.canSwipe && passed) direction else 0)
                    }
                ) { change, amount ->
                    if(!tapNavigation.canSwipe) return@detectDragGestures
                    change.consume()
                    if(!axisLocked) {
                        val axis = if(abs(amount.x) >= abs(amount.y)) 0 else 1
                        if(dragAxis != axis) pageOffset = 0f
                        dragAxis = axis
                        axisLocked = true
                    }
                    total += amount
                    velocity.addPosition(change.uptimeMillis, change.position)
                    val enabled = dragAxis == 0 && settings.horizontalPageTurn
                    if(animate && enabled) {
                        val extent = (if(dragAxis == 0) viewport.width else viewport.height).toFloat()
                        val delta = if(dragAxis == 0) amount.x else amount.y
                        if(extent > 0) {
                            val direction = swipePageDirection(pageOffset + delta / extent, pageTurnAxis)
                            val resistance = if((direction > 0 && !state.canGoForward) || (direction < 0 && !state.canGoBack)) .15f else 1f
                            pageOffset = (pageOffset + delta * resistance / extent).coerceIn(-1f, 1f)
                        }
                    }
                }
            }
            // 手势覆盖整个阅读区；限宽只作用于居中的正文和分页测量。
            .then(pageWidthModifier).fillMaxWidth()
            .padding(if(columns == 1) contentPadding else PaddingValues(top = contentPadding.calculateTopPadding(), bottom = contentPadding.calculateBottomPadding())).clipToBounds()
            .then(foldPositionModifier)
    ) {
        val height = constraints.maxHeight.coerceAtLeast(1)
        val spread = if(columns == 2 && constraints.hasBoundedWidth && constraints.hasBoundedHeight) with(density) {
            val viewportBounds = IntRect(windowPosition ?: IntOffset.Zero, IntSize(constraints.maxWidth, height))
            readerSpreadLayout(viewportBounds, if(windowPosition != null) verticalFolds else emptyList(),
                settings.width.dp.roundToPx(), 16.dp.roundToPx(), (horizontalPadding / 2).roundToPx())
        } else null
        val width = spread?.pageWidth ?: constraints.maxWidth.coerceAtLeast(1)
        val waitingForFoldPosition = trackFold && windowPosition == null
        val typography = listOf(settings.readerTypography(density), settings.paragraphSpacing, settings.resolvedIndentSize, settings.parallel, settings.underline, settings.secondaryAlpha, font, titleLanguage?.tag.orEmpty(),
            settings.showEpubRuby, settings.epubFootnotePopup, settings.showEpubStyles)
        val input = EInkMeasureInput(paragraphs, chapterTitle, typography, width, height, density.density, density.fontScale, columns)
        val measured by produceState<EInkMeasurement?>(null, input, waitingForFoldPosition) {
            if(waitingForFoldPosition) return@produceState
            if(value != null) delay(120)
            if (!font.loading && width != Constraints.Infinity && height != Constraints.Infinity) {
                val next = withContext(Dispatchers.Default) {
                    val jobContext = currentCoroutineContext()
                    measurePagedChapter(paragraphs, settings, width, height, density, title = chapterTitle, faces = font, titleLanguage = titleLanguage) { jobContext.ensureActive() }
                }
                state.install(next.pages, next.paragraphs, columns)
                value = EInkMeasurement(input, next)
            }
        }
        val chapter = measured?.takeIf { !waitingForFoldPosition && it.input == input && state.pages === it.chapter.pages }?.chapter
        SideEffect { if(chapter == null) state.invalidate() else state.confirm(chapter.pages) }
        if (chapter == null) Text("正在分页…", Modifier.align(Alignment.Center), color = foreground)
        else {
            BoxWithConstraints(Modifier.fillMaxSize().testTag(if(columns == 2) "reader-dual-page" else "reader-single-page").clipToBounds().onSizeChanged { viewport = it }) {
                val extent = (if(dragAxis == 0) constraints.maxWidth else constraints.maxHeight).toFloat()
                // 只在相邻页改变时重组，逐帧的位移和透明度由图层读取。
                val direction by remember(pageShift, animate, pageTurnAxis) {
                    derivedStateOf { if(animate) swipePageDirection(pageOffset, pageTurnAxis) else 0 }
                }
                @Composable fun body(firstPage: Int, offset: () -> Float = { 0f }, opacity: () -> Float = { 1f }) {
                    val spreadModifier = Modifier.fillMaxSize().graphicsLayer {
                            translationX = if(columns == 1 && dragAxis == 0) offset() else 0f
                            translationY = if(columns == 1 && dragAxis == 1) offset() else 0f
                            alpha = opacity()
                        }.background(background)
                    @Composable fun page(index: Int, modifier: Modifier) {
                        PageBody(chapter.pages.getOrNull(index), chapter, settings, foreground, highlightLayers, annotations, density, context,
                            tapNavigation, onSelect, imageModel, { paragraph, model ->
                                if (canInteract) {
                                    tapNavigation.cancel()
                                    if (onOpenImage != null) onOpenImage(paragraph) else expandedImage = model to paragraph.imageDescription
                                }
                            }, constraints.maxHeight,
                            { if (canInteract) { tapNavigation.cancel(); onNote(it) } },
                            { if (canInteract) { tapNavigation.cancel(); onLink(it) } }, modifier)
                    }
                    if(spread == null) page(firstPage, spreadModifier)
                    else CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        val leftPage = firstPage + if(settings.rightToLeftPageTurn) 1 else 0
                        val rightPage = firstPage + if(settings.rightToLeftPageTurn) 0 else 1
                        val pageModifier = Modifier.width(with(density) { spread.pageWidth.toDp() }).fillMaxHeight().clipToBounds()
                        Box(spreadModifier) {
                            page(leftPage, Modifier.absoluteOffset { IntOffset(spread.leftPageX, 0) }.then(pageModifier).testTag("reader-left-page"))
                            spread.dividerX?.let { x ->
                                Box(Modifier.absoluteOffset { IntOffset(x - 1.dp.roundToPx() / 2, 0) }
                                    .width(1.dp).fillMaxHeight().background(foreground.copy(alpha = .12f)))
                            }
                            page(rightPage, Modifier.absoluteOffset { IntOffset(spread.rightPageX, 0) }.then(pageModifier).testTag("reader-right-page"))
                        }
                    }
                }
                val outgoing = outgoingPageIndex
                if(columns == 2) {
                    // 折叠屏两侧的页框与中缝固定，正文在原位交叉淡化，不横跨折痕平移。
                    // 底层保持不透明，顶层连同纸张背景淡入，避免叠加透明度使背景闪烁。
                    if(animate && outgoing != null) {
                        body(outgoing, opacity = { if (background == Color.Transparent) abs(incomingOffset).coerceIn(0f, 1f) else 1f })
                        body(state.pageIndex, opacity = { (1f - abs(incomingOffset)).coerceIn(0f, 1f) })
                    } else {
                        val neighbor = state.pageIndex + direction * state.visiblePageCount
                        val fadeCurrent = background == Color.Transparent && animate && direction != 0 && neighbor in chapter.pages.indices
                        body(state.pageIndex, opacity = { if (fadeCurrent) (1f - abs(pageOffset)).coerceIn(0f, 1f) else 1f })
                        if(animate && direction != 0 && neighbor in chapter.pages.indices) {
                            body(neighbor, opacity = { abs(pageOffset).coerceIn(0f, 1f) })
                        }
                    }
                } else if(animate && outgoing != null) {
                    val pageDirection = (state.pageIndex - outgoing).coerceIn(-1, 1) * pageTurnAxis
                    body(outgoing, offset = { (incomingOffset - pageDirection) * extent })
                    body(state.pageIndex, offset = { incomingOffset * extent })
                } else {
                    val neighbor = state.pageIndex + direction * state.visiblePageCount
                    if(direction != 0 && neighbor >= 0 && neighbor < chapter.pages.size) {
                        body(neighbor, offset = { (pageOffset + direction * pageTurnAxis) * extent })
                    }
                    body(state.pageIndex, offset = { if(animate) pageOffset * extent else 0f })
                }
            }
        }
    }
    expandedImage?.let { (model, description) -> IllustrationViewer(model, description = description) { expandedImage = null } }
}

/**
 * 单页正文渲染，供跟手翻页同时绘制当前页与相邻页。
 *
 * 从 [EInkPage] 抽出：拖动时两页共存，必须把渲染逻辑做成可复用组件，
 * 各自持有独立的图片重试等局部状态。
 */
@Composable
internal fun PageBody(
    page: StaticPage?,
    chapter: MeasuredEInkChapter,
    settings: ReaderSettings,
    foreground: Color,
    highlightLayers: List<ReaderHighlightLayer>,
    annotations: List<ReaderAnnotation>,
    density: Density,
    context: android.content.Context,
    tapNavigation: ReaderTapNavigation,
    onSelect: (ReadingParagraph) -> Unit,
    imageModel: (ReadingParagraph) -> Any?,
    onExpandImage: (ReadingParagraph, Any) -> Unit,
    viewportHeight: Int,
    onNote: (String) -> Unit,
    onLink: (String) -> Unit,
    modifier: Modifier = Modifier,
) {

    val monochrome = LocalEInkMode.current || cc.novelia.app.ui.theme.isMonochromeTheme()
    // 连续行带可能同时露出超大单行和相邻行；分别缩放超大行，不能把整段一起压缩。
    val groups = remember(page, viewportHeight) {
        val result = mutableListOf<MutableList<PageLine>>()
        page?.lines.orEmpty().forEach { line ->
            val last = result.lastOrNull()
            if(last == null || last.last().paragraph != line.paragraph || last.last().height > viewportHeight || line.height > viewportHeight)
                result += mutableListOf(line)
            else last += line
        }
        result
    }
    // 正文仅显示 readerTapFeedback 的分区提示，避免默认涟漪按容器大小给整页染色。
    Column(modifier.combinedClickable(
        interactionSource = remember { MutableInteractionSource() }, indication = null,
        onClickLabel = "显示或收起阅读工具栏", onClick = tapNavigation::click)) {
        groups.forEachIndexed { groupIndex, lines ->
            val index = lines.first().paragraph
            if(groupIndex > 0 && groups[groupIndex - 1].first().paragraph != index) Spacer(Modifier.height(settings.resolvedParagraphSpacing.dp))
            val paragraph = chapter.paragraphs.getOrNull(index)
            if (lines.first().image && paragraph != null) {
                val model = imageModel(paragraph)
                var retry by remember(model) { mutableIntStateOf(0) }
                val request = remember(context, model, retry) {
                    ImageRequest.Builder(context).data(model).setParameter("readerRetry", retry).crossfade(false).build()
                }
                var failed by remember(model) { mutableStateOf(false) }
                Box(Modifier.fillMaxWidth().height(with(density) { viewportHeight.toDp() }).combinedClickable(
                    interactionSource = remember { MutableInteractionSource() }, indication = null,
                    onClick = tapNavigation::click,
                    onLongClickLabel = "放大查看插图", onLongClick = { if(model != null) onExpandImage(paragraph, model) }), contentAlignment = Alignment.Center) {
                    AsyncImage(request, paragraph.imageDescription ?: "小说插图", Modifier.fillMaxSize(), contentScale = ContentScale.Fit,
                        onLoading = { failed = false }, onSuccess = { failed = false }, onError = { failed = true })
                    if(failed) IllustrationLoadError(model, foreground) {
                        AppTextButton(onClick = { retry++ }) { Text("重新加载插图", color = foreground) }
                    }
                }
            } else {
                val layout = chapter.layouts.getValue(index)
                val top = layout.getLineTop(layout.getLineForOffset(lines.first().start))
                val sliceHeight = lines.sumOf { it.height }
                // 超大系统字号可能使一行文字高于整个横屏视口；
                // 此时缩放适配该行，避免裁切字形。
                val drawScale = if(lines.size == 1) (viewportHeight.toFloat() / sliceHeight).coerceAtMost(1f) else 1f
                val offsets = remember(paragraph, settings.parallel, settings.resolvedIndentSize) {
                    paragraph?.let { paragraphPartStarts(it, settings).mapIndexed { part, start ->
                        part to start + settings.resolvedIndentSize
                    }.toMap() }.orEmpty()
                }
                val references = rememberParagraphReferences(paragraph)
                val visibleTerms = remember(references, offsets, lines) {
                    references.filter { mark ->
                        val start = offsets.getValue(mark.part)
                        start + mark.end > lines.first().start && start + mark.start < lines.last().end
                    }
                }
                val referenceMask = remember(layout, offsets, visibleTerms, lines) {
                    layout.referencePath(visibleTerms, offsets, lines.first().start, lines.last().end)
                }
                val geometry = remember(layout, top, drawScale, lines) {
                    layout.markLayout(top, drawScale, lines.first().start, lines.last().end)
                }
                val strokes = rememberUnderlineStrokes(annotations.filter { it.match.paragraph == index }.associate { mark ->
                    val base = offsets.getValue(mark.match.part)
                    androidx.compose.ui.text.TextRange(base + mark.match.start, base + mark.match.end) to mark.color.ink(foreground, monochrome)
                })
                val visibleText = layout.text.subSequence(lines.first().start, lines.last().end).toString()
                Canvas(Modifier.fillMaxWidth().height(with(density) { (sliceHeight * drawScale).toDp() }).clipToBounds()
                    .then(if(index == CHAPTER_HEADING_PARAGRAPH) Modifier.testTag("reader-page-chapter-title") else Modifier)
                    .semantics {
                        text = AnnotatedString(visibleText)
                        if(index == CHAPTER_HEADING_PARAGRAPH) heading()
                    }
                    .then(if(paragraph == null) Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null,
                        onClickLabel = "显示或收起阅读工具栏", onClick = tapNavigation::click)
                    else Modifier.bodyTextActions(paragraph, offsets, { geometry }, { position ->
                        val action = position?.let { layout.inlineActionAt(it.x / drawScale, it.y / drawScale + top) }
                        if (action != null) action.activate(onNote, onLink) else tapNavigation.click()
                    }, { onSelect(paragraph) }, visibleTerms, tapNavigation::cancel) {
                        (layout.text as? Spanned)?.readerAccessibilityActions(lines.first().start, lines.last().end, onNote, onLink).orEmpty()
                    })) {
                    drawIntoCanvas { canvas ->
                        val native = canvas.nativeCanvas
                        native.save()
                        native.scale(drawScale, drawScale)
                        native.translate(0f, -top.toFloat())
                        if(paragraph != null) {
                            highlightLayers.filter { it.match.paragraph == index && it.match.end > it.match.start }.forEach { layer ->
                                val match = layer.match
                                val start = match.textOffset(paragraph, settings).coerceIn(0, layout.text.length)
                                val end = (start + match.end - match.start).coerceIn(start, layout.text.length)
                                val path = android.graphics.Path()
                                layout.getSelectionPath(start, end, path)
                                native.drawPath(path, android.graphics.Paint().apply { color = foreground.copy(alpha = .2f * layer.alpha).toArgb() })
                            }
                        }
                        layout.paint.color = foreground.toArgb()
                        layout.drawReferenceText(native, referenceMask)
                        strokes.forEach { stroke ->
                            layout.drawNoteUnderline(native, stroke, 1.3.dp.toPx(), lines.first().start, lines.last().end)
                        }
                        native.restore()
                    }
                }
            }
        }
        if (page?.lines.isNullOrEmpty()) Text("本章暂无正文", color = foreground)
    }
}
