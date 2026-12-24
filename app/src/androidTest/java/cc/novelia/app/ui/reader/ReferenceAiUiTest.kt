package cc.novelia.app.ui.reader

import androidx.compose.foundation.layout.*
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.navigation.compose.rememberNavController
import androidx.test.platform.app.InstrumentationRegistry
import cc.novelia.app.NoveliaApplication
import cc.novelia.app.data.model.*
import cc.novelia.app.data.referenceai.*
import cc.novelia.app.reader.*
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.saveTestScreenshot
import cc.novelia.app.ui.theme.NoveliaTheme
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.util.UUID

class ReferenceAiUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun storedCredentialIsEncryptedAndCannotFollowAnEndpointChange() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "reference-ai-test-${UUID.randomUUID()}"
        val prefs = context.getSharedPreferences(name, android.content.Context.MODE_PRIVATE)
        val store = ReferenceAiStore(prefs)
        val config = ReferenceAiConfig("https://example.org/v1", "test")
        val other = config.copy(endpoint = "https://example.org/other/v1")
        val dummy = UUID.randomUUID().toString()
        try {
            store.save(config, dummy)
            assertTrue(prefs.all.values.none { dummy in it.toString() })
            assertTrue(ReferenceAiStore(prefs).key(config) == dummy)
            assertTrue(store.key(other).isEmpty())
            store.save(other, null)
            assertFalse(store.hasKey(other))
            assertTrue(store.key(config).isEmpty())
        } finally { context.deleteSharedPreferences(name) }
    }

    @Test fun explicitSendRetriesOnlyUnfinishedBatchesAndConfirmationPersistsOnce() = retryExtraction(editPartial = false)

    @Test fun partialPreviewEditsAndDeselectionSurviveResumingExtraction() = retryExtraction(editPartial = true)

    private fun retryExtraction(editPartial: Boolean) {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoveliaApplication
        runBlocking { app.initialization.await() }
        val ref = BookRef("local", UUID.randomUUID().toString())
        val prefs = "ai-test-${ref.id}"
        val store = ReferenceAiStore(app.getSharedPreferences(prefs, android.content.Context.MODE_PRIVATE))
        val config = ReferenceAiConfig("https://example.org/v1", "test", contextChars = 3000)
        store.save(config, null)
        val rows = listOf("艾文在码头给水手画肖像，靠这份收入维持生计。") + (1..10).map { "第${it}段" + "甲".repeat(300) } +
            listOf("镇上唯一的医师露娜，每天都会去港口替水手看病。", "本章末段")
        val at = ReferenceWindow("now", "私密标题", rows.mapIndexed { i, text -> ReadingParagraph(i, listOf(TextPart(text, "日文"))) },
            BookSearchBoundary("now", rows.lastIndex, 0))
        val calls = CopyOnWriteArrayList<String>()
        val client = ReferenceAiClient(OkHttpClient.Builder().addInterceptor { chain ->
            val raw = Buffer().also { chain.request().body!!.writeTo(it) }.readUtf8()
            calls.add(raw)
            val data = Json.parseToJsonElement(raw).jsonObject.getValue("messages").jsonArray.last()
                .jsonObject.getValue("content").jsonPrimitive.content
            val lines = Json.parseToJsonElement(data).jsonObject.getValue("passages").jsonArray
            val person = if("露娜" in data) "露娜" else "艾文"
            val id = lines.first { person in it.jsonObject.getValue("text").jsonPrimitive.content }.jsonObject.getValue("id")
            val summary = if(person == "露娜") "小镇上唯一的医师，常为港口的水手看病。" else "在码头为水手画肖像为生的画家。"
            val answer = """{"people":[{"name":"$person","description":"$summary","evidence":[$id]}]}"""
            val content = buildJsonObject {
                putJsonArray("choices") { addJsonObject { putJsonObject("message") { put("content", answer) } } }
            }
            Response.Builder().protocol(Protocol.HTTP_1_1).request(chain.request()).message("mock")
                .code(if(calls.size == 2) 429 else 200).body(content.toString().toResponseBody()).build()
        }.build())
        val toc = (1..34).map { TocItem("往事 $it", chapterId = "prev-$it") } +
            listOf(TocItem("小镇来信", chapterId = "now"), TocItem("后续章节", chapterId = "later"))
        val catalog = ReferenceCatalog(emptyList(), emptyList(), ReferenceTimeline(toc, "now", rows.lastIndex), toc, emptyList())
        var commits = 0
        try {
            compose.setContent { NoveliaTheme("light", reducedMotion = true) {
                val nav = rememberNavController()
                val scope = rememberCoroutineScope()
                val c = remember { AppController(app, nav, scope, SnackbarHostState()) }
                ReaderSheet({}) {
                    Column(Modifier.fillMaxWidth().fillMaxHeight(.9f)) {
                        ReferenceAiPanel(c, ref, at, ReaderSettings(), catalog, null, {}, { commits++ }, store, client)
                    }
                }
            } }
            fun waitFor(tag: String) = compose.waitUntil(10000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
            waitFor("ai-prepare")
            compose.onNodeWithText("词条助手").assertIsDisplayed()
            compose.onNodeWithTag("ai-mode-0").assertIsSelected()
            assertEquals(compose.onNodeWithText("本章").getUnclippedBoundsInRoot().top,
                compose.onNodeWithText("自选范围").getUnclippedBoundsInRoot().top)
            compose.onNodeWithText("全书").performClick()
            compose.onNodeWithTag("ai-range-summary").assertTextContains("共 36 章", substring = true)
            compose.onNodeWithText("从头至此").performClick()
            compose.onNodeWithTag("ai-range-summary").assertTextContains("共 35 章", substring = true)
            compose.onNodeWithText("自选范围").performClick()
            compose.onNodeWithTag("ai-first").performTextReplacement("28")
            compose.onNodeWithTag("ai-last").performTextReplacement("37")
            compose.onNodeWithTag("ai-prepare").assertIsNotEnabled()
            compose.onNodeWithTag("ai-last").performTextReplacement("30")
            compose.onNodeWithTag("ai-range-summary").assertTextContains("共 3 章", substring = true)
            compose.onNodeWithContentDescription("从目录选择结束章").performClick()
            compose.onNodeWithTag("ai-chapter-search").performTextReplacement("小镇")
            compose.onNodeWithText("后续章节", substring = true).assertDoesNotExist()
            compose.onNodeWithText("35  小镇来信").performClick()
            compose.onNodeWithTag("ai-range-summary").assertTextContains("共 8 章", substring = true)
            saveTestScreenshot("reference-ai-scope.png")
            compose.onNodeWithText("本章").performClick()
            compose.onNodeWithTag("ai-prepare").performClick()
            waitFor("ai-send")
            assertTrue(calls.isEmpty())
            compose.onNodeWithText("example.org", substring = true).assertIsDisplayed()
            compose.onNodeWithText("可能计费", substring = true).assertIsDisplayed()
            saveTestScreenshot("reference-ai-confirm.png")
            compose.onAllNodesWithContentDescription("查看本批原文").onFirst().performClick()
            compose.onNodeWithText("艾文在码头", substring = true).assertExists()
            compose.onNodeWithContentDescription("收起本批原文").performClick()
            assertTrue(calls.isEmpty())
            compose.onNodeWithTag("ai-send").performClick()
            compose.waitUntil(10000) { compose.onAllNodesWithText("继续提取").fetchSemanticsNodes().isNotEmpty() }
            assertEquals(2, calls.size)
            assertTrue("艾文在码头" in calls.first() && "镇上唯一的医师" in calls.last())
            compose.onNodeWithTag("ai-progress").assertExists()
            compose.onNodeWithText("已完成 1 / 2 批").assertExists()
            compose.onNodeWithText("失败").assertExists()
            saveTestScreenshot("reference-ai-progress.png")
            if(editPartial) {
                compose.onNodeWithText("预览已完成的 1 批").performClick()
                waitFor("ai-confirm-save")
                compose.onNodeWithTag("ai-partial-review").assertTextContains("已提取 1/2 批", substring = true)
                compose.onNodeWithTag("ai-confirm-save").assertTextContains("并结束", substring = true)
                compose.onNodeWithContentDescription("修改艾文").performClick()
                compose.onNode(hasSetTextAction() and hasText("艾文")).performTextReplacement("港口画家")
                compose.onNodeWithText("应用修改").performClick()
                compose.onNode(isToggleable()).assertIsOn().performClick()
                compose.onNodeWithTag("ai-confirm-save").assertIsNotEnabled()
                compose.onNodeWithContentDescription("返回上一步").performClick()
                compose.onNodeWithText("继续提取").assertExists()
                compose.onNodeWithText("请求过于频繁", substring = true).assertExists()
                assertEquals(2, calls.size)
                assertNull(app.store.state.value.readerReferences[ref.key])
            }
            compose.onNodeWithTag("ai-send").performClick()
            waitFor("ai-confirm-save")
            assertEquals(3, calls.size)
            assertEquals(calls[1], calls[2])
            assertTrue(calls.last().contains("本章末段") && calls.none { "私密标题" in it })
            if(editPartial) {
                compose.onNodeWithText("港口画家").assertExists()
                compose.onNode(isOff() and hasAnySibling(hasText("港口画家"))).assertExists()
                compose.onNode(isOn() and hasAnySibling(hasText("露娜"))).assertExists()
                compose.onNodeWithTag("ai-confirm-save").assertTextContains("保存 1 项")
            }
            compose.onNodeWithText("小镇上唯一的医师，常为港口的水手看病。").assertIsDisplayed()
            compose.onAllNodesWithText("核对原文（1）").onFirst().performClick()
            compose.onNodeWithText("靠这份收入", substring = true).assertIsDisplayed()
            saveTestScreenshot("reference-ai-review.png")
            assertNull(app.store.state.value.readerReferences[ref.key])
            compose.onNodeWithTag("ai-confirm-save").performClick()
            compose.waitUntil(10000) { commits == 1 }
            val saved = app.store.state.value.readerReferences.getValue(ref.key)
            assertEquals(if(editPartial) setOf("露娜") else setOf("艾文", "露娜"), saved.map { it.name }.toSet())
            assertEquals("小镇上唯一的医师，常为港口的水手看病。", saved.first { it.name == "露娜" }.description)
            assertTrue(saved.all { it.sinceChapter == null && it.revisions.isEmpty() })
        } finally {
            runBlocking { app.store.updateAndFlush { it.copy(readerReferences = it.readerReferences - ref.key) } }
            app.deleteSharedPreferences(prefs)
        }
    }

    @Test fun mainCastSharesOnlyEarlierFactsAndRetriesSynthesisWithoutResendingText() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoveliaApplication
        runBlocking { app.initialization.await() }
        val ref = BookRef("local", UUID.randomUUID().toString())
        val prefs = "ai-test-${ref.id}"
        val store = ReferenceAiStore(app.getSharedPreferences(prefs, android.content.Context.MODE_PRIVATE))
        store.save(ReferenceAiConfig("https://example.org/v1", "test", contextChars = 3000), null)
        val text = listOf("露娜拜入白塔学习医术。") + (1..10).map { "第$it 段" + "风".repeat(300) } +
            listOf("露娜受命前往港口救治水手。", "本章结尾")
        val at = ReferenceWindow("now", "保密", text.mapIndexed { i, line -> ReadingParagraph(i, listOf(TextPart(line, "日文"))) },
            BookSearchBoundary("now", text.lastIndex, 0))
        val toc = listOf(TocItem("保密", chapterId = "now"))
        val catalog = ReferenceCatalog(emptyList(), emptyList(), ReferenceTimeline(toc, "now", text.lastIndex), toc, emptyList())
        val requests = CopyOnWriteArrayList<String>()
        val client = ReferenceAiClient(OkHttpClient.Builder().addInterceptor { chain ->
            val raw = Buffer().also { chain.request().body!!.writeTo(it) }.readUtf8()
            val data = Json.parseToJsonElement(raw).jsonObject.getValue("messages").jsonArray.last()
                .jsonObject.getValue("content").jsonPrimitive.content
            requests.add(data)
            val body = Json.parseToJsonElement(data).jsonObject
            val answer = if("profiles" in body) {
                """{"profiles":[{"id":1,"description":"曾在白塔学医，现负责救治港口水手。","keep":[]}]}"""
            } else {
                val id = body.getValue("passages").jsonArray.first { "露娜" in it.toString() }.jsonObject.getValue("id")
                val fact = if("拜入" in data) "在白塔学习医术。" else "前往港口救治水手。"
                """{"people":[{"name":"露娜","importance":"主角","facts":[{"text":"$fact","evidence":[$id]}]}]}"""
            }
            val reply = buildJsonObject {
                putJsonArray("choices") { addJsonObject { putJsonObject("message") { put("content", answer) } } }
            }
            Response.Builder().protocol(Protocol.HTTP_1_1).request(chain.request()).message("mock")
                .code(if(requests.size == 3) 429 else 200).body(reply.toString().toResponseBody()).build()
        }.build())
        try {
            compose.setContent { NoveliaTheme("light", reducedMotion = true) {
                val nav = rememberNavController()
                val scope = rememberCoroutineScope()
                val c = remember { AppController(app, nav, scope, SnackbarHostState()) }
                ReaderSheet({}) {
                    Column(Modifier.fillMaxSize()) {
                        ReferenceAiPanel(c, ref, at, ReaderSettings(), catalog, null, {}, {}, store, client)
                    }
                }
            } }
            fun waitFor(label: String) = compose.waitUntil(15000) { compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
            waitFor("只提取主要人物")
            compose.onNodeWithText("长章抽样").assertDoesNotExist()
            compose.onNodeWithText("只提取主要人物").performClick()
            compose.onNodeWithText("长章抽样").assertExists()
            saveTestScreenshot("reference-ai-main.png")
            compose.onNodeWithTag("ai-prepare").performClick()
            waitFor("发送并整理")
            compose.onNodeWithText("共 2 批").assertExists()
            compose.onNodeWithTag("ai-send").performClick()
            waitFor("继续汇总")
            assertEquals(3, requests.size)
            assertTrue("context" !in requests[0] && "港口" !in requests[0])
            assertTrue("context" in requests[1] && "在白塔学习医术" in requests[1])
            assertTrue("passages" !in requests[2] && "白塔" in requests[2] && "港口" in requests[2])
            assertTrue("本章结尾" in requests[1] && requests.none { "保密" in it })
            compose.onNodeWithText("预览已有结果").performClick()
            waitFor("前往港口救治水手。")
            assertEquals(3, requests.size)
            compose.onNodeWithContentDescription("修改露娜").performClick()
            compose.onNode(hasSetTextAction() and hasText("露娜")).performTextReplacement("本地改名")
            compose.onNodeWithText("应用修改").performClick()
            compose.onNodeWithText("全不选").performClick()
            compose.onNodeWithContentDescription("返回上一步").performClick()
            compose.onNodeWithText("继续汇总").performClick()
            waitFor("曾在白塔学医，现负责救治港口水手。")
            compose.onNodeWithText("本地改名").assertExists()
            compose.onNode(isToggleable()).assertIsOff()
            compose.onNodeWithTag("ai-confirm-save").assertIsNotEnabled()
            assertEquals(4, requests.size)
            assertEquals(requests[2], requests[3])
            assertFalse("本地改名" in requests[3])
            compose.onNodeWithText("核对原文（2）").performClick()
            saveTestScreenshot("reference-ai-merged.png")
            assertNull(app.store.state.value.readerReferences[ref.key])
        } finally { app.deleteSharedPreferences(prefs) }
    }

    @Test fun completingAnExistingCharacterPreviewsAndLinksTheNewOrganization() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoveliaApplication
        runBlocking { app.initialization.await() }
        val ref = BookRef("local", UUID.randomUUID().toString())
        val prefs = "ai-test-${ref.id}"
        val store = ReferenceAiStore(app.getSharedPreferences(prefs, android.content.Context.MODE_PRIVATE))
        store.save(ReferenceAiConfig("https://example.org/v1", "test"), null)
        val person = ReaderReference("p", "露娜", description = "手写的个人资料")
        val toc = listOf(TocItem("本章", chapterId = "now"))
        val timeline = ReferenceTimeline(toc, "now", 2)
        val catalog = ReferenceCatalog(listOf(person), listOf(person), timeline, toc, emptyList())
        val at = ReferenceWindow("now", "", listOf("露娜加入白塔，成为见习医师。", "一段无关的文字。").mapIndexed { i, text ->
            ReadingParagraph(i, listOf(TextPart(text, "日文")))
        }, BookSearchBoundary("now", 2, 0))
        val requests = CopyOnWriteArrayList<String>()
        val client = ReferenceAiClient(OkHttpClient.Builder().addInterceptor { chain ->
            requests.add(Buffer().also { chain.request().body!!.writeTo(it) }.readUtf8())
            val answer = """{"people":[{"name":"露娜","description":"白塔的见习医师。","evidence":[1],
                "relations":[{"target":"白塔","targetKind":"组织","label":"所属组织","quote":"露娜加入白塔"}]}]}"""
            val content = buildJsonObject {
                putJsonArray("choices") { addJsonObject { putJsonObject("message") { put("content", answer) } } }
            }
            Response.Builder().protocol(Protocol.HTTP_1_1).request(chain.request()).message("mock")
                .code(200).body(content.toString().toResponseBody()).build()
        }.build())
        var saved = false
        try {
            runBlocking { app.store.updateAndFlush { it.copy(readerReferences = it.readerReferences + (ref.key to listOf(person))) } }
            compose.setContent { NoveliaTheme("dark", reducedMotion = true) {
                val nav = rememberNavController()
                val scope = rememberCoroutineScope()
                val c = remember { AppController(app, nav, scope, SnackbarHostState()) }
                ReaderSheet({}) {
                    Column(Modifier.fillMaxWidth().fillMaxHeight()) {
                        ReferenceAiPanel(c, ref, at, ReaderSettings(), catalog, null, {}, { saved = true }, store, client)
                    }
                }
            } }
            fun waitFor(tag: String) = compose.waitUntil(10000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
            waitFor("ai-prepare")
            compose.onNodeWithText("补全词条").performClick()
            compose.onNodeWithTag("ai-mode-1").assertIsSelected()
            compose.onNodeWithText("只提取主要人物").assertDoesNotExist()
            compose.onNodeWithTag("ai-pick-targets").assertTextContains("露娜")
            compose.onNodeWithText("ReaderReference(", substring = true).assertDoesNotExist()
            saveTestScreenshot("reference-ai-targets.png")
            compose.onNodeWithTag("ai-pick-targets").performClick()
            compose.onNodeWithText("已选 1 / 100").assertExists()
            compose.onNodeWithText("完成选择").performClick()
            compose.onNodeWithTag("ai-prepare").performClick()
            waitFor("ai-send")
            compose.onNodeWithTag("ai-send").performClick()
            waitFor("ai-confirm-save")
            val payload = requests.single()
            assertTrue("露娜加入白塔" in payload && "手写的个人资料" !in payload && "无关的文字" !in payload)
            compose.onNodeWithText("关联新增 · 组织").assertExists()
            compose.onNodeWithText("所属组织 · 白塔").assertExists()
            compose.onNodeWithText("使用 AI 简介").performClick()
            compose.onNodeWithText("恢复原简介").assertExists()
            assertEquals(listOf(person), app.store.state.value.readerReferences[ref.key])
            saveTestScreenshot("reference-ai-completion.png")
            compose.onNodeWithTag("ai-confirm-save").performClick()
            compose.waitUntil(10000) { saved }
            val rows = app.store.state.value.readerReferences.getValue(ref.key).mapNotNull(timeline::project)
            val group = rows.single { it.kind == ReferenceKind.Group }
            val updated = rows.single { it.id == person.id }
            assertEquals("白塔的见习医师。", updated.description)
            assertEquals(ReferenceRelation(group.id, "所属组织"), updated.relations.single())
        } finally {
            runBlocking { app.store.updateAndFlush { it.copy(readerReferences = it.readerReferences - ref.key) } }
            app.deleteSharedPreferences(prefs)
        }
    }

    @Test fun singleReadOnlyPreviewCutsOffUnreadTextAndUsesOnlyTheChosenPerson() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoveliaApplication
        runBlocking { app.initialization.await() }
        val ref = BookRef("local", UUID.randomUUID().toString())
        val prefs = "ai-test-${ref.id}"
        val store = ReferenceAiStore(app.getSharedPreferences(prefs, android.content.Context.MODE_PRIVATE))
        store.save(ReferenceAiConfig("https://example.org/v1", "test"), null)
        val person = ReaderReference("luna", "露娜", description = "来自北城。")
        val at = ReferenceWindow("now", "本章", listOf("露娜到达港口。", "露娜的未读剧情。").mapIndexed { i, line ->
            ReadingParagraph(i, listOf(TextPart(line, "译文")))
        }, BookSearchBoundary("now", 1, 0))
        val catalog = ReferenceCatalog(listOf(person), listOf(person), ReferenceTimeline(emptyList(), "now", 1),
            emptyList(), emptyList())
        val requests = CopyOnWriteArrayList<String>()
        val client = ReferenceAiClient(OkHttpClient.Builder().addInterceptor { chain ->
            requests.add(Buffer().also { chain.request().body!!.writeTo(it) }.readUtf8())
            val answer = """{"people":[{"name":"露娜","description":"已到达港口。","evidence":[1]}]}"""
            val body = buildJsonObject {
                putJsonArray("choices") { addJsonObject { putJsonObject("message") { put("content", answer) } } }
            }
            Response.Builder().protocol(Protocol.HTTP_1_1).request(chain.request()).code(200).message("mock")
                .body(body.toString().toResponseBody()).build()
        }.build())
        var saved: ReaderReference? = null
        try {
            app.store.update { it.copy(readerReferences = it.readerReferences + (ref.key to listOf(person))) }
            compose.setContent { NoveliaTheme("light", reducedMotion = true) {
                val nav = rememberNavController()
                val scope = rememberCoroutineScope()
                val c = remember { AppController(app, nav, scope, SnackbarHostState()) }
                Column(Modifier.width(360.dp).fillMaxHeight()) {
                    ReferenceAiPanel(c, ref, at, ReaderSettings(), catalog, person, {}, { saved = it }, store, client)
                }
            } }
            fun waitFor(tag: String) = compose.waitUntil(15000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
            waitFor("ai-prepare")
            compose.onNodeWithText("只补简介和别名").assertIsOn()
            compose.onNodeWithText("只读到当前位置").performScrollTo().performClick()
            compose.onNodeWithTag("ai-prepare").performClick()
            waitFor("ai-send")
            compose.onNodeWithText("已截到阅读位置", substring = true).assertExists()
            assertTrue(requests.isEmpty())
            compose.onNodeWithTag("ai-send").performClick()
            waitFor("ai-confirm-save")
            val request = requests.single()
            assertTrue("露娜到达港口" in request && "未读剧情" !in request && "来自北城" !in request)
            compose.onNodeWithTag("ai-confirm-save").assertIsNotEnabled()
            compose.onNodeWithText("追加到简介").performScrollTo().performClick()
            compose.onNodeWithTag("ai-confirm-save").performClick()
            compose.waitUntil(10000) { saved != null }
            assertEquals(person.copy(description = "来自北城。已到达港口。"), saved)
        } finally {
            runBlocking { app.store.updateAndFlush { it.copy(readerReferences = it.readerReferences - ref.key) } }
            app.deleteSharedPreferences(prefs)
        }
    }

    @Test fun firstChapterCanChooseLaterCachedChaptersAndSaveGlobally() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoveliaApplication
        runBlocking { app.initialization.await() }
        val ref = BookRef("syosetu", UUID.randomUUID().toString())
        val prefs = "ai-test-${ref.id}"
        val store = ReferenceAiStore(app.getSharedPreferences(prefs, android.content.Context.MODE_PRIVATE))
        store.save(ReferenceAiConfig("https://example.org/v1", "test"), null)
        val person = ReaderReference("p", "露娜", sinceChapter = "second")
        val toc = listOf(TocItem("雨夜", chapterId = "first"), TocItem("白塔之约", chapterId = "second"))
        val now = ReferenceTimeline(toc, "first", 0)
        val catalog = ReferenceCatalog(listOf(now.project(person)), listOf(person), now, toc, emptyList())
        val at = ReferenceWindow("first", "雨夜", listOf(ReadingParagraph(0, listOf(TextPart("露娜抵达镇上。", "日文")))),
            BookSearchBoundary("first", 0, 0))
        val requests = CopyOnWriteArrayList<String>()
        val client = ReferenceAiClient(OkHttpClient.Builder().addInterceptor { chain ->
            requests.add(Buffer().also { chain.request().body!!.writeTo(it) }.readUtf8())
            val answer = """{"people":[{"name":"露娜","description":"在白塔任职的医师。","evidence":[2]}]}"""
            val content = buildJsonObject {
                putJsonArray("choices") { addJsonObject { putJsonObject("message") { put("content", answer) } } }
            }
            Response.Builder().protocol(Protocol.HTTP_1_1).request(chain.request()).message("mock")
                .code(200).body(content.toString().toResponseBody()).build()
        }.build())
        var saved = false
        try {
            app.store.cacheChapter(ref, "second", Chapter(paragraphs = listOf("露娜是白塔的医师。")))
            runBlocking { app.store.updateAndFlush { it.copy(readerReferences = it.readerReferences + (ref.key to listOf(person))) } }
            compose.setContent { NoveliaTheme("light", reducedMotion = true) {
                val nav = rememberNavController()
                val scope = rememberCoroutineScope()
                val c = remember { AppController(app, nav, scope, SnackbarHostState()) }
                ReaderSheet({}) {
                    Column(Modifier.fillMaxWidth().fillMaxHeight()) {
                        ReferenceAiPanel(c, ref, at, ReaderSettings(mode = "jp"), catalog, now.project(person), {}, { saved = true }, store, client)
                    }
                }
            } }
            fun waitFor(tag: String) = compose.waitUntil(15000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
            waitFor("ai-prepare")
            compose.onNodeWithText("全书").performClick()
            compose.onNodeWithTag("ai-range-summary").assertTextContains("共 2 章", substring = true)
            compose.onNodeWithText("自选范围").assertIsEnabled().performClick()
            compose.onNodeWithContentDescription("从目录选择结束章").performClick()
            compose.onNodeWithText("2  白塔之约").performClick()
            compose.onNodeWithText("允许包含未读内容").assertDoesNotExist()
            compose.onNodeWithTag("ai-range-summary").assertTextContains("共 2 章", substring = true)
            saveTestScreenshot("reference-ai-range.png")
            compose.onNodeWithTag("ai-prepare").performClick()
            waitFor("ai-send")
            compose.onNodeWithText("剧透", substring = true).assertDoesNotExist()
            assertTrue(requests.isEmpty())
            compose.onNodeWithTag("ai-send").performClick()
            waitFor("ai-confirm-save")
            assertTrue("露娜抵达镇上" in requests.single() && "露娜是白塔的医师" in requests.single())
            compose.onNodeWithTag("ai-confirm-save").performClick()
            compose.waitUntil(10000) { saved }
            val row = app.store.state.value.readerReferences.getValue(ref.key).single()
            assertEquals(person.id, row.id)
            assertEquals("在白塔任职的医师。", now.project(row).description)
            assertEquals(now.project(row), ReferenceTimeline(toc, "second", 0).project(row))
        } finally {
            app.store.clearChapterCache(ref)
            runBlocking { app.store.updateAndFlush { it.copy(readerReferences = it.readerReferences - ref.key) } }
            app.deleteSharedPreferences(prefs)
        }
    }

    @Test fun earlierChaptersDisplayAllLegacyEntriesButKeepFutureQuotesHidden() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoveliaApplication
        runBlocking { app.initialization.await() }
        val ref = BookRef("local", UUID.randomUUID().toString())
        val at = ReferenceWindow("one", "起点", emptyList(), BookSearchBoundary("one", 0, 0))
        val toc = listOf("one", "two", "three").map { TocItem(it, chapterId = it) }
        val row = ReaderReference("p", "露娜", description = "镇上的医师", sinceChapter = "two",
            revisions = mapOf("three" to ReaderReference(name = "另一个身份", description = "白塔的医师").profile()),
            quotes = listOf(ReferenceQuote("two", "", 0, "尚未读到的摘录")))
        val other = ReaderReference("q", "艾文", sinceChapter = "missing")
        try {
            runBlocking { app.store.updateAndFlush { it.copy(readerReferences = it.readerReferences + (ref.key to listOf(row, other))) } }
            compose.setContent { NoveliaTheme("light", reducedMotion = true) {
                val nav = rememberNavController()
                val scope = rememberCoroutineScope()
                val c = remember { AppController(app, nav, scope, SnackbarHostState()) }
                ReaderReferenceSheet(c, ref, at, ReaderSettings(), toc) {}
            } }
            compose.waitUntil(10000) { compose.onAllNodesWithText("另一个身份").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("艾文").assertIsDisplayed()
            compose.onNodeWithText("白塔的医师").assertIsDisplayed()
            compose.onNodeWithText("查看隐藏词条").assertDoesNotExist()
            saveTestScreenshot("reference-ai-global.png")
            compose.onNodeWithText("另一个身份").performClick()
            compose.onNodeWithText("尚未读到的摘录").assertDoesNotExist()
            assertEquals(listOf(row, other), app.store.state.value.readerReferences[ref.key])
        } finally {
            runBlocking { app.store.updateAndFlush { it.copy(readerReferences = it.readerReferences - ref.key) } }
        }
    }

    @Test fun singleCompletionReturnsToThePersonAndReusesLaterEntriesForRelationships() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoveliaApplication
        runBlocking { app.initialization.await() }
        val ref = BookRef("local", UUID.randomUUID().toString())
        val toc = listOf("start", "now", "later").map { TocItem(it, chapterId = it) }
        val at = ReferenceWindow("now", "now", listOf(ReadingParagraph(0, listOf(TextPart("艾文是露娜的哥哥。", "日文")))),
            BookSearchBoundary("now", 1, 0))
        val person = ReaderReference("p", "露娜", sinceChapter = "start")
        val sibling = ReaderReference("q", "艾文", description = "港口的画师", sinceChapter = "later")
        val another = ReaderReference("r", "阿岚")
        val stored = listOf(person, sibling, another)
        val timeline = ReferenceTimeline(toc, "now", 1)
        val catalog = ReferenceCatalog(stored.map(timeline::project), stored, timeline, toc, emptyList())
        val prefs = "ai-test-${ref.id}"
        val store = ReferenceAiStore(app.getSharedPreferences(prefs, android.content.Context.MODE_PRIVATE))
        val config = ReferenceAiConfig("https://example.org/v1", "test")
        store.save(config, null)
        val client = ReferenceAiClient(OkHttpClient.Builder().addInterceptor { chain ->
            val answer = """{"people":[{"name":"露娜","description":"艾文的妹妹。","evidence":[1],"relations":[{"target":"艾文","label":"哥哥"}]}]}"""
            val content = buildJsonObject {
                putJsonArray("choices") { addJsonObject { putJsonObject("message") { put("content", answer) } } }
            }
            Response.Builder().protocol(Protocol.HTTP_1_1).request(chain.request()).message("mock")
                .code(200).body(content.toString().toResponseBody()).build()
        }.build())
        lateinit var controller: AppController
        try {
            runBlocking { app.store.updateAndFlush { it.copy(readerReferences = it.readerReferences + (ref.key to stored)) } }
            compose.setContent { NoveliaTheme("light", reducedMotion = true) {
                val nav = rememberNavController()
                val scope = rememberCoroutineScope()
                controller = remember { AppController(app, nav, scope, SnackbarHostState()) }
                ReaderReferenceSheet(controller, ref, at, ReaderSettings(), toc) {}
            } }
            fun waitFor(tag: String) = compose.waitUntil(10000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
            waitFor("reference-list")
            compose.runOnIdle {
                val task = ReferenceAiSession(controller, ref, at, ReaderSettings(), catalog, timeline.project(person), store, client)
                task.config = config
                assertTrue(task.summaryOnly)
                task.summaryOnly = false
                task.launch("扫描正文") { task.prepare() }
            }
            waitFor("reference-ai-task")
            compose.onNodeWithTag("reference-ai-task").performClick()
            waitFor("ai-send")
            compose.onNodeWithTag("ai-send").performClick()
            waitFor("ai-confirm-save")
            compose.onNodeWithText("哥哥 · 艾文").assertExists()
            compose.onNodeWithText("新增 0 · 补全 1").assertExists()
            compose.onNodeWithTag("ai-confirm-save").performClick()
            waitFor("reference-detail")
            compose.waitUntil(10000) { compose.onAllNodesWithText("艾文的妹妹。").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("reference-title").assertTextEquals("露娜")
            compose.onNodeWithContentDescription("词条列表").performClick()
            waitFor("reference-list")
            compose.onNodeWithText("阿岚").assertExists()
            compose.onNodeWithText("艾文").assertExists()
            val updated = app.store.state.value.readerReferences.getValue(ref.key)
            assertEquals(stored.map { it.id }, updated.map { it.id })
            assertEquals(sibling, updated[1])
            assertEquals(listOf(ReferenceRelation("q", "哥哥")), updated.first().relations)
            assertEquals("艾文的妹妹。", ReferenceTimeline(toc, "start", 1).project(updated.first()).description)
        } finally {
            runBlocking { app.store.updateAndFlush { it.copy(readerReferences = it.readerReferences - ref.key) } }
            app.deleteSharedPreferences(prefs)
        }
    }

    @Test fun organizerAndSettingsAreOptInAndClosingDoesNotCreateEntries() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoveliaApplication
        runBlocking { app.initialization.await() }
        val ref = BookRef("local", UUID.randomUUID().toString())
        val at = ReferenceWindow("now", "", listOf(ReadingParagraph(0, listOf(TextPart("露娜是医师。", "日文")))),
            BookSearchBoundary("now", 1, 0))
        compose.setContent { NoveliaTheme("light", reducedMotion = true) {
            val nav = rememberNavController()
            val scope = rememberCoroutineScope()
            val c = remember { AppController(app, nav, scope, SnackbarHostState()) }
            ReaderReferenceSheet(c, ref, at, ReaderSettings(), listOf(TocItem("本章", chapterId = "now"))) {}
        } }
        compose.waitUntil(10000) { compose.onAllNodesWithTag("reference-ai").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("reference-ai").performClick()
        compose.waitUntil(10000) { compose.onAllNodesWithTag("ai-settings").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("词条助手说明").performClick()
        compose.onNodeWithText("直接关系", substring = true).assertExists()
        compose.onNodeWithText("知道了").performClick()
        compose.onNodeWithText("直接关系", substring = true).assertDoesNotExist()
        compose.onNodeWithTag("ai-settings").performClick()
        compose.onNodeWithText("每批正文").assertDoesNotExist()
        compose.onNodeWithText("高级设置").performClick()
        compose.onNodeWithText("每批正文").assertExists()
        compose.onNodeWithText("关闭思考").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("高级设置").performScrollTo().performClick()
        compose.onNodeWithText("每批正文").assertDoesNotExist()
        saveTestScreenshot("reference-ai-settings.png")
        compose.onNodeWithTag("ai-endpoint").performTextReplacement("http://example.org")
        compose.onNodeWithTag("ai-config-save").performClick()
        compose.onNodeWithText("请填写 HTTPS", substring = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("返回上一步").performClick()
        compose.onNodeWithContentDescription("返回上一步").performClick()
        compose.onNodeWithTag("reference-ai").assertIsDisplayed()
        assertNull(app.store.state.value.readerReferences[ref.key])
    }

    @Test fun wholeBookOnCompactEInkShowsMissingChaptersAndAllowsReselectingAfterEmptyResults() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoveliaApplication
        runBlocking { app.initialization.await() }
        val ref = BookRef("syosetu", UUID.randomUUID().toString())
        val prefs = "ai-test-${ref.id}"
        val store = ReferenceAiStore(app.getSharedPreferences(prefs, android.content.Context.MODE_PRIVATE))
        store.save(ReferenceAiConfig("https://example.org/v1", "reader-mini"), null)
        val toc = listOf("初遇", "送信", "重逢").mapIndexed { i, title -> TocItem(title, chapterId = i.toString()) }
        val at = ReferenceWindow("1", "送信", listOf(ReadingParagraph(0, listOf(TextPart("天已放晴。", "日文")))),
            BookSearchBoundary("1", 0, 0))
        val catalog = ReferenceCatalog(emptyList(), emptyList(), ReferenceTimeline(toc, "1", 0), toc, emptyList())
        val calls = CopyOnWriteArrayList<String>()
        val client = ReferenceAiClient(OkHttpClient.Builder().addInterceptor { chain ->
            calls.add(Buffer().also { chain.request().body!!.writeTo(it) }.readUtf8())
            val reply = buildJsonObject {
                putJsonArray("choices") { addJsonObject { putJsonObject("message") { put("content", """{"people":[]}""") } } }
            }
            Response.Builder().protocol(Protocol.HTTP_1_1).request(chain.request()).message("mock")
                .code(200).body(reply.toString().toResponseBody()).build()
        }.build())
        try {
            app.store.cacheChapter(ref, "2", Chapter(paragraphs = listOf("细雨又落下。")))
            compose.setContent { NoveliaTheme("light", eInk = true, reducedMotion = true, squareCorners = true) {
                val nav = rememberNavController()
                val scope = rememberCoroutineScope()
                val c = remember { AppController(app, nav, scope, SnackbarHostState()) }
                Column(Modifier.width(320.dp).height(612.dp)) {
                    ReferenceAiPanel(c, ref, at, ReaderSettings(mode = "jp"), catalog, null, {}, {}, store, client)
                }
            } }
            fun waitFor(text: String) = compose.waitUntil(15000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
            waitFor("预览发送内容")
            compose.onNodeWithText("全书").performClick()
            compose.onNodeWithText("共 3 章").assertIsDisplayed()
            compose.onNodeWithTag("ai-prepare").performClick()
            waitFor("发送并整理")
            compose.onNodeWithText("跳过 1 章", substring = true).assertExists()
            assertTrue(calls.isEmpty())
            compose.onNodeWithTag("ai-send").performClick()
            waitFor("重新选择")
            assertTrue("天已放晴" in calls.single() && "细雨又落下" in calls.single())
            compose.onNodeWithText("重新选择").performClick()
            waitFor("预览发送内容")
            compose.onNodeWithText("全书").assertIsSelected()
            compose.onNodeWithTag("ai-end").assertDoesNotExist()
            assertNull(app.store.state.value.readerReferences[ref.key])
        } finally {
            app.store.clearChapterCache(ref)
            app.deleteSharedPreferences(prefs)
        }
    }

    @Test fun onlyExplicitSaveEmitsTheSelectedPreviewAndEditedText() {
        val luna = AiDraft(null, ReaderReference("luna", "露娜", description = "露娜是医师。"),
            listOf(AiPassage("本章", "露娜是医师。")))
        val evan = AiDraft(null, ReaderReference("evan", "艾文"), listOf(AiPassage("本章", "艾文进门了。")))
        var saved: List<AiDraft>? = null
        compose.setContent { NoveliaTheme("light", reducedMotion = true) {
            Column(Modifier.fillMaxSize()) {
                ReferenceAiReview(AiPreview(listOf(luna, evan), 0), emptyList(), "", null, false) { saved = it }
            }
        } }
        compose.onNodeWithText("全不选").performClick()
        compose.onNodeWithTag("ai-confirm-save").assertIsNotEnabled()
        compose.onNodeWithTag("ai-select-luna").performClick()
        compose.onNodeWithContentDescription("修改露娜").performClick()
        compose.onNode(hasSetTextAction() and hasText("露娜是医师。")).performTextReplacement("医师")
        compose.onNodeWithText("应用修改").performClick()
        compose.runOnIdle { assertNull(saved) }
        compose.onNodeWithTag("ai-confirm-save").performClick()
        compose.runOnIdle {
            assertEquals("luna", saved!!.single().after.id)
            assertEquals("医师", saved!!.single().after.description)
        }
    }

    @Test fun handwrittenSummaryRequiresExplicitReplacementAndRelatedRowsCanBeDeselected() {
        val saved = ReaderReference(id = "p", name = "露娜", description = "原来的介绍")
        val org = ReaderReference(id = "g", name = "白塔", kind = ReferenceKind.Group)
        val proof = (8 downTo 5).map { AiPassage("第 $it 章", "露娜加入了白塔。") }
        val person = AiDraft(saved, saved.copy(relations = listOf(ReferenceRelation("g", "所属组织"))),
            proof, suggestedSummary = "新近加入白塔的成员。")
        val related = AiDraft(null, org, proof, related = true)
        var result: List<AiDraft>? = null
        compose.setContent { NoveliaTheme("dark", reducedMotion = true) {
            Column(Modifier.width(360.dp).fillMaxHeight()) {
                ReferenceAiReview(AiPreview(listOf(person, related), 0), listOf(saved), "", null, false) { result = it }
            }
        } }
        compose.onNodeWithText("原简介 · 原来的介绍").assertExists()
        compose.onAllNodesWithText("核对原文（4）").onFirst().performClick()
        compose.onNodeWithText("下一组").performScrollTo().performClick()
        compose.onNodeWithText("第 5 章 · 露娜加入了白塔。").assertExists()
        compose.onNodeWithText("收起原文").performClick()
        compose.onNodeWithTag("ai-select-g").performScrollTo().performClick()
        compose.onNodeWithTag("ai-confirm-save").assertIsNotEnabled()
        compose.onNodeWithText("使用 AI 简介").performScrollTo().performClick()
        compose.onNodeWithTag("ai-confirm-save").performClick()
        compose.runOnIdle {
            assertEquals("新近加入白塔的成员。", result!!.single().after.description)
        }
    }
}
