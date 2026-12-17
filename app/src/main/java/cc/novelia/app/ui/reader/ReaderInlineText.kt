@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package cc.novelia.app.ui.reader

import cc.novelia.app.ui.notes.ink

import cc.novelia.app.ui.theme.LanguageFontFaces
import android.text.SpannableStringBuilder
import android.text.StaticLayout
import android.text.TextPaint
import android.text.Spanned
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.model.ReaderSettings
import cc.novelia.app.reader.*
import kotlin.math.roundToInt

/** combinedClickable 仍负责滚动取消和长按；这里只记录本次已确认点击的局部坐标。 */
@Composable internal fun Modifier.readerInlineActions(onClick: (Offset?) -> Unit, onLongClick: (Offset?) -> Unit): Modifier {
    val position = remember { arrayOfNulls<Offset>(1) }
    return pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            position[0] = down.position
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Final)
                    if (event.changes.none { it.pressed }) break
                }
            } finally { position[0] = null }
        }
    }.combinedClickable(interactionSource = remember { MutableInteractionSource() }, indication = null,
        onClickLabel = "打开脚注或链接，或显示阅读工具栏", onClick = { onClick(position[0]) },
        onLongClickLabel = "选择段落、分享或添加笔记", onLongClick = { onLongClick(position[0]) })
}

@Composable internal fun ReaderInlineText(part: TextPart, settings: ReaderSettings, foreground: Color,
    onToggleMenu: () -> Unit, onSelect: () -> Unit, onNote: (String) -> Unit,
    annotations: List<ReaderAnnotation>, highlights: List<ReaderHighlightLayer>, onLink: (String) -> Unit = {},
    font: LanguageFontFaces = rememberReaderFont(settings), paragraph: ReadingParagraph = ReadingParagraph(0, listOf(part)),
    partStarts: Map<Int, Int> = mapOf(0 to settings.resolvedIndentSize), references: List<InlineReference> = emptyList(),
    atTop: Boolean = false, onLayout: (StaticLayout, Int) -> Unit) {
    val monochrome = cc.novelia.app.ui.theme.LocalEInkMode.current || cc.novelia.app.ui.theme.isMonochromeTheme()
    val density = LocalDensity.current
    val typography = settings.readerTypography(density)
    var top by remember(atTop) { mutableIntStateOf(0) }
    val latestLayout by rememberUpdatedState(onLayout)
    BoxWithConstraints(Modifier.fillMaxWidth().then(if(atTop) Modifier else Modifier.onGloballyPositioned {
        top = it.positionInParent().y.roundToInt()
    })) {
        val indent = settings.indentText
        val layout = remember(part, typography, indent, font, constraints.maxWidth, density.density) {
            val text = SpannableStringBuilder(indent + part.text)
            text.addReaderInline(part, indent.length, constraints.maxWidth, font)
            font.applyTo(text, hint = part.fontLanguage)
            val paint = TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                textSize = with(density) { typography.partFontSize(part.secondary).dp.toPx() }
                letterSpacing = typography.letterSpacing / typography.partFontSize(part.secondary)
                typeface = font.baseTypeface
            }
            readerNativeLayout(text, paint, constraints.maxWidth, with(density) { typography.lineSpacing.dp.toPx() })
        }
        val referenceMask = remember(layout, references, partStarts) { layout.referencePath(references, partStarts) }
        val strokes = rememberUnderlineStrokes(annotations.associate { mark ->
            androidx.compose.ui.text.TextRange(indent.length + mark.match.start, indent.length + mark.match.end) to
                mark.color.ink(foreground, monochrome)
        })
        SideEffect { latestLayout(layout, top) }
        Canvas(Modifier.fillMaxWidth().height(with(density) { layout.height.toDp() })
            .semantics {
                text = AnnotatedString(indent + part.text)
            }
            .bodyTextActions(paragraph, partStarts, { layout.markLayout() }, { position ->
                val action = position?.let { layout.inlineActionAt(it.x, it.y) }
                if (action != null) action.activate(onNote, onLink) else onToggleMenu()
            }, onSelect, references, inlineActions = {
                (layout.text as? Spanned)?.readerAccessibilityActions(0, layout.text.length, onNote, onLink).orEmpty()
            })) {
            drawIntoCanvas { canvas ->
                val native = canvas.nativeCanvas
                fun highlight(start: Int, end: Int, alpha: Float) {
                    val path = android.graphics.Path()
                    layout.readerSelectionPath((start + indent.length).coerceIn(0, layout.text.length),
                        (end + indent.length).coerceIn(0, layout.text.length), path)
                    native.drawPath(path, android.graphics.Paint().apply { color = foreground.copy(alpha = alpha).toArgb() })
                }
                highlights.forEach { highlight(it.match.start, it.match.end, .2f * it.alpha) }
                layout.paint.color = foreground.copy(alpha = if (part.secondary) settings.secondaryAlpha else 1f).toArgb()
                layout.paint.isUnderlineText = settings.underline && part.secondary
                layout.drawReferenceText(native, referenceMask)
                strokes.forEach { stroke -> layout.drawNoteUnderline(native, stroke, 1.3.dp.toPx()) }
            }
        }
    }
}
