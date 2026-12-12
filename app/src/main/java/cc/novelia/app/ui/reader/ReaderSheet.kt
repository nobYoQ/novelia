@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package cc.novelia.app.ui.reader

import cc.novelia.app.ui.components.base.AppSheetDragHandle
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.constrainHeight
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import androidx.compose.animation.core.spring
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import cc.novelia.app.ui.components.base.AppDialog
import cc.novelia.app.ui.components.base.AppOverlayPresence
import cc.novelia.app.ui.components.base.AppSheet
import cc.novelia.app.ui.components.base.LocalInAppSheet
import cc.novelia.app.ui.components.base.LocalPanelSession
import cc.novelia.app.ui.theme.appReducedMotion
import cc.novelia.app.ui.theme.appBottomSheetShape
import cc.novelia.app.ui.theme.appPanelShape
import cc.novelia.app.ui.theme.monochromeBorder

@Composable internal fun ReaderSheet(onDismissRequest: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    AppSheet(onDismissRequest, rememberModalBottomSheetState(skipPartiallyExpanded = true), content)
}

/** 阅读偏好和选文面板共用两档高度，内容变化只影响内部滚动区域。 */
@Composable internal fun ResizableReaderSheet(onDismissRequest: () -> Unit, initiallyExpanded: Boolean = false,
    minCollapsedHeight: Dp = 0.dp, scrimAlpha: Float = 0f,
    content: @Composable ColumnScope.(expanded: Boolean, onExpandedChange: (Boolean) -> Unit) -> Unit) {
    var expanded by remember { mutableStateOf(initiallyExpanded) }
    val session = remember { Any() }
    val reducedMotion = appReducedMotion()
    val screenHeight = LocalConfiguration.current.screenHeightDp.dp
    val density = LocalDensity.current
    val small = with(density) { (screenHeight * .48f).coerceAtLeast(minCollapsedHeight.coerceAtMost(screenHeight * .72f)).toPx() }
    val large = with(density) { (screenHeight * .85f).toPx() }
    val scope = rememberCoroutineScope()
    val height = remember(small, large, reducedMotion) { mutableFloatStateOf(if(expanded) large else small) }
    var animation by remember(height) { mutableStateOf<Job?>(null) }
    DisposableEffect(height) { onDispose { animation?.cancel() } }
    fun settle(open: Boolean) {
        animation?.cancel()
        expanded = open
        val target = if(open) large else small
        if(reducedMotion) height.floatValue = target
        else animation = scope.launch {
            animate(height.floatValue, target, animationSpec = spring(dampingRatio = .88f, stiffness = 380f)) { value, _ ->
                height.floatValue = value
            }
        }
    }
    val resizeGesture = Modifier.readerSheetResizeGesture(expanded, ::settle, onDismissRequest, height, small, large, reducedMotion) {
        animation?.cancel()
    }
    // 高度在测量阶段读取，拖动不重建输入、选区或偏好页的组合。
    val panel = Modifier.fillMaxWidth().layout { measurable, constraints ->
        val px = constraints.constrainHeight(height.floatValue.roundToInt())
        val child = measurable.measure(constraints.copy(minHeight = px, maxHeight = px))
        layout(child.width, child.height) { child.place(0, 0) }
    }.then(resizeGesture).testTag("reader-resizable-panel")
    AppOverlayPresence(!reducedMotion)
    if(!reducedMotion) ModalBottomSheet(onDismissRequest = onDismissRequest, shape = appBottomSheetShape(),
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        // 面板自行处理高度切换，避免大半屏下拖直接关闭。
        sheetGesturesEnabled = false,
        scrimColor = Color.Black.copy(alpha = scrimAlpha), dragHandle = null) {
        cc.novelia.app.ui.theme.ApplyReaderDialogBrightness()
        // Material 默认拖动条把未超过触摸阈值的轻扫当成关闭点击。自绘区域只接受拖动，保留读屏关闭操作。
        Box(Modifier.fillMaxWidth().height(36.dp).then(resizeGesture).testTag("reader-sheet-drag-handle")
            .semantics { dismiss { onDismissRequest(); true } }, contentAlignment = Alignment.Center) {
            Box(Modifier.wrapContentHeight(unbounded = true)) { AppSheetDragHandle() }
        }
        CompositionLocalProvider(LocalInAppSheet provides true, LocalPanelSession provides session) {
            Column(panel) { content(expanded, ::settle) }
        }
    } else AppDialog(onDismissRequest, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect { window?.setDimAmount(scrimAlpha) }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            Spacer(Modifier.matchParentSize().pointerInput(onDismissRequest) {
                detectTapGestures { onDismissRequest() }
            })
            Surface(panel,
                shape = appPanelShape(), border = monochromeBorder()) {
                CompositionLocalProvider(LocalInAppSheet provides true, LocalPanelSession provides session) {
                    Column { content(expanded, ::settle) }
                }
            }
        }
    }
}

/** 子级列表和滑条优先处理手势，仅接管标题、拖动条等未消费的竖向拖动。 */
@Composable private fun Modifier.readerSheetResizeGesture(
    expanded: Boolean, onExpandedChange: (Boolean) -> Unit, onDismissRequest: () -> Unit,
    height: MutableFloatState, small: Float, large: Float, reduced: Boolean, interrupt: () -> Unit,
): Modifier {
    val latestExpanded by rememberUpdatedState(expanded)
    val latestChange by rememberUpdatedState(onExpandedChange)
    val latestDismiss by rememberUpdatedState(onDismissRequest)
    val threshold = with(LocalDensity.current) { 24.dp.toPx() }
    val dismissThreshold = with(LocalDensity.current) { 64.dp.toPx() }
    val latestInterrupt by rememberUpdatedState(interrupt)
    return pointerInput(height, threshold, dismissThreshold) {
        val speed = VelocityTracker()
        var origin = 0f
        var distance = 0f
        var startedExpanded = false
        detectVerticalDragGestures(
            onDragStart = {
                latestInterrupt()
                origin = height.floatValue
                speed.resetTracking()
                distance = 0f
                startedExpanded = latestExpanded
            },
            onDragCancel = { latestChange(startedExpanded) },
            onDragEnd = {
                val velocity = speed.calculateVelocity().y
                val projected = if(!reduced && distance * velocity > 0f) distance + velocity * .06f else distance
                when {
                    !startedExpanded && distance >= dismissThreshold -> latestDismiss()
                    projected <= -threshold -> latestChange(true)
                    startedExpanded && projected >= threshold -> latestChange(false)
                    else -> latestChange(startedExpanded)
                }
                distance = 0f
            }
        ) { change, amount ->
            change.consume()
            distance += amount
            speed.addPosition(change.uptimeMillis, Offset(0f, distance))
            if(!reduced) {
                val lower = if(startedExpanded) small else (small - dismissThreshold).coerceAtLeast(0f)
                height.floatValue = (origin - distance).coerceIn(lower, large)
            }
        }
    }
}

@Composable internal fun ReaderSheetExpandIcon(expanded: Boolean) {
    val reduced = appReducedMotion()
    val target = if (expanded) 180f else 0f
    val rotation = if (reduced) target else animateFloatAsState(target,
        spring(dampingRatio = .72f, stiffness = 280f), label = "reader panel arrow").value
    Icon(Icons.Outlined.ExpandLess, if(expanded) "收起面板" else "展开面板",
        Modifier.graphicsLayer { rotationZ = rotation })
}
