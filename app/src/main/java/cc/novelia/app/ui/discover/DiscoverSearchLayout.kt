@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package cc.novelia.app.ui.discover

import cc.novelia.app.ui.theme.DefaultShapes
import cc.novelia.app.ui.theme.appControlShape

import cc.novelia.app.ui.components.base.AppTopBar

import cc.novelia.app.ui.components.base.AppIconButton
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Search
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cc.novelia.app.ui.components.base.rememberCloudFilterCollapse
import cc.novelia.app.ui.components.base.searchClearIcon
import cc.novelia.app.ui.theme.AppMotion
import cc.novelia.app.ui.theme.appReducedMotion
import cc.novelia.app.ui.theme.monochromeBorder

/** 搜索始终在标题栏内编辑；离开编辑状态后显示已生效的搜索词，保留输入草稿。 */
@Composable internal fun DiscoverSearchLayout(
    query: TextFieldState,
    submitted: String,
    editing: Boolean,
    onEditingChange: (Boolean) -> Unit,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable (onPageTurn: (Int) -> Unit) -> Unit,
) {
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }
    val reducedMotion = appReducedMotion()
    fun finishEditing() {
        onEditingChange(false)
        focusManager.clearFocus()
        keyboard?.hide()
    }
    fun submit() { onSearch(); finishEditing() }
    // 保存的搜索、辅助搜索等也可以从外部结束编辑。
    LaunchedEffect(editing) {
        if(!editing) { focusManager.clearFocus(); keyboard?.hide() }
    }
    BackHandler(editing) { finishEditing() }
    val scrollCollapse = rememberCloudFilterCollapse(true, editing, ::finishEditing)
    Scaffold(modifier = modifier, containerColor = cc.novelia.app.ui.theme.pageContainerColor(),
        contentColor = MaterialTheme.colorScheme.onBackground, topBar = {
        AppTopBar(title = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("发现", maxLines = 1)
                Surface(onClick = {
                    if(editing) { focus.requestFocus(); keyboard?.show() } else onEditingChange(true)
                }, modifier = Modifier.weight(1f).testTag("discover-search-bar")
                        .semantics { stateDescription = if(editing) "正在编辑搜索" else "当前搜索" },
                    shape = appControlShape(DefaultShapes.extraLarge), color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = monochromeBorder()) {
                    Row(Modifier.heightIn(min = 48.dp).padding(start = 12.dp, end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        // 间距随图标一起收放，切换输入控件时文字起点保持连续。
                        SearchAdornment(!editing, reducedMotion, Alignment.End) {
                            Icon(Icons.Outlined.Search, null, Modifier.padding(end = 8.dp).size(20.dp))
                        }
                        if(editing) {
                            LaunchedEffect(query) {
                                query.edit { selection = TextRange(length) }
                                focus.requestFocus()
                                keyboard?.show()
                            }
                            DiscoverSearchInput(query, ::submit,
                                Modifier.weight(1f).focusRequester(focus).testTag("discover-search-input"))
                        } else Text(submitted.ifBlank { "搜索小说" }, Modifier.weight(1f).testTag("discover-search-label"),
                            style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        SearchAdornment(editing, reducedMotion, Alignment.Start) {
                            // 退场时立即停止响应，避免重复提交或误清空草稿。
                            Row(Modifier.padding(start = 8.dp).then(if(editing) Modifier else Modifier.clearAndSetSemantics {}),
                                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                searchClearIcon(query.text, { query.clearText() },
                                    Modifier.testTag("discover-search-clear"), enabled = editing, compact = true)?.invoke()
                                AppIconButton(onClick = ::submit, enabled = editing, modifier = Modifier.size(40.dp)) {
                                    Icon(Icons.AutoMirrored.Outlined.ArrowForward, "搜索", Modifier.size(20.dp))
                                }
                            }
                        }
                    }
                }
            }
        }, actions = {
            // 动画动作区宽度，使标题栏重新测量时搜索框同步伸缩。
            Row(if(reducedMotion) Modifier else Modifier.animateContentSize(
                tween(AppMotion.Panel, easing = FastOutSlowInEasing)),
                verticalAlignment = Alignment.CenterVertically, content = actions)
        })
    }) { padding ->
        // 只监听结果区，输入及筛选弹层中的滚动不会结束编辑。
        Box(Modifier.fillMaxSize().padding(padding).nestedScroll(scrollCollapse)) {
            content { direction -> if(direction > 0) finishEditing() }
        }
    }
}

@Composable
private fun SearchAdornment(visible: Boolean, reducedMotion: Boolean, edge: Alignment.Horizontal,
    content: @Composable () -> Unit) {
    if(reducedMotion) {
        if(visible) content()
        return
    }
    AnimatedVisibility(visible,
        enter = expandHorizontally(tween(AppMotion.Standard), expandFrom = edge) + fadeIn(tween(AppMotion.Standard)),
        exit = shrinkHorizontally(tween(AppMotion.Standard), shrinkTowards = edge) + fadeOut(tween(AppMotion.Standard))
    ) { content() }
}
