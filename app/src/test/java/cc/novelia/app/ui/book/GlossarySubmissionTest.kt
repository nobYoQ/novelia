package cc.novelia.app.ui.book

import cc.novelia.app.data.auth.SessionBinding
import cc.novelia.app.data.library.GlossaryDraft
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.network.ApiException
import cc.novelia.app.data.network.NoveliaApi
import cc.novelia.app.data.storage.appJson
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class GlossarySubmissionTest {
    private val preview = GlossarySnapshot("本书", mapOf("原词" to "旧译"), SessionBinding("reader", 1))
    private val selected = mapOf("原词" to GlossaryDraft("新译", true, "旧译"))

    @Test fun bothEndpointsKeepUnselectedRemoteWordsAndOnlySendOneWrite() = runBlocking {
        for (book in listOf(BookRef("wenku", "example"), BookRef("syosetu", "example"))) {
            MockWebServer().use { server ->
                val api = NoveliaApi(null, server.url("/api/").toString())
                server.enqueue(MockResponse().setBody("""{"glossary":{"原词":"旧译","他人新增":"保留"}}"""))
                server.enqueue(MockResponse())
                val result = api.publishGlossary(book, preview, selected) {}
                val detail = if (book.isWenku) "/api/wenku/example" else "/api/novel/syosetu/example"
                assertEquals(detail, server.takeRequest().path)
                val write = server.takeRequest()
                assertEquals("PUT", write.method)
                assertEquals("$detail/glossary", write.path)
                val expected = mapOf("原词" to "新译", "他人新增" to "保留")
                assertEquals(expected, appJson.decodeFromString<Map<String, String>>(write.body.readUtf8()))
                assertEquals(expected, result.saved)
            }
        }
    }

    @Test fun conflictsAlreadyAppliedWritesAndChangedDraftsNeverIssuePut() = runBlocking {
        val book = BookRef("wenku", "example")
        MockWebServer().use { server ->
            val api = NoveliaApi(null, server.url("/api/").toString())
            fun enqueue(value: String) = server.enqueue(MockResponse().setBody("""{"glossary":{"原词":"$value"}}"""))
            enqueue("他人修改")
            assertNull(api.publishGlossary(book, preview, selected) {}.saved)
            enqueue("新译")
            assertEquals(mapOf("原词" to "新译"), api.publishGlossary(book, preview, selected) {}.saved)
            enqueue("旧译")
            val failure = runCatching { api.publishGlossary(book, preview, selected) { error("候选已改变") } }.exceptionOrNull()
            assertTrue(failure is IllegalStateException)
            assertEquals(3, server.requestCount)
        }
    }

    @Test fun failedRemoteWriteDoesNotReportASavedTable() = runBlocking {
        MockWebServer().use { server ->
            val api = NoveliaApi(null, server.url("/api/").toString())
            server.enqueue(MockResponse().setBody("""{"glossary":{"原词":"旧译"}}"""))
            server.enqueue(MockResponse().setResponseCode(403))
            val failure = runCatching { api.publishGlossary(BookRef("wenku", "example"), preview, selected) {} }.exceptionOrNull()
            assertEquals(403, (failure as ApiException).status)
            assertEquals(2, server.requestCount)
        }
    }
}
