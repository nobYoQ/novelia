package cc.novelia.app.ui.shelf

import android.animation.ValueAnimator
import android.graphics.Bitmap
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.model.BookCard
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.LibraryState
import cc.novelia.app.ui.theme.AppInteractionMode
import cc.novelia.app.ui.theme.NoveliaTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ShelfSelectionMotionTest {
    @get:Rule val compose = createComposeRule()

    @Test fun listSelectionAnimatesOnlyOnChangeAndRespectsReducedMotion() = checkSelection(grid = false)
    @Test fun gridSelectionAnimatesOnlyOnChangeAndRespectsEInk() = checkSelection(grid = true)

    private fun checkSelection(grid: Boolean) {
        val book = BookCard(BookRef("wenku", "selection"), "多选示例")
        var managing by mutableStateOf(false)
        var selection by mutableStateOf(emptyMap<String, BookCard>())
        var detail by mutableStateOf<String?>(null)
        var static by mutableStateOf(false)
        var visible by mutableStateOf(true)
        compose.setContent {
            AppInteractionMode(eInk = static && grid, reducedMotion = static && !grid) {
                NoveliaTheme("light") {
                    Surface(Modifier.width(320.dp)) {
                        if (visible) CloudShelfBooks(listOf(book), LibraryState(), "test", rememberLazyListState(),
                            0, 1, {}, managing, { managing = it }, selection, { selection = it },
                            false, 0, true, 0, detail, {}, {}, {}, {}, grid = grid)
                    }
                }
            }
        }
        val row = compose.onNodeWithTag("cloud-book-${book.ref.key}")
        val check = compose.onNodeWithContentDescription("选择${book.title}", useUnmergedTree = true)
        val cover = if (grid) compose.onNodeWithTag("shelf-grid-cover-${book.ref.key}", true)
            else compose.onNodeWithContentDescription("${book.title} 默认封面", useUnmergedTree = true)
        fun coverFrame(): Bitmap {
            val frame = cover.captureToImage().asAndroidBitmap()
            // 网格右上角还有复选框，单独取左侧封面。
            return Bitmap.createBitmap(frame, 0, 0, frame.width / 3, frame.height)
        }
        fun markFrame() = check.captureToImage().asAndroidBitmap()
        fun advance(ms: Long) = compose.mainClock.advanceTimeBy(ms)
        compose.mainClock.autoAdvance = false
        try {
            compose.runOnIdle { detail = book.ref.key }
            advance(128)
            val highlighted = coverFrame()
            advance(400)
            assertTrue("分栏高亮不应缩放", highlighted.sameAs(coverFrame()))
            row.performSemanticsAction(SemanticsActions.OnLongClick) { it() }
            advance(144)
            val bounds = check.assertIsOn().fetchSemanticsNode().boundsInRoot
            val moving = coverFrame()
            val bouncing = markFrame()
            advance(400)
            val selected = coverFrame()
            val marked = markFrame()
            assertEquals(!ValueAnimator.areAnimatorsEnabled(), moving.sameAs(selected))
            assertEquals(!ValueAnimator.areAnimatorsEnabled(), bouncing.sameAs(marked))
            assertEquals(bounds, check.fetchSemanticsNode().boundsInRoot)

            compose.runOnIdle { visible = false }
            advance(48)
            compose.runOnIdle { visible = true }
            advance(112)
            assertTrue("重入后已选书目保持静止", selected.sameAs(coverFrame()) && marked.sameAs(markFrame()))
            compose.runOnIdle { static = true }
            advance(48)
            check.performSemanticsAction(SemanticsActions.OnClick) { it() }
            advance(48)
            check.assertIsOff()
            val restored = coverFrame()
            val cleared = markFrame()
            advance(400)
            assertTrue("静态模式直接还原", restored.sameAs(coverFrame()) && cleared.sameAs(markFrame()))
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }
}
