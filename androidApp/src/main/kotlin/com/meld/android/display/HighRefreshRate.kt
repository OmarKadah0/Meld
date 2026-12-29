package com.meld.android.display

import android.app.Activity
import android.os.Build
import android.view.Display
import androidx.compose.runtime.snapshotFlow
import com.metrolist.shared.settings.AndroidRefreshRateMode
import com.metrolist.shared.settings.Settings

/**
 * Omar Music: keeps the app at the screen's highest refresh rate (120 Hz on the HONOR 400 Pro) while the setting
 * is on. Phones with a "dynamic" rate, HONOR's MagicOS among them, otherwise often hold third-party apps at 60 Hz.
 * Only modes of the current resolution are considered, so the resolution the user chose is kept. A rate chosen in
 * the "Preferred refresh rate" setting wins: a display mode would override it.
 */
suspend fun Activity.followHighRefreshRate() {
    snapshotFlow {
        Settings.shared.meldHighRefreshRate && Settings.shared.androidRefreshRateMode == AndroidRefreshRateMode.SYSTEM
    }.collect(::applyHighRefreshRate)
}

private fun Activity.applyHighRefreshRate(enabled: Boolean) {
    val display = currentDisplay() ?: return
    val current = display.mode
    val modeId =
        if (enabled) {
            display.supportedModes
                .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
                .maxByOrNull { it.refreshRate }
                ?.modeId ?: 0
        } else {
            0
        }
    val attributes = window.attributes
    if (attributes.preferredDisplayModeId == modeId) return
    attributes.preferredDisplayModeId = modeId
    window.attributes = attributes
}

@Suppress("DEPRECATION")
private fun Activity.currentDisplay(): Display? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) display else windowManager.defaultDisplay
