package cc.novelia.app.ui.book

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import org.junit.Assert.assertEquals
import org.junit.Test

class BookStatPositionTest {
    private val position = BookStatPosition(bottomInset = 24)
    private val window = IntSize(320, 640)
    private val bubble = IntSize(140, 52)

    @Test fun belowTheNumberAndCenteredOnIt() {
        val offset = position.calculatePosition(IntRect(110, 200, 210, 248), window, LayoutDirection.Ltr, bubble)
        assertEquals(IntOffset(90, 248), offset)
        assertEquals(IntOffset(70, 0), position.tip)
    }

    @Test fun shiftingAtEitherEdgeKeepsThePointerOnTheNumber() {
        for(x in listOf(0, 220)) {
            val anchor = IntRect(x, 200, x + 100, 248)
            val offset = position.calculatePosition(anchor, window, LayoutDirection.Rtl, bubble)
            assertEquals(if(x == 0) 0 else 180, offset.x)
            assertEquals(anchor.center.x, offset.x + position.tip.x)
        }
    }

    @Test fun bottomInsetFlipsTheBubbleAndPointerTogether() {
        val offset = position.calculatePosition(IntRect(110, 530, 210, 578), window, LayoutDirection.Ltr, bubble)
        assertEquals(IntOffset(90, 478), offset)
        assertEquals(IntOffset(70, 52), position.tip)
    }
}
