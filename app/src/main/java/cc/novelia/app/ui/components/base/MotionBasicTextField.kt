package cc.novelia.app.ui.components.base

import androidx.compose.foundation.text.input.OutputTransformation
import cc.novelia.app.reader.fontRuns
import cc.novelia.app.ui.theme.LocalInterfaceFaces
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOutQuad
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.withSaveLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.geometry.lerp
import cc.novelia.app.ui.theme.appReducedMotion
import kotlin.math.floor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Composable
internal fun MotionBasicTextField(
    state: TextFieldState,
    modifier: Modifier,
    textStyle: TextStyle,
    cursorColor: Color,
    keyboardOptions: KeyboardOptions,
    onKeyboardAction: KeyboardActionHandler?,
    lineLimits: TextFieldLineLimits,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
    secure: Boolean = false,
    mask: Char? = null,
    textOverlay: (DrawScope.(TextLayoutResult) -> Unit)? = null,
    tapSelectionRanges: List<TextRange> = emptyList(),
    decoration: @Composable (@Composable () -> Unit, () -> Boolean) -> Unit,
) {
    val faces = LocalInterfaceFaces.current
    val fontTransform = remember(faces) {
        OutputTransformation {
            val text = asCharSequence()
            if (!faces.needsInterfaceStyles(text)) return@OutputTransformation
            for (run in fontRuns(text)) {
                addStyle(faces.spanStyle(run.language), run.start, run.end)
            }
        }
    }
    val animate = !appReducedMotion()
    val scroll = rememberScrollState()
    var focused by remember { mutableStateOf(false) }
    val active = animate && enabled && !readOnly && focused && LocalWindowInfo.current.isWindowFocused
    // 显隐密码时丢弃旧排版、退场字形和光标起点。
    val motion = if (active) key(state, mask) {
        val scope = rememberCoroutineScope()
        remember { TextInputMotion(scope) }
    } else null
    val caret = if (motion != null && state.selection.collapsed) rememberCaretSlide(state, motion, mask != null) else null
    val movingCaret = caret?.moving == true
    var getLayout by remember { mutableStateOf<(() -> TextLayoutResult?)?>(null) }
    val singleLine = lineLimits == TextFieldLineLimits.SingleLine
    val tapFocus = if (readOnly && enabled && tapSelectionRanges.isNotEmpty()) remember { FocusRequester() } else null
    val rangeTap = if (tapFocus == null) Modifier else Modifier.pointerInput(state, tapSelectionRanges, singleLine, scroll) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (down.position.x < 0 || down.position.x >= size.width || down.position.y < 0 || down.position.y >= size.height) return@awaitEachGesture
            val layout = getLayout?.invoke() ?: return@awaitEachGesture
            val origin = textViewportOrigin(layout, size.width.toFloat(), scroll.value, singleLine)
            val offset = layout.characterAt(down.position - origin) ?: return@awaitEachGesture
            // 调用方按整条标注的优先级排序，跨段标注在当前段的长度不能代表整条记录。
            val range = tapSelectionRanges.firstOrNull { offset >= it.min && offset < it.max }
                ?: return@awaitEachGesture
            // 已有划线拥有此次点按和长按。越过拖动阈值仍交给滚动容器。
            down.consume()
            val released = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                var tapped = false
                while (true) {
                    val pointer = awaitPointerEvent(PointerEventPass.Initial).changes.singleOrNull() ?: break
                    if (pointer.isConsumed || (pointer.position - down.position).getDistance() > viewConfiguration.touchSlop) break
                    if (!pointer.pressed) { pointer.consume(); tapped = true; break }
                }
                tapped
            }
            if (released != false) {
                tapFocus.requestFocus()
                state.edit { selection = range }
                if (released == null) {
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        event.changes.forEach { it.consume() }
                    } while (event.changes.any { it.pressed })
                }
            }
        }
    }
    val decorator = androidx.compose.foundation.text.input.TextFieldDecorator { input ->
        decoration({
            Box(Modifier.fillMaxWidth().then(rangeTap).then(if (motion == null && textOverlay == null) Modifier else Modifier.drawWithContent {
                val layout = getLayout?.invoke()
                if (layout == null) { drawContent(); return@drawWithContent }
                val origin = textViewportOrigin(layout, size.width, scroll.value, singleLine)
                val frame = if (motion == null) null else displayedFrame(state, layout, mask)
                if (motion == null || frame == null) drawContent() else {
                    with(motion) { drawField(frame, layout, origin, textStyle.color, singleLine) }
                    if (caret != null && frame.selection.collapsed && caret.matches(state)) with(caret) {
                        drawCaret(layout, frame.selection.start, origin, cursorColor, movingCaret)
                    }
                }
                if (textOverlay != null) clipRect { translate(origin.x, origin.y) { textOverlay(layout) } }
            }), propagateMinConstraints = true) { input() }
        }, { motion?.hasFallingText == true })
    }
    val fieldModifier = modifier.then(if (tapFocus != null) Modifier.focusRequester(tapFocus) else Modifier)
        .onFocusChanged { focused = it.isFocused }
    val brush = SolidColor(if (movingCaret) Color.Transparent else cursorColor)
    if (secure) {
        BasicSecureTextField(state, modifier = fieldModifier, enabled = enabled, readOnly = readOnly,
            textStyle = if (faces.systemOnly) textStyle else textStyle.copy(fontFamily = faces.english.family),
            keyboardOptions = keyboardOptions, onKeyboardAction = onKeyboardAction, interactionSource = interactionSource,
            textObfuscationMode = if (mask == null) TextObfuscationMode.Visible else TextObfuscationMode.Hidden,
            textObfuscationCharacter = mask ?: '•', cursorBrush = brush, scrollState = scroll,
            onTextLayout = { getLayout = it }, decorator = decorator)
    } else {
        BasicTextField(state, outputTransformation = fontTransform, modifier = fieldModifier, enabled = enabled, readOnly = readOnly, textStyle = textStyle,
            keyboardOptions = keyboardOptions, onKeyboardAction = onKeyboardAction, interactionSource = interactionSource,
            lineLimits = lineLimits, cursorBrush = brush, scrollState = scroll,
            onTextLayout = { getLayout = it }, decorator = decorator)
    }
}

