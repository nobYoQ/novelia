package cc.novelia.app

import cc.novelia.app.data.community.ForumAccountApi
import cc.novelia.app.data.auth.AuthTarget
import cc.novelia.app.data.community.ForumApi
import cc.novelia.app.data.community.ForumCommunityRulesRepository
import cc.novelia.app.data.cache.MetadataCache
import android.app.Application
import cc.novelia.app.data.auth.Session
import cc.novelia.app.data.auth.SessionStorage
import cc.novelia.app.data.catalog.KeywordStore
import cc.novelia.app.data.catalog.ClipboardLinkHistory
import cc.novelia.app.data.chapters.ChapterOffline
import cc.novelia.app.data.chapters.ChapterCacheQueue
import cc.novelia.app.data.images.withPixivImageReferer
import cc.novelia.app.data.model.User
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.network.NoveliaApi
import cc.novelia.app.data.community.NovelCommentApi
import cc.novelia.app.data.network.EchTransport
import cc.novelia.app.data.network.BookSources
import cc.novelia.app.data.network.BookSourceInterceptor
import cc.novelia.app.data.network.echRedirects
import cc.novelia.app.data.network.echCallTimeout
import cc.novelia.app.data.network.newNetworkCall
import cc.novelia.app.data.network.setDownloadConcurrency
import cc.novelia.app.data.appupdate.AppReleaseClient
import cc.novelia.app.data.storage.LocalStore
import cc.novelia.app.data.sync.CloudSyncWorker
import cc.novelia.app.data.webdav.WebDavConfigStore
import cc.novelia.app.data.webdav.WebDavSyncManager
import cc.novelia.app.data.webdav.WebDavSyncWorker
import cc.novelia.app.data.webdav.automaticallySyncable
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import cc.novelia.app.data.updates.UpdateWorker
import cc.novelia.app.launcher.LauncherIconManager
import cc.novelia.app.launcher.ReadingWidgetUpdates
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import cc.novelia.app.startup.StartupLoader
import cc.novelia.app.startup.StartupStep
import cc.novelia.app.startup.startupAppearance
import cc.novelia.app.startup.StartupAppearanceStore

/**
 * 应用级服务的装配入口，书库、会话、API 和图片加载器在各页面之间复用。
 * [initialization] 是进入主界面的初始化屏障：磁盘读取在 IO 作用域中执行，Activity 等待
 * 完成后再观察书库。后台维护使用 SupervisorJob，单个维护任务失败不会取消其他任务。
 * 此处只持有应用级对象，页面选择、弹窗及导航回调由界面自己的生命周期管理。
 */
