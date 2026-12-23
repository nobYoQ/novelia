package cc.novelia.app.ui.theme

import android.graphics.Typeface
import cc.novelia.app.data.model.FontAppearance
import org.junit.Assert.assertEquals
import org.junit.Test

class StyledTypefaceTest {
    @Test fun allFontAndEmphasisCombinationsPreserveBoldAndItalic() {
        val styles = listOf(Typeface.NORMAL, Typeface.BOLD, Typeface.ITALIC, Typeface.BOLD_ITALIC)
        for(base in styles) for(appearance in FontAppearance.entries) for(emphasis in styles) {
            val expected = base or appearance.androidStyle() or emphasis
            assertEquals(expected, combinedTypefaceStyle(base, appearance, emphasis))
        }
    }
}