private fun textViewportOrigin(layout: TextLayoutResult, width: Float, scroll: Int, singleLine: Boolean): Offset {
    val horizontal = if (singleLine) scroll else 0
    val x = if (layout.layoutInput.layoutDirection == LayoutDirection.Ltr) -horizontal.toFloat() else width - layout.size.width + horizontal
    return Offset(x, if (singleLine) 0f else -scroll.toFloat())
}

private fun TextLayoutResult.characterAt(point: Offset): Int? {
    // 光标位置可能落在字形的任一端，检查实际字框以排除行尾和段落下方的留白。
    val caret = getOffsetForPosition(point)
    val length = layoutInput.text.length
    if (caret < length && getBoundingBox(caret).contains(point)) return caret
    return (caret - 1).takeIf { it >= 0 && getBoundingBox(it).contains(point) }
}

private fun displayedFrame(state: TextFieldState, layout: TextLayoutResult, mask: Char?): TextInputFrame? {
    val displayed = layout.layoutInput.text.text
    val raw = state.text
    if (mask == null) {
        if (displayed.length != raw.length) return null
        return TextInputFrame(displayed, state.selection, state.composition)
    }
    // 安全输入框每个 Unicode 码点显示一个掩码，动画仅持有屏幕上的掩码。
    if (displayed.length != Character.codePointCount(raw, 0, raw.length) || displayed.any { it != mask }) return null
    fun visible(range: TextRange) = TextRange(Character.codePointCount(raw, 0, range.start), Character.codePointCount(raw, 0, range.end))
    return TextInputFrame(displayed, visible(state.selection), state.composition?.let(::visible))
}

private const val FADE_IN_MS = 120
private const val FALL_MS = 200
private const val CARET_MOVE_MS = 60

private class CaretPosition(var drawn: Offset = Offset.Unspecified)

@Composable
private fun rememberCaretSlide(state: TextFieldState, motion: TextInputMotion, masked: Boolean): CaretSlide {
    val position = remember(motion) { CaretPosition() }
    val offset = state.selection.start
    val text = if (masked) null else state.text
    val length = state.text.length
    val slide = remember(position, offset, text, length) { CaretSlide(position, offset, text, length) }
    LaunchedEffect(slide) {
        if (slide.moving) slide.progress.animateTo(1f, tween(CARET_MOVE_MS, easing = EaseOutQuad))
    }
    return slide
}

