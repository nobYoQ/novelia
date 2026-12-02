package cc.novelia.app.ui.community

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import cc.novelia.app.MainActivity
import cc.novelia.app.NoveliaApplication
import cc.novelia.app.data.community.Article
import cc.novelia.app.data.community.ForumHistoryEntry
import cc.novelia.app.data.community.ForumLinks
import cc.novelia.app.data.model.User
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ForumHistoryNavigationTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun openRevisitAndClearLocalHistoryWithoutForumCategories() {
        val app = compose.activity.application as NoveliaApplication
        runBlocking { app.initialization.await() }
        val original = app.store.state.value.forumHistory
        val older = ForumHistoryEntry(91005, "历史中的旧标题", "读者", "小说讨论", 1)
        val newer = older.copy(postId = 91006, title = "另一篇帖子", visitedAt = 2)
        val article = Article(id = ForumLinks.localId(older.postId), title = "重访的帖子", category = older.category,
            user = User(older.author), content = "测试帖子正文")
        val binding = app.forumSession.capture()
        val generation = app.store.cacheGeneration.value
        val categoriesKey = listOf("forum-categories", binding.source, binding.sourceRevision, generation)
        val profile = app.forumSession.profile.value
        val articleKey = listOf(article.id, binding, profile?.userId, profile?.role, generation)
        try {
            app.uiResults.categories.put(categoriesKey, emptyList())
            app.uiResults.articles.put(articleKey, article)
            app.store.update { it.copy(forumHistory = listOf(newer, older)) }
            val communityTab = (hasText("社区") or hasContentDescription("社区")) and
                hasClickAction() and hasAnyAncestor(hasTestTag("root-navigation"))
            compose.waitUntil(15_000) { compose.onAllNodes(communityTab).fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(communityTab).performClick()
            compose.onNodeWithText("论坛还没有分类").assertExists()
            compose.onNodeWithTag("forum-account-toggle").performClick()
            compose.onNodeWithText("浏览记录").performScrollTo().performClick()
            compose.onNodeWithText(older.title).performClick()
            compose.onNodeWithText(article.title).assertIsDisplayed()
            compose.onNodeWithContentDescription("返回").performClick()
            compose.onNodeWithText(article.title).assertIsDisplayed()
            assertEquals(listOf(older.postId, newer.postId), app.store.state.value.forumHistory.map { it.postId })
            compose.onNodeWithContentDescription("移除《${newer.title}》的浏览记录").performClick()
            compose.onNodeWithText(newer.title).assertDoesNotExist()
            compose.onNodeWithText("清空").performClick()
            compose.onNodeWithText("取消").performClick()
            compose.onNodeWithText(article.title).assertIsDisplayed()
            compose.onNodeWithText("清空").performClick()
            compose.onNode(hasText("清空") and hasAnyAncestor(isDialog())).performClick()
            compose.onNodeWithText("暂无浏览记录").assertIsDisplayed()
        } finally {
            app.store.update { it.copy(forumHistory = original) }
            app.uiResults.articles.discard(articleKey)
            app.uiResults.categories.discard(categoriesKey)
        }
    }
}
