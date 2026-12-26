package cc.novelia.app.ui.book

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cc.novelia.app.data.model.FontLanguage
import cc.novelia.app.data.model.WebDetail
import cc.novelia.app.data.model.translatedTitleLanguage
import cc.novelia.app.ui.components.base.AppDropdownMenu
import cc.novelia.app.ui.components.base.AppLinearProgressIndicator
import cc.novelia.app.ui.components.base.AppText as Text
import cc.novelia.app.ui.components.base.AppTextButton
import cc.novelia.app.ui.components.base.FilterPanelExpandIcon
import cc.novelia.app.ui.components.base.FilterPanelVisibility
import cc.novelia.app.ui.components.book.BookExpandableContent
import cc.novelia.app.ui.theme.LocalInterfaceFaces
import cc.novelia.app.ui.theme.motionClickable

@Composable internal fun WebDetailIntroduction(detail: WebDetail, onSearchAuthor: (String) -> Unit,
    onBlockAuthor: (String) -> Unit, tags: @Composable () -> Unit) {
    val intro = detail.introductionZh?.takeIf(String::isNotBlank) ?: detail.introductionJp
    val names = remember(detail.authors) { detail.authors.map { it.name }.filter(String::isNotBlank).distinct() }
    val hasTags = detail.keywords.any(String::isNotBlank) || detail.attentions.any(String::isNotBlank)
    BookIntroduction(intro, translatedTitleLanguage(detail.introductionZh), hasTags,
        authors = if(names.isEmpty()) null else ({ AuthorMenu(names, onSearchAuthor, onBlockAuthor) }), tags = tags)
}

@Composable private fun AuthorMenu(names: List<String>, onSearch: (String) -> Unit, onBlock: (String) -> Unit) {
    var open by remember(names) { mutableStateOf(false) }
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Box {
        Row(Modifier.testTag("book-authors").semantics { contentDescription = "作者" }
            .motionClickable { open = true }.heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(names.first(), Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = detailMetaStyle(), color = color)
            if(names.size > 1) Text("等 ${names.size} 人", style = MaterialTheme.typography.bodySmall, color = color)
            Icon(Icons.Outlined.ChevronRight, null, Modifier.size(17.dp), tint = color)
        }
        ContributorMenu(open, { open = false }, names, onSearch, onBlock)
    }
}

@Composable internal fun ContributorMenu(open: Boolean, onDismiss: () -> Unit, names: List<String>,
    onSearch: (String) -> Unit, onBlock: ((String) -> Unit)? = null, blocked: Set<String> = emptySet()) {
    AppDropdownMenu(open, onDismissRequest = onDismiss) {
        names.forEachIndexed { index, name ->
            if(index > 0) HorizontalDivider()
            DropdownMenuItem(text = { Text("查看 $name 的作品") }, leadingIcon = { Icon(Icons.Outlined.Search, null) },
                onClick = { onDismiss(); onSearch(name) })
            if(onBlock != null) DropdownMenuItem(text = { Text(if(name in blocked) "取消屏蔽作者 $name" else "屏蔽作者 $name") },
                leadingIcon = { Icon(if(name in blocked) Icons.Outlined.PersonOutline else Icons.Outlined.PersonOff, null) },
                onClick = { onDismiss(); onBlock(name) })
        }
    }
}

