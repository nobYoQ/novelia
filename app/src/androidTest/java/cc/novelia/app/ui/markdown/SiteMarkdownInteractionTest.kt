package cc.novelia.app.ui.markdown

import cc.novelia.app.NoveliaApplication
import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Typeface
import android.text.Spanned
import android.text.TextPaint
import android.text.style.CharacterStyle
import android.text.style.ClickableSpan
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.compose.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cc.novelia.app.data.model.FontChoice
import cc.novelia.app.data.model.LanguageFonts
import cc.novelia.app.reader.RecommendedFonts
import cc.novelia.app.ui.markdown.HeadingAnchorSpan
import cc.novelia.app.ui.markdown.MarkdownAnchors
import cc.novelia.app.ui.markdown.MarkdownText
import cc.novelia.app.ui.markdown.RatingSpan
import cc.novelia.app.ui.markdown.SpoilerSpan
import cc.novelia.app.ui.markdown.SpoilerTextView
import cc.novelia.app.ui.markdown.rememberMarkdownRenderer
import cc.novelia.app.ui.markdown.textOffsetAt
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.theme.NoveliaTheme
import io.noties.markwon.Markwon
import io.noties.markwon.image.AsyncDrawableSpan
import io.noties.markwon.image.ImagesPlugin
import io.noties.markwon.image.SchemeHandler
import io.noties.markwon.image.file.FileSchemeHandler
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SiteMarkdownInteractionTest {
    @Test fun detailsRefreshIsDeferredCoalescedAndSurvivesRepeatedTouches() {
        show("前文\n\n::: details 折叠测试\n内部正文\n:::\n\n后文")
        var refreshes = 0
        compose.runOnIdle {
            val view = textView()
            val original = view.refreshMarkdown!!
            view.refreshMarkdown = { refreshes++; original() }
            val layout = view.layout
            val text = view.text as Spanned
            val toggle = text.getSpans(0, text.length, DetailsToggleSpan::class.java).single()
            repeat(3) { toggle.onClick(view) }
            // OEM Editor 在 onTouchEvent 返回前继续读 Layout，此时仍必须保留旧布局。
            assertEquals(0, refreshes)
            assertSame(layout, view.layout)
        }
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(1, refreshes); assertNotNull(textView().layout); assertTrue(textView().text.contains("内部正文")) }
        repeat(20) {
            tap("折叠测试")
            compose.runOnIdle { assertNotNull(textView().layout) }
        }
        compose.runOnIdle { assertTrue(textView().text.contains("内部正文")) }
    }
    @get:Rule val compose = createComposeRule()
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private lateinit var root: View
    private lateinit var nav: NavHostController

    private fun show(source: String, theme: String = "light", localImageFixture: Boolean = false, imageHandler: SchemeHandler? = null, documentUrl: String? = null,
        articleList: Boolean = false, fonts: LanguageFonts = LanguageFonts()) {
        val app = instrumentation.targetContext.applicationContext as NoveliaApplication
        compose.setContent {
            NoveliaTheme(theme, interfaceFonts = fonts) {
                root = LocalView.current
                nav = rememberNavController()
                val scope = rememberCoroutineScope()
                val c = remember { AppController(app, nav, scope, SnackbarHostState()) }
                val standard = rememberMarkdownRenderer(c, documentUrl)
                val renderer = remember(standard, localImageFixture) {
                    if (!localImageFixture && imageHandler == null) standard else Markwon.builderNoCore(app).usePlugins(standard.plugins.map {
                        // 使用生产渲染器，并通过文件加载器提供离线测试资源。
                        if (it is ImagesPlugin) ImagesPlugin.create { plugin -> plugin.addSchemeHandler(imageHandler ?: FileSchemeHandler.create()) } else it
                    }).build()
                }
                NavHost(nav, startDestination = "sample") {
                    composable("sample") {
                        Surface(Modifier.fillMaxSize()) {
                            if (articleList) {
                                val scroll = rememberLazyListState()
                                LazyColumn(state = scroll, contentPadding = PaddingValues(24.dp), modifier = Modifier.fillMaxSize().testTag("anchor-list")) {
                                    item { Text("帖子标题") }
                                    item { MarkdownText(c, source, Modifier.testTag("site-markdown"), renderer, documentUrl,
                                        onAnchorScroll = { scroll.scrollToItem(1, it) }) }
                                }
                            } else Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp)) {
                                MarkdownText(c, source, Modifier.testTag("site-markdown"), renderer, documentUrl)
                            }
                        }
                    }
                    composable("article/{id}") { Text("站内帖子：${it.arguments?.getString("id")}") }
                    composable("book/{provider}/{id}") { Text("站内书籍") }
                    composable("reader/{provider}/{id}/{chapter}") { Text("站内章节") }
                    composable("web?url={url}") { Text("站内网页：${it.arguments?.getString("url")}") }
                }
            }
        }
        compose.waitForIdle()
    }

    @Test fun recommendedFontsKeepChineseAndNumericCommentLinesOnTheSameBaselineGrid() {
        val lines = listOf("有洁癖的可以避雷本作", "这部的设定是青楼类型", "我推荐33话", "想要浅尝辄止的话",
            "思维和38话", "这个在r18里", "这类作品的心理分析", "还有架空组织")
        val comment = "这部作品的讨论提到了好几个章节，我推荐33话，其中的人物对话很自然。" +
            "接下来还有一段心理描写，结合38话里和其他角色的对话，可以看出这段经历对人物的影响。"
        show((lines + comment.repeat(4)).joinToString("\n"), fonts = RecommendedFonts.fonts)
        compose.waitUntil(10_000) { textView().renderedFonts?.loading == false }
        compose.runOnIdle {
            val layout = textView().layout
            assertTrue("长评论应在视口内自动换行", layout.lineCount > lines.size + 1)
            val steps = (1 until layout.lineCount).map { layout.getLineBaseline(it) - layout.getLineBaseline(it - 1) }
            assertTrue("评论基线间距（px）$steps", steps.max() - steps.min() <= 1)
        }
    }

    @Test fun japaneseWordInChineseReviewUsesOnlyItsOwnFontAndPreservesTheLink() =
        checkMixedReview(LanguageFonts(chinese = FontChoice("sans-serif"), japanese = FontChoice("serif")))

    @Test fun japaneseWordInChineseReviewHasItsOwnLocaleWithSystemFonts() = checkMixedReview(LanguageFonts())

    private fun checkMixedReview(fonts: LanguageFonts) {
        val title = "死也永远是好朋友（物理）"
        val word = "曇らせ"
        show("- [我原本想欺负最讨厌的女同学而吻了她](https://n.novelia.cc/wenku/abc123)：最近一段时间没看过这么爽的作品了。\n" +
            "- [$title](https://n.novelia.cc/wenku/def456)：超时空辉夜姬同人，$word，最新章感觉总算要开始重力展开了（？）",
            theme = "dark", fonts = fonts)
        compose.runOnIdle {
            val view = textView()
            val text = view.text as Spanned
            val wordStart = text.indexOf(word)
            val titleStart = text.indexOf(title)
            assertTrue(wordStart > titleStart && titleStart >= 0)
            val link = text.getSpans(titleStart, titleStart + 1, ClickableSpan::class.java).single()
            assertEquals(titleStart, text.getSpanStart(link))
            assertEquals(titleStart + title.length, text.getSpanEnd(link))
            for (i in titleStart until text.length) {
                val japanese = i in wordStart until wordStart + word.length
                val paint = TextPaint(view.paint).apply { linkColor = view.linkTextColors.defaultColor }
                text.getSpans(i, i + 1, CharacterStyle::class.java).forEach { it.updateDrawState(paint) }
                assertEquals("字形位置 $i", if (japanese) "ja" else "zh", paint.textLocale.language)
                if (fonts.chinese != null) assertEquals(if (japanese) Typeface.SERIF else Typeface.SANS_SERIF, paint.typeface)
                if (i == titleStart) {
                    assertTrue(paint.isUnderlineText)
                    assertEquals(view.linkTextColors.defaultColor, paint.color)
                }
            }
        }
        tap(title)
        compose.onNodeWithText("站内书籍").assertIsDisplayed()
    }

    @Test fun localDirectoryLinksScrollWithinTheSameArticleIncludingClosedSections() {
        val page = "https://n.novelia.cc/forum/64f3d63f794cbb1321145c07"
        val filler = "普通正文\n\n".repeat(30)
        show("# 目录\n\n[去生成](#%E5%A6%82%E4%BD%95%E7%94%9F%E6%88%90%E6%9C%BA%E7%BF%BB)\n\n[去安装]($page#如何安装扩展)\n\n[去重复标题](#说明-1)\n\n[去折叠](#隐藏标题)\n\n" +
            filler + "## 如何生成机翻\n\n[返回目录](#目录)\n\n" + filler + "## 如何安装扩展\n\n[返回目录](#目录)\n\n" +
            filler + "## 说明\n\n" + filler + "## 说明\n\n[返回目录](#目录)\n\n" +
            "::: details 折叠节\n## 隐藏标题\n\n[返回目录](#目录)\n\n" + filler + ":::\n\n" + filler,
            documentUrl = page, articleList = true)
        val initialEntry = nav.currentBackStackEntry!!.id
        fun assertAtHeading(slug: String) {
            val bounds = compose.onNodeWithTag("anchor-list").fetchSemanticsNode().boundsInWindow
            compose.runOnIdle {
                assertEquals(initialEntry, nav.currentBackStackEntry!!.id)
                val view = textView()
                val heading = MarkdownAnchors(view.tag as org.commonmark.node.Node).find(slug)!!
                val text = view.text as Spanned
                val marker = text.getSpans(0, text.length, HeadingAnchorSpan::class.java).single { it.heading === heading }
                val position = IntArray(2).also(view::getLocationOnScreen)
                val top = position[1] + view.totalPaddingTop + view.layout.getLineTop(view.layout.getLineForOffset(text.getSpanStart(marker)))
                assertTrue("标题应在列表顶部：$slug top=$top, viewport=$bounds", top >= bounds.top && top < bounds.top + 120)
                assertEquals(0, view.scrollY)
            }
        }
        listOf("去生成" to "如何生成机翻", "去安装" to "如何安装扩展", "去重复标题" to "说明-1", "去折叠" to "隐藏标题").forEach { (label, slug) ->
            tapVisible(label)
            assertAtHeading(slug)
            tapVisible("返回目录")
            assertAtHeading("目录")
        }
    }

    @Test fun returningFromANovelKeepsNestedBookListsOpenAtTheLinkWithoutOpeningTheirNamesakes() {
        val filler = "书单条目\n\n".repeat(45)
        show(":::: details 外层书单\n\n::: details 分组\n\n[定位小说](#阅读位置)\n\n" + filler +
            "## 阅读位置\n\n[前往小说](https://n.novelia.cc/wenku/abc123)\n\n" + filler +
            ":::\n::::\n\n::: details 分组\n未打开的书单\n:::", documentUrl = "https://forum.novelia.cc/p/42", articleList = true)
        tapVisible("外层书单")
        tapVisible("分组")
        tapVisible("定位小说")
        val linkPosition = visiblePoint("前往小说")
        tapVisible("前往小说")
        compose.onNodeWithText("站内书籍").assertIsDisplayed()
        compose.runOnIdle { nav.popBackStack() }
        compose.waitForIdle()
        assertEquals(linkPosition.y, visiblePoint("前往小说").y, 2f)
        compose.runOnIdle {
            assertTrue(textView().text.contains("▼ 外层书单"))
            assertTrue(textView().text.contains("▼ 分组"))
            assertTrue(textView().text.contains("▶ 分组"))
            assertFalse(textView().text.contains("未打开的书单"))
        }
    }

    private fun visiblePoint(label: String): Offset {
        val bounds = compose.onNodeWithTag("anchor-list").fetchSemanticsNode().boundsInWindow
        return compose.runOnIdle {
            val view = textView()
            val position = IntArray(2).also(view::getLocationOnScreen)
            val index = Regex(Regex.escape(label)).findAll(view.text).map { it.range.first }.first { start ->
                val line = view.layout.getLineForOffset(start)
                val top = position[1] + view.totalPaddingTop + view.layout.getLineTop(line)
                top >= bounds.top && top < bounds.bottom
            }
            val line = view.layout.getLineForOffset(index)
            Offset(position[0] + view.totalPaddingLeft + view.layout.getPrimaryHorizontal(index) + 5 - bounds.left,
                position[1] + view.totalPaddingTop + (view.layout.getLineTop(line) + view.layout.getLineBottom(line)) / 2f - bounds.top)
        }
    }

    private fun tapVisible(label: String) {
        val target = visiblePoint(label)
        compose.onNodeWithTag("anchor-list").performTouchInput { click(target) }
        compose.waitForIdle()
    }

    @Test fun pageAnchorUsesTheCurrentArticleAddress() {
        val page = "https://n.novelia.cc/forum/64f3d63f794cbb1321145c07"
        show("[如何生成机翻](#%E5%A6%82%E4%BD%95%E7%94%9F%E6%88%90%E6%9C%BA%E7%BF%BB)", documentUrl = page)
        tap("如何生成机翻")
        compose.runOnIdle {
            assertEquals("$page#%E5%A6%82%E4%BD%95%E7%94%9F%E6%88%90%E6%9C%BA%E7%BF%BB", nav.currentBackStackEntry?.arguments?.getString("url"))
        }
    }

    @Test fun foldingImagesKeepsLoadedDrawablesAndTheTappedHeadingInPlace() {
        val context = instrumentation.targetContext
        val file = File.createTempFile("fold-image-", ".png", context.cacheDir)
        val release = java.util.concurrent.CountDownLatch(1)
        val loads = java.util.concurrent.atomic.AtomicInteger()
        try {
            val bitmap = Bitmap.createBitmap(360, 180, Bitmap.Config.ARGB_8888)
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
            val handler = object : SchemeHandler() {
                override fun supportedSchemes() = listOf("file")
                override fun handle(raw: String, uri: android.net.Uri): io.noties.markwon.image.ImageItem {
                    loads.incrementAndGet()
                    check(release.await(10, java.util.concurrent.TimeUnit.SECONDS))
                    return FileSchemeHandler.create().handle(raw, uri)
                }
            }
            show("前文\n\n::: details 第一组\n![测试图片](${file.toURI()})\n:::\n\n::: details 第二组\n第二组正文\n:::\n\n" + "后文\n\n".repeat(30), imageHandler = handler)
            tap("第一组")
            var headingBefore = 0
            compose.runOnIdle {
                val view = textView()
                val position = IntArray(2).also(view::getLocationOnScreen)
                headingBefore = position[1] + view.layout.getLineTop(view.layout.getLineForOffset(view.text.indexOf("第一组")))
            }
            release.countDown()
            compose.waitUntil(10_000) { (textView().text as Spanned).getSpans(0, textView().text.length, AsyncDrawableSpan::class.java).singleOrNull()?.drawable?.hasResult() == true }
            compose.waitForIdle()
            lateinit var loaded: AsyncDrawableSpan
            compose.runOnIdle {
                val view = textView()
                val position = IntArray(2).also(view::getLocationOnScreen)
                assertEquals(headingBefore, position[1] + view.layout.getLineTop(view.layout.getLineForOffset(view.text.indexOf("第一组"))))
                assertEquals(0, view.scrollY)
                loaded = (view.text as Spanned).getSpans(0, view.text.length, AsyncDrawableSpan::class.java).single()
            }
            // 切换其他折叠块时，不应重新加载该块上方的图片。
            tap("第二组")
            compose.runOnIdle { assertSame(loaded, (textView().text as Spanned).getSpans(0, textView().text.length, AsyncDrawableSpan::class.java).single()) }
            tap("第一组")
            compose.runOnIdle { assertFalse(textView().text.contains("测试图片")) }
            tap("第一组")
            compose.runOnIdle {
                val restored = (textView().text as Spanned).getSpans(0, textView().text.length, AsyncDrawableSpan::class.java).single()
                assertSame(loaded, restored)
                assertTrue(restored.drawable.hasResult())
                assertEquals(1, loads.get())
                assertEquals(0, textView().scrollY)
            }
        } finally { release.countDown(); file.delete() }
    }

    @Test fun foldingBelowAMeasuredTableKeepsTheHeadingInPlaceOnEveryFrame() {
        val label = "个人评分参考"
        show("""
            | 更新日期 | 一期一会 | 原创 | BA | G | ACN |
            | :-: | :-: | :-: | :-: | :-: | :-: |
            | 2026.11.27 | 1(0) | 0 | 0 | 0 | 0 |
            | 2026.11.20 | 2(0) | 1 | 0 | 1 | 0 |

            ::: details $label
            评分说明
            :::
        """.trimIndent(), articleList = true)

        val view = compose.runOnIdle { textView() }
        fun headingTop(): Int? {
            val layout = view.layout ?: return null
            val location = IntArray(2).also(view::getLocationOnScreen)
            val line = layout.getLineForOffset(view.text.indexOf(label))
            return location[1] + view.totalPaddingTop + layout.getLineTop(line) - view.scrollY
        }
        val expected = compose.runOnIdle { checkNotNull(headingTop()) }
        val frames = mutableListOf<Int>()
        val listener = ViewTreeObserver.OnPreDrawListener {
            headingTop()?.let(frames::add)
            true
        }
        compose.runOnIdle { view.viewTreeObserver.addOnPreDrawListener(listener) }
        try {
            for (expanded in listOf(true, false)) {
                compose.runOnIdle { frames.clear() }
                tapVisible(label)
                compose.runOnIdle {
                    assertEquals(expanded, view.text.contains("评分说明"))
                    assertTrue("折叠标题应始终停在 $expected，实际各帧为 $frames",
                        frames.isNotEmpty() && frames.all { it == expected })
                }
            }
        } finally {
            compose.runOnIdle { view.viewTreeObserver.removeOnPreDrawListener(listener) }
        }
    }

    private fun textView(): SpoilerTextView {
        fun find(view: View): SpoilerTextView? {
            if (view is SpoilerTextView) return view
            if (view is ViewGroup) for (i in 0 until view.childCount) find(view.getChildAt(i))?.let { return it }
            return null
        }
        return find(root.rootView)!!
    }

    private fun point(label: String): Offset {
        var point = Offset.Zero
        compose.runOnIdle {
            val view = textView()
            val start = view.text.indexOf(label)
            assertTrue("应找到 $label，实际为 ${view.text}", start >= 0)
            val line = view.layout.getLineForOffset(start)
            point = Offset(view.totalPaddingLeft + view.layout.getPrimaryHorizontal(start) + 5,
                view.totalPaddingTop + (view.layout.getLineTop(line) + view.layout.getLineBottom(line)) / 2f)
        }
        return point
    }

    private fun tap(label: String) {
        val offset = point(label)
        compose.onNodeWithTag("site-markdown").performTouchInput {
            advanceEventTime(android.view.ViewConfiguration.getDoubleTapTimeout().toLong() + 50)
            click(offset)
        }
    }

    @Test fun forumRatingsOccupyOneRowOfFiveStarsWithDefaultFonts() = checkRatingWidths(LanguageFonts())

    @Test fun forumRatingsOccupyOneRowOfFiveStarsWithSystemFonts() =
        checkRatingWidths(LanguageFonts(english = FontChoice("system")), body = "书评：かな")

    @Test fun forumRatingsOccupyOneRowOfFiveStarsWithCustomFonts() =
        checkRatingWidths(LanguageFonts(english = FontChoice("serif")))

    private fun checkRatingWidths(fonts: LanguageFonts, body: String = "书评") {
        show("::: star 5\n\n$body\n\n::: star 4.5",
            documentUrl = "https://forum.novelia.cc/p/123", fonts = fonts)
        compose.runOnIdle {
            val view = textView()
            val text = view.text as Spanned
            val ratings = text.getSpans(0, text.length, RatingSpan::class.java).sortedBy(text::getSpanStart)
            assertEquals(listOf(5.0, 4.5), ratings.map { it.value })
            for (rating in ratings) {
                val start = text.getSpanStart(rating)
                val end = text.getSpanEnd(rating)
                val line = view.layout.getLineForOffset(start)
                assertEquals(line, view.layout.getLineForOffset(end - 1))
                val fiveStarWidth = rating.getSize(view.paint, text, start, end, null).toFloat()
                assertEquals(fiveStarWidth, view.layout.getLineWidth(line), 1f)
            }
        }
    }

    @Test fun detailsAndHalfStarsRenderAndSpoilersSurviveToggling() {
        show("正文 !!外部剧透!!\n\n::: star 4.5\n\n!!\n::: details 点击展开\n折叠内容 **粗体**\n\n!!内部剧透!!\n\n::: details 内层\n深层内容\n:::\n:::\n!!", "dark")
        compose.runOnIdle {
            val text = textView().text as Spanned
            assertEquals(4.5, text.getSpans(0, text.length, RatingSpan::class.java).single().value, 0.0)
            assertFalse(text.contains("折叠内容"))
            assertFalse(text.contains("!!"))
        }
        tap("外部剧透")
        tap("点击展开")
        compose.runOnIdle {
            val text = textView().text as Spanned
            assertTrue(text.contains("折叠内容"))
            assertFalse(text.contains("深层内容"))
            val spoilers = text.getSpans(0, text.length, SpoilerSpan::class.java).sortedBy { text.getSpanStart(it) }
            assertTrue(spoilers[0].revealed)
            assertFalse(spoilers[1].revealed)
        }
        tap("内层")
        compose.runOnIdle { assertTrue(textView().text.contains("深层内容")) }
        screenshot("site-markdown-expanded")
        tap("点击展开")
        compose.runOnIdle { assertFalse(textView().text.contains("折叠内容")) }
        screenshot("site-markdown-collapsed")
        tap("点击展开")
        compose.runOnIdle { assertTrue(textView().text.contains("深层内容")) }
    }

    @Test fun explicitBareAndHiddenLinksNavigateOnceToTheRightDestination() {
        val captured = mutableListOf<String>()
        val monitor = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                if (intent.action == Intent.ACTION_VIEW) {
                    captured += intent.dataString.orEmpty()
                    return Instrumentation.ActivityResult(Activity.RESULT_OK, null)
                }
                return null
            }
        }
        instrumentation.addMonitor(monitor)
        try {
            show("[外部链接](https://example.com/a)\n\n裸网址 https://example.org/b，中文分隔。\n\n!![剧透链接](https://forum.novelia.cc/p/123)!!\n\n[书籍](/wenku/abc123)\n\n[章节](/novel/syosetu/n1234/5)\n\n[站内工具](/workspace/sakura)")
            tap("外部链接")
            compose.runOnIdle { assertEquals(listOf("https://example.com/a"), captured) }
            tap("https://example.org/b")
            compose.runOnIdle { assertEquals(listOf("https://example.com/a", "https://example.org/b"), captured) }
            tap("剧透链接")
            compose.runOnIdle { assertEquals("sample", nav.currentDestination?.route) }
            tap("剧透链接")
            compose.onNodeWithText("站内帖子：f-123").assertIsDisplayed()
            compose.runOnIdle { nav.popBackStack() }
            tap("书籍")
            compose.onNodeWithText("站内书籍").assertIsDisplayed()
            compose.runOnIdle { nav.popBackStack() }
            tap("章节")
            compose.onNodeWithText("站内章节").assertIsDisplayed()
            compose.runOnIdle { nav.popBackStack() }
            tap("站内工具")
            compose.onNodeWithText("站内网页：https://n.novelia.cc/workspace/sakura").assertIsDisplayed()
            compose.runOnIdle { assertEquals(2, captured.size) }
        } finally { instrumentation.removeMonitor(monitor) }
    }

    @Test fun legacyBareLinkWithMixedParenthesesOpensTheNativeBook() {
        show("https://books.fishhawk.top/novel/hameln/270019(大受好评）",
            documentUrl = "https://n.novelia.cc/forum/675590fcca0084226562ac36")
        tap("https://books.fishhawk.top")
        compose.onNodeWithText("站内书籍").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals("hameln", nav.currentBackStackEntry?.arguments?.getString("provider"))
            assertEquals("270019", nav.currentBackStackEntry?.arguments?.getString("id"))
        }
    }

    @Test fun mixedHostTableLinksRespondToRealTaps() {
        show("""
            | 书名 | 推荐指数 | 书评 |
            | :- | :- | :- |
            | [旧小说](https://books.fishhawk.top/novel/syosetu/n2544jm) | 5 | 说明 |
            | [旧短篇](https://books.fishhawk.top/novel/pixiv/s20401120) | 4 | 说明 |
            | [新小说](https://n.novelia.cc/novel/kakuyomu/16818792440198448037) | 3 | 说明 |
        """.trimIndent(), documentUrl = "https://n.novelia.cc/forum/67eead898f8151329eaeebf9")
        listOf(Triple("旧小说", "syosetu", "n2544jm"), Triple("旧短篇", "pixiv", "s20401120"),
            Triple("新小说", "kakuyomu", "16818792440198448037")).forEach { (label, provider, id) ->
            var offset = Offset.Zero
            compose.runOnIdle {
                val view = textView()
                val text = view.text as Spanned
                val row = text.getSpans(0, text.length, io.noties.markwon.ext.tables.TableRowSpan::class.java)
                    .single { it.findLayoutForHorizontalOffset(0)?.text?.toString() == label }
                val line = view.layout.getLineForOffset(text.getSpanStart(row))
                offset = Offset(view.totalPaddingLeft + 16 * view.resources.displayMetrics.density,
                    view.totalPaddingTop + (view.layout.getLineTop(line) + view.layout.getLineBottom(line)) / 2f)
            }
            compose.onNodeWithTag("site-markdown").performTouchInput { click(offset) }
            compose.onNodeWithText("站内书籍").assertIsDisplayed()
            compose.runOnIdle {
                assertEquals(provider, nav.currentBackStackEntry?.arguments?.getString("provider"))
                assertEquals(id, nav.currentBackStackEntry?.arguments?.getString("id"))
                nav.popBackStack()
            }
            compose.waitForIdle()
        }
    }

    @Test fun markdownImageLongPressOpensTheIllustrationViewerAndCanZoom() {
        val context = instrumentation.targetContext
        val file = File.createTempFile("markdown-image-", ".png", context.cacheDir)
        try {
            val bitmap = Bitmap.createBitmap(360, 160, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(android.graphics.Color.rgb(79, 178, 51))
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
            show("正文图片\n\n![测试图片](${file.toURI()})\n\n长按图片查看", localImageFixture = true)
            compose.waitUntil(10_000) {
                val text = textView().text as Spanned
                text.getSpans(0, text.length, AsyncDrawableSpan::class.java).singleOrNull()?.drawable?.hasResult() == true
            }
            compose.waitForIdle()
            var offset = Offset.Zero
            val touches = mutableListOf<String>()
            compose.runOnIdle {
                val view = textView()
                val text = view.text as Spanned
                val image = text.getSpans(0, text.length, AsyncDrawableSpan::class.java).single()
                val start = text.getSpanStart(image)
                val line = view.layout.getLineForOffset(start)
                offset = Offset(view.totalPaddingLeft + view.layout.getPrimaryHorizontal(start) + image.drawable.bounds.width() * .75f,
                    view.totalPaddingTop + (view.layout.getLineTop(line) + view.layout.getLineBottom(line)) / 2f)
                touches += "image=$start..${text.getSpanEnd(image)}, bounds=${image.drawable.bounds}, view=${view.width}x${view.height}, point=$offset"
                val callback = view.openImage
                view.openImage = { touches += "opened=$it"; callback?.invoke(it) }
                view.setOnTouchListener { _, event ->
                    touches += "event=${event.action}, x=${event.x}, y=${event.y}, offset=${textOffsetAt(view, event)}"
                    false
                }
            }
            screenshot("site-markdown-image-before-touch")
            // 原生 View.postDelayed 使用真实运行时间，不同于 Compose 合成的
            // longClick 时间戳；指针需跨事件派发持续按住，直到定时器触发。
            compose.onNodeWithTag("site-markdown").performTouchInput { down(offset) }
            try {
                compose.waitUntil(5_000) {
                    compose.onAllNodesWithTag("illustration-viewport").fetchSemanticsNodes().isNotEmpty()
                }
            } catch (e: Throwable) {
                throw AssertionError(touches.joinToString("\n"), e)
            } finally {
                compose.onNodeWithTag("site-markdown").performTouchInput { up() }
            }
            compose.onNodeWithTag("illustration-viewport").assertIsDisplayed()
            compose.waitUntil(10_000) {
                compose.onAllNodesWithContentDescription("放大插图").fetchSemanticsNodes().any { !it.config.contains(androidx.compose.ui.semantics.SemanticsProperties.Disabled) }
            }
            compose.onNodeWithContentDescription("放大插图").performClick()
            compose.onNodeWithTag("illustration-viewport").assert(SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.StateDescription, "150%"))
            compose.onNodeWithContentDescription("关闭插图").performClick()
            compose.onNodeWithTag("illustration-viewport").assertDoesNotExist()
        } finally { file.delete() }
    }

    private fun screenshot(name: String) {
        compose.waitForIdle()
        val file = File(instrumentation.targetContext.getExternalFilesDir("screenshots"), "$name.png")
        instrumentation.uiAutomation.takeScreenshot().let { bitmap ->
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
    }
}
