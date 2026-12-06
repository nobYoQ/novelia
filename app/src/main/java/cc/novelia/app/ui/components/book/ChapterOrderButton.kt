package cc.novelia.app.ui.components.book

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import cc.novelia.app.ui.components.base.AppText
import cc.novelia.app.ui.components.base.AppTextButton
import cc.novelia.app.ui.theme.appReducedMotion

@Composable internal fun ChapterOrderButton(reversed: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val target = if (reversed) 1f else 0f
    val motion = if (appReducedMotion()) null else animateFloatAsState(target, tween(135), label = "chapter order")
    AppTextButton(onClick, modifier) {
        Row(Modifier.clearAndSetSemantics { text = AnnotatedString(if (reversed) "倒序" else "正序") },
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.clipToBounds(), contentAlignment = Alignment.Center) {
                AppText("正", Modifier.graphicsLayer {
                    val fraction = motion?.value ?: target
                    alpha = 1f - fraction
                    translationY = -5.dp.toPx() * fraction
                })
                AppText("倒", Modifier.graphicsLayer {
                    val fraction = motion?.value ?: target
                    alpha = fraction
                    translationY = 5.dp.toPx() * (1f - fraction)
                })
            }
            AppText("序")
        }
    }
}
