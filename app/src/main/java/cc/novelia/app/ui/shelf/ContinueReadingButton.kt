package cc.novelia.app.ui.shelf

import cc.novelia.app.data.model.displayLanguage
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.model.BookCard
import cc.novelia.app.data.model.Position
import cc.novelia.app.ui.theme.AppMotion
import cc.novelia.app.ui.theme.DefaultShapes
import cc.novelia.app.ui.theme.MotionContent
import cc.novelia.app.ui.theme.appControlShape
import cc.novelia.app.ui.theme.appReducedMotion
import cc.novelia.app.ui.theme.isMonochromeTheme

@Composable internal fun ContinueReadingOverlay(
    target: Pair<BookCard, Position>?,
    onRead: (BookCard, Position) -> Unit,
    modifier: Modifier = Modifier,
    expanded: Boolean = true,
    tagPrefix: String = "shelf-continue",
) {
    if (appReducedMotion()) {
        target?.let { (book, position) ->
            ContinueReadingButton(book, position, { onRead(book, position) }, modifier, expanded, tagPrefix)
        }
        return
    }
    val visible = remember { MutableTransitionState(false) }.apply { targetState = target != null }
    var previous by remember { mutableStateOf(target) }
    SideEffect { if (target != null || visible.isIdle && !visible.currentState) previous = target }
    val anchor = TransformOrigin(1f, 1f)
    AnimatedVisibility(visible, modifier,
        enter = fadeIn(tween(AppMotion.Standard)) + scaleIn(tween(AppMotion.Standard), .9f, anchor),
        exit = fadeOut(tween(AppMotion.Exit)) + scaleOut(tween(AppMotion.Exit), .9f, anchor),
    ) {
        (target ?: previous)?.let { (book, position) ->
            ContinueReadingButton(book, position, { if (target != null) onRead(book, position) },
                expanded = expanded, tagPrefix = tagPrefix, enabled = target != null)
        }
    }
}

/** 续读目标沿用书架最近的本机位置；完整书名和章节仍保留在无障碍文本中。 */
@Composable internal fun ContinueReadingButton(
    book: BookCard,
    position: Position,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    expanded: Boolean = true,
    tagPrefix: String = "shelf-continue",
    enabled: Boolean = true,
) {
    val reducedMotion = appReducedMotion()
    val monochrome = isMonochromeTheme()
    val colors = MaterialTheme.colorScheme
    val chapter = position.title.ifBlank { position.chapterIndex?.let { "第 ${it + 1} 章" } ?: "已记录阅读位置" }
    MotionContent(book.ref.key, modifier, animateInitial = false) {
        Surface(onClick = onClick, enabled = enabled, shape = appControlShape(DefaultShapes.medium),
            color = if(monochrome) colors.primary else colors.secondaryContainer,
            contentColor = if(monochrome) colors.onPrimary else colors.onSecondaryContainer,
            shadowElevation = if(reducedMotion) 0.dp else 1.dp,
            modifier = Modifier.testTag("$tagPrefix-reading").semantics { role = Role.Button }) {
            if(reducedMotion) ContinueReadingContent(book, chapter, expanded, tagPrefix)
            else AnimatedContent(targetState = expanded, contentAlignment = Alignment.BottomEnd,
                transitionSpec = {
                    (fadeIn(tween(AppMotion.Quick, delayMillis = AppMotion.Exit)) togetherWith
                        fadeOut(tween(AppMotion.Exit))).using(SizeTransform(clip = true) { _, _ -> tween(AppMotion.Panel) })
                }, label = "续读按钮展开收起") { showDetails ->
                // 动画放在背景内部，让背景、点击区域与内容容器的每一帧尺寸一致。
                ContinueReadingContent(book, chapter, showDetails, tagPrefix)
            }
        }
    }
}

@Composable private fun ContinueReadingContent(book: BookCard, chapter: String, expanded: Boolean, tagPrefix: String) {
    if(expanded) Column(Modifier.width(184.dp).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("继续", Modifier.testTag("$tagPrefix-label"), style = MaterialTheme.typography.labelSmall)
        Text(book.title, Modifier.testTag("$tagPrefix-title"), language = book.displayLanguage, style = MaterialTheme.typography.labelLarge,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(chapter, Modifier.testTag("$tagPrefix-chapter"), style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = .8f),
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    } else Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
        Icon(Icons.Outlined.PlayArrow, "继续 ${book.title}，$chapter", Modifier.size(22.dp))
    }
}
