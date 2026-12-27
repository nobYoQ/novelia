package cc.novelia.app.ui.components.base

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cc.novelia.app.ui.theme.DefaultShapes
import cc.novelia.app.ui.theme.LocalEInkMode
import cc.novelia.app.ui.theme.appPanelShape
import cc.novelia.app.ui.theme.isMonochromeTheme
import cc.novelia.app.ui.theme.legible

/** 提示沿用面板配色。使用实色底，避免壁纸或下方正文透过来影响阅读。 */
@Composable internal fun AppHintSurface(
    modifier: Modifier = Modifier,
    shape: Shape = DefaultShapes.large,
    content: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val panel = colors.surfaceContainerHigh
    val flat = LocalEInkMode.current || isMonochromeTheme()
    Surface(
        modifier = modifier,
        shape = appPanelShape(shape),
        color = panel, contentColor = legible(colors.onSurface, panel, panel),
        border = BorderStroke(1.dp, if (flat) colors.outline else colors.outlineVariant),
        shadowElevation = if (flat) 0.dp else 3.dp,
        content = content,
    )
}

@Composable internal fun AppSnackbar(
    message: String,
    actionLabel: String? = null,
    onAction: () -> Unit = {},
    onDismiss: (() -> Unit)? = null,
    dismissLabel: String = "关闭提示",
    verticalPadding: Dp = 12.dp,
    leading: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val panel = colors.surfaceContainerHigh
    BoxWithConstraints(Modifier.padding(horizontal = 16.dp, vertical = verticalPadding).widthIn(max = 480.dp)) {
        // 窄窗或大字号下把操作移到下一行，避免把消息挤成一列字。
        val controls = (if (onDismiss != null) 48.dp else 0.dp) + (if (leading != null) 56.dp else 0.dp)
        val stacked = actionLabel != null && maxWidth < controls + 56.dp + with(LocalDensity.current) { 168.sp.toDp() }
        val action: @Composable () -> Unit = {
            if (actionLabel != null) AppTextButton(onClick = onAction,
                colors = ButtonDefaults.textButtonColors(contentColor = legible(colors.primary, panel, panel))) {
                AppText(actionLabel)
            }
        }
        AppHintSurface(Modifier.testTag("app-snackbar")) {
            Column(Modifier.padding(start = if (leading == null) 16.dp else 12.dp,
                end = if (onDismiss != null) 4.dp else if (actionLabel != null) 8.dp else 16.dp)) {
                Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (leading != null) {
                        Box(Modifier.padding(vertical = 8.dp)) { leading() }
                        Spacer(Modifier.width(10.dp))
                    }
                    AppText(message, Modifier.weight(1f, fill = false).padding(vertical = 10.dp),
                        style = MaterialTheme.typography.bodyMedium)
                    if (actionLabel != null && !stacked) {
                        Spacer(Modifier.width(8.dp))
                        action()
                    }
                    if (onDismiss != null) AppIconButton(onClick = onDismiss,
                        colors = IconButtonDefaults.iconButtonColors(contentColor = colors.onSurfaceVariant)) {
                        Icon(Icons.Outlined.Close, dismissLabel, Modifier.size(18.dp))
                    }
                }
                if (stacked) Box(Modifier.align(Alignment.End)) { action() }
            }
        }
    }
}
