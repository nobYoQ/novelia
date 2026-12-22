package cc.novelia.app.ui.shelf

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.scale
import cc.novelia.app.ui.components.base.AppCheckbox
import cc.novelia.app.ui.theme.AppMotion
import cc.novelia.app.ui.theme.appReducedMotion
import kotlin.math.PI
import kotlin.math.cos

/** 在书目层记录选中进度，长按进入多选时新出现的复选框也能跟上封面。 */
@Composable
internal fun shelfSelectionMotion(checked: Boolean): ShelfSelectionMotion {
    val progress = if (appReducedMotion()) null else animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = tween(if (checked) 320 else AppMotion.Release, easing = LinearEasing),
        label = "shelf-multiselect",
    )
    return remember(checked, progress) { ShelfSelectionMotion(checked, progress) }
}

internal class ShelfSelectionMotion(private val checked: Boolean, private val progress: State<Float>?) {
    // 只缩放绘制内容，点击、拖选和无障碍焦点始终使用原来的边界。
    val cover = Modifier.drawWithContent {
        val t = progress?.value ?: if (checked) 1f else 0f
        if (t == 0f) drawContent()
        else scale(1f - .07f * FastOutSlowInEasing.transform(t)) { this@drawWithContent.drawContent() }
    }

    private val mark = if (!checked || progress == null) Modifier else Modifier.drawWithContent {
        val t = progress.value
        if (t >= 1f) drawContent()
        else scale(1f - .22f * (1f - t) * cos(t * 2.6 * PI).toFloat()) { this@drawWithContent.drawContent() }
    }

    @Composable
    fun Checkbox(onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
        // 静态模式下也跳过 Material 复选框内部的勾线过渡。
        key(progress == null && checked) {
            AppCheckbox(checked, onCheckedChange, modifier.then(mark), enabled)
        }
    }
}
