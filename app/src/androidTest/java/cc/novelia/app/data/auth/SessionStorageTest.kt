package cc.novelia.app.data.auth

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import cc.novelia.app.data.network.BookSource
import cc.novelia.app.data.network.BookSources
import java.util.UUID
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

/** 使用独立私有首选项、合成响应和测试账号，不访问站点。 */
class SessionStorageTest {
    private val context = object : ContextWrapper(ApplicationProvider.getApplicationContext<Context>()) {
        private val prefix = "protection-${UUID.randomUUID()}-"
        override fun getSharedPreferences(name: String, mode: Int) = super.getSharedPreferences(prefix + name, mode)
    }
    private val combined get() = context.getSharedPreferences("login-credentials", 0)
    private val novel = SessionSlot(AuthTarget.NOVEL, BookSource.ORIGINAL)
    private val mirror = SessionSlot(AuthTarget.NOVEL, BookSource.XKVI)
    private val forum = SessionSlot(AuthTarget.FORUM, BookSource.XKVI)
    private fun synthetic(name: String): String {
        val body = """{"sub":"$name","role":"member","crat":0,"exp":4102444800}"""
        return "e30.${Base64.encodeToString(body.toByteArray(), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)}.synthetic"
    }

    @Test fun defaultsToEncryptionAndMigratesAllFourSessionsInBothDirections() {
        val storage = SessionStorage(context)
        assertTrue(storage.protection.value)
        val slots = AuthTarget.entries.flatMap { target -> BookSource.entries.map { SessionSlot(target, it) } }
        for (slot in slots) {
            storage.save(slot, synthetic(slot.name), if (slot.source == BookSource.XKVI) "test-${slot.name}" else null)
            val old = context.getSharedPreferences(slot.name, 0)
            assertTrue(old.contains("value"))
            assertFalse(old.all.values.contains(synthetic(slot.name)))
        }
        assertTrue(storage.migrate(false).isEmpty())
        val plain = SessionStorage(context) { error("明文模式不应使用 Keystore") }
        assertFalse(plain.protection.value)
        for (slot in slots) {
            assertTrue(context.getSharedPreferences(slot.name, 0).all.isEmpty())
            assertEquals(synthetic(slot.name), plain.token(slot))
            if (slot.source == BookSource.XKVI) assertEquals("test-${slot.name}", plain.cookies(slot))
        }
        plain.clear(forum)
        assertTrue(plain.autoLoginDisabled(forum))
        assertNull(plain.cookies(forum))
        assertNull(plain.token(forum))
        assertTrue(SessionStorage(context).migrate(true).isEmpty())
        val restored = SessionStorage(context)
        assertTrue(restored.protection.value)
        assertTrue(restored.autoLoginDisabled(forum))
        assertNull(restored.token(forum))
        for (slot in slots - forum) {
            assertEquals(synthetic(slot.name), restored.token(slot))
            assertFalse(combined.all.values.contains(synthetic(slot.name)))
            assertFalse(combined.all.values.contains("test-${slot.name}"))
        }
        assertEquals("test-${mirror.name}", restored.cookies(mirror))
    }

    @Test fun failedEncryptionNeverFallsBackAndFailedReenableKeepsPlainDataIntact() {
        val broken = SessionStorage(context) { error("sensitive-provider-detail") }
        val failure = assertThrows(SessionStorageException::class.java) { broken.save(novel, synthetic("test")) }
        assertTrue(failure.authenticationMessage().contains("Keystore"))
        assertFalse(failure.authenticationMessage().contains("sensitive-provider-detail"))
        assertTrue(broken.protection.value)
        assertTrue(combined.all.isEmpty())
        assertTrue(context.getSharedPreferences(novel.name, 0).all.isEmpty())
        broken.migrate(false)
        broken.save(novel, synthetic("test"))
        broken.save(mirror, synthetic("mirror"), "test-cookie")
        val before = combined.all
        assertThrows(SessionStorageException::class.java) { broken.migrate(true) }
        assertFalse(broken.protection.value)
        assertTrue(before == combined.all)
        assertEquals(synthetic("test"), SessionStorage(context).token(novel))
    }

