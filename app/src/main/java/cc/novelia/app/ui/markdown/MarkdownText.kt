@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package cc.novelia.app.ui.markdown

import android.graphics.Paint
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.LineHeightSpan
import android.text.style.ReplacementSpan
import android.view.View
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import cc.novelia.app.data.markdown.MarkdownLinks
import java.net.URI
import cc.novelia.app.ui.components.media.IllustrationViewer
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.theme.LanguageFontFaces
import cc.novelia.app.ui.theme.LocalInterfaceFaces
import cc.novelia.app.ui.theme.nativeTypeface
import io.noties.markwon.AbstractMarkwonPlugin
import io.noties.markwon.Markwon
import io.noties.markwon.MarkwonConfiguration
import io.noties.markwon.ext.tables.TableAwareMovementMethod
import io.noties.markwon.ext.tables.TablePlugin
import io.noties.markwon.image.ImagesPlugin
import io.noties.markwon.image.destination.ImageDestinationProcessor
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import org.commonmark.node.AbstractVisitor
import org.commonmark.node.CustomBlock
import org.commonmark.node.Heading
import org.commonmark.node.Node

@Composable internal fun rememberMarkdownRenderer(c: AppController, documentUrl: String? = null): Markwon {
    val context = LocalContext.current
    return remember(context, c, documentUrl) {
        val forumRatings = runCatching { documentUrl != null && URI(documentUrl).host.equals("forum.novelia.cc", true) }.getOrDefault(false)
        Markwon.builder(context).usePlugin(TablePlugin.create(context)).usePlugin(ImagesPlugin.create())
            .usePlugin(SpoilerPlugin()).usePlugin(SiteMarkdownPlugin(context, forumRatings))
            .usePlugin(object : AbstractMarkwonPlugin() {
                override fun configureConfiguration(builder: MarkwonConfiguration.Builder) {
                    builder.linkResolver { view, link ->
                        val markdown = view as? SpoilerTextView
                        if (markdown?.openAnchor?.invoke(link) != true) c.openMarkdownLink(link, markdown?.documentUrl)
                    }
                    builder.imageDestinationProcessor(object : ImageDestinationProcessor() {
                        override fun process(destination: String) = MarkdownLinks.resolve(destination, documentUrl) ?: destination
                    })
                }
            }).build()
    }
}

@Composable fun MarkdownText(c: AppController, text: String, modifier: Modifier = Modifier, renderer: Markwon? = null,
    documentUrl: String? = null, onAnchorScroll: (suspend (Int) -> Unit)? = null) {
    val color = MaterialTheme.colorScheme.onSurface.toArgb()
    val linkColor = MaterialTheme.colorScheme.primary.toArgb()
    val markwon = renderer ?: rememberMarkdownRenderer(c, documentUrl)
    val document = key(documentUrl, text) {
        val parsed = remember(markwon) { try { markwon.parse(text) } catch (_: RuntimeException) { null } }
        if(parsed == null) null else rememberSaveable(parsed, saver = remember(parsed) { disclosureSaver(parsed) }) { parsed }
    }
    val anchors = remember(document) { document?.let(::MarkdownAnchors) }
    var anchorRequest by remember(document) { mutableStateOf<AnchorRequest?>(null) }
    val bringIntoView = remember { BringIntoViewRequester() }
    val scrollToAnchor by rememberUpdatedState(onAnchorScroll)
    LaunchedEffect(document, anchorRequest) {
        val request = anchorRequest ?: return@LaunchedEffect
        val view = request.view
        var ancestor = request.heading?.parent
        var expanded = false
        while (ancestor != null) {
            if (ancestor is DetailsNode && !ancestor.expanded) { ancestor.expanded = true; expanded = true }
            ancestor = ancestor.parent
        }
        if (expanded) view.refreshMarkdown?.invoke()
        view.awaitMarkdownLayout()
        val rendered = view.text as? Spanned ?: return@LaunchedEffect
        val offset = if (request.heading == null) 0 else {
            val marker = rendered.getSpans(0, rendered.length, HeadingAnchorSpan::class.java)
                .firstOrNull { it.heading === request.heading } ?: return@LaunchedEffect
            rendered.getSpanStart(marker)
        }
        val layout = view.layout ?: return@LaunchedEffect
        val line = layout.getLineForOffset(offset)
        val top = view.totalPaddingTop + layout.getLineTop(line)
        val scroll = scrollToAnchor
        if (scroll != null) scroll(top)
        else bringIntoView.bringIntoView(Rect(0f, top.toFloat(), view.width.toFloat(), (view.totalPaddingTop + layout.getLineBottom(line)).toFloat()))
    }
    val fonts = LocalInterfaceFaces.current
    val renderKey = document ?: text

    val movement = remember { TableAwareMovementMethod.wrap(SpoilerMovementMethod()) }
    var expandedImage by remember(text) { mutableStateOf<String?>(null) }
    AndroidView(factory = { SpoilerTextView(it).apply {
        textSize = 16f
        setLineSpacing(6f, 1.1f)
        setTextIsSelectable(true)
    } }, modifier = modifier.fillMaxWidth().bringIntoViewRequester(bringIntoView), update = { view ->
        view.documentUrl = documentUrl
        view.openAnchor = { link ->
            val fragment = MarkdownLinks.localFragment(link, documentUrl)
            val heading = fragment?.takeIf { it.isNotEmpty() }?.let { anchors?.find(it) }
            if (fragment != null && (fragment.isEmpty() || heading != null)) {
                anchorRequest = AnchorRequest(view, heading)
                true
            } else false
        }
        if (view.currentTextColor != color) view.setTextColor(color)
        if (view.linkTextColors.defaultColor != linkColor) view.setLinkTextColor(linkColor)
        view.refreshMarkdown = {
            try {
                if (document == null) view.text = fonts.styleMarkdown(text, view.paint)
                else markwon.setParsedMarkdown(view, fonts.styleMarkdown(markwon.render(document), view.paint))
            } catch (_: RuntimeException) {
                // 解析和插件渲染分别处理失败，避免单个边界出错使整页不可读。
                view.text = fonts.styleMarkdown(text, view.paint)
            }
            view.movementMethod = movement
        }
        view.openImage = { expandedImage = it }
        if (view.tag !== renderKey || view.renderedFonts != fonts) {
            view.refreshMarkdown?.invoke()
            view.tag = renderKey
            view.renderedFonts = fonts
        }
        view.movementMethod = movement
    })
    expandedImage?.let { IllustrationViewer(it) { expandedImage = null } }
}

