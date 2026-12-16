package com.meld.glass

import android.os.Build
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import kotlin.math.roundToInt

@Composable
actual fun SheetWindowBlur(amount: Float) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !glassEnabled) return
    val view = LocalView.current
    val style = GlassStyle.fromSettings()
    val blurDp = (if (style.lite) style.blurDp * LITE_WINDOW_BLUR_SCALE else style.blurDp) * WINDOW_BLUR_SCALE
    // A few steps instead of every frame: each change relays out the sheet's window.
    val stepped = (amount.coerceIn(0f, 1f) * WINDOW_BLUR_STEPS).roundToInt() / WINDOW_BLUR_STEPS.toFloat()
    val radius = (with(LocalDensity.current) { blurDp.dp.toPx() } * stepped).roundToInt()
    SideEffect {
        val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
        if (!window.windowManager.isCrossWindowBlurEnabled) return@SideEffect
        val attributes = window.attributes
        if (attributes.flags and WindowManager.LayoutParams.FLAG_BLUR_BEHIND != 0 && attributes.blurBehindRadius == radius) {
            return@SideEffect
        }
        attributes.flags = attributes.flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
        attributes.blurBehindRadius = radius
        window.attributes = attributes
    }
}

@Composable
actual fun glassSheetColor(color: Color): Color {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !glassEnabled) return color
    val windowManager = LocalContext.current.getSystemService(WindowManager::class.java) ?: return color
    if (!windowManager.isCrossWindowBlurEnabled) return color
    val tint = GlassStyle.fromSettings().tint
    return color.copy(alpha = color.alpha * (SHEET_MIN_ALPHA + (1f - SHEET_MIN_ALPHA) * tint))
}

// The whole app lies behind a sheet, so it is blurred harder than what a small floating bar covers.
private const val WINDOW_BLUR_SCALE = 2.5f
private const val LITE_WINDOW_BLUR_SCALE = 0.6f
private const val WINDOW_BLUR_STEPS = 3

// Below this the sheet's text gets hard to read over a busy screen.
private const val SHEET_MIN_ALPHA = 0.6f
