package cc.novelia.app

import cc.novelia.app.data.model.LanguageFonts
import android.net.Uri
import cc.novelia.app.data.community.ForumLinks

import cc.novelia.app.ui.community.ForumStrikesScreen
import cc.novelia.app.ui.community.ForumBlacklistScreen
import cc.novelia.app.ui.community.ForumHistoryScreen
import cc.novelia.app.ui.community.ForumRulesScreen
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.ReportDrawnWhen
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.*
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.LibraryState
import cc.novelia.app.data.model.SquareCornerTarget
import cc.novelia.app.data.model.ThemePreset
import cc.novelia.app.files.importing.sharedDocumentUris
import cc.novelia.app.data.catalog.BookLinks
import cc.novelia.app.sharing.readCardLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import cc.novelia.app.launcher.observeLauncherSplashScreen
import cc.novelia.app.launcher.DESKTOP_BOOK_KEY
import cc.novelia.app.launcher.DESKTOP_CONTINUE
import cc.novelia.app.launcher.DESKTOP_SEARCH
import cc.novelia.app.launcher.DESKTOP_SHELF
import cc.novelia.app.launcher.DesktopRequest
import cc.novelia.app.launcher.FOCUS_DISCOVER_SEARCH
import cc.novelia.app.launcher.openDesktopRequest
import cc.novelia.app.ui.about.AboutScreen
import cc.novelia.app.ui.about.OpenSourceLicensesScreen
import cc.novelia.app.ui.account.LoginScreen
import cc.novelia.app.ui.account.ProfileScreen
import cc.novelia.app.ui.book.BookScreen
import cc.novelia.app.ui.book.localSeriesEditorDestination
import cc.novelia.app.ui.book.EditBookScreen
import cc.novelia.app.ui.book.GlossaryScreen
import cc.novelia.app.ui.book.LocalGlossaryDirectory
import cc.novelia.app.ui.book.WenkuEditorScreen
import cc.novelia.app.ui.community.ArticleScreen
import cc.novelia.app.ui.community.CommunityScreen
import cc.novelia.app.ui.community.ComposeArticleScreen
import cc.novelia.app.ui.components.book.LocalBookSyncPresentation
import cc.novelia.app.ui.components.book.rememberBookSyncPresentation
import cc.novelia.app.ui.components.book.LocalBookListPresentation
import cc.novelia.app.ui.components.book.rememberBookListPresentation
import cc.novelia.app.ui.discover.DiscoverScreen
import cc.novelia.app.ui.discover.RankScreen
import cc.novelia.app.ui.downloads.DownloadsScreen
import cc.novelia.app.ui.feedback.ObserveDownloadCelebrations
import cc.novelia.app.ui.feedback.NoticeHost
import cc.novelia.app.ui.feedback.NoticeStack
import cc.novelia.app.ui.feedback.ObserveImportCelebrations
import cc.novelia.app.ui.feedback.LocalStickerPack
import cc.novelia.app.ui.feedback.StickerPacks
import cc.novelia.app.ui.feedback.asStickerPack
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.navigation.DISCOVER_ROUTE
import cc.novelia.app.ui.navigation.COMMUNITY_ROUTE
import cc.novelia.app.ui.navigation.LocalRootSelectionMode
import cc.novelia.app.ui.navigation.RootDestinationLayout
import cc.novelia.app.ui.navigation.RootNavigationLayout
import cc.novelia.app.ui.navigation.switchRootTab
import cc.novelia.app.ui.navigation.ObserveClipboardLinks
import cc.novelia.app.ui.notes.NotesScreen
import cc.novelia.app.ui.reader.ReaderScreen
import cc.novelia.app.ui.reader.cachedChapterDestinations
import cc.novelia.app.ui.settings.BlockedScreen
import cc.novelia.app.ui.settings.NetworkSyncScreen
import cc.novelia.app.ui.settings.WebDavSyncScreen
import cc.novelia.app.ui.settings.WebDavServerScreen
import cc.novelia.app.ui.settings.LibraryBackupScreen
import cc.novelia.app.ui.settings.SettingsScreen
import cc.novelia.app.ui.settings.CustomThemesScreen
import cc.novelia.app.ui.settings.SystemTtsSettingsScreen
import cc.novelia.app.ui.settings.ChapterCacheScreen
import cc.novelia.app.ui.discover.KeywordLibraryScreen
import cc.novelia.app.ui.shelf.AdaptiveLibraryScreen
import cc.novelia.app.ui.components.book.BookTransitionLayout
import cc.novelia.app.ui.components.book.BookDetailPane
import cc.novelia.app.ui.components.book.BookListPane
import cc.novelia.app.ui.shelf.BookUpdatesScreen
import cc.novelia.app.ui.shelf.FavoriteSheet
import cc.novelia.app.ui.shelf.HistoryScreen
import cc.novelia.app.ui.shelf.ReadingStatisticsScreen
import cc.novelia.app.ui.theme.AppInteractionMode
import cc.novelia.app.ui.theme.ReaderWindowHost
import cc.novelia.app.ui.theme.appPageEnterTransition
import cc.novelia.app.ui.theme.appPageExitTransition
import cc.novelia.app.ui.theme.NoveliaTheme
import cc.novelia.app.ui.theme.LocalThemeWallpaper
import cc.novelia.app.ui.theme.LocalAmoledBlack
import cc.novelia.app.ui.theme.LocalThemePreset
import cc.novelia.app.ui.theme.themePaper
import cc.novelia.app.ui.theme.ThemeBar
import cc.novelia.app.ui.theme.themeBarBackground
import cc.novelia.app.ui.theme.appReducedMotion
import cc.novelia.app.ui.tools.ToolsScreen
import cc.novelia.app.ui.toolbar.*
import cc.novelia.app.ui.components.base.AppOverlayRegistry
import cc.novelia.app.ui.components.base.LocalAppOverlayRegistry
import cc.novelia.app.ui.web.SiteWebScreen
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import cc.novelia.app.data.model.BookMedium
import cc.novelia.app.data.model.shelfMedium
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.delay
import cc.novelia.app.startup.StartupScreen