class NoveliaApplication : Application(), ImageLoaderFactory {
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val store by lazy { LocalStore(this) { webDavConfig.config.value.syncDevicePreferences } }
    val ech by lazy { EchTransport(this) }
    val bookSources by lazy { BookSources.load(this) }
    private val forumTransport by lazy { ech.client() }
    private val httpTransport by lazy { forumTransport.newBuilder().apply {
        interceptors().add(0, BookSourceInterceptor(bookSources))
    }.echCallTimeout().build() }
    private val loginStorage by lazy { SessionStorage(this) }
    val session by lazy { Session(loginStorage, httpTransport, bookSources) }
    val forumSession by lazy { Session(loginStorage, httpTransport, bookSources, AuthTarget.FORUM) }
    val keywords by lazy { KeywordStore(this) { store.state.value.keywordLimit } }
    val stickerPacks by lazy { cc.novelia.app.data.stickers.StickerPackStore(File(filesDir, "sticker-packs")) }
    val webDavConfig by lazy { WebDavConfigStore(this) }
    internal val referenceAiStore by lazy {
        cc.novelia.app.data.referenceai.ReferenceAiStore(getSharedPreferences("reference-ai", MODE_PRIVATE))
    }
    val webDav by lazy { WebDavSyncManager(this) }
    @Volatile private var webDavForeground = false
    private var webDavPoll: Job? = null
    private var webDavEdit: Job? = null
    internal val clipboardLinkHistory = ClipboardLinkHistory()
    internal val chapterCacheQueue by lazy { ChapterCacheQueue(applicationScope, ChapterOffline(store, api, session)::cache) }
    val metadataCache get() = store.metadataCache
    internal val uiResults = cc.novelia.app.data.cache.UiResultStore()
    private val appReleaseClient by lazy { AppReleaseClient(ech.publicClient()) }
    val appUpdates by lazy { cc.novelia.app.data.appupdate.AppUpdateChecker(this, load = appReleaseClient::latest,
        automaticChecksEnabled = { store.state.value.autoCheckAppUpdates }) }
    val appReleaseDownloads by lazy { cc.novelia.app.data.appupdate.AppReleaseDownloader(this, appReleaseClient) }
    private var appUpdateCheck: Job? = null
    val api by lazy { NoveliaApi(session, transport = httpTransport, onResourceMutation = ::novelChanged, onKeywords = { tags -> keywords.enqueueObservation(tags) }) }
    internal val bookDownloadClient by lazy {
        api.downloadTransport.also { client ->
            client.dispatcher.setDownloadConcurrency(store.state.value.downloadConcurrency)
            applicationScope.launch {
                store.state.map { it.downloadConcurrency }.distinctUntilChanged().collect { limit ->
                    client.dispatcher.setDownloadConcurrency(limit)
                }
            }
        }
    }
    private val mutableForumBlacklistRevision = MutableStateFlow(0L)
    val forumBlacklistRevision = mutableForumBlacklistRevision.asStateFlow()
    private fun blacklistChanged() { mutableForumBlacklistRevision.update { it + 1 } }
    val forumApi by lazy { ForumApi(NoveliaApi(forumSession, ForumApi.BASE_URL, httpTransport,
        onResourceMutation = { uiResults.forumChanged() }), ::blacklistChanged) }
    val novelCommentApi by lazy { NovelCommentApi(NoveliaApi(session, ForumApi.BASE_URL, httpTransport,
        onResourceMutation = { uiResults.comments.invalidate(); uiResults.replies.invalidate() }), ::blacklistChanged) }
    val forumAccountApi by lazy { ForumAccountApi(NoveliaApi(forumSession, ForumAccountApi.BASE_URL, httpTransport)) }
    val forumCommunityRules by lazy { ForumCommunityRulesRepository(
        MetadataCache(File(filesDir, "forum-community-rules"), 512 * 1024L),
        NoveliaApi(null, "https://forum.novelia.cc/", forumTransport),
        NoveliaApi(null, ForumCommunityRulesRepository.SOURCE_BASE, forumTransport)
    ) }
    internal val startup = StartupLoader()
    internal val startupAppearance by lazy { StartupAppearanceStore(this) }
    val initialization by lazy { applicationScope.async {
        startup.load(listOf(
            StartupStep.LIBRARY to { startupAppearance.update(store.state.value.startupAppearance()) },
            StartupStep.CONNECTION to { bookSources; session; api; Unit }
        ))
    } }
    // 后台同步也可以先于 Activity 启动。两种入口共享同一次书架标签收集。
    private val shelfKeywordScan = applicationScope.async(start = CoroutineStart.LAZY) {
        initialization.await()
        keywords.enqueueObservation(store.state.value.books.flatMap { it.book.tags })
    }
    private val stickerScan = applicationScope.launch(start = CoroutineStart.LAZY) { stickerPacks.load() }

    internal fun onFirstContentFrame() {
        shelfKeywordScan.start()
        stickerScan.start()
    }

    internal suspend fun awaitShelfKeywords() {
        shelfKeywordScan.await()
        keywords.flushObservations()
    }
    internal val launcherIcons by lazy { LauncherIconManager(this) }
    internal val readingWidgets by lazy { ReadingWidgetUpdates(this, applicationScope) }

