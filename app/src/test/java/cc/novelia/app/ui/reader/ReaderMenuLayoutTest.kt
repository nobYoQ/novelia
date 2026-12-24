package cc.novelia.app.ui.reader

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class ReaderMenuLayoutTest {
    @Test fun chapterEndReservesTheSameActionRowsAsTheToolbar() {
        assertEquals(6, ReaderMenuLayout.actionsPerRow(288.dp))
        assertEquals(3, ReaderMenuLayout.actionsPerRow(287.dp))
        assertEquals(48.dp, ReaderMenuLayout.endClearance(288.dp, false))
        assertEquals(96.dp, ReaderMenuLayout.endClearance(287.dp, false))
        assertEquals(152.dp, ReaderMenuLayout.endClearance(360.dp, true))
        assertEquals(200.dp, ReaderMenuLayout.endClearance(260.dp, true))
    }
}
