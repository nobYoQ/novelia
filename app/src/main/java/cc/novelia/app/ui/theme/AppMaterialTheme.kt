package cc.novelia.app.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

/** 共用一份页面和导航栈，只过渡应用色板。静态模式中断过渡时直接使用最终色。 */
@Composable internal fun AppMaterialTheme(
    target: ColorScheme, shapes: Shapes, typography: Typography, reducedMotion: Boolean,
    content: @Composable () -> Unit,
) {
    val palette = if(reducedMotion) target else {
        var displayed by remember { mutableStateOf(target) }
        LaunchedEffect(target) {
            val start = displayed
            if(start == target) return@LaunchedEffect
            animate(0f, 1f, animationSpec = tween(380, easing = CubicBezierEasing(.3f, 0f, .15f, 1f))) { t, _ ->
                displayed = start.blendTowards(target, t)
            }
        }
        displayed
    }
    MaterialTheme(colorScheme = palette, shapes = shapes, typography = typography, content = content)
}

private fun ColorScheme.blendTowards(to: ColorScheme, t: Float): ColorScheme {
    // 黑白主题等调用方会按色板对象判断状态，首尾帧必须保留原始实例。
    if(t <= 0f) return this
    if(t >= 1f) return to
    fun mix(a: Color, b: Color) = if(a == b) a else lerp(a, b, t)
    return copy(
        primary = mix(primary, to.primary), onPrimary = mix(onPrimary, to.onPrimary),
        primaryContainer = mix(primaryContainer, to.primaryContainer), onPrimaryContainer = mix(onPrimaryContainer, to.onPrimaryContainer),
        secondary = mix(secondary, to.secondary), onSecondary = mix(onSecondary, to.onSecondary),
        secondaryContainer = mix(secondaryContainer, to.secondaryContainer), onSecondaryContainer = mix(onSecondaryContainer, to.onSecondaryContainer),
        tertiary = mix(tertiary, to.tertiary), onTertiary = mix(onTertiary, to.onTertiary),
        tertiaryContainer = mix(tertiaryContainer, to.tertiaryContainer), onTertiaryContainer = mix(onTertiaryContainer, to.onTertiaryContainer),
        error = mix(error, to.error), onError = mix(onError, to.onError),
        errorContainer = mix(errorContainer, to.errorContainer), onErrorContainer = mix(onErrorContainer, to.onErrorContainer),
        background = mix(background, to.background), onBackground = mix(onBackground, to.onBackground),
        surface = mix(surface, to.surface), onSurface = mix(onSurface, to.onSurface),
        surfaceVariant = mix(surfaceVariant, to.surfaceVariant), onSurfaceVariant = mix(onSurfaceVariant, to.onSurfaceVariant),
        surfaceTint = mix(surfaceTint, to.surfaceTint), inversePrimary = mix(inversePrimary, to.inversePrimary),
        inverseSurface = mix(inverseSurface, to.inverseSurface), inverseOnSurface = mix(inverseOnSurface, to.inverseOnSurface),
        outline = mix(outline, to.outline), outlineVariant = mix(outlineVariant, to.outlineVariant), scrim = mix(scrim, to.scrim),
        surfaceBright = mix(surfaceBright, to.surfaceBright), surfaceDim = mix(surfaceDim, to.surfaceDim),
        surfaceContainerLowest = mix(surfaceContainerLowest, to.surfaceContainerLowest),
        surfaceContainerLow = mix(surfaceContainerLow, to.surfaceContainerLow),
        surfaceContainer = mix(surfaceContainer, to.surfaceContainer),
        surfaceContainerHigh = mix(surfaceContainerHigh, to.surfaceContainerHigh),
        surfaceContainerHighest = mix(surfaceContainerHighest, to.surfaceContainerHighest),
        primaryFixed = mix(primaryFixed, to.primaryFixed), primaryFixedDim = mix(primaryFixedDim, to.primaryFixedDim),
        onPrimaryFixed = mix(onPrimaryFixed, to.onPrimaryFixed), onPrimaryFixedVariant = mix(onPrimaryFixedVariant, to.onPrimaryFixedVariant),
        secondaryFixed = mix(secondaryFixed, to.secondaryFixed), secondaryFixedDim = mix(secondaryFixedDim, to.secondaryFixedDim),
        onSecondaryFixed = mix(onSecondaryFixed, to.onSecondaryFixed), onSecondaryFixedVariant = mix(onSecondaryFixedVariant, to.onSecondaryFixedVariant),
        tertiaryFixed = mix(tertiaryFixed, to.tertiaryFixed), tertiaryFixedDim = mix(tertiaryFixedDim, to.tertiaryFixedDim),
        onTertiaryFixed = mix(onTertiaryFixed, to.onTertiaryFixed), onTertiaryFixedVariant = mix(onTertiaryFixedVariant, to.onTertiaryFixedVariant),
    )
}
