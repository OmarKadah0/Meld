package com.meld.device

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState

@Composable
actual fun rememberBackgroundPlaybackAccess(): BackgroundPlaybackAccess? {
    val context = LocalContext.current
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val resumed = lifecycleState.isAtLeast(Lifecycle.State.RESUMED)
    val allowed = remember(resumed) { context.ignoresBatteryOptimizations() }
    return BackgroundPlaybackAccess(allowed = allowed, open = { context.openBackgroundPlaybackSettings(allowed) })
}

private fun Context.ignoresBatteryOptimizations(): Boolean =
    getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(packageName) ?: true

/**
 * First asks the system to stop optimising the app's battery use. Once that is granted, HONOR and Huawei phones
 * still stop background apps from their own "App launch" list, so their screen for it comes next where the
 * phone lets other apps open it; elsewhere, and as the fallback, the app's own system settings page opens.
 */
@SuppressLint("BatteryLife")
private fun Context.openBackgroundPlaybackSettings(allowed: Boolean) {
    val candidates =
        buildList {
            if (!allowed) {
                add(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
            }
            if (Build.MANUFACTURER.equals("HONOR", ignoreCase = true) || Build.MANUFACTURER.equals("HUAWEI", ignoreCase = true)) {
                APP_LAUNCH_SCREENS.forEach { add(Intent().setComponent(it)) }
            }
            add(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
    for (intent in candidates) {
        val opened =
            runCatching {
                startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }.isSuccess
        if (opened) return
    }
}

private val APP_LAUNCH_SCREENS =
    listOf(
        ComponentName("com.hihonor.systemmanager", "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
        ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
    )
