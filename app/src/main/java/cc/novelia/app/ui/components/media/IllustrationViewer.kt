package cc.novelia.app.ui.components.media

import cc.novelia.app.ui.theme.MonochromeColors

import cc.novelia.app.ui.components.base.AppLoadingIndicator
import cc.novelia.app.ui.components.base.AppFilledTonalButton
import cc.novelia.app.ui.components.base.AppIconButton
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.*
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import cc.novelia.app.reader.IllustrationTransform
import cc.novelia.app.reader.transformIllustration
import cc.novelia.app.ui.theme.LocalEInkMode
import cc.novelia.app.ui.theme.appReducedMotion
import cc.novelia.app.ui.components.media.RecoveringAsyncImage as AsyncImage
import coil.request.ImageRequest
import kotlin.math.roundToInt
import cc.novelia.app.ui.components.base.AppDialog
import cc.novelia.app.ui.components.base.AppDropdownMenu
import cc.novelia.app.ui.feedback.StickerSnackbarHost
import kotlin.math.abs

@Composable
internal fun IllustrationViewer(model: Any, imageLabel: String = "插图", description: String? = null,
    index: Int = 0, count: Int = 1, busy: Boolean = false, onNavigate: (Int) -> Unit = {},
    menuContent: (@Composable ColumnScope.(() -> Unit) -> Unit)? = null,
    snackbar: SnackbarHostState? = null, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var retry by remember(model, index) { mutableIntStateOf(0) }
    // 限制图片解码内存，同时保留查看插图所需的分辨率。
    val request = remember(context, model, retry) {
        ImageRequest.Builder(context).data(model).size(4096, 4096).build()
    }
    var loading by remember(model, retry) { mutableStateOf(true) }
    var failed by remember(model, retry) { mutableStateOf(false) }
    var imageSize by remember(model) { mutableStateOf(Size.Zero) }
    var viewport by remember { mutableStateOf(Size.Zero) }
    var transform by remember(model, retry, index) { mutableStateOf(IllustrationTransform()) }
    var menu by remember(model, index) { mutableStateOf(false) }
    val navigate by rememberUpdatedState(onNavigate)
    val ready = !loading && !failed
    val actionsEnabled = menuContent != null && ready && !busy
    val eInk = LocalEInkMode.current
    val reducedMotion = appReducedMotion()
    fun zoom(factor: Float, anchor: Offset = Offset(viewport.width / 2, viewport.height / 2), pan: Offset = Offset.Zero) {
        if(ready) transform = transformIllustration(transform, viewport, imageSize, anchor, factor, pan)
    }
    AppDialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val view = LocalView.current
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.let { window ->
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = false
                    isAppearanceLightNavigationBars = false
                }
            }
        }
        val backdrop = if (MaterialTheme.colorScheme == MonochromeColors) Color.Black else Color(0xFF080B0A)
        Surface(Modifier.fillMaxSize(), color = backdrop, contentColor = Color.White) {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                val buttonColors = IconButtonDefaults.iconButtonColors(contentColor = Color.White, disabledContentColor = Color.White.copy(alpha = .35f))
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (count > 1) "$imageLabel  ${index + 1} / $count" else imageLabel,
                        Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.titleMedium)
                    if (count > 1) {
                        AppIconButton(onClick = { navigate(index - 1) }, enabled = !busy && index > 0, colors = buttonColors) {
                            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, "上一张插图")
                        }
                        AppIconButton(onClick = { navigate(index + 1) }, enabled = !busy && index < count - 1, colors = buttonColors) {
                            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, "下一张插图")
                        }
                    }
                    if (menuContent != null) Box {
                        AppIconButton(onClick = { menu = true }, enabled = actionsEnabled, colors = buttonColors) {
                            Icon(Icons.Outlined.MoreVert, "更多插图操作")
                        }
                        AppDropdownMenu(menu, { menu = false }) { menuContent { menu = false } }
                    }
                    AppIconButton(onClick = onDismiss, colors = buttonColors) { Icon(Icons.Outlined.Close, "关闭${imageLabel}") }
                }
                Box(Modifier.weight(1f).fillMaxWidth().clipToBounds().background(Color.Black)
                    .onSizeChanged {
                        val next = Size(it.width.toFloat(), it.height.toFloat())
                        if(next != viewport) { viewport = next; transform = IllustrationTransform() }
                    }
                    .testTag("illustration-viewport")
                    .semantics {
                        stateDescription = "${(transform.scale * 100).roundToInt()}%"
                        if (actionsEnabled) onLongClick("更多插图操作") { menu = true; true }
                    }
                    .pointerInput(model, retry, index, count, eInk, busy) {
                        if (count > 1 && !eInk && !busy) awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            if (transform.scale > 1f) return@awaitEachGesture
                            do {
                                val change = awaitPointerEvent(PointerEventPass.Initial).changes.singleOrNull() ?: return@awaitEachGesture
                                if (change.changedToUp()) {
                                    val delta = change.position - down.position
                                    if (!menu && abs(delta.x) >= 48.dp.toPx() && abs(delta.x) > abs(delta.y) * 1.25f) {
                                        val next = index + if (delta.x < 0) 1 else -1
                                        if (next in 0 until count) navigate(next)
                                    }
                                }
                            } while (change.pressed)
                        }
                    }
                    .pointerInput(index, ready, imageSize, viewport, eInk) {
                        if(ready && !eInk) detectTransformGestures { centroid, pan, scale, _ -> zoom(scale, centroid, pan) }
                    }
                    .pointerInput(index, ready, imageSize, viewport, actionsEnabled) {
                        if(ready) detectTapGestures(onLongPress = if (actionsEnabled) ({ _: Offset -> menu = true }) else null, onDoubleTap = { point ->
                            if(transform.scale > 1f) transform = IllustrationTransform() else zoom(2.5f, point)
                        })
                    }, contentAlignment = Alignment.Center) {
                    // Coil 将等价请求视为同一模型，重试需创建新的 painter。
                    key(retry) { AsyncImage(request, description ?: "放大的小说${imageLabel}", Modifier.fillMaxSize().graphicsLayer {
                        scaleX = transform.scale; scaleY = transform.scale
                        translationX = transform.offset.x; translationY = transform.offset.y
                    }, contentScale = ContentScale.Fit,
                        onLoading = { loading = true; failed = false },
                        onSuccess = {
                            imageSize = Size(it.result.drawable.intrinsicWidth.coerceAtLeast(1).toFloat(), it.result.drawable.intrinsicHeight.coerceAtLeast(1).toFloat())
                            loading = false; failed = false
                        },
                        onError = { loading = false; failed = true },
                    ) }
                    if(loading) {
                        if(reducedMotion) Text("正在加载${imageLabel}…")
                        else AppLoadingIndicator(Modifier.size(32.dp), color = Color.White)
                    }
                    if(busy && ready) Text("正在处理插图…", Modifier.align(Alignment.BottomCenter).background(Color.Black).padding(8.dp))
                    if(failed) IllustrationLoadError(model, Color.White, imageLabel) {
                        AppFilledTonalButton(onClick = { retry++ }) { Text("重试") }
                    }
                    if (snackbar != null) Box(Modifier.align(Alignment.BottomCenter)) { StickerSnackbarHost(snackbar) }
                }
                if(eInk && transform.scale > 1f) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    listOf(Triple(Icons.Outlined.KeyboardArrowUp, "查看${imageLabel}上方", Offset(0f, viewport.height * .7f)),
                        Triple(Icons.Outlined.KeyboardArrowDown, "查看${imageLabel}下方", Offset(0f, -viewport.height * .7f)),
                        Triple(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, "查看${imageLabel}左侧", Offset(viewport.width * .7f, 0f)),
                        Triple(Icons.AutoMirrored.Outlined.KeyboardArrowRight, "查看${imageLabel}右侧", Offset(-viewport.width * .7f, 0f))).forEach { (icon, label, pan) ->
                        AppIconButton(onClick = { zoom(1f, pan = pan) }, enabled = ready, colors = buttonColors) { Icon(icon, label) }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                    AppIconButton(onClick = { zoom(1 / 1.5f) }, enabled = ready && transform.scale > 1f, colors = buttonColors) { Icon(Icons.Outlined.ZoomOut, "缩小${imageLabel}") }
                    Text("${(transform.scale * 100).roundToInt()}%", style = MaterialTheme.typography.labelLarge)
                    AppIconButton(onClick = { zoom(1.5f) }, enabled = ready && transform.scale < 5f, colors = buttonColors) { Icon(Icons.Outlined.ZoomIn, "放大${imageLabel}") }
                    AppIconButton(onClick = { transform = IllustrationTransform() }, enabled = ready && transform.scale > 1f, colors = buttonColors) { Icon(Icons.Outlined.RestartAlt, "还原${imageLabel}") }
                }
            }
        }
    }
}
