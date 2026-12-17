@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package cc.novelia.app.ui.reader

import cc.novelia.app.ui.notes.ink

import cc.novelia.app.ui.theme.LanguageFontFaces
import cc.novelia.app.ui.theme.LocalEInkMode
import cc.novelia.app.ui.theme.isMonochromeTheme
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.text.TextRange
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import cc.novelia.app.data.model.ReaderSettings
import cc.novelia.app.reader.*
import kotlin.math.roundToInt


@Composable internal fun ReaderTextParagraph(paragraph: ReadingParagraph, settings: ReaderSettings, layoutGeneration: Any, foreground: Color, onToggleMenu: () -> Unit, onSelect: () -> Unit, activeMatch: ReadingTextMatch?,
    fonts: LanguageFontFaces = rememberReaderFont(settings),
    annotations: List<ReaderAnnotation> = emptyList(),
    highlightLayers: List<ReaderHighlightLayer> = listOfNotNull(activeMatch?.let { ReaderHighlightLayer(it, 1f) }),
    onNote: (String) -> Unit = {},
    onLink: (String) -> Unit = {},
    onLayout: (Int, List<ReadingAnchorLine>) -> Unit) {
    val references = rememberParagraphReferences(paragraph)
    val starts = remember(paragraph, settings.resolvedIndentSize, settings.parallel) { paragraphPartStarts(paragraph, settings) }
    val density = LocalDensity.current
    val typography = remember(settings.typographyDp, settings.fontSize, settings.lineHeight, settings.letterSpacing, density) { settings.readerTypography(density) }
    val monochrome = LocalEInkMode.current || isMonochromeTheme()
    val latestLayout by rememberUpdatedState(onLayout)
    Column(Modifier.fillMaxWidth().combinedClickable(
        interactionSource = remember { MutableInteractionSource() }, indication = null,
        onClickLabel = "显示或收起阅读工具栏", onClick = onToggleMenu,
        onLongClickLabel = "选择段落、分享或添加笔记", onLongClick = onSelect
    ), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        paragraph.parts.forEachIndexed { partIndex, part ->
            val showLabel = settings.parallel && (part.source == "sakura" || part.source == "gpt" || part.source == "youdao")
            // 首个片段前没有引擎标签时，段内纵坐标恒为零，无需逐帧查询全局坐标。
            val atTop = partIndex == 0 && !showLabel
            val measurement = remember(layoutGeneration, paragraph) { ScrollPartMeasurement(if(atTop) 0 else null) }
            fun reportLayout() {
                val layout = measurement.layout ?: return
                val top = measurement.top ?: return
                if(!measurement.changed(layout, top)) return
                latestLayout(partIndex, (0 until layout.lineCount).map { line ->
                    ReadingAnchorLine(starts[partIndex] + layout.getLineStart(line), starts[partIndex] + layout.getLineEnd(line), top + layout.getLineTop(line).roundToInt())
                })
            }
            if(showLabel) Text(part.source.uppercase(), style = MaterialTheme.typography.labelSmall, color = foreground.copy(alpha = .65f))
            val styledPart = remember(part, settings.showEpubRuby, settings.epubFootnotePopup, settings.showEpubStyles) { part.withInlinePreferences(settings) }
            val terms = remember(references, partIndex) { references.filter { it.part == partIndex } }
            val partMarks = annotations.filter { it.match.part == partIndex }
            val indent = settings.indentText
            val offsets = remember(partIndex, indent) { mapOf(partIndex to indent.length) }
            if (styledPart.inline.isNotEmpty()) {
                ReaderInlineText(styledPart, settings, foreground, onToggleMenu, onSelect, onNote,
                    partMarks, highlightLayers.filter { it.match.part == partIndex }, onLink, fonts, paragraph, offsets, terms, atTop) { layout, top ->
                    if(measurement.changed(layout, top)) latestLayout(partIndex, (0 until layout.lineCount).map { line ->
                        ReadingAnchorLine(starts[partIndex] + layout.getLineStart(line), starts[partIndex] + layout.getLineEnd(line), top + layout.getLineTop(line))
                    })
                }
                return@forEachIndexed
            }
            val inks = partMarks.associate { mark -> TextRange(indent.length + mark.match.start, indent.length + mark.match.end) to
                mark.color.ink(foreground, monochrome) }
            val drawMarks = selectionUnderlines(inks.keys, foreground, inks)
            val highlighted = buildAnnotatedString {
                append(indent); append(part.text)
                if(terms.isNotEmpty()) {
                    val alpha = REFERENCE_ALPHA * (if(part.secondary) settings.secondaryAlpha else 1f)
                    val style = SpanStyle(color = foreground.copy(alpha = alpha))
                    terms.forEach { mark -> addStyle(style, indent.length + mark.start, indent.length + mark.end) }
                }
                highlightLayers.filter { it.match.part == partIndex && it.match.end > it.match.start }.forEach { layer ->
                    val it = layer.match
                    val start = (indent.length + it.start).coerceIn(0, length)
                    val end = (indent.length + it.end).coerceIn(start, length)
                    addStyle(SpanStyle(background = foreground.copy(alpha = .2f * layer.alpha)), start, end)
                }
            }
            Text(remember(highlighted, fonts, part.fontLanguage) { fonts.style(highlighted, part.fontLanguage) },
                modifier = Modifier.bodyTextActions(paragraph, offsets, { measurement.layout?.markLayout() }, { onToggleMenu() }, onSelect, terms)
                    .drawWithContent {
                        drawContent()
                        measurement.layout?.let { drawMarks(it) }
                    }.then(if(atTop) Modifier else Modifier.onGloballyPositioned {
                        measurement.top = it.positionInParent().y.roundToInt()
                        reportLayout()
                    }),
                onTextLayout = { measurement.layout = it; reportLayout() },
                fontSize = with(density) { typography.partFontSize(part.secondary).dp.toSp() },
                lineHeight = (1f + typography.lineSpacing / typography.partFontSize(part.secondary)).em,
                style = LocalTextStyle.current.copy(lineHeightStyle = ReaderLineHeightStyle),
                letterSpacing = (typography.letterSpacing / typography.partFontSize(part.secondary)).em,
                fontWeight = FontWeight.Normal,
                fontFamily = fonts.chinese.family,
                color = foreground.copy(alpha = if(part.secondary) settings.secondaryAlpha else 1f),
                textDecoration = if(settings.underline && part.secondary) TextDecoration.Underline else null)
        }
    }
}

private class ScrollPartMeasurement(var top: Int?) {
    var layout: TextLayoutResult? = null
    private var reportedLayout: Any? = null
    private var reportedTop: Int? = null

    // 普通正文和 EPUB 的行锚点只取决于排版结果与段内位置，整段滚动无需重建。
    fun changed(layout: Any, top: Int): Boolean {
        if(reportedLayout === layout && reportedTop == top) return false
        reportedLayout = layout
        reportedTop = top
        return true
    }
}