    @Test fun failedCommitCannotPublishNewModeOrPartiallyReplaceSession() {
        val wrapped = object : ContextWrapper(context) {
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
                val prefs = super.getSharedPreferences(name, mode)
                return object : SharedPreferences by prefs {
                    override fun edit(): SharedPreferences.Editor {
                        val editor = prefs.edit()
                        return object : SharedPreferences.Editor by editor {
                            // 模拟已更新内存、但持久化失败的情况。链式调用始终返回此包装对象。
                            override fun clear() = apply { editor.clear() }
                            override fun putBoolean(key: String, value: Boolean) = apply { editor.putBoolean(key, value) }
                            override fun commit(): Boolean { editor.apply(); return false }
                        }
                    }
                }
            }
        }
        val original = SessionStorage(context)
        original.save(novel, synthetic("previous"))
        val failing = SessionStorage(wrapped)
        val error = assertThrows(SessionStorageException::class.java) { failing.migrate(false) }
        assertTrue(error.authenticationMessage().contains("存储空间"))
        assertTrue(failing.protection.value)
        assertTrue(combined.all.isEmpty())
        assertThrows(SessionStorageException::class.java) { failing.save(novel, synthetic("new")) }
        assertEquals(synthetic("previous"), SessionStorage(context).token(novel))
    }

    @Test fun clearingDamagedSessionRequiresConfirmationAndInvalidatesOldBindingsOnlyForThatSlot() = runBlocking {
        val storage = SessionStorage(context)
        storage.save(mirror, synthetic("main"), "test-cookie")
        storage.save(forum, synthetic("forum"))
        val sources = BookSources(BookSource.XKVI, "synthetic-gateway")
        val main = Session(storage, OkHttpClient(), sources)
        val secondary = Session(storage, OkHttpClient(), sources, AuthTarget.FORUM)
        val mainBinding = main.capture()
        val forumBinding = secondary.capture()
        val old = context.getSharedPreferences(mirror.name, 0)
        old.edit().putString("cookies", "unreadable").commit()
        val pending = main.changeCredentialProtection(secondary, false)
        assertEquals(setOf(mirror), pending)
        assertTrue(main.credentialProtection.value)
        assertTrue(combined.all.isEmpty())
        assertTrue(old.contains("value"))
        assertEquals(mainBinding, main.capture())
        main.changeCredentialProtection(secondary, false, pending)
        assertFalse(main.credentialProtection.value)
        assertNull(main.token)
        assertThrows(SessionChangedException::class.java) { main.tokenFor(mainBinding) }
        assertEquals(synthetic("forum"), secondary.tokenFor(forumBinding))
        assertNull(storage.cookies(mirror))
        assertTrue(old.all.isEmpty())
    }

    @Test fun mirrorLoginRefreshAndLogoutWorkWithUnavailableKeystore() = runBlocking {
        val sources = BookSources(BookSource.XKVI, "synthetic-gateway")
        val storage = SessionStorage(context) { error("不可使用 Keystore") }
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val login = request.url.encodedPath.endsWith("/login")
            if (!login) assertTrue(request.header("Cookie").orEmpty().contains("synthetic-refresh=one"))
            Response.Builder().request(request).protocol(Protocol.HTTP_2).code(200).message("OK")
                .header("Set-Cookie", "synthetic-refresh=${if (login) "one" else "two"}; Path=/api/v1/auth; Secure")
                .body(synthetic("test").toResponseBody()).build()
        }.build()
        val main = Session(storage, client, sources)
        val secondary = Session(storage, client, sources, AuthTarget.FORUM)
        val error = runCatching { main.login("test", "synthetic-password") }.exceptionOrNull()
        assertTrue(error is SessionStorageException)
        assertNull(main.profile.value)
        main.changeCredentialProtection(secondary, false)
        assertTrue(main.login("test", "synthetic-password"))
        assertTrue(main.refresh())
        assertTrue(storage.cookies(mirror).orEmpty().contains("synthetic-refresh=two"))
        assertEquals("test", Session(context, client, sources).profile.value?.username)
        main.logoutWithForum(secondary)
        assertNull(Session(context, client, sources).token)
        assertNull(storage.cookies(mirror))
        assertTrue(storage.autoLoginDisabled(forum))
        assertFalse(storage.protection.value)
    }

    @Test fun loginWithCookieOnlyReportsRefreshStatusWithoutEchoingTheResponse() = runBlocking {
        val storage = SessionStorage(context)
        storage.migrate(false)
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val response = Response.Builder().request(request).protocol(Protocol.HTTP_2).message("Synthetic")
            if (request.url.encodedPath.endsWith("/login")) {
                response.code(200).header("Set-Cookie", "synthetic-refresh=one; Path=/api/v1/auth; Secure")
                    .body("".toResponseBody()).build()
            } else {
                response.code(503).body("sensitive-response".toResponseBody()).build()
            }
        }.build()
        val main = Session(storage, client, BookSources(BookSource.XKVI, "synthetic-gateway"))
        val failure = runCatching { main.login("test", "synthetic-password") }.exceptionOrNull()
        val message = (failure as Exception).authenticationMessage()
        assertTrue(message.contains("503"))
        assertFalse(message.contains("sensitive-response"))
        assertNull(main.token)
    }
}
