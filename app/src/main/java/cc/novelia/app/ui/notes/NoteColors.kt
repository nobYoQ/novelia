package cc.novelia.app.ui.notes

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.model.NoteColor
import cc.novelia.app.ui.components.base.AppIconButton
import cc.novelia.app.ui.components.base.AppDropdownMenu
import cc.novelia.app.ui.components.base.AppText as Text
import cc.novelia.app.ui.components.base.AppTextButton
import cc.novelia.app.ui.theme.LocalEInkMode
import cc.novelia.app.ui.theme.isMonochromeTheme

internal fun NoteColor.ink(foreground: Color, monochrome: Boolean): Color {
    if (monochrome) return foreground
    val lightInk = foreground.luminance() > .45f
    return when (this) {
        NoteColor.Amber -> if (lightInk) Color(0xFFFFC65C) else Color(0xFF986000)
        NoteColor.Green -> if (lightInk) Color(0xFF83D4AA) else Color(0xFF217348)
        NoteColor.Blue -> if (lightInk) Color(0xFF8FBEFF) else Color(0xFF2564A6)
        NoteColor.Rose -> if (lightInk) Color(0xFFFFA4BF) else Color(0xFFAD4269)
    }
}

@Composable internal fun NoteColorDot(color: NoteColor) {
    Spacer(Modifier.size(14.dp).background(color.ink(LocalContentColor.current,
        isMonochromeTheme() || LocalEInkMode.current), CircleShape))
}

@Composable internal fun NoteColorMenu(color: NoteColor?, onPick: (NoteColor?) -> Unit, filter: Boolean = false) {
    var open by remember { mutableStateOf(false) }
    Box {
        if (filter) AppTextButton({ open = true }) { Text(color?.label ?: "全部颜色") }
        else AppIconButton({ open = true }, modifier = Modifier.size(48.dp).semantics { contentDescription = "划线颜色，" + color?.label.orEmpty() }) {
            NoteColorDot(color ?: NoteColor.Amber)
        }
        AppDropdownMenu(open, { open = false }) {
            if (filter) DropdownMenuItem(text = { Text("全部颜色") }, onClick = { onPick(null); open = false })
            NoteColor.entries.forEach { item ->
                DropdownMenuItem(text = { Text(item.label) }, leadingIcon = { NoteColorDot(item) },
                    trailingIcon = { if (item == color) Icon(Icons.Outlined.Check, "已选") },
                    onClick = { onPick(item); open = false })
            }
        }
    }
}
