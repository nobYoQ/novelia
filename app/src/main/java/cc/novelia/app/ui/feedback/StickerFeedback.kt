package cc.novelia.app.ui.feedback

import cc.novelia.app.ui.components.base.AppSnackbar
import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import cc.novelia.app.BuildConfig
import cc.novelia.app.data.model.DownloadEntry
import cc.novelia.app.data.model.ReaderSettings
import cc.novelia.app.data.model.readingAppearance
import cc.novelia.app.ui.downloads.DownloadStatusIcon
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.theme.AppMotion
import cc.novelia.app.ui.theme.AppInteractionMode
import cc.novelia.app.ui.theme.LocalEInkMode
import cc.novelia.app.ui.theme.LocalThemePreset
import cc.novelia.app.ui.theme.ReaderAnnotationTheme
import cc.novelia.app.ui.theme.ReaderNightTheme
import cc.novelia.app.ui.theme.appReducedMotion
import cc.novelia.app.ui.theme.readerColors
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

// 横分量是绕脚底的转角，纵分量是轻微起伏的 dp 值。
private const val SwayDuration = 800
private val emptyStickerSway = keyframes<Offset> {
    durationMillis = SwayDuration
    Offset.Zero at 0 using EaseInOut
    Offset(-3.2f, .6f) at 112 using EaseInOut
    Offset(6.9f, -2.1f) at 256 using EaseInOut
    Offset(-4.7f, -1.5f) at 416 using EaseInOut
    Offset(2.5f, -.7f) at 568 using EaseInOut
    Offset(-.85f, 0f) at 696 using EaseInOut
}

/** 默认仅播放一次事件反馈。空状态贴纸可在持续可见时偶尔轻晃。 */
@Composable
fun StickerAccent(sticker: Sticker, trigger: Any? = Unit, modifier: Modifier = Modifier, swayWhenIdle: Boolean = false) {
    val motion = stickerMotionEnabled()
    var resumed by remember { mutableStateOf(false) }
    var played by remember(sticker, trigger) { mutableStateOf(false) }
    val progress = remember(sticker, trigger) { Animatable(1f) }
    LifecycleResumeEffect(Unit) {
        resumed = true
        onPauseOrDispose { resumed = false }
    }
    // 使用本次组合的快照。导航页面已恢复时，ResumeEffect 可能先更新 resumed，
    // 再启动仍以 false 为键的旧协程；直接读取实时状态会过早标记 played，
    // 随后的重组取消动画并跳到终态，导致贴纸在真正的页面中完全不动。
    val startThisEffect = resumed && !played
    LaunchedEffect(sticker, trigger, motion, resumed) {
        progress.snapTo(1f)
        if(!startThisEffect) return@LaunchedEffect
        played = true
        if(motion) {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(if(sticker == Sticker.Sleep) AppMotion.StickerRest else AppMotion.Sticker, easing = LinearEasing))
        }
    }
    val sway = if(swayWhenIdle && motion && resumed) {
        val movement = remember(sticker, trigger) { Animatable(Offset.Zero, Offset.VectorConverter) }
        LaunchedEffect(movement) {
            // 等待期间不请求动画帧。离屏或进入后台会丢弃进度，返回后重新计时。
            delay(12_000L)
            while(true) {
                if(!progress.isRunning) movement.animateTo(Offset.Zero, emptyStickerSway)
                delay(Random.nextLong(11_000L, 15_001L) - SwayDuration)
            }
        }
        movement
    } else null
    StickerIllustration(sticker, modifier.graphicsLayer {
        val p = if(motion && resumed) progress.value else 1f
        val arc = sin(p * PI).toFloat()
        transformOrigin = TransformOrigin(.5f, .8f)
        when(sticker) {
            Sticker.Wave -> {
                // 脚底为支点，起跳后逐渐衰减的挤压与拉伸带来 Q 弹招手反馈。
                val bounce = sin(p * PI * 4).toFloat() * (1f - p) * (1f - p)
                transformOrigin = TransformOrigin(.5f, 1f)
                translationY = -kotlin.math.abs(bounce) * 12.dp.toPx()
                scaleX = 1f - bounce * .16f
                scaleY = 1f + bounce * .20f
                rotationZ = sin(p * PI * 6).toFloat() * (1f - p) * 10f
            }
            Sticker.Concerned, Sticker.Curious -> rotationZ = sin(p * PI * 4).toFloat() * (1f - p) * 5f
            Sticker.Sleep -> { scaleX = 1f + arc * .045f; scaleY = scaleX }
            else -> {
                translationY = -arc * 7.dp.toPx()
                scaleX = 1f + arc * .09f
                scaleY = scaleX
            }
        }
        if(sway?.isRunning == true) {
            transformOrigin = TransformOrigin(.5f, .88f)
            rotationZ = sway.value.x
            translationY = sway.value.y.dp.toPx()
        }
    })
}

