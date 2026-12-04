package cc.novelia.app.ui.reader

import androidx.compose.ui.text.AnnotatedString
import cc.novelia.app.reader.fontLanguage
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import cc.novelia.app.data.cache.CachedChapterEntry
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.readingAppearance
import cc.novelia.app.reader.prepareReadingParagraphs
import cc.novelia.app.reader.ReadingParagraph
import cc.novelia.app.ui.components.base.*
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.theme.motionClickable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

@Composable internal fun rememberCachedChapterList(c: AppController, ref: BookRef?): List<CachedChapterEntry>? {
    val revision by c.store.chapterCacheRevision.collectAsStateWithLifecycle()
    return key(c.store, ref) {
        produceState<List<CachedChapterEntry>?>(null, revision) {
            value = withContext(Dispatchers.IO) { c.store.cachedChapterList(ref) }
        }.value
    }
}

@Composable internal fun CachedChapterList(c: AppController, ref: BookRef?, chapters: List<CachedChapterEntry>,
    modifier: Modifier = Modifier, retry: (() -> Unit)? = null, onRead: (String) -> Unit = {}) {
    AppLazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 20.dp)) {
        item {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if(ref != null) Text(chapters.firstNotNullOfOrNull { it.bookTitle.takeIf(String::isNotBlank) } ?: ref.key,
                    style = MaterialTheme.typography.titleLarge)
                Text("本机已缓存 · ${chapters.size} 章", style = MaterialTheme.typography.titleMedium)
                if(retry != null) AppTextButton(onClick = retry) { Text("重试完整目录") }
            }
        }
        items(chapters, key = { it.fileName }) { item ->
            AppListItem(headlineContent = { Text(item.title.ifBlank { item.chapterId ?: "无标题章节" }) },
                supportingContent = if(ref == null && item.bookTitle.isNotBlank()) ({ Text(item.bookTitle) }) else null,
                modifier = Modifier.fillMaxWidth().motionClickable {
                    if(item.chapterId != null && ref != null) onRead(item.chapterId)
                    else {
                        val book = ref?.let { "?book=${Uri.encode(it.key)}" }.orEmpty()
                        c.go("cached-chapter/${item.fileName}$book")
                    }
                })
        }
    }
}

internal fun NavGraphBuilder.cachedChapterDestinations(c: AppController) {
    composable("unidentified-chapters") {
        val chapters = rememberCachedChapterList(c, null)
        Screen("未识别的旧版章节缓存", c::back) { padding ->
            if(chapters == null) Text("正在读取缓存…", Modifier.padding(padding).padding(16.dp))
            else CachedChapterList(c, null, chapters, Modifier.padding(padding))
        }
    }
    composable("cached-chapter/{file}?book={book}", arguments = listOf(
        androidx.navigation.navArgument("book") { nullable = true; defaultValue = null; type = androidx.navigation.NavType.StringType }
    )) { entry ->
        val ref = entry.arguments?.getString("book")?.let(BookRef::fromKey)
        CachedChapterFileScreen(c, ref, requireNotNull(entry.arguments?.getString("file")))
    }
}

/** 无法还原原站 ID 的旧章节仍可按文件阅读，不会写入虚构的原站进度。 */
@Composable private fun CachedChapterFileScreen(c: AppController, ref: BookRef?, file: String) {
    val state by c.store.state.collectAsStateWithLifecycle()
    val settings = (state.bookSettings[ref?.key] ?: state.reader).readingAppearance()
    val generation by c.store.cacheGeneration.collectAsStateWithLifecycle()
    val bookGenerations by c.store.bookCacheGenerations.collectAsStateWithLifecycle()
    val density = LocalDensity.current
    val typography = settings.readerTypography(density)
    val fonts = rememberReaderFont(settings)
    Screen("缓存章节", c::back) { padding ->
        AsyncContent(listOf(ref, file, generation, bookGenerations[ref?.key], settings), load = {
            val chapter = withContext(Dispatchers.IO) { c.store.readCachedChapterFile(ref, file) }
                ?: error("这份章节缓存已清理或无法读取")
            withContext(Dispatchers.Default) {
                val context = currentCoroutineContext()
                Triple(chapter.title, chapter.novelTitleZh?.takeIf(String::isNotBlank) ?: chapter.novelTitleJp.orEmpty(),
                    prepareReadingParagraphs(chapter, settings) { context.ensureActive() })
            }
        }, modifier = Modifier.padding(padding)) { (title, novelTitle, paragraphs), _ ->
            var illustration by rememberSaveable(file) { mutableStateOf<Int?>(null) }
            val imageOf: (ReadingParagraph) -> Any? = { c.store.readerImage(ref, it) }
            illustration?.let { source ->
                val book = state.books.firstOrNull { it.book.ref == ref }?.book?.title ?: novelTitle
                ReaderIllustrationGallery(paragraphs, source, { illustration = it }, imageOf, ref, book, title,
                    state.books, c.store.bookCovers) { illustration = null }
            }
            AppLazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(settings.paragraphSpacing.dp)) {
                item { Text(title.ifBlank { "无标题章节" }, style = MaterialTheme.typography.headlineSmall) }
                items(paragraphs) { paragraph ->
                    val foreground = MaterialTheme.colorScheme.onSurface
                    val image = imageOf(paragraph)
                    if(image != null) ReaderIllustration(image, foreground, paragraph.imageDescription,
                        onExpand = { illustration = paragraph.index }) {}
                    else SelectionContainer {
                        Column { paragraph.parts.forEach { part ->
                            val size = typography.partFontSize(part.secondary)
                            Text(remember(part, fonts) { fonts.style(AnnotatedString(part.text), part.fontLanguage) }, fontFamily = fonts.chinese.family, fontSize = with(density) { size.dp.toSp() },
                                lineHeight = (1f + typography.lineSpacing / size).em,
                                color = foreground.copy(alpha = if(part.secondary) settings.secondaryAlpha else 1f))
                        } }
                    }
                }
            }
        }
    }
}