private data class AppAppearance(val theme: String, val amoledBlack: Boolean, val squareCorners: Boolean, val squareCornerTargets: Set<SquareCornerTarget>,
    val reducedMotion: Boolean, val eInk: Boolean, val eInkBooks: Set<String>,
    val screenButtons: Boolean, val hideStatusBar: Boolean, val bookStatusBars: Map<String, Boolean>,
    val readerOrientation: String, val bookOrientations: Map<String, String>, val stickerPackId: String, val preset: ThemePreset?, val interfaceFonts: LanguageFonts)

/** 冷启动或切回前台时，返回栈可能已存在而首屏尚未恢复；此时应保留待处理的分享。 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
private suspend fun NavHostController.awaitResumedPage() {
    currentBackStackEntryFlow.flatMapLatest { it.lifecycle.currentStateFlow }.first { it == Lifecycle.State.RESUMED }
}
private fun LibraryState.appearance() = AppAppearance(theme, amoledBlack, squareCorners, squareCornerTargets, reducedMotion || reader.eInkMode, reader.eInkMode,
    bookSettings.filterValues { it.eInkMode }.keys, reader.showEInkScreenButtons, reader.hideStatusBar, bookSettings.mapValues { it.value.hideStatusBar },
    reader.resolvedOrientation, bookSettings.mapValues { it.value.resolvedOrientation }, stickerPackId, themePresets.active, interfaceFonts)

/**
 * Android 生命周期与 Compose 界面的连接点：等待应用初始化，装配主题、控制器和导航图。
 * 只保存尚未消费的外部链接和文件；已完成的导航和导入交给页面恢复，避免旋转后重放。
 * 根标签切换保存各自返回栈，详情页面则保留带不同参数的独立历史记录。
 */
