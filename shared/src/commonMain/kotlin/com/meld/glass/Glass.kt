package com.meld.glass

import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.highlight.HighlightStyle
import com.kyant.backdrop.isRenderEffectSupported
import com.kyant.backdrop.shadow.Shadow
import com.kyant.shapes.RoundedRectangularShape
import com.metrolist.shared.settings.Settings

/**
 * Omar Music's glass material: what sits under a glass surface, recorded by the screen content that the
 * surface floats over. Null where no such content is recorded, and glass surfaces then fall back to their
 * plain colour.
 */
val LocalGlassBackdrop = staticCompositionLocalOf<LayerBackdrop?> { null }

/**
 * Where the light falls on the glass rim, in degrees. The platform turns it with the phone's tilt, so the rim's
 * shine slides across the glass as the phone moves; it rests at the library's 45° otherwise.
 */
object GlassLight {
    const val RESTING_ANGLE = 45f

    var angle by mutableFloatStateOf(RESTING_ANGLE)
}

/** The glass look as the settings describe it, read once per surface per composition. */
data class GlassStyle(
    val blurDp: Float,
    /** 0..1: how strongly the rim bends what is behind it. */
    val refraction: Float,
    /** 0..1: how much of the surface's own colour lies over the blurred backdrop. */
    val tint: Float,
    /** Blur only, without the refraction shader and the rim highlight, for slower phones. */
    val lite: Boolean,
) {
    companion object {
        fun fromSettings(settings: Settings = Settings.shared): GlassStyle =
            GlassStyle(
                blurDp = settings.meldGlassBlur.coerceIn(0f, MAX_BLUR_DP),
                refraction = settings.meldGlassRefraction.coerceIn(0f, 1f),
                tint = settings.meldGlassTint.coerceIn(0f, 1f),
                lite = settings.meldGlassLite,
            )
    }
}

const val MAX_BLUR_DP = 40f

/** Whether glass surfaces are on. They need floating content to see through, so this also floats the bar. */
val glassEnabled: Boolean get() = Settings.shared.meldGlassEnabled

/**
 * Draws [backdrop] through a glass of [shape]: blurred, saturated, bent at the rim and tinted with [color].
 * Where the platform cannot blur (Android before 12), the tint alone carries the surface, so it is made
 * nearly opaque there to keep text on it readable.
 */
@Composable
fun Modifier.glassSurface(
    backdrop: Backdrop,
    shape: () -> Shape,
    color: Color,
    style: GlassStyle = GlassStyle.fromSettings(),
): Modifier {
    val density = LocalDensity.current
    val blurPx = with(density) { (if (style.lite) style.blurDp * LITE_BLUR_SCALE else style.blurDp).dp.toPx() }
    val refractionHeightPx = with(density) { (REFRACTION_HEIGHT_DP * style.refraction).dp.toPx() }
    val refractionAmountPx = with(density) { (REFRACTION_AMOUNT_DP * style.refraction).dp.toPx() }
    val tintAlpha = if (isRenderEffectSupported()) style.tint else maxOf(style.tint, NO_BLUR_MIN_TINT)
    val tint = if (color.isSpecified) color.copy(alpha = tintAlpha) else Color.Transparent
    val bends = !style.lite && style.refraction > 0f
    return drawBackdrop(
        backdrop = backdrop,
        shape = shape,
        effects = {
            vibrancy()
            blur(blurPx)
            // The lens shader only knows rounded rectangles; any other shape is blurred without it.
            if (bends && shape().bendable()) lens(refractionHeightPx, refractionAmountPx)
        },
        // Read inside the lambda, so a tilt of the phone only redraws the rim, not the whole surface.
        highlight = if (style.lite) null else ({ Highlight(style = HighlightStyle.Default(angle = GlassLight.angle)) }),
        shadow = { Shadow.Default },
        onDrawSurface = { drawRect(tint) },
    )
}

/**
 * The colour the player sheet's container starts from when collapsed. A glass mini player registers a clear
 * colour, and the container then fades in from clear instead of from the mini player's colour.
 */
fun collapsedSheetColor(
    color: Color,
    expanded: Color,
): Color = if (color.alpha == 0f) expanded.copy(alpha = 0f) else color.copy(alpha = 1f)

private fun Shape.bendable(): Boolean = this is CornerBasedShape || this is RoundedRectangularShape

private const val LITE_BLUR_SCALE = 0.6f
private const val REFRACTION_HEIGHT_DP = 14f
private const val REFRACTION_AMOUNT_DP = 30f
private const val NO_BLUR_MIN_TINT = 0.9f
