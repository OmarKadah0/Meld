package com.meld.device

import androidx.compose.runtime.Composable

/**
 * Omar Music: whether the system lets the app keep playing in the background, and a way to the screen that
 * allows it. Null where the platform has nothing to ask for.
 */
class BackgroundPlaybackAccess(
    /** True when battery optimisation leaves the app alone. */
    val allowed: Boolean,
    val open: () -> Unit,
)

/** Read again each time the screen comes back, so the status follows what the user changed in the system. */
@Composable
expect fun rememberBackgroundPlaybackAccess(): BackgroundPlaybackAccess?