private fun LanguageFontFaces.styleMarkdown(value: CharSequence, paint: Paint): Spanned {
    val styleRuns = needsInterfaceStyles(value)
    val faces = listOf(chinese.nativeTypeface(), japanese.nativeTypeface(), english.nativeTypeface()).distinct()
    if (value.isEmpty() || (!styleRuns && faces.size == 1)) return value as? Spanned ?: android.text.SpannedString(value)
    return SpannableStringBuilder(value).apply {
        if (styleRuns) {
            // 评分和图片由 ReplacementSpan 整体绘制。内部出现字体边界时，Android 会按段重复绘制它。
            var start = 0
            for (replacement in getSpans(0, length, ReplacementSpan::class.java).sortedBy(::getSpanStart)) {
                val replacementStart = getSpanStart(replacement)
                if (start < replacementStart) applyTo(this, start, replacementStart)
                start = maxOf(start, getSpanEnd(replacement))
            }
            if (start < length) applyTo(this, start, length)
        }
        if (faces.size > 1) {
            val probe = Paint(paint)
            val metrics = faces.map { face ->
                probe.typeface = face
                probe.fontMetricsInt
            }
            val ascent = metrics.minOf { it.ascent }
            val descent = metrics.maxOf { it.descent }
            // 各语言共用正文基线。标题、图片和回退字形仍能按实际高度撑开所在行。
            val lineHeight = LineHeightSpan { _, _, _, _, _, fm ->
                fm.ascent = minOf(fm.ascent, ascent)
                fm.descent = maxOf(fm.descent, descent)
                fm.top = minOf(fm.top, fm.ascent)
                fm.bottom = maxOf(fm.bottom, fm.descent)
            }
            setSpan(lineHeight, 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }
}

private class AnchorRequest(val view: SpoilerTextView, val heading: Heading?)

private fun disclosureSaver(document: Node): Saver<Node, IntArray> {
    val blocks = buildList {
        document.accept(object : AbstractVisitor() {
            override fun visit(customBlock: CustomBlock) {
                if(customBlock is DetailsNode) add(customBlock)
                visitChildren(customBlock)
            }
        })
    }
    return Saver(save = { blocks.indices.filter { blocks[it].expanded }.takeIf { it.isNotEmpty() }?.toIntArray() },
        restore = { opened -> opened.forEach { blocks.getOrNull(it)?.expanded = true }; document })
}

private suspend fun View.awaitMarkdownLayout() {
    if (isLaidOut && !isLayoutRequested) return
    suspendCancellableCoroutine { continuation ->
        // 离开 AndroidView/Compose 布局阶段后再滚动，避免滚动请求重入测量。
        val resumeAfterLayout = Runnable { if (continuation.isActive) continuation.resume(Unit) }
        val listener = object : View.OnLayoutChangeListener {
            override fun onLayoutChange(view: View, l: Int, t: Int, r: Int, b: Int, oldL: Int, oldT: Int, oldR: Int, oldB: Int) {
                removeOnLayoutChangeListener(this)
                post(resumeAfterLayout)
            }
        }
        addOnLayoutChangeListener(listener)
        continuation.invokeOnCancellation {
            removeOnLayoutChangeListener(listener)
            removeCallbacks(resumeAfterLayout)
        }
    }
}