class MainActivity : ComponentActivity() {
    private data class SharedImages(val uris: List<Uri>, val caption: String?)
    private val incomingImages = MutableStateFlow<SharedImages?>(null)
    private val incoming = MutableStateFlow<String?>(null)
    private val incomingDocuments = MutableStateFlow<List<Uri>>(emptyList())
    private val incomingDesktop = MutableStateFlow<DesktopRequest?>(null)
    override fun onCreate(savedInstanceState: Bundle?) {
        val app = application as NoveliaApplication
        setTheme(app.startupAppearance.state.value.windowTheme)
        super.onCreate(savedInstanceState)
        observeLauncherSplashScreen(app.launcherIcons, app.startupAppearance.state)
        enableEdgeToEdge()
        // 导航栈自行恢复，只重放尚未消费的外部意图。
        if (savedInstanceState == null) receive(intent)
        else {
            incoming.value = savedInstanceState.getString("novelia.pendingLink")
            savedInstanceState.getString("novelia.desktopAction")?.let {
                incomingDesktop.value = DesktopRequest(it, savedInstanceState.getString(DESKTOP_BOOK_KEY))
            }
            savedInstanceState.getStringArrayList("novelia.pendingImages")?.let { images ->
                incomingImages.value = SharedImages(images.map(Uri::parse), savedInstanceState.getString("novelia.imageCaption"))
            }
            incomingDocuments.value = savedInstanceState.getStringArrayList("novelia.pendingDocuments").orEmpty().map(Uri::parse)
        }
        setContent {
            val startup by app.startup.progress.collectAsStateWithLifecycle()
            val initialized = startup.ready
            ReportDrawnWhen { initialized }
            if (!initialized) {
                val appearance by app.startupAppearance.state.collectAsStateWithLifecycle()
                StartupScreen(appearance, startup, app.startup::retry)
                return@setContent
            }
            LaunchedEffect(app) {
                withFrameNanos { }
                app.onFirstContentFrame()
            }
            // 将完整书库投影成外观状态，阅读进度等频繁更新不会使整个导航容器随之刷新。
            val appearance by remember(app) { app.store.state.map { it.appearance() }.distinctUntilChanged() }
                .collectAsStateWithLifecycle(initialValue = remember(app) { app.store.state.value.appearance() })
            val link by incoming.collectAsStateWithLifecycle()
            val desktop by incomingDesktop.collectAsStateWithLifecycle()
            val sharedImages by incomingImages.collectAsStateWithLifecycle()
            val sharedDocuments by incomingDocuments.collectAsStateWithLifecycle()
            val localStickers by remember(app) { app.stickerPacks.state.map { it.packs }.distinctUntilChanged() }
                .collectAsStateWithLifecycle(initialValue = remember(app) { app.stickerPacks.state.value.packs })
            val stickerPacks = remember(localStickers) { StickerPacks.all + localStickers.map { it.asStickerPack() } }
            NoveliaTheme(appearance.theme, squareCorners = appearance.squareCorners, squareCornerTargets = appearance.squareCornerTargets,
                amoledBlack = appearance.amoledBlack, eInk = appearance.eInk, reducedMotion = appearance.reducedMotion,
                interfaceFonts = appearance.interfaceFonts, preset = appearance.preset, imageFile = appearance.preset?.image?.let(app.store.customThemes::imageFile)) {
                val nav = rememberNavController(); val scope = rememberCoroutineScope(); val notices = remember { NoticeStack() }
                val source by app.bookSources.state.collectAsStateWithLifecycle()
                val controller = remember(source.revision) { AppController(app, nav, scope, notices) }
                key(source.revision) {
                val bookSync = rememberBookSyncPresentation(controller)
                val bookList = rememberBookListPresentation(controller)
                val overlays = remember { AppOverlayRegistry() }
                val edgeReader = remember { EdgeToolbarReaderState() }
                CompositionLocalProvider(LocalBookSyncPresentation provides bookSync, LocalBookListPresentation provides bookList,
                    LocalAppOverlayRegistry provides overlays, LocalEdgeToolbarReaderState provides edgeReader,
                    LocalStickerPack provides StickerPacks.resolve(appearance.stickerPackId, stickerPacks),
                    cc.novelia.app.ui.theme.LocalScreenPageButtons provides appearance.screenButtons) {
                controller.pendingFavorite?.let { book ->
                    FavoriteSheet(controller, book, initialCloud = controller.pendingFavoriteCloud) { controller.pendingFavorite = null }
                }
                val recoveryIssue by app.store.recoveryIssue.collectAsStateWithLifecycle()
                LaunchedEffect(app) { app.store.persistenceError.filterNotNull().collect { notices.showSnackbar(it) } }
                // 恢复保护优先于普通导航，避免损坏状态下继续执行会修改书库的页面操作。
                if(recoveryIssue != null) {
                    Box(Modifier.fillMaxSize()) {
                        Scaffold { padding -> Box(Modifier.fillMaxSize().padding(padding)) { LibraryBackupScreen(controller) } }
                        NoticeHost(notices)
                    }
                    return@CompositionLocalProvider
                }
                LaunchedEffect(desktop, sharedDocuments.isEmpty()) {
                    val request = desktop ?: return@LaunchedEffect
                    if (sharedDocuments.isNotEmpty()) return@LaunchedEffect
                    nav.awaitResumedPage()
                    if (incomingDesktop.compareAndSet(request, null)) controller.openDesktopRequest(request)
                }
                LaunchedEffect(link) { link?.let { nav.awaitResumedPage(); controller.openLink(it); incoming.value = null } }
                LaunchedEffect(sharedImages) {
                    val images = sharedImages ?: return@LaunchedEffect
                    val target = withContext(Dispatchers.IO) {
                        images.uris.firstNotNullOfOrNull { readCardLink(contentResolver, it) }
                            ?: images.caption?.takeIf { BookLinks.parse(it) != null }
                    }
                    nav.awaitResumedPage()
                    if (incomingImages.compareAndSet(images, null)) {
                        if (target != null) controller.openLink(target)
                        else controller.message("未找到作品链接，请分享带二维码的卡片或原链接")
                    }
                }
                LaunchedEffect(sharedDocuments) {
                    if(sharedDocuments.isNotEmpty()) {
                        // 冷启动时 LaunchedEffect 可能先于 NavHost 安装返回栈，等待首个页面就绪。
                        nav.currentBackStackEntryFlow.first()
                        nav.switchRootTab("shelf")
                    }
                }
                LaunchedEffect(app) {
                    val binding = app.session.capture()
                    val token = app.session.tokenFor(binding)
                    // 游客启动不初始化 WebView Cookie；已有账号的续期让首屏先完成绘制。
                    if(token != null) {
                        delay(2_000)
                        runCatching { app.session.refreshIfCurrent(binding, token) }
                    }
                }
                val entry by nav.currentBackStackEntryAsState(); val route = entry?.destination?.route
                val reading = route?.startsWith("reader/") == true
                val readingKey = if (reading) "${entry?.arguments?.getString("provider")}/${entry?.arguments?.getString("id")}" else null
                val comic = if (readingKey?.startsWith("local/") == true) {
                    val comicFlow = remember(app, readingKey) { app.store.state.map { state ->
                        state.books.firstOrNull { it.book.ref.key == readingKey }?.book?.shelfMedium == BookMedium.Comic
                    }.distinctUntilChanged() }
                    comicFlow.collectAsStateWithLifecycle(initialValue = false).value
                } else false
                cc.novelia.app.ui.reader.ReadingSystemBars(reading = reading,
                    hideStatusBar = comic || (appearance.bookStatusBars[readingKey] ?: appearance.hideStatusBar))
                cc.novelia.app.ui.reader.ReaderOrientation(reading,
                    appearance.bookOrientations[readingKey] ?: appearance.readerOrientation)
                ObserveDownloadCelebrations(controller, route)
                cc.novelia.app.ui.feedback.ObserveAppUpdates(controller, show = route?.startsWith("reader/") != true)
                ObserveClipboardLinks(controller, externalLinkPending = desktop != null || link != null || sharedImages != null || sharedDocuments.isNotEmpty())
                val roots = listOf("shelf", DISCOVER_ROUTE, COMMUNITY_ROUTE, "profile")
                fun switchTab(target: String) { nav.switchRootTab(target) }
                var navigationBarHeight by remember { mutableStateOf(0.dp) }
                var navigationRailWidth by remember { mutableStateOf(0.dp) }
                var edgeToolbarExpanded by remember { mutableStateOf(false) }
                var compactShelfDetail by rememberSaveable { mutableStateOf(false) }
                var shelfSelectionMode by remember { mutableStateOf(false) }
                val updateShelfSelection: (Boolean) -> Unit = remember { { shelfSelectionMode = it } }
                val hideShelfNavigation = compactShelfDetail || shelfSelectionMode
                ReaderWindowHost(app.store, readingKey) { backdrop, readerSettings ->
                Box(Modifier.fillMaxSize()) {
                Scaffold(modifier = Modifier.fillMaxSize().themePaper(MaterialTheme.colorScheme.background, LocalThemeWallpaper.current, anchorBars = true),
                    containerColor = androidx.compose.ui.graphics.Color.Transparent, contentColor = MaterialTheme.colorScheme.onBackground) { padding ->
                    val bottomPadding = PaddingValues(bottom = padding.calculateBottomPadding())
                    // 编辑页等二级页面也有系统导航区，延续底栏材质直到手势条。
                    if (route?.startsWith("reader/") != true && LocalThemePreset.current?.bottomBar?.enabled == true &&
                        !LocalAmoledBlack.current && bottomPadding.calculateBottomPadding() > 0.dp) {
                        val edge = themeBarBackground(ThemeBar.Bottom, NavigationBarDefaults.containerColor)
                        Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.BottomCenter) {
                            Spacer(Modifier.fillMaxWidth().height(bottomPadding.calculateBottomPadding()).then(edge.modifier).background(edge.color))
                        }
                    }
                    Box(Modifier.fillMaxSize().padding(bottomPadding).consumeWindowInsets(bottomPadding)) {
                        val reducedMotion = appReducedMotion()
                        val travel = with(LocalDensity.current) { 24.dp.roundToPx() }
                        fun staticReader(entry: androidx.navigation.NavBackStackEntry): Boolean = entry.destination.route?.startsWith("reader/") == true &&
                            "${entry.arguments?.getString("provider")}/${entry.arguments?.getString("id")}" in appearance.eInkBooks
                        RootNavigationLayout(route, ::switchTab, hideBottomNavigation = route == "shelf" && hideShelfNavigation,
                            modifier = if(edgeToolbarExpanded) Modifier.clearAndSetSemantics { } else Modifier) { barHeight, railWidth ->
                        SideEffect {
                            navigationBarHeight = barHeight
                            navigationRailWidth = railWidth
                        }
                        BookTransitionLayout {
                        NavHost(nav, startDestination = "shelf", modifier = backdrop.fillMaxSize(), enterTransition = {
                            if(reducedMotion || staticReader(initialState) || staticReader(targetState)) return@NavHost EnterTransition.None
                            val from = roots.indexOf(initialState.destination.route)
                            val to = roots.indexOf(targetState.destination.route)
                            val direction = if(from >= 0 && to >= 0 && to < from) -1 else 1
                            appPageEnterTransition(travel, direction = direction)
                        }, exitTransition = {
                            if(reducedMotion || staticReader(initialState) || staticReader(targetState)) return@NavHost ExitTransition.None
                            val from = roots.indexOf(initialState.destination.route)
                            val to = roots.indexOf(targetState.destination.route)
                            val direction = if(from >= 0 && to >= 0 && to < from) -1 else 1
                            appPageExitTransition(travel, direction = direction)
                        }, popEnterTransition = {
                            if(reducedMotion || staticReader(initialState) || staticReader(targetState)) return@NavHost EnterTransition.None
                            appPageEnterTransition(travel, back = true)
                        }, popExitTransition = {
                            if(reducedMotion || staticReader(initialState) || staticReader(targetState)) return@NavHost ExitTransition.None
                            appPageExitTransition(travel, back = true)
                        }) {
                            composable("shelf") { entry ->
                                ObserveImportCelebrations(controller, entry.destination.route)
                                RootDestinationLayout(hideBottomNavigation = compactShelfDetail || shelfSelectionMode) {
                                    CompositionLocalProvider(LocalRootSelectionMode provides updateShelfSelection) {
                                        AdaptiveLibraryScreen(controller, entry.savedStateHandle,
                                            sharedDocuments = sharedDocuments,
                                            onSharedDocumentsConsumed = { consumed -> incomingDocuments.value = incomingDocuments.value - consumed.toSet() },
                                            onCompactDetailChanged = { compactShelfDetail = it })
                                    }
                                }
                            }
                            composable(DISCOVER_ROUTE) { entry ->
                                RootDestinationLayout {
                                    val focusSearch by remember(entry) { entry.savedStateHandle.getStateFlow(FOCUS_DISCOVER_SEARCH, false) }
                                        .collectAsStateWithLifecycle()
                                    BookListPane(entry.id) {
                                        DiscoverScreen(controller, entry.arguments?.getString("query").orEmpty(),
                                            initialCategory = entry.arguments?.getString("category")?.toIntOrNull(),
                                            focusSearch = focusSearch, onSearchFocused = { entry.savedStateHandle[FOCUS_DISCOVER_SEARCH] = false })
                                    }
                                }
                            }
                            composable("rank") { entry -> BookListPane(entry.id) { RankScreen(controller) } }
                            composable("wenku-new") { WenkuEditorScreen(controller) }
                            composable(COMMUNITY_ROUTE) { entry ->
                                RootDestinationLayout {
                                    CommunityScreen(controller, entry.arguments?.getString("category"), entry.arguments?.getString("query").orEmpty())
                                }
                            }
                            composable("profile") {
                                RootDestinationLayout { ProfileScreen(controller) }
                            }
                            composable("book/{provider}/{id}") { entry ->
                                val ref = BookRef(entry.arguments!!.getString("provider")!!, entry.arguments!!.getString("id")!!)
                                BookDetailPane(ref.key) { BookScreen(controller, ref, navigationState = entry.savedStateHandle) }
                            }
                            localSeriesEditorDestination(controller)
                            composable("reader/{provider}/{id}/{chapter}") { ReaderScreen(controller, BookRef(it.arguments!!.getString("provider")!!, it.arguments!!.getString("id")!!), it.arguments!!.getString("chapter")!!) }
                            composable("article/{id}") {
                                val id = it.arguments!!.getString("id")!!
                                if(ForumLinks.postId(id) != null) ArticleScreen(controller, id, it.savedStateHandle)
                                else SiteWebScreen(controller, "https://n.novelia.cc/forum/${Uri.encode(id)}")
                            }
                            composable("compose?article={article}&draft={draft}") { ComposeArticleScreen(controller, it.arguments?.getString("article"), it.arguments?.getString("draft")) }
                            composable("login") { LoginScreen(controller) }
                            composable("forum-login") { LoginScreen(controller, forum = true) }
                            composable("forum-strikes") { ForumStrikesScreen(controller) }
                            composable("forum-blacklist") { ForumBlacklistScreen(controller) }
                            composable("forum-history") { ForumHistoryScreen(controller) }
                            composable("forum-rules") { ForumRulesScreen(controller) }
                            composable("settings?section={section}") { entry -> SettingsScreen(controller, entry.arguments?.getString("section")) }
                            composable("sticker-packs") { cc.novelia.app.ui.settings.StickerPackScreen(controller) }
                            composable("custom-themes") { CustomThemesScreen(controller) }
                            composable("edge-toolbar") { EdgeToolbarSettingsScreen(controller) }
                            composable("edge-toolbar-edit") { EdgeToolbarEditorScreen(controller) }
                            composable("backup") { LibraryBackupScreen(controller) }
                            composable("chapter-cache") { ChapterCacheScreen(controller) }
                            cachedChapterDestinations(controller)
                            composable("keywords") { KeywordLibraryScreen(controller) }
                            composable("sync") { NetworkSyncScreen(controller) }
                            // 外层已留出导航栏空间；同步页面本身也可独立处理系统边距。
                            composable("webdav") { Box(Modifier.consumeWindowInsets(WindowInsets.navigationBars)) { WebDavSyncScreen(controller) } }
                            composable("webdav-server") { Box(Modifier.consumeWindowInsets(WindowInsets.navigationBars)) { WebDavServerScreen(controller) } }
                            composable("tts-settings") { SystemTtsSettingsScreen(controller) }
                            composable("updates") { BookUpdatesScreen(controller) }
                            composable("downloads") { entry ->
                                ObserveImportCelebrations(controller, entry.destination.route)
                                DownloadsScreen(controller)
                            }
                            composable("tools") { ToolsScreen(controller) }
                            // 保留已移除功能的路由，使升级前保存的返回栈仍能恢复。
                            composable("ocr") {
                                LaunchedEffect(Unit) {
                                    nav.navigate("tools") { popUpTo("ocr") { inclusive = true }; launchSingleTop = true }
                                }
                            }
                            composable("notes") { NotesScreen(controller) }
                            composable("blocked") { BlockedScreen(controller) }
                            composable("history") { HistoryScreen(controller) }
                            composable("reading-stats?book={book}") { ReadingStatisticsScreen(controller, it.arguments?.getString("book")) }
                            composable("glossary/{provider}/{id}") { GlossaryScreen(controller, BookRef(it.arguments!!.getString("provider")!!, it.arguments!!.getString("id")!!)) }
                            composable("local-glossaries") { LocalGlossaryDirectory(controller) }
                            composable("local-glossary/{provider}/{id}") { GlossaryScreen(controller, BookRef(it.arguments!!.getString("provider")!!, it.arguments!!.getString("id")!!),
                                local = true, bookTitle = it.savedStateHandle["localGlossaryTitle"]) }
                            composable("edit/{provider}/{id}") { EditBookScreen(controller, BookRef(it.arguments!!.getString("provider")!!, it.arguments!!.getString("id")!!)) }
                            composable("about") { AboutScreen(controller) }
                            composable("licenses") { OpenSourceLicensesScreen(controller::back) }
                            composable("web?url={url}") { SiteWebScreen(controller, it.arguments?.getString("url").orEmpty()) }
                        }
                        }
                        }
                        val readerEInk = route?.startsWith("reader/") == true && readingKey in appearance.eInkBooks
                        AppInteractionMode(appearance.eInk || readerEInk, appearance.reducedMotion || readerEInk) {
                            EdgeToolbarHost(controller, route, entry?.id,
                                if(route in roots) navigationBarHeight else 0.dp,
                                if(route in roots) navigationRailWidth else 0.dp,
                                onExpandedChanged = { edgeToolbarExpanded = it })
                        }
                    }
                }
                NoticeHost(notices, readerSettings, bottomBarHeight = if (route in roots) navigationBarHeight else 0.dp)
                }
                }
                }
                }
            }
        }
    }
    override fun onStop() { super.onStop(); (application as NoveliaApplication).persistState() }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("novelia.pendingLink", incoming.value)
        incomingDesktop.value?.let {
            outState.putString("novelia.desktopAction", it.action)
            outState.putString(DESKTOP_BOOK_KEY, it.bookKey)
        }
        incomingImages.value?.let {
            outState.putStringArrayList("novelia.pendingImages", ArrayList(it.uris.map(Uri::toString)))
            outState.putString("novelia.imageCaption", it.caption)
        }
        outState.putStringArrayList("novelia.pendingDocuments", ArrayList(incomingDocuments.value.map(Uri::toString)))
        super.onSaveInstanceState(outState)
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); receive(intent) }
    private fun receive(intent: Intent) {
        when (val action = intent.action) {
            DESKTOP_CONTINUE, DESKTOP_SEARCH, DESKTOP_SHELF -> {
                incoming.value = null
                incomingImages.value = null
                incomingDesktop.value = DesktopRequest(action, intent.getStringExtra(DESKTOP_BOOK_KEY))
                return
            }
            Intent.ACTION_VIEW, Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE -> incomingDesktop.value = null
        }
        val documents = intent.sharedDocumentUris()
        if (intent.type?.startsWith("image/", ignoreCase = true) == true &&
            (intent.action == Intent.ACTION_SEND || intent.action == Intent.ACTION_SEND_MULTIPLE)) {
            incoming.value = null
            incomingImages.value = SharedImages(documents.filter { it.scheme == "content" },
                intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.take(8192)?.toString())
            return
        }
        incomingImages.value = null
        if(documents.isNotEmpty()) {
            incoming.value = null
            incomingDocuments.value = (incomingDocuments.value + documents).distinct()
        } else {
            incoming.value = intent.dataString ?: intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
        }
    }
}
