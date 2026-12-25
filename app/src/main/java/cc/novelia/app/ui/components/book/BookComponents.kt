@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package cc.novelia.app.ui.components.book

import cc.novelia.app.data.model.displayLanguage
import cc.novelia.app.ui.components.base.AppDropdownMenu
import cc.novelia.app.ui.components.base.AppLinearProgressIndicator
import cc.novelia.app.ui.components.base.AppIconButton
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import cc.novelia.app.ui.theme.appBookCoverShape
import cc.novelia.app.ui.theme.appRoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.automirrored.outlined.Undo
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.novelia.app.data.catalog.KeywordCatalog
import cc.novelia.app.data.catalog.KeywordEntry
import cc.novelia.app.data.catalog.providers
import cc.novelia.app.data.catalog.formatApproximateCharacters
import cc.novelia.app.data.model.BookCard
import cc.novelia.app.data.model.SquareCornerTarget
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.theme.AppMotion
import cc.novelia.app.ui.theme.appReducedMotion
import cc.novelia.app.ui.theme.motionClickable
import cc.novelia.app.ui.theme.monochromeBorder
import cc.novelia.app.ui.theme.monochromeDivider
import cc.novelia.app.ui.components.media.RecoveringAsyncImage as AsyncImage
import coil.decode.DataSource
import coil.request.ImageRequest
import cc.novelia.app.ui.components.base.AppChipFlowRow
import cc.novelia.app.ui.components.base.AppSelectionChip
import cc.novelia.app.ui.components.keywords.KeywordEditorDialog

@Composable fun TagList(tags: List<String>, c: AppController) {
    BookTags(tags, c, Modifier.padding(horizontal = 20.dp), warnings = null)
}

