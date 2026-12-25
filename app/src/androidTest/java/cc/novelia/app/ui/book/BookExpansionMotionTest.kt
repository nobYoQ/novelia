package cc.novelia.app.ui.book

import android.animation.ValueAnimator
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import cc.novelia.app.ui.components.book.LocalSeriesTags
import cc.novelia.app.ui.components.book.WebTagFlow
import cc.novelia.app.ui.components.book.WebTagMenuSize
import cc.novelia.app.ui.theme.AppInteractionMode
import cc.novelia.app.ui.theme.AppMotion
import cc.novelia.app.ui.theme.NoveliaTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class BookExpansionMotionTest {
    @get:Rule val compose = createComposeRule()

    @Test fun webIntroductionAndTagsAnimateBothWays() = checkMotion(web = true)
    @Test fun localIntroductionAndTagsAnimateBothWays() = checkMotion(web = false)
    @Test fun reducedMotionUpdatesImmediately() = checkMotion(web = true, reduced = true)
    @Test fun eInkUpdatesImmediately() = checkMotion(web = false, eInk = true)

    private fun checkMotion(web: Boolean, reduced: Boolean = false, eInk: Boolean = false) {
        val animated = !reduced && !eInk
        if(animated) assumeTrue(ValueAnimator.areAnimatorsEnabled())
        val intro = "邮局每年只开七天。\n第一天，我收到一封信。\n第二天，我找到了船票。\n第三天，灯塔亮了。"
        val tags = listOf("奇幻", "青春", "时间旅行", "治愈", "海边小镇", "书信")
        compose.setContent { AppInteractionMode(eInk, reduced) { NoveliaTheme("light") {
            Column(Modifier.safeDrawingPadding().width(250.dp).verticalScroll(rememberScrollState())) {
                BookIntroduction(intro, language = null, hasTags = true, authors = if(web) ({ Text("朝雾澪") }) else null) {
                    if(web) WebTagFlow(tags, emptySet(), emptyMap(), {}) { Spacer(Modifier.width(WebTagMenuSize)) }
                    else LocalSeriesTags(tags, emptyMap())
                }
            }
        } } }
        compose.mainClock.autoAdvance = false
        try {
            checkHeight("book-intro-content", "book-intro-toggle", animated)
            checkHeight("book-tags-content", if(web) "web-tags-toggle" else "local-series-tags-toggle", animated)
        } finally { compose.mainClock.autoAdvance = true }
    }

    private fun checkHeight(content: String, toggle: String, animated: Boolean) {
        fun height() = compose.onNodeWithTag(content).fetchSemanticsNode().size.height
        fun toggleAndMeasure(): Int {
            compose.onNodeWithTag(toggle).performClick()
            compose.mainClock.advanceTimeByFrame()
            if(animated) compose.mainClock.advanceTimeBy(AppMotion.Standard / 3L)
            return height()
        }
        val collapsed = height()
        val opening = toggleAndMeasure()
        compose.mainClock.advanceTimeBy(AppMotion.Standard.toLong())
        val expanded = height()
        assertTrue(content, expanded > collapsed)
        val closing = toggleAndMeasure()
        compose.mainClock.advanceTimeBy(AppMotion.Standard.toLong())
        assertEquals(content, collapsed, height())
        if(animated) {
            assertTrue("$content 展开", opening > collapsed && opening < expanded)
            assertTrue("$content 收起", closing > collapsed && closing < expanded)
        } else {
            assertEquals(content, expanded, opening)
            assertEquals(content, collapsed, closing)
        }
    }
}
