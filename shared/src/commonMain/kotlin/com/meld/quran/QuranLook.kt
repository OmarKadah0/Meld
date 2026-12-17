package com.meld.quran

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.settings.Settings
import kotlin.math.ceil

private val Gold = Color(0xFFD9B95C)
private val DeepGold = Color(0xFF8A6A12)
private val Emerald = Color(0xFF0E5A43)

/** Whether the app wears its Islamic look now: a recitation is the current item and the look is on. */
@Composable
fun rememberQuranThemeActive(): Boolean {
    val playing by QuranMode.playing.collectAsState()
    return playing && Settings.shared.meldQuranTheme
}

/**
 * Omar Music: the colors of the app while a recitation plays, emerald green with gold, on the base scheme. Pure black
 * keeps its black surfaces and takes only the accents.
 */
fun ColorScheme.quran(
    dark: Boolean,
    pureBlack: Boolean = false,
): ColorScheme {
    val accents =
        if (dark) {
            copy(
                primary = Color(0xFFE2C275),
                onPrimary = Color(0xFF3A2C00),
                primaryContainer = Color(0xFF4A3B10),
                onPrimaryContainer = Color(0xFFF6E3A8),
                inversePrimary = Color(0xFF7A5F12),
                secondary = Color(0xFF7FD4B0),
                onSecondary = Color(0xFF003825),
                secondaryContainer = Color(0xFF0F5B42),
                onSecondaryContainer = Color(0xFFA8F0CF),
                tertiary = Color(0xFF7CC7D9),
                onTertiary = Color(0xFF003641),
                tertiaryContainer = Color(0xFF0E4D5C),
                onTertiaryContainer = Color(0xFFB6EAF7),
                surfaceTint = Color(0xFFE2C275),
            )
        } else {
            copy(
                primary = DeepGold,
                onPrimary = Color.White,
                primaryContainer = Color(0xFFF7E6B0),
                onPrimaryContainer = Color(0xFF2B1F00),
                inversePrimary = Color(0xFFE2C275),
                secondary = Color(0xFF0F6B4E),
                onSecondary = Color.White,
                secondaryContainer = Color(0xFFB4F0D4),
                onSecondaryContainer = Color(0xFF002116),
                tertiary = Color(0xFF12697D),
                onTertiary = Color.White,
                tertiaryContainer = Color(0xFFBDEBF6),
                onTertiaryContainer = Color(0xFF001F27),
                surfaceTint = DeepGold,
            )
        }
    if (pureBlack) return accents
    return if (dark) {
        accents.copy(
            background = Color(0xFF06140F),
            onBackground = Color(0xFFE6EFE9),
            surface = Color(0xFF06140F),
            onSurface = Color(0xFFE6EFE9),
            surfaceVariant = Color(0xFF1C3A30),
            onSurfaceVariant = Color(0xFFB6CBC0),
            surfaceDim = Color(0xFF06140F),
            surfaceBright = Color(0xFF1E3B31),
            surfaceContainerLowest = Color(0xFF030C09),
            surfaceContainerLow = Color(0xFF0A1B15),
            surfaceContainer = Color(0xFF0E221B),
            surfaceContainerHigh = Color(0xFF132A22),
            surfaceContainerHighest = Color(0xFF18332A),
            inverseSurface = Color(0xFFE6EFE9),
            inverseOnSurface = Color(0xFF1B2B25),
            outline = Color(0xFF6E8A7E),
            outlineVariant = Color(0xFF2C4A3F),
        )
    } else {
        accents.copy(
            background = Color(0xFFFBF8EF),
            onBackground = Color(0xFF1D1C16),
            surface = Color(0xFFFBF8EF),
            onSurface = Color(0xFF1D1C16),
            surfaceVariant = Color(0xFFE6E2D3),
            onSurfaceVariant = Color(0xFF4A4739),
            surfaceDim = Color(0xFFE0DCCD),
            surfaceBright = Color(0xFFFFFDF6),
            surfaceContainerLowest = Color.White,
            surfaceContainerLow = Color(0xFFF6F2E6),
            surfaceContainer = Color(0xFFF0ECDF),
            surfaceContainerHigh = Color(0xFFEAE6D8),
            surfaceContainerHighest = Color(0xFFE4E0D2),
            inverseSurface = Color(0xFF32302A),
            inverseOnSurface = Color(0xFFF5F0E3),
            outline = Color(0xFF7B7766),
            outlineVariant = Color(0xFFCCC7B4),
        )
    }
}

/**
 * Omar Music: behind the player while a recitation plays, a green wash from the top and a lattice of eight-pointed
 * stars, the rub el hizb that marks the Quran's sections, drawn in thin gold lines. It fades in and out with the item.
 */
@Composable
fun QuranPlayerPattern(song: SongItem?) {
    val recitation = remember(song?.id, song?.title) { song != null && Quran.isQuran(song) }
    val visible = recitation && Settings.shared.meldQuranTheme
    val alpha by animateFloatAsState(if (visible) 1f else 0f, tween(700), label = "quranPattern")
    if (alpha == 0f) return
    val star = remember { Path() }
    Canvas(Modifier.fillMaxSize()) {
        drawRect(Brush.verticalGradient(0f to Emerald.copy(alpha = 0.55f * alpha), 0.6f to Color.Transparent))
        val spacing = 76.dp.toPx()
        val radius = spacing * 0.3f
        val stroke = Stroke(width = 1.dp.toPx())
        val color = Gold.copy(alpha = 0.16f * alpha)
        if (star.isEmpty) {
            star.moveTo(-radius, -radius)
            star.lineTo(radius, -radius)
            star.lineTo(radius, radius)
            star.lineTo(-radius, radius)
            star.close()
        }
        val rows = ceil(size.height / spacing).toInt() + 1
        val columns = ceil(size.width / spacing).toInt() + 1
        for (row in 0..rows) {
            for (column in 0..columns) {
                val center = Offset(column * spacing + if (row % 2 == 1) spacing / 2 else 0f, row * spacing)
                translate(center.x, center.y) {
                    drawPath(star, color, style = stroke)
                    rotate(45f, pivot = Offset.Zero) { drawPath(star, color, style = stroke) }
                    drawCircle(color, radius = radius * 0.32f, center = Offset.Zero, style = stroke)
                }
            }
        }
    }
}
