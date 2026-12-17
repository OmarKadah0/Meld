package com.meld.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

/**
 * Omar Music's dark theme: the page sits close to black, which suits OLED screens and lets artwork stand out,
 * while each container step (cards, chips, sheets, menus) keeps most of its tinted lift, so the layout still reads.
 * Text and accent colours are left as the palette made them.
 */
fun ColorScheme.deepDark(): ColorScheme =
    copy(
        background = lerp(Color.Black, background, PAGE),
        surface = lerp(Color.Black, surface, PAGE),
        surfaceDim = lerp(Color.Black, surfaceDim, PAGE),
        surfaceContainerLowest = lerp(Color.Black, surfaceContainerLowest, PAGE),
        surfaceContainerLow = lerp(Color.Black, surfaceContainerLow, 0.7f),
        surfaceContainer = lerp(Color.Black, surfaceContainer, 0.78f),
        surfaceContainerHigh = lerp(Color.Black, surfaceContainerHigh, 0.85f),
        surfaceContainerHighest = lerp(Color.Black, surfaceContainerHighest, 0.9f),
    )

private const val PAGE = 0.55f
