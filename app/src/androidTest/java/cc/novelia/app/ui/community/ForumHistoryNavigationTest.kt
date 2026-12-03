package cc.novelia.app.ui.community

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import cc.novelia.app.MainActivity
import cc.novelia.app.NoveliaApplication
import cc.novelia.app.data.community.Article
import cc.novelia.app.data.community.ForumHistoryEntry
import cc.novelia.app.data.community.ForumLinks
import cc.novelia.app.data.community.ForumTag
import cc.novelia.app.data.model.User
import cc.novelia.app.ui.saveTestScreenshot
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
        val now = System.currentTimeMillis()
        val older = ForumHistoryEntry(91005, "冬日书单", "山雀", "小说讨论", now - 86_400_000)
        val newer = older.copy(postId = 91006, title = "怎样整理书架里的系列小说？", author = "林间来信",
            category = "使用指南", visitedAt = now - 3_600_000, forumTags = listOf(ForumTag(3, "教程", 2)),
            createAt = now / 1000 - 86_400, numComments = 8, numViews = 124)
        val article = Article(id = ForumLinks.localId(older.postId), title = "冬日书单：适合慢慢读的旅行小说", category = older.category,
            user = User(older.author), content = "测试帖子正文", pinned = true, locked = true,
            forumTags = listOf(ForumTag(1, "书单", 3), ForumTag(2, "旅行", 1)), createAt = now / 1000 - 172_800,
            updateAt = now / 1000 - 86_400, numComments = 16, numViews = 302)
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
            for (tag in article.forumTags) compose.onNodeWithText(tag.name).assertIsDisplayed()
            compose.onNodeWithContentDescription("置顶").assertIsDisplayed()
            compose.onNodeWithContentDescription("已锁定").assertIsDisplayed()
            compose.onNodeWithText("16 评论 · 302 查看").assertIsDisplayed()
            saveTestScreenshot("forum-history.png")
            compose.onNodeWithContentDescription("《${newer.title}》的更多操作").performClick()
            compose.onNodeWithText("移除浏览记录").performClick()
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
