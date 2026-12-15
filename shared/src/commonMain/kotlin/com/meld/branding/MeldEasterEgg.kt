package com.meld.branding

import androidx.compose.runtime.Composable

/** Wraps the version shown in About. Omar Music has no hidden icon to unlock, so the version is not tappable. */
@Composable
fun MeldVersionEasterEgg(content: @Composable () -> Unit) {
    content()
}
