package cc.novelia.app.ui.navigation

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import cc.novelia.app.ui.theme.AppMotion
import cc.novelia.app.ui.theme.appReducedMotion
import cc.novelia.app.ui.theme.appShape
import cc.novelia.app.data.model.SquareCornerTarget
import cc.novelia.app.ui.theme.useSquareCorners
import cc.novelia.app.ui.theme.ThemeBar
import cc.novelia.app.ui.theme.isMonochromeTheme
import cc.novelia.app.ui.theme.monochromeDivider
import cc.novelia.app.ui.theme.pageContainerColor
import cc.novelia.app.ui.theme.themeBarBackground

/** 根页面内的选择操作栏接管手机底部导航，不影响其他路由或平板侧栏。 */
internal val LocalRootSelectionMode = staticCompositionLocalOf<(Boolean) -> Unit> { {} }

private val LocalRootNavigationPadding = compositionLocalOf<PaddingValues> { PaddingValues(0.dp) }

/** 导航栏在转场容器之外绘制。先测量栏位，再为仍在转场的根页面保留相同的空间。 */
@Composable
internal fun RootNavigationLayout(
    route: String?,
    onNavigate: (String) -> Unit,
    hideBottomNavigation: Boolean = false,
    modifier: Modifier = Modifier,
    content: @Composable (barHeight: Dp, railWidth: Dp) -> Unit,
) {
    val tab = route?.substringBefore('?')
    val isRoot = rootTabs.any { it.first == tab }
    SubcomposeLayout(modifier.fillMaxSize()) { constraints ->
        val wide = constraints.maxWidth >= 600.dp.roundToPx()
        val compactRail = constraints.maxHeight < 480.dp.roundToPx()
        val navigation = subcompose("navigation") { RootNavigation(tab, onNavigate, wide, compactRail) }
            .single().measure(constraints.copy(minWidth = 0, minHeight = 0))
        val barHeight = if(wide) 0.dp else navigation.height.toDp()
        val railWidth = if(wide) navigation.width.toDp() else 0.dp
        val showNavigation = isRoot && (wide || !hideBottomNavigation)
        val pages = subcompose("pages") {
            CompositionLocalProvider(LocalRootNavigationPadding provides PaddingValues(start = railWidth, bottom = barHeight)) {
                Box(Modifier.fillMaxSize()) { content(if(showNavigation) barHeight else 0.dp, if(showNavigation) railWidth else 0.dp) }
            }
        }.single().measure(constraints)
        layout(pages.width, pages.height) {
            pages.placeRelative(0, 0)
            if(showNavigation) navigation.placeRelative(0, if(wide) 0 else pages.height - navigation.height)
        }
    }
}

@Composable
internal fun RootDestinationLayout(hideBottomNavigation: Boolean = false, content: @Composable () -> Unit) {
    val padding = LocalRootNavigationPadding.current
    val bottom = PaddingValues(bottom = if(hideBottomNavigation) 0.dp else padding.calculateBottomPadding())
    val rail = PaddingValues(start = padding.calculateStartPadding(LocalLayoutDirection.current))
    Box(Modifier.fillMaxSize().padding(rail).padding(bottom).consumeWindowInsets(bottom)
        .clipToBounds().background(pageContainerColor())) { content() }
}

private val rootTabs = listOf(
    Triple("shelf", "书架", Icons.Outlined.CollectionsBookmark),
    Triple("discover", "发现", Icons.Outlined.Explore),
    Triple("community", "社区", Icons.Outlined.Forum),
    Triple("profile", "我的", Icons.Outlined.PersonOutline),
)

@Composable private fun RootNavigation(route: String?, onNavigate: (String) -> Unit, wide: Boolean, compactRail: Boolean) {
    val colors = MaterialTheme.colorScheme
    val monochrome = isMonochromeTheme()
    if(wide) {
        val staticItem = appReducedMotion() || useSquareCorners(SquareCornerTarget.Navigation)
        val bar = themeBarBackground(ThemeBar.Bottom, NavigationRailDefaults.ContainerColor)
        val itemColors = if(monochrome) NavigationRailItemDefaults.colors(selectedIconColor = colors.onPrimary,
            indicatorColor = colors.primary) else NavigationRailItemDefaults.colors()
        NavigationRail(containerColor = bar.color, contentColor = colors.onSurface,
            modifier = bar.modifier.monochromeDivider(vertical = true).testTag("root-navigation")) {
            Spacer(Modifier.height(if(compactRail) 12.dp else 40.dp))
            rootTabs.forEach { (target, label, icon) ->
                val selected = route == target
                if(staticItem) RootNavigationItem(selected, { if(!selected) onNavigate(target) },
                    icon, label, Modifier.width(80.dp), showLabel = !compactRail)
                else NavigationRailItem(selected, { if(!selected) onNavigate(target) },
                    { NavigationIcon(icon, label, selected) }, colors = itemColors,
                    label = if(compactRail) null else { { NavigationLabel(label, monochrome && selected) } })
            }
        }
    } else {
        val bar = themeBarBackground(ThemeBar.Bottom, NavigationBarDefaults.containerColor)
        NavigationBar(containerColor = bar.color, contentColor = colors.onSurface,
            modifier = bar.modifier.monochromeDivider(atTop = true).testTag("root-navigation")) {
            val index = rootTabs.indexOfFirst { it.first == route }
            if(appReducedMotion() || index < 0) {
                rootTabs.forEach { (target, label, icon) ->
                    val selected = route == target
                    RootNavigationItem(selected, { if(!selected) onNavigate(target) }, icon, label, Modifier.weight(1f))
                }
            } else {
                SlidingBottomTabs(index, onNavigate)
            }
        }
    }
}