@Composable internal fun BookIntroduction(intro: String, language: FontLanguage?, hasTags: Boolean,
    authors: (@Composable () -> Unit)? = null, tags: @Composable () -> Unit) {
    if(intro.isBlank() && authors == null && !hasTags) return
    var expanded by rememberSaveable(intro) { mutableStateOf(false) }
    val style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp, lineHeight = 28.sp)
    val faces = LocalInterfaceFaces.current
    val styled = remember(faces, intro, language) { faces.interfaceText(intro, language) }
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        val lines = 2
        val overflow = intro.isNotBlank() && measurer.measure(styled, style, maxLines = lines,
            constraints = Constraints(maxWidth = constraints.maxWidth)).hasVisualOverflow
        val separateAuthors = authors != null && overflow && maxWidth < 232.dp * LocalDensity.current.fontScale
        val authorLine = @Composable {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                if(intro.isNotBlank()) DetailRowValue("作者")
                authors?.invoke()
            }
        }
        Column {
            DetailDivider()
            Row(Modifier.fillMaxWidth().padding(top = 10.dp).heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                DetailHeading(when {
                    intro.isNotBlank() -> "简介"
                    authors != null -> "作者"
                    else -> "标签"
                })
                Box(Modifier.weight(1f)) {
                    if(authors != null && !separateAuthors) authorLine()
                }
                if(overflow) AppTextButton(onClick = { expanded = !expanded },
                    modifier = Modifier.testTag("book-intro-toggle"), contentPadding = PaddingValues(horizontal = 4.dp)) {
                    Text(if(expanded) "收起" else "展开", style = detailMetaStyle())
                    Box(Modifier.size(17.dp)) { FilterPanelExpandIcon(expanded) }
                }
            }
            if(separateAuthors) authorLine()
            if(intro.isNotBlank()) BookExpandableContent(expanded, Modifier.testTag("book-intro-content")) { showAll ->
                SelectionContainer {
                    Text(styled, Modifier.testTag("book-introduction"), style = style, fontFamily = faces.chinese.family,
                        maxLines = if(showAll) Int.MAX_VALUE else lines, overflow = TextOverflow.Ellipsis)
                }
            }
            if(hasTags) {
                if(intro.isNotBlank()) Spacer(Modifier.height(14.dp))
                tags()
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable internal fun WebDetailTranslations(detail: WebDetail) {
    BookTranslations(detail.jp, detail.sakura, detail.gpt, detail.youdao)
}

@Composable internal fun BookTranslations(original: Int, sakura: Int, gpt: Int, youdao: Int) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val engines = listOf("Sakura" to sakura, "GPT" to gpt, "有道" to youdao)
    val available = engines.count { it.second > 0 }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        DetailDivider()
        DetailExpandRow("译文进度", expanded, Modifier.testTag("book-translation-toggle")
            .motionClickable { expanded = !expanded }.semantics { stateDescription = if(expanded) "已展开" else "已收起" }) {
            SelectionContainer {
                DetailRowValue(when {
                    expanded -> "原文 $original 章"
                    available > 0 -> "$available 个译本"
                    else -> "暂无进度"
                })
            }
        }
        FilterPanelVisibility(expanded) {
            // 三个引擎分别与原文比较。原文章数缺失时只展示实际章数，避免虚构进度。
            TranslationRows(engines, original)
        }
    }
}

@Composable private fun TranslationRows(engines: List<Pair<String, Int>>, original: Int) {
    val scheme = MaterialTheme.colorScheme
    val style = detailMetaStyle()
    val density = LocalDensity.current
    val faces = LocalInterfaceFaces.current
    val measurer = rememberTextMeasurer()
    fun width(label: String) = with(density) {
        measurer.measure(faces.interfaceText(label), style, softWrap = false).size.width.toDp()
    }
    // 每个引擎共用相同的刻度。大字号或长数字挤占轨道时，把进度条放到下一行。
    val nameWidth = engines.maxOf { width(it.first) }
    val countWidth = engines.maxOf { width("${it.second} 章") }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        val stacked = maxWidth < nameWidth + countWidth + 120.dp
        SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                for((name, count) in engines) {
                    val bar = @Composable { modifier: Modifier ->
                        AppLinearProgressIndicator(
                            progress = { (count.toFloat() / original).coerceIn(0f, 1f) },
                            modifier = modifier.height(4.dp).testTag("book-translation-$name"),
                            color = if(count >= original) scheme.primary else scheme.primary.copy(alpha = .78f),
                            trackColor = scheme.surfaceContainerHighest, gapSize = 0.dp, drawStopIndicator = {})
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(name, if(stacked) Modifier.weight(1f) else Modifier.width(nameWidth),
                                style = style, color = scheme.onSurfaceVariant)
                            if(!stacked) {
                                if(original > 0) bar(Modifier.weight(1f)) else Spacer(Modifier.weight(1f))
                            }
                            Text("$count 章", if(stacked) Modifier else Modifier.width(countWidth),
                                textAlign = TextAlign.End, style = style, color = scheme.onSurfaceVariant)
                        }
                        if(stacked && original > 0) bar(Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
}

@Composable internal fun WebDetailLibrary(onOpen: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        DetailDivider()
        Row(Modifier.fillMaxWidth().motionClickable(onClick = onOpen).heightIn(min = 54.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DetailRowTitle("关联文库版", Modifier.weight(1f))
            Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
