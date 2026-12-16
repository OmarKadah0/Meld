package com.meld.glass

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

@Composable
actual fun SheetWindowBlur(amount: Float) = Unit

@Composable
actual fun glassSheetColor(color: Color): Color = color
