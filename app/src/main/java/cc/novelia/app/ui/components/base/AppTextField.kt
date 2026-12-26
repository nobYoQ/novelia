@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package cc.novelia.app.ui.components.base

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import cc.novelia.app.ui.theme.DefaultShapes
import cc.novelia.app.ui.theme.appControlShape
import cc.novelia.app.ui.theme.appReducedMotion
import cc.novelia.app.ui.theme.isMonochromeTheme

@Composable
internal fun appTextFieldColors(): TextFieldColors {
    val scheme = MaterialTheme.colorScheme
    val fill = scheme.surfaceContainerHighest
    // 黑白主题的各层表面都是白色，用 Material 的下划线标出输入区域。
    val indicator = if (isMonochromeTheme()) scheme.outline else Color.Transparent
    return TextFieldDefaults.colors(
        unfocusedContainerColor = fill,
        focusedContainerColor = scheme.primary.copy(alpha = .12f).compositeOver(fill),
        errorContainerColor = scheme.error.copy(alpha = .10f).compositeOver(fill),
        disabledContainerColor = scheme.onSurface.copy(alpha = .04f).compositeOver(scheme.surface),
        unfocusedIndicatorColor = indicator,
        focusedIndicatorColor = indicator,
        disabledIndicatorColor = Color.Transparent,
    )
}

@Composable
internal fun AppTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    textStyle: TextStyle = LocalTextStyle.current,
    label: @Composable (() -> Unit)? = null,
    placeholder: @Composable (() -> Unit)? = null,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    suffix: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    isError: Boolean = false,
    obscurePassword: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    onKeyboardAction: KeyboardActionHandler? = null,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    minLines: Int = 1,
    shape: Shape = DefaultShapes.large,
    colors: TextFieldColors = appTextFieldColors(),
) = AppTextField(
    value = TextFieldValue(value), onValueChange = { if (it.text != value) onValueChange(it.text) },
    modifier = modifier, enabled = enabled, textStyle = textStyle, label = label, placeholder = placeholder,
    leadingIcon = leadingIcon, trailingIcon = trailingIcon, suffix = suffix, supportingText = supportingText,
    isError = isError, obscurePassword = obscurePassword, keyboardOptions = keyboardOptions, onKeyboardAction = onKeyboardAction,
    singleLine = singleLine, maxLines = maxLines, minLines = minLines, shape = shape, colors = colors, controlledSelection = false,
)

