package cc.novelia.app.ui.book

import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.LibraryBooks
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.novelia.app.data.library.mountedVolumes
import cc.novelia.app.data.model.*
import cc.novelia.app.ui.components.base.AppLazyColumn
import cc.novelia.app.ui.components.base.displayDate
import cc.novelia.app.ui.components.book.BookDetailTags
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.shelf.WenkuSiteOrderActions
import cc.novelia.app.ui.shelf.continueChapterLabel
import cc.novelia.app.ui.theme.motionClickable

@Composable internal fun WenkuOverview(
    c: AppController, book: BookCard, detail: WenkuDetail?, state: LibraryState, saved: SavedBook?,
    onVolumes: () -> Unit, hero: @Composable () -> Unit,
) {
    val mounted = remember(state.books, saved) { saved?.let { state.mountedVolumes(it) }.orEmpty() }
    val target = rememberVolumeReadingTarget(mounted, state.positions)
    val tags = detail?.keywords ?: book.tags
    val intro = detail?.introduction.orEmpty()
    val hasTags = tags.any(String::isNotBlank)
    val ref = book.ref
    AppLazyColumn(contentPadding = PaddingValues(bottom = 24.dp), listModifier = Modifier.testTag("wenku-overview")) {
        item("hero") { hero() }
        item("reading") {
            WenkuReadingSummary(c, book, detail, mounted.size, target, onVolumes)
        }
        // 本机资料可能只有书名。等简介或标签到达再插入条目，避免复用首帧的空项。
        if(intro.isNotBlank() || hasTags) item("intro-${ref.key}") {
            BookIntroduction(intro, language = null, hasTags = hasTags) {
                BookDetailTags(tags, c)
            }
        }
        if(detail != null) {
            item("publication") {
                WenkuPublicationInfo(detail, onSearchName = { name ->
                    c.store.rememberSearch(name)
                    c.go("discover?query=${Uri.encode(name)}&category=2")
                }, onBlockAuthor = { name ->
                    val blocked = name in state.blockedAuthors
                    c.store.update { it.copy(blockedAuthors = if(blocked) it.blockedAuthors - name else it.blockedAuthors + name) }
                    c.message(if(blocked) "已取消屏蔽作者 $name" else "已屏蔽作者 $name")
                }, blockedAuthors = state.blockedAuthors)
            }
            if(detail.volumeJp.isNotEmpty() || detail.volumeZh.isNotEmpty()) item("translations-${ref.key}") {
                val files = detail.volumeJp
                BookTranslations(files.sumOf { it.total }, files.sumOf { it.sakura }, files.sumOf { it.gpt }, files.sumOf { it.youdao })
            }
        }
        if(mounted.isNotEmpty()) item("order") { WenkuSiteOrderActions(c, ref.key, detail, overview = true) }
    }
}

private enum class VolumeSheet { Latest, Published, Chinese, Japanese }

@Composable private fun WenkuReadingSummary(
    c: AppController, book: BookCard, detail: WenkuDetail?, mountedCount: Int, target: Pair<BookCard, Position>?,
    onVolumes: () -> Unit,
) {
    val profile by c.session.profile.collectAsStateWithLifecycle()
    val canOpenChinese = profile?.role == "admin"
    val zh = detail?.volumeZh.orEmpty().size
    val jp = detail?.volumeJp.orEmpty().size
    val published = detail?.volumes.orEmpty()
    val latestDate = remember(detail) {
        detail?.latestPublishAt?.takeIf { it > 0 } ?: published.mapNotNull { it.publishAt }.maxOrNull()?.takeIf { it > 0 }
    }
    // 目录顺序不一定是出版顺序，只有日期吻合时才把卷名与最近出版日期配对。
    val latest = remember(published, latestDate) { latestDate?.let { date -> published.firstOrNull { it.publishAt == date } } }
    var sheet by rememberSaveable(book.ref.key) { mutableStateOf<VolumeSheet?>(null) }
    val subtitle = when {
        target != null -> target.second.continueChapterLabel
        zh + jp > 0 -> "中文文件 $zh 卷 · 日文分卷 $jp 卷"
        mountedCount > 0 -> "本机已挂载 $mountedCount 卷"
        published.isNotEmpty() -> "已出版 ${published.size} 卷"
        else -> null
    }

    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        BookReadingCard(if(target != null) "继续阅读" else "查看分卷", subtitle, onRead = {
            if(target != null) c.read(target.first.ref, target.second.chapterId) else onVolumes()
        }, volumeTitle = target?.first?.volumeDisplayTitle) {
            if(latestDate != null) {
                val action = if(published.isEmpty()) Modifier else Modifier.motionClickable {
                    sheet = if(latest != null) VolumeSheet.Latest else VolumeSheet.Published
                }
                SelectionContainer {
                    BookUpdateRow(Icons.Outlined.CalendarToday, "最新出版", latest?.displayTitle, displayDate(latestDate),
                        Modifier.testTag("wenku-latest").then(action), if(published.isEmpty()) null else "查看出版信息")
                }
            }
        }
        if(detail != null && (zh + jp > 0 || target != null || published.isNotEmpty())) {
            BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                val stacked = maxWidth < (320 * LocalDensity.current.fontScale).dp
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    BookStat(Icons.Outlined.Description, "中文 $zh 卷", Modifier.weight(1f).testTag("wenku-count-zh"), stacked,
                        onOpen = if(zh > 0 && canOpenChinese) ({ sheet = VolumeSheet.Chinese }) else null)
                    VerticalDivider(Modifier.height(18.dp))
                    BookStat(Icons.Outlined.ContentCopy, "日文 $jp 卷", Modifier.weight(1f).testTag("wenku-count-jp"), stacked,
                        onOpen = if(jp > 0) ({ sheet = VolumeSheet.Japanese }) else null)
                    if(target != null || published.isNotEmpty()) {
                        VerticalDivider(Modifier.height(18.dp))
                        BookStat(Icons.AutoMirrored.Outlined.LibraryBooks, if(target != null) "查看分卷" else "出版目录",
                            Modifier.weight(1.16f).testTag("wenku-directory"), stacked, showChevron = true,
                            onOpen = if(target != null) onVolumes else ({ sheet = VolumeSheet.Published }))
                    }
                }
            }
        } else Spacer(Modifier.height(12.dp))
    }
    if(detail == null) return
    val dismiss = { sheet = null }
    when(sheet) {
        VolumeSheet.Latest, VolumeSheet.Published -> WenkuPublicationSheet(book.ref, detail,
            latest.takeIf { sheet == VolumeSheet.Latest }, { sheet = VolumeSheet.Published }, dismiss)
        VolumeSheet.Chinese -> if(canOpenChinese) WenkuChineseSheet(c, book.ref, detail.volumeZh, dismiss)
        VolumeSheet.Japanese -> WenkuJapaneseSheet(c, book, detail.volumeJp, dismiss)
        null -> Unit
    }
}