/** 只在根标签之间移动，进出二级页面时按当前路由直接建立位置。 */
@Composable private fun SlidingBottomTabs(index: Int, onNavigate: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val monochrome = isMonochromeTheme()
    val square = useSquareCorners(SquareCornerTarget.Navigation)
    val indicator = if(monochrome) colors.primary else colors.secondaryContainer
    val gap = 8.dp
    var position by remember { mutableFloatStateOf(index.toFloat()) }
    var stretch by remember { mutableFloatStateOf(1f) }
    LaunchedEffect(index) {
        val start = position
        val width = stretch
        if(start == index.toFloat() && width == 1f) return@LaunchedEffect
        // 快速连点时从当前帧继续，选中语义和点击区域始终跟随导航栈。
        animate(0f, 1f, animationSpec = tween(365, easing = CubicBezierEasing(.38f, 0f, .18f, 1f))) { t, _ ->
            position = start + (index - start) * t
            stretch = 1f + (width - 1f) * (1f - t) + 1.28f * t * (1f - t)
        }
    }
    Row(Modifier.fillMaxWidth().drawBehind {
        val spacing = gap.roundToPx()
        val step = (size.width + spacing) / rootTabs.size
        val center = (position + .5f) * step - spacing / 2f
        val x = if(layoutDirection == LayoutDirection.Ltr) center else size.width - center
        val width = minOf((if(square) 64.dp else 56.dp).toPx() * stretch, step)
        val height = 32.dp.toPx()
        drawRoundRect(indicator, Offset(x - width / 2f, 12.dp.toPx()), Size(width, height),
            if(square) CornerRadius.Zero else CornerRadius(height / 2f))
    }, horizontalArrangement = Arrangement.spacedBy(gap)) {
        rootTabs.forEachIndexed { i, (target, label, icon) ->
            val selected = index == i
            // 黑白模式的白色图标跟随黑色底片，避免滑动期间白底上的图标消失。
            val covered by remember { derivedStateOf { abs(i - position) < .26f } }
            RootNavigationItem(selected, { if(!selected) onNavigate(target) }, icon, label, Modifier.weight(1f),
                sharedIndicator = true, highlighted = if(monochrome) covered else selected)
        }
    }
}

/** 滑动指示器由整行绘制，静态项和紧凑侧栏则在图标后直接绘制选中底色。 */
@Composable private fun RootNavigationItem(
    selected: Boolean, onClick: () -> Unit, icon: ImageVector, label: String,
    modifier: Modifier = Modifier, showLabel: Boolean = true,
    sharedIndicator: Boolean = false, highlighted: Boolean = selected,
) {
    val colors = MaterialTheme.colorScheme
    val monochrome = isMonochromeTheme()
    val indicator = if(monochrome) colors.primary else colors.secondaryContainer
    val iconColor = when {
        !highlighted -> colors.onSurfaceVariant
        monochrome -> colors.onPrimary
        else -> colors.onSecondaryContainer
    }
    Column(modifier.heightIn(min = if(showLabel) 80.dp else 56.dp)
        .selectable(selected, role = Role.Tab, onClick = onClick).padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(64.dp, 32.dp).background(if(selected && !sharedIndicator) indicator else Color.Transparent,
            appShape(CircleShape, SquareCornerTarget.Navigation)),
            contentAlignment = Alignment.Center) {
            CompositionLocalProvider(LocalContentColor provides iconColor) {
                NavigationIcon(icon, label, selected, bounce = sharedIndicator)
            }
        }
        if(showLabel) Text(label, color = if(selected) colors.onSurface else colors.onSurfaceVariant,
            fontWeight = if(monochrome && selected) FontWeight.Bold else null,
            style = MaterialTheme.typography.labelMedium)
    }
}

@Composable private fun NavigationLabel(label: String, emphasized: Boolean) {
    Text(label, fontWeight = if(emphasized) FontWeight.Bold else null)
}

@Composable private fun NavigationIcon(icon: ImageVector, label: String, selected: Boolean, bounce: Boolean = false) {
    if(appReducedMotion()) {
        Icon(icon, label)
        return
    }
    val emphasis = animateFloatAsState(
        targetValue = if(selected) 1f else 0f,
        animationSpec = if(bounce && selected) keyframes {
            durationMillis = 300
            1.8f at 170 using FastOutSlowInEasing
        } else tween(AppMotion.Release, easing = FastOutSlowInEasing),
        label = "navigation selection",
    )
    Icon(icon, label, Modifier.graphicsLayer {
        val scale = 1f + .08f * emphasis.value
        scaleX = scale
        scaleY = scale
        if(bounce) translationY = -2.dp.toPx() * (emphasis.value - 1f).coerceAtLeast(0f)
    })
}
