package cc.novelia.app.ui.reader

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.ui.Alignment
import cc.novelia.app.ui.components.base.HelpButton
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.model.ReaderSettings
import cc.novelia.app.ui.components.base.AppButton
import cc.novelia.app.ui.components.base.AppScrollColumn
import kotlin.math.roundToInt

@Composable internal fun ReaderAutoReadSheet(
    settings: ReaderSettings, discrete: Boolean, onDismiss: () -> Unit,
    onSettings: (ReaderSettings) -> Unit, onStart: () -> Unit,
) {
    var speed by remember { mutableFloatStateOf(settings.resolvedAutoReadSpeed) }
    var interval by remember { mutableFloatStateOf(settings.resolvedAutoReadIntervalSeconds.toFloat()) }
    ReaderSheet(onDismissRequest = onDismiss) {
        AppScrollColumn(contentModifier = Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(if(discrete) "自动阅读 · 翻页" else "自动阅读 · 滚动", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                HelpButton("自动阅读说明", "到章末后自动接续下一章。轻触正文、打开菜单、切到后台、离开阅读器或开始朗读都会暂停自动阅读。")
            }
            if(!discrete) {
                Text("滚动速度：${speed.roundToInt()} dp/秒")
                Slider(speed, { speed = it }, valueRange = 5f..80f, modifier = Modifier.testTag("reader-auto-speed"),
                    onValueChangeFinished = { onSettings(settings.copy(autoReadSpeed = speed.roundToInt().toFloat())) })
            }
            Text("${if(discrete) "每页 / 屏" else "章末"}停留：${interval.roundToInt()} 秒")
            Slider(interval, { interval = it }, valueRange = 5f..120f, steps = 22, modifier = Modifier.testTag("reader-auto-interval"),
                onValueChangeFinished = { onSettings(settings.copy(autoReadIntervalSeconds = interval.roundToInt())) })
            Text("轻触暂停 · 保持亮屏", style = MaterialTheme.typography.bodySmall)
            AppButton(onClick = {
                onSettings(settings.copy(autoReadSpeed = speed.roundToInt().toFloat(), autoReadIntervalSeconds = interval.roundToInt()))
                onStart()
            }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Outlined.PlayArrow, null)
                Spacer(Modifier.width(8.dp))
                Text("开始自动阅读")
            }
        }
    }
}
