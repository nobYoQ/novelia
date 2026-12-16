package cc.novelia.app.ui.web

import cc.novelia.app.data.network.newNetworkCall

import cc.novelia.app.ui.components.base.AppLinearProgressIndicator
import cc.novelia.app.ui.components.base.AppTextButton
import android.annotation.SuppressLint
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import cc.novelia.app.data.catalog.SiteUrls
import cc.novelia.app.data.markdown.MarkdownLinks
import cc.novelia.app.data.network.BookSource
import cc.novelia.app.data.network.echRedirects
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.io.ByteArrayInputStream
import cc.novelia.app.ui.components.base.Screen
import cc.novelia.app.ui.components.base.ScreenPageButtons
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.theme.LocalEInkMode
import cc.novelia.app.ui.theme.appReducedMotion

/**
 * 没有原生页面的站内内容使用 WebView 展示，站外链接交给浏览器，已支持的页面转原生导航。
 * 启用原站所需 JavaScript，但不暴露原生 JS 桥，关闭文件/内容 URI 访问和混合内容。
 * 返回操作先消费 WebView 历史，包括 SPA 路由；组件销毁时停止加载并释放 WebView。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable internal fun SiteWebScreen(c: AppController, destination: String) {
    val context = LocalContext.current
    val source = remember(c) { c.app.bookSources.capture() }
    val binding = remember(c) { c.session.capture() }
    val pageClient = remember(c) { c.api.transport.newBuilder().echRedirects(true).build() }
    fun pageUrl(url: String): String = url.toHttpUrlOrNull()?.let { c.app.bookSources.route(it, source).toString() } ?: url
    var loading by remember(destination) { mutableStateOf(true) }
    var failed by remember(destination) { mutableStateOf(false) }
    val eInk = LocalEInkMode.current
    val reducedMotion = appReducedMotion()
    var canGoBack by remember(destination) { mutableStateOf(false) }
    var canGoForward by remember(destination) { mutableStateOf(false) }
    val web = remember(destination) { PagedSiteWebView(context).apply {
        onPageAvailabilityChanged = { back, forward -> canGoBack = back; canGoForward = forward }
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                if(source.source != BookSource.XKVI) return null
                val url = request.url.toString().toHttpUrlOrNull() ?: return null
                if(!url.isHttps || !SiteUrls.isInternal(url.toUri())) return null
                // 网页补充阅读通过同一网络层加载，入口 Cookie 不放进 WebView 的持久 Cookie 库。
                // 网页写操作统一回到已支持的原生页面；WebView 不提供请求体，不能安全重放 POST。
                if(request.method != "GET") return WebResourceResponse("text/plain", "UTF-8", 405, "Use app controls", emptyMap(), ByteArrayInputStream(ByteArray(0)))
                return try {
                    val builder = Request.Builder().url(pageUrl(url.toString()))
                    request.requestHeaders.filterKeys { it.lowercase() in setOf("accept", "accept-language", "user-agent", "range") }
                        .forEach { (name, value) -> builder.header(name, value) }
                    c.session.tokenFor(binding)?.let { builder.header("Authorization", "Bearer $it") }
                    val response = pageClient.newNetworkCall(c.session.bindRequest(builder.build(), binding)).execute()
                    if(response.code !in 200..299) {
                        response.close()
                        throw java.io.IOException("Page unavailable")
                    }
                    val body = response.body
                    val media = body?.contentType()
                    WebResourceResponse(media?.let { "${it.type}/${it.subtype}" } ?: "text/html", media?.charset()?.name() ?: "UTF-8",
                        response.code, "OK", response.headers.toMultimap().filterKeys { it.lowercase() !in setOf("set-cookie", "content-length", "content-encoding") }
                            .mapValues { it.value.joinToString(", ") }, body?.byteStream() ?: ByteArrayInputStream(ByteArray(0)))
                } catch(_: Exception) {
                    WebResourceResponse("text/plain", "UTF-8", 502, "Page unavailable", emptyMap(), ByteArrayInputStream("镜像页面暂不可用，请返回使用应用内功能或切换原站。".toByteArray()))
                }
            }
            override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                loading = true; failed = false
            }
            override fun onPageFinished(view: WebView, url: String?) {
                loading = false
                applyMotionPreference()
                canGoBack = canScrollVertically(-1); canGoForward = canScrollVertically(1)
                if (url != null && MarkdownLinks.isInternal(url) && !android.net.Uri.parse(url).fragment.isNullOrEmpty()) {
                    // 单页应用在文档加载后才请求文章正文，首次导航时
                    // 路由可能在标题尚未生成之前就尝试定位锚点。
                    view.evaluateJavascript(SITE_ANCHOR_SCRIPT, null)
                }
            }
            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) { loading = false; failed = true }
            }
            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                if(request.isForMainFrame) { loading = false; failed = true }
            }
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (!request.isForMainFrame) return false
                val requested = request.url.toString()
                val url = MarkdownLinks.resolve(requested) ?: return true
                if (MarkdownLinks.isInternal(url) && MarkdownLinks.nativeRoute(url) == null) {
                    if (pageUrl(url) == requested) return false
                    view.loadUrl(pageUrl(url))
                    return true
                }
                c.openMarkdownLink(url)
                return true
            }
        }
        setOnScrollChangeListener { _, _, _, _, _ -> canGoBack = canScrollVertically(-1); canGoForward = canScrollVertically(1) }
        MarkdownLinks.resolve(destination)?.takeIf(MarkdownLinks::isInternal)?.let { loadUrl(pageUrl(it)) }
            ?: run { loading = false; failed = true }
    } }
    SideEffect { web.eInkMode = eInk; web.reducedMotion = reducedMotion }
    fun back() { if (web.canGoBack()) web.goBack() else c.back() }
    // 单页应用的 pushState 和片段变化不一定触发 onPageFinished；
    // 系统返回键和工具栏返回均须检查 WebView 当前历史记录。
    BackHandler { back() }
    DisposableEffect(web) { onDispose { web.stopLoading(); web.destroy() } }
    Screen(if(source.source == BookSource.ORIGINAL) "原站页面" else "镜像页面", ::back) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (loading) { if(reducedMotion) Text("正在加载…", Modifier.padding(horizontal = 16.dp)) else AppLinearProgressIndicator(Modifier.fillMaxWidth()) }
            if (failed) Row(Modifier.padding(16.dp)) {
                Text("页面加载失败，请检查网络。", Modifier.weight(1f))
                AppTextButton(onClick = { web.reload() }) { Text("重试") }
            }
            AndroidView(factory = { web }, modifier = Modifier.weight(1f).fillMaxWidth())
            if(eInk) ScreenPageButtons(canGoBack, canGoForward, web::page)
        }
    }
}

/** 只读取当前页面的片段，不插入外部 URL/文本，也不提供原生 JS 桥。 */
private val SITE_ANCHOR_SCRIPT = """
    (() => {
        if (!location.hash) return;
        const page = location.href;
        const raw = location.hash.slice(1);
        let decoded = raw;
        try { decoded = decodeURIComponent(raw); } catch (_) {}
        const ids = [raw, decoded, encodeURIComponent(decoded)];
        let observer = null;
        let expiry = 0;
        const events = ['pointerdown', 'touchstart', 'wheel', 'keydown'];
        function cancel() {
            if (observer) observer.disconnect();
            clearTimeout(expiry);
            events.forEach(event => window.removeEventListener(event, cancel, true));
        }
        function locate() {
            if (location.href !== page) { cancel(); return true; }
            const target = ids.map(id => document.getElementById(id)).find(Boolean);
            if (!target || !target.getClientRects().length) return false;
            cancel();
            requestAnimationFrame(() => {
                if (location.href === page) {
                    window.scrollTo({ top: Math.max(0, target.getBoundingClientRect().top + window.scrollY - 58), behavior: 'auto' });
                }
            });
            return true;
        }
        if (!locate()) {
            observer = new MutationObserver(locate);
            observer.observe(document.documentElement, { childList: true, subtree: true });
            expiry = setTimeout(cancel, 15000);
            events.forEach(event => window.addEventListener(event, cancel, { capture: true, passive: true }));
        }
    })();
""".trimIndent()
