package cc.novelia.app.ui.reader

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import cc.novelia.app.ui.components.base.AppText as Text
import cc.novelia.app.ui.theme.AppMotion
import cc.novelia.app.ui.theme.appReducedMotion

/** 章末可能早已预排版。仅在它实际进入视口时播放一次，绘制变化不参与行带或列表测量。 */
@Composable internal fun ReaderChapterCompletion(
    foreground: Color, seen: MutableState<Boolean>, actions: @Composable ColumnScope.() -> Unit,
) {
    val reduced = appReducedMotion()
    val phase = remember(seen) { Animatable(if(reduced || seen.value) 1f else 0f) }
    LaunchedEffect(seen.value, reduced) {
        if(reduced) phase.snapTo(1f)
        else if(seen.value && phase.value < 1f) phase.animateTo(1f, tween(AppMotion.BookTravel, easing = LinearEasing))
    }
    HorizontalDivider(Modifier.padding(vertical = 24.dp))
    Column(Modifier.onVisibilityChanged(minFractionVisible = .1f) { if(it) seen.value = true },
        horizontalAlignment = Alignment.CenterHorizontally) {
        ReaderChapterCompleteLabel(foreground, phase = { if(reduced) 1f else phase.value })
        Spacer(Modifier.height(20.dp))
        Column(Modifier.graphicsLayer {
            val p = if(reduced) 1f else ((phase.value - .22f) / .78f).coerceIn(0f, 1f)
            alpha = (p * 2).coerceAtMost(1f)
            val scale = if(p < .75f) .93f + .12f * p else 1f + .08f * (1f - p)
            scaleX = scale
            scaleY = scale
        }, horizontalAlignment = Alignment.CenterHorizontally, content = actions)
    }
}

/** 固定分页没有可滚动的章末区域，在已有进度行内显示完成标记，避免改变正文页表。 */
@Composable internal fun ReaderChapterCompleteLabel(foreground: Color, compact: Boolean = false, phase: () -> Float = { 1f }) {
    val color = if(compact) foreground else foreground.copy(alpha = .78f)
    Row(Modifier.testTag("reader-chapter-complete").graphicsLayer {
        val p = (phase() * 1.7f).coerceAtMost(1f)
        alpha = p
        translationY = (1f - p) * 10.dp.toPx()
    }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(Icons.Outlined.Check, null, Modifier.size(if(compact) 14.dp else 20.dp).graphicsLayer {
            val p = phase()
            val scale = if(p < .7f) .35f + 1.2f * p else 1f + .63f * (1f - p)
            scaleX = scale
            scaleY = scale
            rotationZ = (p - 1f) * 20f
        }, tint = color)
        Text("本章完", color = color, style = if(compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodyLarge)
    }
}
