@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package cc.novelia.app.ui.components.base

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.progressSemantics
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.model.SquareCornerTarget
import cc.novelia.app.ui.theme.DefaultShapes
import cc.novelia.app.ui.theme.appPanelShape
import cc.novelia.app.ui.theme.appReducedMotion
import cc.novelia.app.ui.theme.useSquareCorners

@Composable fun AppLinearProgressIndicator(
    modifier: Modifier = Modifier,
    color: Color = ProgressIndicatorDefaults.linearColor,
    trackColor: Color = ProgressIndicatorDefaults.linearTrackColor,
    strokeCap: StrokeCap = ProgressIndicatorDefaults.LinearStrokeCap,
    gapSize: Dp = ProgressIndicatorDefaults.LinearIndicatorTrackGapSize,
) {
    val cap = if(useSquareCorners(SquareCornerTarget.Navigation)) StrokeCap.Butt else strokeCap
    if(!appReducedMotion()) {
        LinearProgressIndicator(modifier, color, trackColor, cap, gapSize)
        return
    }
    // 不定进度用居中的省略号表示等待，避免把静止的进度条误读为实际百分比。
    Canvas(modifier.progressSemantics().fillMaxWidth().height(4.dp)) {
        val radius = minOf(size.height / 2, size.width / 12)
        drawLine(trackColor, Offset(radius, center.y), Offset(size.width - radius, center.y), radius * 2, cap)
        for(i in -1..1) {
            val point = Offset(center.x + i * radius * 5, center.y)
            if(cap == StrokeCap.Round) drawCircle(color, radius, point)
            else drawLine(color, point - Offset(radius, 0f), point + Offset(radius, 0f), radius * 2)
        }
    }
}

@Composable fun AppLinearProgressIndicator(
    progress: () -> Float, modifier: Modifier = Modifier,
    color: Color = ProgressIndicatorDefaults.linearColor,
    trackColor: Color = ProgressIndicatorDefaults.linearTrackColor,
    strokeCap: StrokeCap = ProgressIndicatorDefaults.LinearStrokeCap,
    gapSize: Dp = ProgressIndicatorDefaults.LinearIndicatorTrackGapSize,
    drawStopIndicator: (DrawScope.() -> Unit)? = null,
) {
    val cap = if(useSquareCorners(SquareCornerTarget.Navigation)) StrokeCap.Butt else strokeCap
    if(drawStopIndicator == null) LinearProgressIndicator(progress, modifier, color, trackColor, cap, gapSize)
    else LinearProgressIndicator(progress, modifier, color, trackColor, cap, gapSize, drawStopIndicator)
}

@Composable fun AppBadge(modifier: Modifier = Modifier) {
    if(useSquareCorners(SquareCornerTarget.Navigation)) Box(modifier.size(6.dp).background(BadgeDefaults.containerColor))
    else Badge(modifier)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun AppSheetDragHandle() = BottomSheetDefaults.DragHandle(shape = appPanelShape(DefaultShapes.extraLarge))
