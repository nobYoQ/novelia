package cc.novelia.app.ui.reader

import android.app.NotificationManager
import android.content.Context
import android.graphics.Typeface
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import androidx.work.*
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import cc.novelia.app.data.model.*
import cc.novelia.app.reader.ReaderFontStore
import cc.novelia.app.reader.RecommendedFonts
import cc.novelia.app.reader.RecommendedFontWork
import cc.novelia.app.reader.RecommendedFontWorker
import cc.novelia.app.NoveliaApplication
import cc.novelia.app.ui.account.ProfileDetailList
import cc.novelia.app.ui.account.ProfileDetailScreen
import cc.novelia.app.ui.account.ProfileSectionTitle
import cc.novelia.app.ui.saveTestScreenshot
import cc.novelia.app.ui.theme.*
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.buffer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

internal class FixtureFontWorker(context: Context, parameters: WorkerParameters) : RecommendedFontWorker(context, parameters) {
    override val client get() = transport
    companion object { lateinit var transport: OkHttpClient }
}

class RecommendedFontTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val app = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun bundledEnglishIsBoldByDefaultAndCanSwitchBackToRegularOrSystem() {
        var fonts by mutableStateOf(LanguageFonts())
        var face: Typeface? = null
        compose.setContent {
            NoveliaTheme("light", interfaceFonts = fonts) {
                val english = rememberReaderFont(ReaderSettings()).english
                SideEffect { face = english.nativeTypeface() }
                InterfaceFontPreference(fonts) { fonts = it }
            }
        }
        val builtIn = requireNotNull(ReaderFontStore.cached(app, FontChoice("nunito")))
        compose.runOnIdle { assertEquals(builtIn.bold, face) }
        compose.onNodeWithTag("interface-font-settings").performClick()
        compose.onNodeWithTag("font-language-en").performClick()
        compose.onNodeWithTag("reader-font-option-nunito").assertIsSelected()
        compose.onNodeWithTag("font-appearance").performClick()
        compose.onNode(hasText("常规") and hasAnyAncestor(isPopup())).performClick()
        compose.runOnIdle { assertEquals(builtIn.regular, face) }
        compose.onNodeWithTag("reader-font-option-system").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(Typeface.DEFAULT, face) }
    }

    @Test fun closingAQueuedDownloadKeepsItAndOnlyExplicitCancelStopsIt() {
        val manager = WorkManager.getInstance(app)
        val queued = OneTimeWorkRequestBuilder<RecommendedFontWorker>().setInitialDelay(1, TimeUnit.HOURS).build()
        runBlocking { manager.enqueueUniqueWork(RecommendedFontWork.NAME, ExistingWorkPolicy.KEEP, queued).await() }
        try {
            runBlocking { RecommendedFontWork.enqueue(app, LanguageFonts(), needsNetwork = true).await() }
            compose.setContent { NoveliaTheme("light") { RecommendedFontPreference(app, LanguageFonts()) } }
            compose.onNodeWithText("推荐字体").performClick()
            compose.onNodeWithText("后台下载").performClick()
            assertEquals(WorkInfo.State.ENQUEUED, manager.getWorkInfoById(queued.id).get(5, TimeUnit.SECONDS)?.state)
            compose.onNodeWithText("推荐字体").performClick()
            compose.onNodeWithText("取消下载").performClick()
            val cancelled = runBlocking { withTimeout(10_000) { manager.getWorkInfoByIdFlow(queued.id).first { it?.state?.isFinished == true } } }
            assertEquals(WorkInfo.State.CANCELLED, cancelled?.state)
        } finally { runBlocking { manager.cancelWorkById(queued.id).await() } }
    }

    @Test fun downloadShowsByteProgressAndFinishesAfterLeavingSettingsAndBackgroundingTheActivity() {
        val application = app.applicationContext as NoveliaApplication
        val manager = WorkManager.getInstance(app)
        val sources = listOf(RecommendedFonts.chinese, RecommendedFonts.japanese).associateWith {
            File(app.getExternalFilesDir(null), it.file.name)
        }
        assumeTrue("推送公开字体到测试设备后运行完整下载用例", sources.values.all { it.isFile })
        assumeTrue(runBlocking { RecommendedFonts.missing(app).size == 2 })
        if (Build.VERSION.SDK_INT >= 33) InstrumentationRegistry.getInstrumentation().uiAutomation
            .grantRuntimePermission(app.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
        val original = application.store.state.value.interfaceFonts
        val scenario = compose.activityRule.scenario
        val resumeDownload = CountDownLatch(1)
        val requests = CopyOnWriteArrayList<String>()
        FixtureFontWorker.transport = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val font = sources.keys.single { it.url == request.url.toString() }
            requests.add(font.label)
            val bytes = if (font == RecommendedFonts.japanese && requests.size == 2) byteArrayOf(1)
                else sources.getValue(font).readBytes()
            val body = bytes.toResponseBody()
            val controlled = if (requests.size != 3) body else object : ResponseBody() {
                val stream = object : ForwardingSource(body.source()) {
                    var received = 0L
                    override fun read(sink: Buffer, byteCount: Long): Long {
                        if (received in 1_048_576L until 1_056_768L) Thread.sleep(500)
                        if (received >= 1_056_768L) check(resumeDownload.await(30, TimeUnit.SECONDS))
                        return super.read(sink, byteCount).also { if (it > 0) received += it }
                    }
                }.buffer()
                override fun contentLength() = body.contentLength()
                override fun contentType() = body.contentType()
                override fun source() = stream
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(controlled).build()
        }.build()
        var showSettings by mutableStateOf(true)
        try {
            compose.setContent {
                val library by application.store.state.collectAsState()
                val fonts = library.interfaceFonts
                if (showSettings) {
                    NoveliaTheme("dark", interfaceFonts = fonts) {
                        ProfileDetailScreen("外观与操作", {}) { padding ->
                            ProfileDetailList(Modifier.padding(padding)) {
                                item { ProfileSectionTitle("字体") }
                                item { InterfaceFontPreference(fonts) { } }
                                item { RecommendedFontPreference(app, fonts) { previous, network ->
                                    RecommendedFontWork.enqueue(app, previous, network, FixtureFontWorker::class.java)
                                } }
                            }
                        }
                    }
                }
            }
            compose.onNodeWithText("推荐字体").performClick()
            compose.waitUntil(5_000) { compose.onAllNodes(hasText("下载并应用") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("下载并应用").performClick()
            compose.waitUntil(25_000) { compose.onAllNodesWithText("校验失败", substring = true).fetchSemanticsNodes().isNotEmpty() }
            assertEquals(original, application.store.state.value.interfaceFonts)
            compose.onNodeWithText("重试下载").performClick()
            compose.waitUntil(20_000) { compose.onAllNodesWithText("1.0 / 10.1 MiB", substring = true).fetchSemanticsNodes().isNotEmpty() }
            val progress = runBlocking { RecommendedFontWork.observe(app).first()!! }
            assertTrue(RecommendedFontWork.progress(progress.progress)!!.percent in 1..99)
            compose.onNodeWithText("后台下载").performClick()
            compose.onNodeWithText("1.0 / 10.1 MiB", substring = true).assertExists()
            saveTestScreenshot("font-background-progress.png")
            compose.runOnIdle { showSettings = false }
            scenario.moveToState(Lifecycle.State.CREATED)
            val notification = app.getSystemService(NotificationManager::class.java).activeNotifications
                .first { it.notification.channelId == "recommended-font-downloads" }
            assertTrue(notification.notification.extras.getInt(android.app.Notification.EXTRA_PROGRESS) in 1..99)
            resumeDownload.countDown()
            val completed = runBlocking { withTimeout(25_000) { manager.getWorkInfoByIdFlow(progress.id).first { it?.state?.isFinished == true } } }
            assertEquals(WorkInfo.State.SUCCEEDED, completed?.state)
            assertEquals(RecommendedFonts.fonts, application.store.state.value.interfaceFonts)
            scenario.moveToState(Lifecycle.State.RESUMED)
            compose.runOnIdle { showSettings = true }
            assertEquals(listOf("源泉圆体 TW", "源柔黑体", "源柔黑体"), requests.toList())
            compose.onNodeWithText("源泉圆体 TW", useUnmergedTree = true).assertExists()
            saveTestScreenshot("recommended-font-summary.png")
            compose.onNodeWithText("推荐字体").performClick()
            compose.waitUntil(5_000) { compose.onAllNodesWithText("已应用到界面字体。").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("完成").performClick()
            assertEquals(3, requests.size)
            // 已经缓存的文件可离线应用。任务排队后用户另选字体时，旧请求不能覆盖新选择。
            val manual = LanguageFonts(english = FontChoice("monospace"))
            runBlocking {
                application.store.updateAndFlush { it.copy(interfaceFonts = manual) }
                suspend fun applyCached(baseline: LanguageFonts): WorkInfo {
                    RecommendedFontWork.enqueue(app, baseline, needsNetwork = false).await()
                    return withTimeout(20_000) { RecommendedFontWork.observe(app).first { it?.state?.isFinished == true }!! }
                }
                val stale = applyCached(RecommendedFonts.fonts)
                assertEquals(WorkInfo.State.SUCCEEDED, stale.state)
                assertFalse(stale.outputData.getBoolean(RecommendedFontWork.APPLIED, true))
                assertEquals(manual, application.store.state.value.interfaceFonts)
                assertTrue(applyCached(manual).outputData.getBoolean(RecommendedFontWork.APPLIED, false))
                assertEquals(RecommendedFonts.fonts, application.store.state.value.interfaceFonts)
            }
        } finally {
            resumeDownload.countDown()
            runBlocking {
                manager.cancelUniqueWork(RecommendedFontWork.NAME).await()
                application.store.updateAndFlush { it.copy(interfaceFonts = original) }
                for (font in sources.keys) ReaderFontStore.remove(app, font.file)
            }
        }
    }
}
