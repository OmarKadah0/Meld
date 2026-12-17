package com.meld.android.playback

import com.metrolist.shared.settings.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Omar Music: fades the sound in when playback resumes, instead of starting at full level mid-phrase.
 *
 * [gain] is one more factor of the player's output volume. A resume sets it to silence and, once the player is
 * actually playing, raises it over [FADE_MS]; a pause or stop puts it back at full level at once.
 */
internal class SmoothResume(
    private val scope: CoroutineScope,
    private val apply: () -> Unit,
) {
    var gain = 1f
        private set

    private var job: Job? = null

    /** Called just before the player is asked to play; [alreadyPlaying] says it already wanted to. */
    fun beforeResume(
        alreadyPlaying: Boolean,
        isPlaying: () -> Boolean,
    ) {
        if (alreadyPlaying || !Settings.shared.meldSmoothResume) return
        job?.cancel()
        gain = 0f
        apply()
        job =
            scope.launch {
                // Buffering can take a moment; the fade is heard only from the first sound on.
                var waited = 0L
                while (!isPlaying() && waited < WAIT_MS) {
                    delay(STEP_MS)
                    waited += STEP_MS
                }
                var elapsed = 0L
                while (elapsed < FADE_MS) {
                    val progress = elapsed.toFloat() / FADE_MS
                    // Squared, so the loudness rises evenly to the ear.
                    gain = progress * progress
                    apply()
                    delay(STEP_MS)
                    elapsed += STEP_MS
                }
                gain = 1f
                apply()
            }
    }

    fun cancel() {
        job?.cancel()
        job = null
        if (gain != 1f) {
            gain = 1f
            apply()
        }
    }

    private companion object {
        const val FADE_MS = 600L
        const val STEP_MS = 16L
        const val WAIT_MS = 5_000L
    }
}
