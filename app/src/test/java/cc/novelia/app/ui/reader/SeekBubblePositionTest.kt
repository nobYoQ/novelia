package cc.novelia.app.ui.reader

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import org.junit.Assert.assertEquals
import org.junit.Test

class SeekBubblePositionTest {
    private val window = IntSize(900, 800)
    private val anchor = IntRect(320, 600, 876, 696)
    private val bubble = IntSize(228, 106)

    @Test fun staysOverTheReadingPaneAndPointsToTheThumbAtEitherEnd() {
        for(direction in listOf(LayoutDirection.Ltr, LayoutDirection.Rtl)) {
            for(fraction in listOf(0f, .5f, 1f)) {
                val position = SeekBubblePosition(fraction, 12)
                val offset = position.calculatePosition(anchor, window, direction, bubble)
                val progress = if(direction == LayoutDirection.Ltr) fraction else 1f - fraction
                assertEquals(332 + (532 * progress).toInt(), offset.x + position.tip)
                val x = when(progress) { 0f -> 308; 1f -> 660; else -> 484 }
                assertEquals(IntOffset(x, 494), offset)
            }
        }
    }

    @Test fun narrowWindowsAndLimitedHeightCannotProduceAnInvalidClampRange() {
        val position = SeekBubblePosition(.5f, 12)
        val offset = position.calculatePosition(IntRect(24, 70, 176, 166), IntSize(200, 230), LayoutDirection.Ltr, bubble)
        assertEquals(IntOffset.Zero, offset)
        assertEquals(100, position.tip)
    }
}
