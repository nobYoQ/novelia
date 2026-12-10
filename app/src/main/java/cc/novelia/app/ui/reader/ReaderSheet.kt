@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package cc.novelia.app.ui.reader

import cc.novelia.app.ui.components.base.AppSheetDragHandle
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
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
    val targetHeight = if(expanded) screenHeight * .85f else
        (screenHeight * .48f).coerceAtLeast(minCollapsedHeight.coerceAtMost(screenHeight * .72f))
    val animatedHeight by animateDpAsState(targetHeight,
        if(reducedMotion) snap() else spring(dampingRatio = .72f, stiffness = 280f), label = "reader panel height")
    val sheetHeight = if(reducedMotion) targetHeight else animatedHeight
    val resizeGesture = Modifier.readerSheetResizeGesture(expanded, { expanded = it }, onDismissRequest)
    AppOverlayPresence(!reducedMotion)
    if(!reducedMotion) ModalBottomSheet(onDismissRequest = onDismissRequest, shape = appBottomSheetShape(),
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        // 面板自行处理高度切换，避免大半屏下拖直接关闭。
        sheetGesturesEnabled = false,
        scrimColor = Color.Black.copy(alpha = scrimAlpha), dragHandle = {
            Box(Modifier.fillMaxWidth().then(resizeGesture).testTag("reader-sheet-drag-handle"), contentAlignment = Alignment.Center) {
                AppSheetDragHandle()
            }
        }) {
        cc.novelia.app.ui.theme.ApplyReaderDialogBrightness()
        CompositionLocalProvider(LocalInAppSheet provides true, LocalPanelSession provides session) {
            Column(Modifier.fillMaxWidth().height(sheetHeight).then(resizeGesture).testTag("reader-resizable-panel")) { content(expanded) { expanded = it } }
        }
    } else AppDialog(onDismissRequest, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect { window?.setDimAmount(scrimAlpha) }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            if (scrimAlpha > 0f) Spacer(Modifier.matchParentSize().pointerInput(onDismissRequest) {
                detectTapGestures { onDismissRequest() }
            })
            Surface(Modifier.fillMaxWidth().height(sheetHeight).then(resizeGesture).testTag("reader-resizable-panel"),
                shape = appPanelShape(), border = monochromeBorder()) {
                CompositionLocalProvider(LocalInAppSheet provides true, LocalPanelSession provides session) {
                    Column { content(expanded) { expanded = it } }
                }
            }
        }
    }
}

/** 子级列表和滑条优先处理手势，仅接管标题、拖动条等未消费的竖向拖动。 */
@Composable private fun Modifier.readerSheetResizeGesture(
    expanded: Boolean, onExpandedChange: (Boolean) -> Unit, onDismissRequest: () -> Unit
): Modifier {
    val latestExpanded by rememberUpdatedState(expanded)
    val latestChange by rememberUpdatedState(onExpandedChange)
    val latestDismiss by rememberUpdatedState(onDismissRequest)
    val threshold = with(LocalDensity.current) { 24.dp.toPx() }
    val dismissThreshold = with(LocalDensity.current) { 64.dp.toPx() }
    return pointerInput(threshold, dismissThreshold) {
        var distance = 0f
        var startedExpanded = false
        detectVerticalDragGestures(
            onDragStart = { distance = 0f; startedExpanded = latestExpanded },
            onDragCancel = { distance = 0f },
            onDragEnd = {
                when {
                    distance <= -threshold -> latestChange(true)
                    startedExpanded && distance >= threshold -> latestChange(false)
                    !startedExpanded && distance >= dismissThreshold -> latestDismiss()
                }
                distance = 0f
            }
        ) { change, amount ->
            change.consume()
            distance += amount
        }
    }
}

@Composable internal fun ReaderSheetExpandIcon(expanded: Boolean) {
    val reduced = appReducedMotion()
    val rotation by animateFloatAsState(if(expanded) 180f else 0f,
        if(reduced) snap() else spring(dampingRatio = .72f, stiffness = 280f), label = "reader panel arrow")
    Icon(Icons.Outlined.ExpandLess, if(expanded) "收起面板" else "展开面板",
        Modifier.graphicsLayer { rotationZ = if(reduced) if(expanded) 180f else 0f else rotation })
}
