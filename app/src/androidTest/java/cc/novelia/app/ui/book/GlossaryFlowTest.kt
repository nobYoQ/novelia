package cc.novelia.app.ui.book

import androidx.compose.runtime.*
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextRange
import androidx.navigation.compose.rememberNavController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.test.platform.app.InstrumentationRegistry
import cc.novelia.app.NoveliaApplication
import cc.novelia.app.data.library.GlossaryDraft
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.data.library.localGlossary
import cc.novelia.app.data.library.saveLocalGlossary
import cc.novelia.app.ui.tools.ToolsScreen
import cc.novelia.app.ui.saveTestScreenshot
import cc.novelia.app.ui.theme.NoveliaTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class GlossaryFlowTest {
    @get:Rule val compose = createComposeRule()

    @Test fun fileToolsListSavedTablesAndOpenTheSelectedBookForEditing() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoveliaApplication
        runBlocking { app.initialization.await() }
        val ref = BookRef("local", java.util.UUID.randomUUID().toString())
        val other = BookRef("wenku", java.util.UUID.randomUUID().toString())
        val cached = BookRef("wenku", java.util.UUID.randomUUID().toString())
        try {
            runBlocking { app.store.updateAndFlush { state ->
                state.copy(personalGlossaries = state.personalGlossaries + (cached.key to mapOf("他书" to "快照")))
                    .saveLocalGlossary(ref, mapOf("アルテ" to GlossaryDraft("", false, null)), "森之旅")
                    .saveLocalGlossary(other, emptyMap(), "星之海")
            } }
            compose.setContent { NoveliaTheme("light", reducedMotion = true) {
                val nav = rememberNavController()
                val scope = rememberCoroutineScope()
                val c = remember { AppController(app, nav, scope, SnackbarHostState()) }
                NavHost(nav, startDestination = "tools") {
                    composable("tools") { ToolsScreen(c) }
                    composable("local-glossaries") { LocalGlossaryDirectory(c) }
                    composable("local-glossary/{provider}/{id}") { entry ->
                        GlossaryScreen(c, BookRef(entry.arguments!!.getString("provider")!!, entry.arguments!!.getString("id")!!), local = true)
                    }
                }
            } }
            compose.onNodeWithText("个人术语表").performClick()
            compose.onNodeWithText("星之海").assertIsDisplayed()
            compose.onNodeWithText("0 个词条").assertIsDisplayed()
            compose.onNodeWithText("1 个词条").assertIsDisplayed()
            compose.onNodeWithText(cached.key).assertDoesNotExist()
            saveTestScreenshot("local-glossary-directory.png")
            compose.onNodeWithText("森之旅").performClick()
            compose.onNodeWithText("未填写译名").assertIsDisplayed()
            compose.onNodeWithText("アルテ").performClick()
            compose.onNode(hasSetTextAction() and hasText("译名（可稍后补全）")).performTextInput("阿尔蒂")
            compose.onNodeWithText("保存").performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithText("保存").fetchSemanticsNodes().isEmpty() }
            compose.onNodeWithText("阿尔蒂").assertIsDisplayed()
            assertEquals("阿尔蒂", app.store.state.value.localGlossary(ref)["アルテ"]?.translation)
            saveTestScreenshot("glossary-local-entry.png")
            compose.onNodeWithContentDescription("词条操作").performClick()
            compose.onNodeWithText("从本地术语表移除").performClick()
            compose.onNodeWithText("暂无词条").assertIsDisplayed()
            assertTrue(ref.key in app.store.state.value.localGlossaries)
        } finally {
            runBlocking { app.store.updateAndFlush { it.copy(personalGlossaries = it.personalGlossaries - cached.key,
                localGlossaries = it.localGlossaries - ref.key - other.key) } }
        }
    }

    @Test fun translatedSelectionRequiresPickingARealOriginalTerm() {
        var result: Pair<String, String>? = null
        compose.setContent { NoveliaTheme("light", reducedMotion = true) {
            GlossaryTermDialog("", "阿尔蒂", emptyMap(), null, "本书", {}, { key, target -> result = key to target },
                originalParagraph = "アルテの旅")
        } }
        compose.onNodeWithText("加入").assertIsNotEnabled()
        compose.onNodeWithTag("glossary-original-passage").performTextInputSelection(TextRange(0, 3))
        compose.onNodeWithText("加入").performClick()
        compose.runOnIdle { assertEquals("アルテ" to "阿尔蒂", result) }
    }

    @Test fun onlyIndividuallyReviewedCompleteTermsAreSubmitted() {
        val drafts = mapOf("アルテ" to GlossaryDraft("阿尔蒂", true, "旧译"), "未译名" to GlossaryDraft("", false, null))
        var result: Map<String, GlossaryDraft>? = null
        var viewerCanEdit by mutableStateOf(true)
        compose.setContent { NoveliaTheme("light", reducedMotion = true) {
            GlossaryReviewScreen("作品", GlossarySnapshot("作品", mapOf("アルテ" to "他人修改"), null),
                drafts, false, viewerCanEdit, null, {}, {}) { result = it }
        } }
        compose.onNodeWithText("提交到原站（0）").assertIsNotEnabled()
        val list = compose.onNode(hasScrollToIndexAction())
        list.performScrollToNode(hasText("确认覆盖现值"))
        compose.onNodeWithText("确认覆盖现值").performClick()
        list.performScrollToNode(hasText("未译名"))
        compose.onNodeWithText("未译名").assertIsNotEnabled()
        compose.onNodeWithText("提交到原站（1）").performClick()
        compose.runOnIdle { assertEquals(mapOf("アルテ" to drafts.getValue("アルテ")), result); viewerCanEdit = false }
        compose.onNodeWithText("提交到原站（1）").assertIsNotEnabled()
    }

    @Test fun changedRemoteValueResetsTheSelectionBeforeAnExplicitOverwrite() {
        val book = "星海旅记"
        val drafts = linkedMapOf(
            "アルテ" to GlossaryDraft("阿尔蒂", true, null),
            "月影の森" to GlossaryDraft("月影之森", true, "月影森林"),
            "リゼ" to GlossaryDraft("莉瑟", true, "莉泽"),
        )
        var snapshot by mutableStateOf(GlossarySnapshot(book, mapOf("月影の森" to "月影森林", "リゼ" to "莉赛"), null))
        var notice by mutableStateOf<String?>(null)
        var submitted: Set<String> = emptySet()
        compose.setContent {
            NoveliaTheme("light", reducedMotion = true) {
                GlossaryReviewScreen(book, snapshot, drafts, false, true, notice, {}, {}, bookKey = "wenku/demo") { chosen ->
                    submitted = chosen.keys
                    if (notice == null) {
                        snapshot = snapshot.copy(terms = snapshot.terms + ("月影の森" to "月影密林"))
                        notice = "原站词条有变化，请重新核对。"
                    }
                }
            }
        }
        compose.onNodeWithText("提交到原站（0）").assertIsNotEnabled()
        compose.onNodeWithText("アルテ").performClick()
        compose.onNodeWithText("月影の森").performClick()
        compose.onNodeWithText("提交到原站（2）").assertIsEnabled()
        saveTestScreenshot("glossary-sync-comparison.png")
        compose.onNodeWithText("提交到原站（2）").performClick()
        compose.runOnIdle { assertEquals(setOf("アルテ", "月影の森"), submitted) }
        compose.onNodeWithText("提交到原站（0）").assertIsNotEnabled()
        compose.onNodeWithText("月影密林").assertIsDisplayed()
        saveTestScreenshot("glossary-sync-conflict.png")
        compose.onNodeWithText("月影の森").performClick()
        compose.onNodeWithText("提交到原站（1）").performClick()
        compose.runOnIdle { assertEquals(setOf("月影の森"), submitted) }
    }
}
