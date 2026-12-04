@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package cc.novelia.app.ui.components.media

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.outlined.*
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import cc.novelia.app.data.model.FontLanguage
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import cc.novelia.app.ui.components.base.SectionTitle

@Composable fun MetaParagraph(label: String, text: String, language: FontLanguage? = null) = MetaParagraph(label, AnnotatedString(text), language)

@Composable fun MetaParagraph(label: String, text: AnnotatedString, language: FontLanguage? = null) { if(text.isNotBlank()) { SectionTitle(label); SelectionContainer { Text(text, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), language = language, style = MaterialTheme.typography.bodyLarge) } } }