private class CaretSlide(
    private val position: CaretPosition, private val offset: Int, private val text: CharSequence?, private val length: Int,
) {
    private val from = position.drawn
    val progress = Animatable(if (from == Offset.Unspecified) 1f else 0f)
    val moving by derivedStateOf { progress.value < 1f }

    // IME 可以在重组前触发绘制。旧动画不能用刚收到的新选区覆盖下一段滑动的起点。
    fun matches(state: TextFieldState) = offset == state.selection.start && length == state.text.length && (text == null || text == state.text)

    fun DrawScope.drawCaret(layout: TextLayoutResult, offset: Int, origin: Offset, color: Color, visible: Boolean) {
        val rect = layout.getCursorRect(offset)
        val width = floor(2.dp.toPx()).coerceAtLeast(1f)
        val half = width / 2
        val center = if (layout.layoutInput.layoutDirection == LayoutDirection.Ltr) rect.left + half else rect.right - half
        val target = origin + Offset(center.coerceAtMost(layout.size.width - half).coerceAtLeast(half), rect.top)
        position.drawn = if (visible) {
            val start = Offset(from.x.coerceIn(0f, size.width), from.y.coerceIn(0f, size.height))
            lerp(start, target, progress.value)
        } else target
        if (visible) clipRect {
            drawLine(color, position.drawn, position.drawn + Offset(0f, rect.height), width)
        }
    }
}

private data class FallingText(val layout: TextLayoutResult, val path: Path, val origin: Offset, val distance: Float)

private class TextEditAnimation(var fading: List<TextRange>, val falling: List<FallingText>) {
    val progress = Animatable(0f)
}

private class TextInputMotion(private val scope: CoroutineScope) {
    private var previous: TextInputFrame? = null
    private var previousLayout: TextLayoutResult? = null
    private var previousOrigin = Offset.Zero
    private val animations = mutableStateListOf<TextEditAnimation>()
    val hasFallingText get() = animations.any { it.falling.isNotEmpty() }

    fun ContentDrawScope.drawField(current: TextInputFrame, layout: TextLayoutResult, origin: Offset, color: Color, singleLine: Boolean) {
        val old = previous
        val oldLayout = previousLayout
        if (old != null && oldLayout != null && (old.text != current.text || old.composition != current.composition)) {
            val edit = textInputEdit(old, current)
            animations.forEach { animation -> animation.fading = animation.fading.flatMap(edit::survivingParts) }
            val falling = edit.removed.map { range ->
                val line = oldLayout.getLineForOffset(range.min)
                FallingText(oldLayout, oldLayout.getPathForRange(range.min, range.max), previousOrigin,
                    oldLayout.getLineBottom(line) - oldLayout.getLineTop(line))
            }
            if (edit.added.isNotEmpty() || falling.isNotEmpty()) {
                val animation = TextEditAnimation(edit.added, falling)
                animations.add(animation)
                scope.launch {
                    animation.progress.animateTo(1f, tween(if (falling.isEmpty()) FADE_IN_MS else FALL_MS, easing = LinearEasing))
                    animations.remove(animation)
                }
            }
        }
        previous = current
        previousLayout = layout
        previousOrigin = origin
        if (animations.isEmpty()) {
            drawContent()
            return
        }

        if (animations.none { it.fading.isNotEmpty() }) drawContent() else {
            // 仅在新字淡入时隔离输入层；底色、提示文字和其他控件无需重绘。
            drawContext.canvas.withSaveLayer(Rect(Offset.Zero, size), Paint()) {
                drawContent()
                translate(origin.x, origin.y) {
                    animations.forEach { animation ->
                        val duration = if (animation.falling.isEmpty()) FADE_IN_MS else FALL_MS
                        val remaining = (1f - animation.progress.value * duration / FADE_IN_MS).coerceAtLeast(0f)
                        animation.fading.forEach { range ->
                            drawPath(layout.getPathForRange(range.min, range.max),
                                Color.Black.copy(alpha = remaining * remaining), blendMode = BlendMode.DstOut)
                        }
                    }
                }
            }
        }
        // 保留删除前的字形和可视坐标，即使下一次退格已让整行横向滚动。
        clipRect(bottom = if (singleLine) size.height * 2 else size.height) {
            animations.forEach { animation ->
                val t = animation.progress.value
                animation.falling.forEach { glyphs ->
                    translate(glyphs.origin.x, glyphs.origin.y + glyphs.distance * t * t) {
                        clipPath(glyphs.path) { drawText(glyphs.layout, color.copy(alpha = color.alpha * (1f - t))) }
                    }
                }
            }
        }
    }
}
