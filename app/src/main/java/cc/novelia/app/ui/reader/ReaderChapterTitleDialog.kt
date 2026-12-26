package cc.novelia.app.ui.reader

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import cc.novelia.app.ui.components.base.AppAlertDialog
import cc.novelia.app.ui.components.base.AppTextButton
import cc.novelia.app.ui.components.base.appVerticalScroll

@Composable internal fun ReaderChapterTitleDialog(title: String, onDismiss: () -> Unit, onToc: () -> Unit) {
    AppAlertDialog(onDismissRequest = onDismiss, title = { Text("章节名") }, text = {
        SelectionContainer {
            Text(title, Modifier.testTag("reader-full-chapter-title").heightIn(max = 420.dp).appVerticalScroll(rememberScrollState()))
        }
    }, confirmButton = { AppTextButton(onClick = onToc) { Text("打开目录") } },
        dismissButton = { AppTextButton(onClick = onDismiss) { Text("关闭") } })
}
