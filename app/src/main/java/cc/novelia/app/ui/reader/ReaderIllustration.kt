@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package cc.novelia.app.ui.reader

import cc.novelia.app.ui.components.base.AppLoadingIndicator
import cc.novelia.app.ui.components.base.AppTextButton
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.outlined.*
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import cc.novelia.app.reader.*
import cc.novelia.app.ui.components.media.IllustrationViewer
import cc.novelia.app.ui.components.media.IllustrationLoadError
import cc.novelia.app.ui.theme.AppMotion
import cc.novelia.app.ui.theme.appReducedMotion
import cc.novelia.app.ui.components.media.RecoveringAsyncImage as AsyncImage
import coil.request.ImageRequest

@Composable internal fun ReaderIllustration(model: Any, foreground: Color, description: String? = null,
    onExpand: (() -> Unit)? = null, onToggleMenu: () -> Unit) {
    val context = LocalContext.current
    val animate = !appReducedMotion()
    var retry by remember(model) { mutableIntStateOf(0) }
    val request = remember(context, model, animate, retry) { ImageRequest.Builder(context).data(model).setParameter("readerRetry", retry).crossfade(if(animate) AppMotion.Release else 0).build() }
    var loading by remember(model) { mutableStateOf(true) }
    var failed by remember(model) { mutableStateOf(false) }
    var expanded by remember(model) { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // 解码前预留竖图区域，防止图片加载后推移后续段落。
        Box(Modifier.fillMaxWidth().height((maxWidth * 1.35f).coerceIn(180.dp, 900.dp))
            .background(foreground.copy(alpha = .035f))
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() }, indication = null,
                onClickLabel = "显示或收起阅读工具栏", onClick = onToggleMenu,
                onLongClickLabel = "放大查看插图", onLongClick = { if (onExpand != null) onExpand() else expanded = true }), contentAlignment = Alignment.Center) {
            AsyncImage(request, description ?: "小说插图", Modifier.fillMaxSize(), contentScale = ContentScale.Fit,
                onLoading = { loading = true; failed = false }, onSuccess = { loading = false; failed = false }, onError = { loading = false; failed = true })
            if(loading) {
                if(!animate) Text("正在加载插图…", color = foreground)
                else AppLoadingIndicator(Modifier.size(28.dp), color = foreground.copy(alpha = .65f))
            }
            if(failed) IllustrationLoadError(model, foreground) {
                AppTextButton(onClick = { retry++ }) { Text("重新加载插图", color = foreground) }
            }
        }
    }
    if(expanded) IllustrationViewer(model, description = description) { expanded = false }
}
