package cc.novelia.app.ui.components.book

import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.util.lerp
import cc.novelia.app.ui.theme.AppMotion
import cc.novelia.app.ui.theme.appReducedMotion

/** 简介和标签各自记录收起高度。收起时保留完整内容直到动画结束，避免先清空再缩小。 */
@Composable internal fun BookExpandableContent(
    expanded: Boolean, modifier: Modifier, content: @Composable (showAll: Boolean) -> Unit,
) {
    var collapsedHeight by rememberSaveable { mutableIntStateOf(0) }
    val transition = if(appReducedMotion()) null else updateTransition(expanded, label = "book expansion")
    val progress = transition?.animateFloat(transitionSpec = { tween(AppMotion.Standard) },
        label = "visible fraction") { if(it) 1f else 0f }
    val animating = collapsedHeight > 0 && transition != null && (transition.currentState != expanded || transition.isRunning)
    val extent = when {
        animating && progress != null -> Modifier.clipToBounds().layout { measurable, constraints ->
            val child = measurable.measure(constraints)
            val height = lerp(collapsedHeight, child.height, progress.value)
            layout(child.width, height) { child.placeRelative(0, 0) }
        }
        !expanded -> Modifier.onSizeChanged { collapsedHeight = it.height }
        else -> Modifier
    }
    Box(modifier.fillMaxWidth().then(extent)) { content(expanded || animating) }
}
