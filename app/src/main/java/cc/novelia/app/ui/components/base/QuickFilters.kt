package cc.novelia.app.ui.components.base

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

internal data class QuickFilter(val label: String, val options: List<String>, val selected: Int, val onSelect: (Int) -> Unit)

@Composable internal fun QuickFilterButton(filter: QuickFilter, modifier: Modifier = Modifier) {
    Box(modifier) {
        var expanded by remember { mutableStateOf(false) }
        val selectedOption = filter.options.getOrElse(filter.selected) { filter.options.first() }
        val buttonModifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .semantics { contentDescription = "${filter.label}：$selectedOption" }
        AppTextButton(onClick = { expanded = true }, modifier = buttonModifier,
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
            contentPadding = PaddingValues(horizontal = 4.dp)) {
            Text(selectedOption, Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelLarge)
            Icon(Icons.Outlined.ArrowDropDown, null, Modifier.size(18.dp))
        }
        AppDropdownMenu(expanded, { expanded = false }, modifier = Modifier.widthIn(min = 144.dp)) {
            filter.options.forEachIndexed { index, option ->
                DropdownMenuItem(text = { Text(option) }, onClick = { expanded = false; filter.onSelect(index) })
            }
        }
    }
}
