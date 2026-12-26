package cc.novelia.app.ui.reader

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.model.*
import cc.novelia.app.reader.ReaderFontStore
import cc.novelia.app.ui.components.base.AppIconButton
import cc.novelia.app.ui.components.base.AppPrimaryTabRow
import cc.novelia.app.ui.components.base.AppText as Text
import cc.novelia.app.ui.theme.FontFace
import cc.novelia.app.ui.theme.appRoundedCornerShape
import cc.novelia.app.ui.theme.monochromeBorder

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun FontLanguageTabs(language: FontLanguage, enabled: Boolean, select: (FontLanguage) -> Unit) {
    AppPrimaryTabRow(language.ordinal, containerColor = MaterialTheme.colorScheme.surface) {
        for (lang in FontLanguage.entries) {
            Tab(selected = language == lang, onClick = { select(lang) }, enabled = enabled,
                selectedContentColor = MaterialTheme.colorScheme.primary,
                unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("font-language-" + lang.tag), text = { Text(lang.label) })
        }
    }
}

@Composable internal fun FontSectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.semantics { heading() }, style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary)
}

@Composable internal fun FontSpecimen(language: FontLanguage, face: FontFace, label: String) {
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth().testTag("reader-font-preview-card"), shape = appRoundedCornerShape(16.dp),
        color = colors.surfaceContainerLow, border = monochromeBorder()) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(language.sample, Modifier.testTag("reader-font-preview"), fontFamily = face.family,
                fontWeight = FontWeight.Normal, style = MaterialTheme.typography.headlineMedium.copy(localeList = LocaleList(Locale(language.tag))))
            Text(label, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable internal fun FontFamilyOptions(context: Context, language: FontLanguage, reader: Boolean, choice: FontChoice?,
    default: FontChoice?, enabled: Boolean, choose: (FontChoice?) -> Unit) {
    Column(Modifier.selectableGroup()) {
        if (reader) FontOptionRow("inherit", choice == null, enabled, { choose(null) }) {
            Text("跟随界面字体", style = MaterialTheme.typography.bodyLarge)
        }
        READER_FONT_FAMILIES.dropLast(1).forEachIndexed { index, family ->
            if (family == "nunito" && language != FontLanguage.English && choice?.family != family) return@forEachIndexed
            val candidate = FontChoice(family)
            val selected = choice?.family == family || (!reader && choice == null && family == "system")
            FontOptionRow(family, selected, enabled, { choose(candidate) }) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(READER_FONT_LABELS[index], style = MaterialTheme.typography.bodyLarge,
                        fontFamily = ReaderFontStore.cached(context, candidate)?.let { FontFamily(it.regular) })
                    if (default?.family == family) DefaultFontLabel()
                }
            }
        }
    }
}

@Composable internal fun ImportedFontRow(font: ReaderCustomFont, language: FontLanguage, preview: FontFace,
    selected: Boolean, isDefault: Boolean, enabled: Boolean, onSelect: () -> Unit, onDelete: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        FontOptionRow("custom-" + font.id, selected, enabled, onSelect, Modifier.weight(1f)) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(font.name, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                when {
                    preview.loading -> Text("正在加载字形…", style = MaterialTheme.typography.bodySmall)
                    !preview.available -> Text("字体不可用，请重新导入", style = MaterialTheme.typography.bodySmall, color = colors.error)
                    else -> Text(language.sample, Modifier.testTag("reader-font-sample-" + language.tag + "-" + font.id),
                        fontFamily = preview.family, fontWeight = FontWeight.Normal,
                        style = MaterialTheme.typography.titleMedium.copy(localeList = LocaleList(Locale(language.tag))))
                }
                if (isDefault) DefaultFontLabel()
            }
        }
        AppIconButton(onClick = onDelete, enabled = enabled, modifier = Modifier.size(48.dp).testTag("reader-font-delete-custom-" + font.id)) {
            Icon(Icons.Outlined.DeleteOutline, "删除字体：" + font.name, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
        }
    }
}

@Composable private fun DefaultFontLabel() {
    Text("默认", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable private fun FontOptionRow(id: String, selected: Boolean, enabled: Boolean, onSelect: () -> Unit,
    modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth().clip(appRoundedCornerShape(12.dp))
        .background(if (selected) colors.secondaryContainer else Color.Transparent)
        .selectable(selected, enabled, Role.RadioButton, onClick = onSelect)
        .testTag("reader-font-option-" + id).heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f)) {
            CompositionLocalProvider(LocalContentColor provides if (selected) colors.onSecondaryContainer else colors.onSurface) { content() }
        }
        if (selected) Icon(Icons.Outlined.Check, null, Modifier.size(20.dp), tint = colors.onSecondaryContainer)
    }
}
