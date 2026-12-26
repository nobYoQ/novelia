package cc.novelia.app.ui.book

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.model.WenkuDetail
import cc.novelia.app.ui.saveTestScreenshot
import cc.novelia.app.ui.theme.AppInteractionMode
import cc.novelia.app.ui.theme.NoveliaTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class WenkuPublicationInfoTest {
    @get:Rule val compose = createComposeRule()

    @Test fun authorAndArtistMenusKeepTheirOwnSearchAndBlockActions() {
        var searched = ""
        var blocked by mutableStateOf(emptySet<String>())
        val detail = WenkuDetail(authors = listOf(" 一郎 ", "", "一郎", "澪"), artists = listOf("灯", "浅野"),
            publisher = "青岬社", imprint = "潮音文库")
        compose.setContent { NoveliaTheme("light") { AppInteractionMode(false, true) {
            Surface(Modifier.width(412.dp).safeDrawingPadding()) {
                WenkuPublicationInfo(detail, { searched = it },
                    { blocked = if(it in blocked) blocked - it else blocked + it }, blocked)
            }
        } } }
        val authors = compose.onNodeWithTag("wenku-authors").assertTextContains("一郎、澪")
        val artists = compose.onNodeWithTag("wenku-artists").assertTextContains("灯、浅野")
        assertTrue(authors.getUnclippedBoundsInRoot().right < artists.getUnclippedBoundsInRoot().left)
        compose.onNodeWithText("青岬社").assertIsDisplayed()
        compose.onNodeWithText("潮音文库").assertIsDisplayed()
        authors.performClick()
        compose.onNodeWithText("查看 澪 的作品").performClick()
        compose.runOnIdle { assertEquals("澪", searched) }
        authors.performClick()
        compose.onNodeWithText("屏蔽作者 一郎").performClick()
        compose.runOnIdle { assertEquals(setOf("一郎"), blocked) }
        authors.performClick()
        compose.onNodeWithText("取消屏蔽作者 一郎").performClick()
        compose.runOnIdle { assertTrue(blocked.isEmpty()) }
        artists.performClick()
        compose.onNodeWithText("屏蔽作者 灯").assertDoesNotExist()
        compose.onNodeWithText("查看 浅野 的作品").performClick()
        compose.runOnIdle { assertEquals("浅野", searched) }
    }

    @Test fun largeTypeStacksCreditsAndEmptyMetadataLeavesNoGap() {
        var detail by mutableStateOf(WenkuDetail(authors = listOf("朝雾澪"), artists = listOf("浅野灯"),
            publisher = " ", imprint = "潮音少年少女文库"))
        compose.setContent { NoveliaTheme("dark") {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                Surface(Modifier.fillMaxSize()) {
                    Box(Modifier.safeDrawingPadding()) {
                        Column(Modifier.width(260.dp).testTag("publication")) { WenkuPublicationInfo(detail, {}, {}) }
                    }
                }
            }
        } }
        val authors = compose.onNodeWithTag("wenku-authors").getUnclippedBoundsInRoot()
        val artists = compose.onNodeWithTag("wenku-artists").getUnclippedBoundsInRoot()
        assertTrue(authors.bottom <= artists.top)
        compose.onNodeWithText("出版社").assertDoesNotExist()
        saveTestScreenshot("wenku-publication-large-type.png")
        val imprint = compose.onNodeWithText("潮音少年少女文库").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue(imprint.top >= artists.bottom)
        compose.runOnIdle { detail = WenkuDetail(authors = listOf(" "), imprint = "") }
        compose.onNodeWithTag("publication").assertHeightIsEqualTo(0.dp)
    }
}