@Composable internal fun BookDetailTags(
    tags: List<String>, c: AppController, modifier: Modifier = Modifier, attentions: List<String> = emptyList(),
) {
    val warnings = remember(attentions) { attentions.filter(String::isNotBlank).toSet() }
    BookTags(tags, c, modifier, warnings)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable private fun BookTags(tags: List<String>, c: AppController, modifier: Modifier, warnings: Set<String>?) {
    val library by c.store.state.collectAsStateWithLifecycle()
    val entries by c.app.keywords.state.collectAsStateWithLifecycle()
    val persistenceError by c.app.keywords.persistenceError.collectAsStateWithLifecycle()
    val keywordIndex by c.app.keywords.displayIndex.collectAsStateWithLifecycle()
    val ordered = remember(tags, warnings) { (warnings.orEmpty() + tags.filter(String::isNotBlank)).toList() }
    var editing by remember { mutableStateOf<KeywordEntry?>(null) }
    val search: (String) -> Unit = { tag ->
        c.app.keywords.enqueueUsed(listOf(tag))
        val expression = if(KeywordCatalog.canSearch(tag)) "$tag$" else tag
        c.go("discover?query=${android.net.Uri.encode(expression)}")
    }
    val more: @Composable (String) -> Unit = { tag ->
        val entry = keywordIndex.entries[tag] ?: KeywordEntry(tag)
        var menu by remember(tag) { mutableStateOf(false) }
        Box {
            AppIconButton(onClick = { menu = true }, modifier = Modifier.size(if(warnings != null) WebTagMenuSize else 48.dp)) {
                Icon(Icons.Outlined.MoreVert, "更多标签操作 $tag", Modifier.size(if(warnings != null) 16.dp else 18.dp))
            }
            val blocked = tag in library.blockedTags
            AppDropdownMenu(menu, onDismissRequest = { menu = false }) {
                if(warnings != null && entry.label != tag) {
                    Text(entry.label, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
                DropdownMenuItem(text = { Text("编辑标签翻译") }, onClick = { menu = false; editing = entry },
                    leadingIcon = { Icon(Icons.Outlined.Edit, null) })
                DropdownMenuItem(text = { Text(if(blocked) "取消屏蔽标签" else "屏蔽标签") }, onClick = {
                    c.store.update { current -> current.copy(blockedTags = if(tag in current.blockedTags) current.blockedTags - tag else current.blockedTags + tag) }
                    menu = false
                    c.message(if(blocked) "已取消屏蔽标签 ${entry.label}" else "已屏蔽标签 ${entry.label}")
                }, leadingIcon = { Icon(if(blocked) Icons.AutoMirrored.Outlined.Undo else Icons.Outlined.Block, null) })
            }
        }
    }
    Column(modifier) {
        if(warnings != null) {
            WebTagFlow(ordered, warnings, keywordIndex.labels, search, more)
        } else AppChipFlowRow(Modifier.padding(vertical = 10.dp)) {
            ordered.forEach { tag ->
                val entry = keywordIndex.entries[tag] ?: KeywordEntry(tag)
                AppSelectionChip(false, onClick = { search(tag) }, label = { Text(entry.label) }, trailingIcon = { more(tag) })
            }
        }
        persistenceError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    }
    editing?.let { KeywordEditorDialog(it, { editing = null }, c.app.keywords::setTranslation,
        categories = entries.categories, onSaveDetails = c.app.keywords::editEntry) }
}

@Composable fun BookCover(book: BookCard, modifier: Modifier = Modifier, showFallbackTitle: Boolean = true, useCustomCover: Boolean = true,
    contentScale: ContentScale = ContentScale.Crop, thumbnail: Boolean = false) {
    val cover = if(useCustomCover) rememberCustomBookCover(book.ref) else null
    val context = LocalContext.current
    val customRequest = remember(context, cover) {
        cover?.let { ImageRequest.Builder(context).data(it.file).memoryCacheKey("${it.file.absolutePath}:${it.revision}").build() }
    }
    var customFailed by remember(customRequest) { mutableStateOf(false) }
    val custom = customRequest.takeUnless { customFailed }
    val source = custom ?: book.cover?.takeIf { it.isNotBlank() }
    var loaded by remember(source) { mutableStateOf(false) }
    val shape = if(thumbnail) appRoundedCornerShape(4.dp, SquareCornerTarget.Covers) else appBookCoverShape()
    val border = monochromeBorder()
    val outline = if(border != null) Modifier.border(border, shape) else Modifier
    Box(modifier.width(76.dp).height(104.dp).clip(shape).then(outline).semantics {
        contentDescription = "${book.title} ${when { !loaded -> "默认封面"; custom != null -> "自定义封面"; else -> "封面" }}"
    }, contentAlignment = Alignment.Center) {
        DefaultBookCover(book, Modifier.matchParentSize().clearAndSetSemantics {}, showTitle = showFallbackTitle, thumbnail = thumbnail)
        if(source != null) {
            val reducedMotion = appReducedMotion()
            var memoryCached by remember(source) { mutableStateOf(false) }
            val coverAlpha = remember(source) { Animatable(0f) }
            LaunchedEffect(source, loaded, memoryCached, reducedMotion) {
                if(!loaded) coverAlpha.snapTo(0f)
                else if(reducedMotion || memoryCached) coverAlpha.snapTo(1f)
                else coverAlpha.animateTo(1f, tween(AppMotion.Release))
            }
            AsyncImage(
                source, null,
                Modifier.fillMaxSize().graphicsLayer { alpha = if(reducedMotion || memoryCached) 1f else coverAlpha.value }
                    .then(if(contentScale == ContentScale.Fit) Modifier.background(MaterialTheme.colorScheme.surfaceContainerLow) else Modifier),
                contentScale = contentScale,
                onLoading = { loaded = false; memoryCached = false },
                onSuccess = { memoryCached = it.result.dataSource == DataSource.MEMORY_CACHE; loaded = true },
                onError = { loaded = false; memoryCached = false; if(custom != null) customFailed = true },
            )
        }
    }
}
@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun BookRow(book: BookCard, onClick: () -> Unit, modifier: Modifier = Modifier, status: BookRowStatus? = null, showReadingProgress: Boolean = true, showBookMetadata: Boolean = true, showCharacterCount: Boolean = false, compactMetadata: Boolean = false, trailing: @Composable (() -> Unit)? = null,
    /** 非封面区域点击时直接继续阅读；为空则整行都走 onClick（进详情）。 */
    onRead: (() -> Unit)? = null, useCustomCover: Boolean = true, showLocalAuthors: Boolean = false,
    coverModifier: Modifier = Modifier) {
    val presentation = LocalBookListPresentation.current
    val saved = presentation.books[book.ref.key]
    val reading = status ?: bookRowStatus(book, saved, presentation.positions[book.ref.key], presentation.updates[book.ref.key], presentation.account)
    val showProgress = showReadingProgress && !book.ref.isVolumeParent
    val updated = bookUpdateDate(book.updateAt ?: saved?.book?.updateAt?.takeIf { showBookMetadata })
    val subtitle = if(book.ref.isLocal && showLocalAuthors && book.localChapterCount == null && book.subtitle.startsWith("EPUB · ")) "EPUB"
        else book.subtitle.ifBlank { providers[book.ref.provider] ?: "本地小说" }
    val characters = book.totalCharacters ?: saved?.book?.totalCharacters
    val novelType = book.novelType?.takeIf(String::isNotBlank) ?: saved?.book?.novelType?.takeIf(String::isNotBlank)
    val publishedVolumes = book.publishedVolumeCount ?: saved?.book?.publishedVolumeCount
    val authorLine = book.authors.ifEmpty { saved?.book?.authors.orEmpty() }.filter(String::isNotBlank).distinct().joinToString("、")
        .takeIf { !book.ref.isLocal || showLocalAuthors }.orEmpty()
    val metadata = when {
        book.ref.isWenku -> publishedVolumes?.takeIf { it > 0 }?.let { "$it 卷" }.orEmpty()
        book.ref.isLocal && authorLine.isNotBlank() -> subtitle
        novelType != null -> "$novelType · ${book.total} 章"
        book.total > 0 -> "${book.total} 章"
        else -> ""
    }
    // 列表摘要可能以状态和章节数作为副标题，详情摘要则以作者为副标题。
    val compactSubtitle = authorLine.ifBlank {
            subtitle.takeUnless { it == metadata || it == "${book.novelType.orEmpty()} · ${book.total} 章" }.orEmpty()
        }
    val fontScale = LocalDensity.current.fontScale
    // 双区交互：封面点击进详情，卡片其余区域直接续读。
    // 封面的 clickable 会先消费事件，所以点封面不会连带触发整行点击。
    Row(modifier.fillMaxWidth().monochromeDivider().motionClickable(onClick = onRead ?: onClick)
        .padding(horizontal = 20.dp, vertical = if(compactMetadata) 10.dp else 12.dp),
        horizontalArrangement = Arrangement.spacedBy(if(compactMetadata) 12.dp else 16.dp), verticalAlignment = Alignment.CenterVertically) {
        val coverClick = if(onRead == null) Modifier else Modifier.motionClickable(onClick = onClick)
        BookCover(book, coverClick.then(coverModifier), useCustomCover = useCustomCover)
        BoxWithConstraints(Modifier.weight(1f)) {
            val showDate = showBookMetadata && updated != null
            // 分屏列表远窄于整屏，日期应换行显示而非直接隐藏。
            val inlineDate = !compactMetadata && showDate && maxWidth >= (320 * fontScale).dp
            val updateLabel = reading.updateLabel.takeIf { showBookMetadata }
            Column(verticalArrangement = Arrangement.spacedBy(if(compactMetadata) 4.dp else 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(book.title, language = book.displayLanguage, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val byline = if(compactMetadata) compactSubtitle else if(showLocalAuthors && book.ref.isLocal) authorLine.ifBlank { subtitle } else subtitle
                        if(byline.isNotBlank()) Text(byline, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if(!compactMetadata && showLocalAuthors && book.ref.isLocal && byline != subtitle) Text(subtitle,
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if(!compactMetadata && showBookMetadata && (characters != null || showCharacterCount)) Text(characters?.let(::formatApproximateCharacters) ?: "字数未知",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    trailing?.invoke()
                }
                if(compactMetadata && showBookMetadata && (metadata.isNotBlank() || showDate)) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if(metadata.isNotBlank()) Text(metadata, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if(showDate) BookUpdateDateLabel(updated!!, book.ref.key, compact = true)
                }
                else if(showDate && !inlineDate) BookUpdateDateLabel(updated!!, book.ref.key)
                if(showProgress || inlineDate || updateLabel != null) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    if(showProgress) Text(reading.progressLabel, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else Spacer(Modifier.weight(1f))
                    if(inlineDate) BookUpdateDateLabel(updated!!, book.ref.key)
                    updateLabel?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, maxLines = 1) }
                }
                if(showProgress) BookReadingProgressBar(reading, Modifier.testTag("book-reading-progress-${book.ref.key}"))
                if(showBookMetadata) BookSyncIndicator(book.ref)
            }
        }
    }
}

@Composable private fun BookUpdateDateLabel(date: String, key: String, compact: Boolean = false) {
    Text("更新于 $date", Modifier.testTag("book-update-date-$key"), style = if(compact) MaterialTheme.typography.bodySmall else MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable internal fun BookReadingProgressBar(reading: BookRowStatus, modifier: Modifier = Modifier) {
    // 服务器仅提供历史标记时，不能推导数值进度或显示为 0%。
    reading.progress?.let { progress ->
        AppLinearProgressIndicator(progress = { progress }, modifier = modifier.fillMaxWidth().height(3.dp)
            .semantics { contentDescription = reading.progressLabel }, gapSize = 0.dp, drawStopIndicator = {})
    }
}