    private fun novelChanged(mutation: cc.novelia.app.data.network.MetadataMutation) {
        uiResults.novelChanged(mutation)
        val paths = mutation.detailPaths
        if(paths == null) metadataCache.invalidate(mutation.timestamp)
        else try {
            val account = mutation.binding?.cacheAccount ?: "guest"
            paths.forEach { path ->
                if(path.startsWith("novel/")) store.invalidateBookDetail(BookRef.fromKey(path.removePrefix("novel/")), account)
                else metadataCache.remove(cc.novelia.app.data.storage.hashName("$account:$path"))
                if(mutation.catalog && path.startsWith("novel/"))
                    metadataCache.remove(cc.novelia.app.data.storage.hashName("$account:novel-filter/${path.removePrefix("novel/")}"))
            }
        } catch(_: Exception) { metadataCache.invalidate(mutation.timestamp) }
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        readingWidgets.refreshHosts()
    }

    override fun onCreate() {
        super.onCreate()
        startupAppearance
        launcherIcons
        initialization
        readingWidgets.refreshHosts()
        applicationScope.launch { store.cacheGeneration.collect { uiResults.clear() } }
        applicationScope.launch {
            initialization.await()
            store.state.map { it.startupAppearance() }.distinctUntilChanged()
                .collect { startupAppearance.update(it) }
        }
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                appUpdateCheck?.cancel()
                appUpdateCheck = applicationScope.launch {
                    initialization.await()
                    delay(3_000)
                    appUpdates.check()
                }
                webDavForeground = true
                webDavPoll?.cancel()
                webDavPoll = applicationScope.launch {
                    initialization.await()
                    delay(2_000)
                    while(webDavForeground) {
                        syncWebDavIfAllowed()
                        delay(180_000)
                    }
                }
            }
            override fun onStop(owner: LifecycleOwner) {
                appUpdateCheck?.cancel()
                webDavForeground = false
                webDavPoll?.cancel()
                webDavEdit?.cancel()
                persistState()
            }
        })
        applicationScope.launch {
            initialization.await()
            webDavConfig.config.collectLatest { configuration ->
                WebDavSyncWorker.configure(this@NoveliaApplication, configuration)
                if(configuration.automaticallySyncable()) {
                    delay(2_000)
                    syncWebDavIfAllowed()
                }
            }
        }
        applicationScope.launch {
            initialization.await()
            webDavConfig.config.collectLatest { configuration ->
                // 未启用 WebDAV 时，不读取同步缓存、加载标签库或投影所有同步域。
                if(!configuration.enabled) return@collectLatest
                delay(2_000)
                val keywordClock = if(cc.novelia.app.data.webdav.SyncDomain.KEYWORDS in configuration.selected)
                    keywords.state.map { it.syncReplica.clock }.distinctUntilChanged() else flowOf(0L)
                combine(store.state.map { it.syncReplica.clock }.distinctUntilChanged(), keywordClock) { _, _ -> Unit }
                    .collect {
                        webDav.refreshPendingStatus()
                        if(configuration.automaticallySyncable() && webDav.hasPending()) {
                            // 队列任务只保留一个，连续翻页不会无限推迟首次提交。
                            try {
                                store.flush()
                                if(cc.novelia.app.data.webdav.SyncDomain.KEYWORDS in configuration.selected) keywords.flush()
                                WebDavSyncWorker.enqueue(this@NoveliaApplication, configuration)
                                if(webDavForeground && webDavEdit?.isActive != true) webDavEdit = applicationScope.launch {
                                    delay(10_000)
                                    syncWebDavIfAllowed()
                                }
                            } catch(cancelled: CancellationException) { throw cancelled }
                            catch(_: Exception) { /* 存储错误已由各存储公开；后台周期任务会再检查。 */ }
                        }
                    }
            }
        }
        applicationScope.launch {
            initialization.await()
            cc.novelia.app.files.downloads.DownloadFiles.cleanup(store.downloadsDir)
            // 回收已停用图片识别工具遗留的可选模型下载。
            // 用户编辑的文字仍保留在草稿中，可通过普通文本工具继续使用。
            runCatching { cc.novelia.app.files.removeRetiredModels(noBackupFilesDir) }
        }
        applicationScope.launch {
            initialization.await()
            store.state.map { it.autoSync }.distinctUntilChanged().collect { enabled ->
                CloudSyncWorker.configure(this@NoveliaApplication, enabled)
            }
        }
        applicationScope.launch {
            initialization.await()
            store.state.map { it.updateNotifications }.distinctUntilChanged().collect { enabled ->
                UpdateWorker.schedule(this@NoveliaApplication, enabled)
            }
        }
        applicationScope.launch {
            initialization.await()
            // 只观察影响调度的字段，避免每次保存阅读位置都重新安排后台同步。
            // collectLatest 会取消旧一轮等待；切换账号或队列变化后必须基于最新状态判断。
            combine(store.state.map { it.autoSync to it.pending.map { action -> action.account to action.id } }.distinctUntilChanged(),
                session.profile.map { it?.let { user -> user.username to user.expiresAt } }.distinctUntilChanged(),
                bookSources.state) { pending, login, _ -> pending to login?.first }
                .collectLatest { (pending, account) ->
                    // 前台成功的写入意图会很快移出队列，只为仍待处理的意图调度后台任务。
                    delay(750)
                    if(pending.first && account != null && pending.second.any { it.first == account } && store.recoveryIssue.value == null) {
                        while(true) {
                            try {
                                // WorkManager 可能在进程重启后执行，因此先确保待同步意图已写入磁盘。
                                store.flush()
                                CloudSyncWorker.enqueue(this@NoveliaApplication, account)
                                break
                            } catch(error: CancellationException) { throw error }
                            catch(_: Exception) { delay(2_000) }
                        }
                    }
                }
        }
    }

    /** 请求异步刷新书库和标签；生命周期回调不阻塞主线程，也不把返回视为已落盘。 */
    fun persistState() {
        applicationScope.launch {
            initialization.await()
            // LocalStore 向界面发布可恢复的保存错误，并在后续写入时重试。
            runCatching { store.flush() }
            runCatching { keywords.flush() }
        }
    }

    private suspend fun syncWebDavIfAllowed() {
        val configuration = webDavConfig.config.value
        if(!configuration.automaticallySyncable()) return
        val manager = getSystemService(ConnectivityManager::class.java)
        val capabilities = manager?.getNetworkCapabilities(manager.activeNetwork) ?: return
        if(!capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) ||
            configuration.wifiOnly && !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)) return
        try { webDav.synchronize(manual = false, expectedGeneration = configuration.generation) }
        catch(cancelled: CancellationException) { throw cancelled }
        catch(_: Exception) { /* 同步界面提供错误，Worker 负责可恢复失败的退避。 */ }
    }

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .components { add(ech.imageRecovery()) }
        .callFactory {
            val client = api.transport.newBuilder()
                .echRedirects(true)
                .addNetworkInterceptor { chain -> chain.proceed(chain.request().withPixivImageReferer()) }
                .build()
            object : okhttp3.Call.Factory {
                override fun newCall(request: okhttp3.Request) = client.newNetworkCall(request.newBuilder()
                    .tag(cc.novelia.app.data.network.RecoverableNetworkRead::class.java, cc.novelia.app.data.network.RecoverableNetworkRead)
                    .tag(cc.novelia.app.data.network.ManagedConnectAttempts::class.java, cc.novelia.app.data.network.ManagedConnectAttempts).build())
            }
        }
        .memoryCache { MemoryCache.Builder(this).maxSizePercent(0.15).build() }
        .diskCache { DiskCache.Builder().directory(File(cacheDir, "images")).maxSizeBytes(128L * 1024 * 1024).build() }
        .build()
}
