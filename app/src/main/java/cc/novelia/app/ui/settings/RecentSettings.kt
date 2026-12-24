package cc.novelia.app.ui.settings

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import cc.novelia.app.ui.account.ProfileSectionTitle
import cc.novelia.app.ui.components.base.AppActionChip
import cc.novelia.app.ui.components.base.AppText
import cc.novelia.app.ui.components.base.LocalPreferenceAction
import cc.novelia.app.ui.components.base.appHorizontalScroll

// 与全局搜索共用可用范围，忽略已移除的设置和只能在具体书籍中使用的选项。
private val globalTargets by lazy { findSettings("").associateBy { it.key } }

internal fun recentSettingTargets(keys: List<String>): List<SettingTarget> =
    keys.asSequence().mapNotNull { globalTargets[it] }.distinctBy { it.title }.take(3).toList()

/** 仅保存本机的设置标识，不保存搜索词、设置值或账号信息，也不参与资料同步。 */
internal class RecentSettings(context: Context) {
    private val preferences = context.getSharedPreferences("recent-settings", Context.MODE_PRIVATE)
    var items by mutableStateOf(recentSettingTargets(preferences.getString("keys", null)?.split(',').orEmpty()))
        private set

    fun record(key: String) {
        if(items.firstOrNull()?.key == key) return
        val next = recentSettingTargets(listOf(key) + items.map { it.key })
        if(next == items) return
        items = next
        preferences.edit { putString("keys", next.joinToString(",") { it.key }) }
    }

    fun clear() {
        items = emptyList()
        preferences.edit { remove("keys") }
    }
}

internal val LocalRecentSettings = staticCompositionLocalOf<RecentSettings?> { null }

/** 由设置行绑定稳定标识，控件仅在用户执行操作时通知，滚动或渲染不产生历史。 */
@Composable internal fun SettingActions(key: Any?, content: @Composable () -> Unit) {
    val history = LocalRecentSettings.current
    if(history == null || key !is String) {
        content()
        return
    }
    val action = remember(history, key) { { history.record(key) } }
    CompositionLocalProvider(LocalPreferenceAction provides action, content = content)
}

@Composable internal fun RecentSettingShortcuts(history: RecentSettings, onSelect: (SettingTarget) -> Unit) {
    Column(Modifier.testTag("recent-settings")) {
        ProfileSectionTitle("最近使用", "清空", history::clear)
        Row(Modifier.appHorizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            history.items.forEach { target ->
                AppActionChip(
                    onClick = { onSelect(target) },
                    label = { AppText(target.title) },
                    modifier = Modifier.testTag("recent-setting-${target.key}"),
                )
            }
        }
    }
}