@Composable
internal fun AboutIdentity() {
    val pack = LocalStickerPack.current
    var taps by remember { mutableIntStateOf(0) }
    var lastTap by remember { mutableLongStateOf(0L) }
    var wave by remember { mutableIntStateOf(0) }
    var waving by remember { mutableStateOf(false) }
    LaunchedEffect(wave) {
        if(wave > 0) { waving = true; delay(2400); waving = false }
    }
    Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(64.dp)) {
            if(waving) StickerAccent(Sticker.Wave, wave, Modifier.fillMaxSize().semantics { contentDescription = "${pack.companionName}互动" })
            else Icon(Icons.Outlined.AutoStories, null, Modifier.fillMaxSize(), tint = MaterialTheme.colorScheme.primary)
        }
        Text("Novelia", style = MaterialTheme.typography.headlineLarge)
        Box(Modifier.heightIn(min = 48.dp).clickable(onClickLabel = "版本信息") {
            val now = SystemClock.uptimeMillis()
            taps = if(now - lastTap < 800) taps + 1 else 1
            lastTap = now
            if(taps >= 5) { taps = 0; wave++ }
        }, contentAlignment = Alignment.CenterStart) {
            Text("Android ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.labelMedium)
        }
    }
}

internal data class StickerSnackbarVisuals(
    override val message: String,
    val sticker: Sticker,
    override val actionLabel: String? = null,
    override val withDismissAction: Boolean = true,
    override val duration: SnackbarDuration = SnackbarDuration.Short,
    val downloadComplete: Boolean = false,
) : SnackbarVisuals

/** 全局提示位于正文主题之外，阅读时复用本书的批注面板配色。 */
@Composable internal fun ReaderSnackbarHost(state: SnackbarHostState, settings: ReaderSettings) {
    val eInk = settings.eInkMode || LocalEInkMode.current
    ReaderNightTheme(settings.nightReading, eInk) {
        AppInteractionMode(eInk, eInk) {
            val colors = readerColors(settings.readingAppearance(), MaterialTheme.colorScheme, LocalThemePreset.current != null)
            ReaderAnnotationTheme(colors) { StickerSnackbarHost(state) }
        }
    }
}

@Composable internal fun StickerSnackbar(
    data: SnackbarData,
    stacked: Boolean = false,
    onAction: () -> Unit = data::performAction,
    onDismiss: () -> Unit = data::dismiss,
) {
    val visuals = data.visuals
    val leading: (@Composable () -> Unit)? = if (visuals is StickerSnackbarVisuals) ({
        // 堆叠时先测量卡片能否放下，真正显示后再播放一次贴纸或完成图标动效。
        var placed by remember(data) { mutableStateOf(!stacked) }
        Box(Modifier.size(44.dp).onPlaced { placed = true }) {
            if (placed) key(data) {
                if (visuals.downloadComplete) {
                    StickerIllustration(visuals.sticker, Modifier.fillMaxSize())
                    DownloadStatusIcon("已完成", Modifier.align(Alignment.BottomEnd).size(22.dp),
                        animateInitialCompletion = true)
                } else StickerAccent(visuals.sticker, data, Modifier.fillMaxSize())
            }
        }
    }) else null
    AppSnackbar(visuals.message, visuals.actionLabel, onAction,
        onDismiss = if (stacked || visuals.withDismissAction) onDismiss else null,
        verticalPadding = if (stacked) 4.dp else 12.dp, leading = leading)
}

@Composable internal fun SnackbarTimeout(data: SnackbarData, hasCloseButton: Boolean, onTimeout: () -> Unit) {
    val accessibility = LocalAccessibilityManager.current
    val latestTimeout by rememberUpdatedState(onTimeout)
    LaunchedEffect(data) {
        val duration = when (data.visuals.duration) {
            SnackbarDuration.Indefinite -> return@LaunchedEffect
            SnackbarDuration.Long -> 10_000L
            SnackbarDuration.Short -> 4_000L
        }
        delay(accessibility?.calculateRecommendedTimeoutMillis(duration, containsIcons = true,
            containsText = true, containsControls = data.visuals.actionLabel != null || hasCloseButton) ?: duration)
        latestTimeout()
    }
}

@Composable
fun StickerSnackbarHost(state: SnackbarHostState) {
    if(!appReducedMotion()) SnackbarHost(state) { StickerSnackbar(it) }
    else {
        val current = state.currentSnackbarData ?: return
        SnackbarTimeout(current, current.visuals.withDismissAction, current::dismiss)
        Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) { StickerSnackbar(current) }
    }
}

internal fun newlyCompletedDownloads(previous: Map<String, String>, current: List<DownloadEntry>): List<DownloadEntry> =
    current.filter { it.status == "已完成" && previous[it.id]?.let { old -> old != "已完成" } == true }

@Composable
fun ObserveDownloadCelebrations(c: AppController, route: String?) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val latestRoute by rememberUpdatedState(route)
    LaunchedEffect(c, lifecycle) {
        var previous = c.store.state.value.downloads.associate { it.id to it.status }
        c.store.state.map { it.downloads }.distinctUntilChanged().collect { entries ->
            val finished = newlyCompletedDownloads(previous, entries)
            previous = entries.associate { it.id to it.status }
            // 后台完成结果留在下载历史中，返回页面时不补播庆祝动画。
            if(finished.isNotEmpty() && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && latestRoute?.startsWith("reader/") != true) {
                c.celebrate(if(finished.size == 1) "「${finished.single().title}」下载完成" else "${finished.size} 个文件下载完成",
                    Sticker.Celebrate, actionLabel = "查看下载", downloadComplete = true) { c.go("downloads", replaceTop = true) }
            }
        }
    }
}