@Composable
internal fun AppTextField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    modifier: Modifier = Modifier,
    readOnly: Boolean = false,
    textStyle: TextStyle = LocalTextStyle.current,
    label: @Composable (() -> Unit)? = null,
    placeholder: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    isError: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    onKeyboardAction: KeyboardActionHandler? = null,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    minLines: Int = 1,
    enabled: Boolean = true,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    suffix: @Composable (() -> Unit)? = null,
    obscurePassword: Boolean = false,
    shape: Shape = DefaultShapes.large,
    colors: TextFieldColors = appTextFieldColors(),
    controlledSelection: Boolean = true,
    textOverlay: (DrawScope.(TextLayoutResult) -> Unit)? = null,
    tapSelectionRanges: List<TextRange> = emptyList(),
) {
    val input = rememberBoundInput(value, controlledSelection, onValueChange)
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val textColor = textStyle.color.takeOrElse { when {
        !enabled -> colors.disabledTextColor
        isError -> colors.errorTextColor
        focused -> colors.focusedTextColor
        else -> colors.unfocusedTextColor
    } }
    val limits = if (singleLine) TextFieldLineLimits.SingleLine else TextFieldLineLimits.MultiLine(minLines, maxLines)
    val secure = obscurePassword || keyboardOptions.keyboardType == KeyboardType.Password || keyboardOptions.keyboardType == KeyboardType.NumberPassword
    CompositionLocalProvider(LocalTextSelectionColors provides colors.textSelectionColors) {
        MotionBasicTextField(state = input.state, modifier = modifier.then(if (isError) Modifier.semantics { error("输入内容有误") } else Modifier)
            .defaultMinSize(TextFieldDefaults.MinWidth, TextFieldDefaults.MinHeight), textStyle = textStyle.copy(color = textColor),
            cursorColor = if (isError) colors.errorCursorColor else colors.cursorColor, keyboardOptions = keyboardOptions,
            onKeyboardAction = { performDefault ->
                input.publish(onValueChange)
                if (onKeyboardAction == null) performDefault() else onKeyboardAction.onKeyboardAction(performDefault)
            }, lineLimits = limits, enabled = enabled, readOnly = readOnly, interactionSource = interaction,
            secure = secure, mask = if (obscurePassword) '•' else null, textOverlay = textOverlay,
            tapSelectionRanges = tapSelectionRanges,
        ) { inner, falling ->
            // Material 的浮动标签、下划线和焦点配色各自带有过渡。静态模式保持编辑器和焦点稳定。
            if (appReducedMotion()) {
                val fieldShape = appControlShape(shape)
                fun tint(normal: Color, active: Color, invalid: Color, disabled: Color) = when {
                    !enabled -> disabled
                    isError -> invalid
                    focused -> active
                    else -> normal
                }
                val outline = with(colors) { tint(unfocusedIndicatorColor, focusedIndicatorColor, errorIndicatorColor, disabledIndicatorColor) }
                val fill = with(colors) { tint(unfocusedContainerColor, focusedContainerColor, errorContainerColor, disabledContainerColor) }
                Column {
                    Row(Modifier.defaultMinSize(minHeight = TextFieldDefaults.MinHeight)
                        .background(fill, fieldShape).border(1.dp, outline, fieldShape).padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        if (leadingIcon != null) CompositionLocalProvider(LocalContentColor provides with(colors) {
                            tint(unfocusedLeadingIconColor, focusedLeadingIconColor, errorLeadingIconColor, disabledLeadingIconColor)
                        }, content = leadingIcon)
                        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                            if (label != null) CompositionLocalProvider(LocalContentColor provides with(colors) {
                                tint(unfocusedLabelColor, focusedLabelColor, errorLabelColor, disabledLabelColor)
                            }) { ProvideTextStyle(MaterialTheme.typography.labelMedium, label) }
                            Box {
                                if (value.text.isEmpty() && placeholder != null) CompositionLocalProvider(LocalContentColor provides with(colors) {
                                    tint(unfocusedPlaceholderColor, focusedPlaceholderColor, errorPlaceholderColor, disabledPlaceholderColor)
                                }, content = placeholder)
                                inner()
                            }
                        }
                        if (suffix != null) CompositionLocalProvider(LocalContentColor provides with(colors) {
                            tint(unfocusedSuffixColor, focusedSuffixColor, errorSuffixColor, disabledSuffixColor)
                        }, content = suffix)
                        if (trailingIcon != null) CompositionLocalProvider(LocalContentColor provides with(colors) {
                            tint(unfocusedTrailingIconColor, focusedTrailingIconColor, errorTrailingIconColor, disabledTrailingIconColor)
                        }, content = trailingIcon)
                    }
                    if (supportingText != null) CompositionLocalProvider(LocalContentColor provides with(colors) {
                        tint(unfocusedSupportingTextColor, focusedSupportingTextColor, errorSupportingTextColor, disabledSupportingTextColor)
                    }) { ProvideTextStyle(MaterialTheme.typography.bodySmall, supportingText) }
                }
            } else TextFieldDefaults.DecorationBox(value = value.text, innerTextField = inner, enabled = enabled, singleLine = singleLine,
                visualTransformation = VisualTransformation.None, interactionSource = interaction, isError = isError, label = label,
                placeholder = placeholder?.let { hint -> { Box(Modifier.drawWithContent { if (!falling()) drawContent() }) { hint() } } },
                leadingIcon = leadingIcon, trailingIcon = trailingIcon, suffix = suffix,
                supportingText = supportingText, shape = appControlShape(shape), colors = colors)
        }
    }
}
