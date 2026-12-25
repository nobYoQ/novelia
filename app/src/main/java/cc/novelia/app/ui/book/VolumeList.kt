package cc.novelia.app.ui.book

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.model.BookCard
import cc.novelia.app.data.model.LibraryState
import cc.novelia.app.data.model.Position
import cc.novelia.app.data.model.SavedBook
import cc.novelia.app.ui.components.base.AppLazyColumn
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.shelf.ContinueReadingOverlay

@Composable internal fun rememberVolumeReadingTarget(
    volumes: List<SavedBook>, positions: Map<String, Position>,
): Pair<BookCard, Position>? = remember(volumes, positions) {
    volumes.asSequence().mapNotNull { volume ->
        positions[volume.book.ref.key]?.takeIf { it.chapterId.isNotBlank() }?.let { volume.book to it }
    }.maxByOrNull { (_, position) -> position.updatedAt }
}

@Composable internal fun VolumeList(
    c: AppController, library: LibraryState, volumes: List<SavedBook>, tag: String,
    modifier: Modifier = Modifier, showContinue: Boolean = true, content: LazyListScope.() -> Unit,
) {
    val target = rememberVolumeReadingTarget(volumes, library.positions).takeIf { showContinue }
    BookContentsList(rememberLazyListState(), target != null, modifier, listModifier = Modifier.testTag(tag),
        button = { placement, expanded ->
            ContinueReadingOverlay(target, { book, position -> c.read(book.ref, position.chapterId) },
                placement, expanded, tagPrefix = "volume-continue")
        }, content = content)
}

@Composable internal fun BookContentsList(
    list: LazyListState, hasButton: Boolean, modifier: Modifier = Modifier, listModifier: Modifier = Modifier,
    button: @Composable (Modifier, Boolean) -> Unit, content: LazyListScope.() -> Unit,
) {
    val density = LocalDensity.current
    val threshold = with(density) { 48.dp.roundToPx() }
    val expanded by remember(list, threshold) {
        derivedStateOf { list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset < threshold }
    }
    var buttonHeight by remember { mutableIntStateOf(0) }
    var pagingHeight by remember { mutableIntStateOf(0) }
    Box(modifier.fillMaxSize()) {
        AppLazyColumn(Modifier.fillMaxSize(), state = list, listModifier = listModifier,
            onPageButtonsHeightChanged = { pagingHeight = it },
            contentPadding = PaddingValues(bottom = if(hasButton) with(density) { buttonHeight.toDp() } + 32.dp else 24.dp),
            content = content)
        button(Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = with(density) { pagingHeight.toDp() } + 16.dp)
            .onSizeChanged { buttonHeight = it.height }, expanded)
    }
}
