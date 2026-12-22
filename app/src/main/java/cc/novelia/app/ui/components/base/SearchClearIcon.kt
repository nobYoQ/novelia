package cc.novelia.app.ui.components.base

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import cc.novelia.app.ui.theme.appReducedMotion

/** 清空时立即移除按钮，只让无交互的图标退场。结束后释放输入框的尾部空间。 */
@Composable
internal fun searchClearIcon(
    query: CharSequence,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    description: String = "清空搜索",
    compact: Boolean = false,
): (@Composable () -> Unit)? {
    val reduced = appReducedMotion()
    var shown by remember(reduced) { mutableStateOf(false) }
    val slot = if (compact) 40.dp else 48.dp
    val size = if (compact) 20.dp else 24.dp
    if (query.isNotEmpty()) {
        SideEffect { shown = true }
        return {
            AppIconButton(onClear, modifier.size(slot), enabled = enabled) {
                Icon(Icons.Outlined.Close, description, Modifier.size(size))
            }
        }
    }
    if (reduced || !shown) return null

    val exit = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        exit.animateTo(1f, tween(300, easing = LinearEasing))
        shown = false
    }
    return {
        Box(Modifier.size(slot), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Close, null, Modifier.size(size).graphicsLayer {
                val t = exit.value
                val shrink = FastOutSlowInEasing.transform(((t - .25f) / .75f).coerceIn(0f, 1f))
                val scale = if (t < .25f) 1f + .12f * FastOutSlowInEasing.transform(t * 4f)
                    else 1.12f * (1f - shrink)
                scaleX = scale
                scaleY = scale
                rotationZ = 140f * FastOutSlowInEasing.transform(t)
                alpha = 1f - shrink * shrink
            })
        }
    }
}
