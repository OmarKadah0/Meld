package com.meld.glass

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Omar Music: sheets open in their own window, so the glass of the main window cannot see behind them.
 * Where the platform blurs what lies behind a window, the sheet's window blurs the app by [amount] (0..1,
 * following the scrim) and the sheet itself becomes see-through, which gives sheets the same glass look.
 * Called inside the sheet's window.
 */
@Composable
expect fun SheetWindowBlur(amount: Float)

/** [color] made see-through when [SheetWindowBlur] can blur behind the sheet, else [color] unchanged. */
@Composable
expect fun glassSheetColor(color: Color): Color
