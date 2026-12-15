package cc.novelia.app.data.referenceai

import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.TimeUnit

class ReferenceAiClientTest {
    private val config = ReferenceAiConfig("https://example.org/proxy/v1/", "model-name")
    private fun client(server: MockWebServer) = ReferenceAiClient(
        OkHttpClient.Builder().followRedirects(false).retryOnConnectionFailure(false)
            .addInterceptor { chain ->
                // 只在测试进程将示例 HTTPS 地址映射到本地模拟服务。
                val request = chain.request()
                chain.proceed(request.newBuilder().url(server.url(request.url.encodedPath)).build())
            }.build()
    )

    @Test fun resolvesRootsBasePathsAndExactUrlsWithoutAcceptingInlineSecrets() {
        assertEquals("https://example.org/v1/chat/completions", config.copy(endpoint = "https://example.org").url().toString())
        assertEquals("/proxy/v1/chat/completions", config.url().encodedPath)
        assertEquals(config.url(), config.copy(endpoint = config.url().toString() + "/").url())
        for(url in listOf("http://example.org", "https://user@example.org", "https://example.org/?arg=1",
            "https://example.org/#fragment", "not an address"))
            assertThrows(ReferenceAiError::class.java) { config.copy(endpoint = url).checked() }
        assertThrows(ReferenceAiError::class.java) { config.copy(model = " ").checked() }
        assertThrows(ReferenceAiError::class.java) { checkAiKey("a\nb") }
    }

    @Test(timeout = 10000) fun customChatContractAndUsageDoNotRequireVendorFields() = runBlocking {
        MockWebServer().use { server ->
            val response = """{"choices":[{"message":{"content":" OK "}}],"usage":{"prompt_tokens":14,"completion_tokens":2}}"""
            server.enqueue(MockResponse().setBody(response))
            server.enqueue(MockResponse().setBody(response))
            server.start()
            val api = client(server)
            val reply = api.complete(config, "", "规则", "原句")
            val call = server.takeRequest()
            assertEquals("POST", call.method)
            assertEquals("/proxy/v1/chat/completions", call.path)
            assertNull(call.getHeader("Cookie"))
            assertNull(call.getHeader("Authorization"))
            val payload = Json.parseToJsonElement(call.body.readUtf8()).jsonObject
            assertEquals("model-name", payload.getValue("model").jsonPrimitive.content)
            assertFalse(payload.getValue("stream").jsonPrimitive.boolean)
            assertFalse(payload.containsKey("thinking"))
            val messages = payload.getValue("messages").jsonArray
            assertEquals(listOf("system", "user"), messages.map { it.jsonObject.getValue("role").jsonPrimitive.content })
            assertEquals(listOf("规则", "原句"), messages.map { it.jsonObject.getValue("content").jsonPrimitive.content })
            assertEquals(AiReply("OK", 14, 2), reply)
            api.complete(config.copy(disableThinking = true), "test-only", "规则", "测试")
            val second = server.takeRequest()
            assertTrue(second.getHeader("Authorization")?.startsWith("Bearer ") == true)
            assertTrue(second.body.readUtf8().contains("disabled"))
        }
    }

    @Test(timeout = 10000) fun redirectionErrorsTruncationAndOversizeAreRejectedWithoutEchoingBody() {
        MockWebServer().use { server ->
            server.start()
            val api = client(server)
            val answer = "不要回显这段正文"
            val cases = listOf(
                MockResponse().setResponseCode(307).setHeader("Location", server.url("/other")),
                MockResponse().setResponseCode(401).setBody(answer),
                MockResponse().setBody(answer),
                MockResponse().setBody("""{"choices":[{"finish_reason":"length","message":{"content":"$answer"}}]}"""),
                MockResponse().setBody("x".repeat(512 * 1024 + 1)),
            )
            for(response in cases) {
                server.enqueue(response)
                val failure = assertThrows(ReferenceAiError::class.java) { runBlocking { api.complete(config, "", "规则", answer) } }
                assertFalse(failure.message.orEmpty().contains(answer))
            }
            assertEquals(cases.size, server.requestCount)
        }
    }

    @Test(timeout = 10000) fun cancellationInterruptsAnInFlightCall() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
            server.start()
            val job = launch(Dispatchers.IO) { client(server).complete(config, "", "规则", "测试") }
            assertNotNull(server.takeRequest(3, TimeUnit.SECONDS))
            withTimeout(2000) { job.cancelAndJoin() }
            assertTrue(job.isCancelled)
        }
    }
}
