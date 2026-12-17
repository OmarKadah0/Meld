package com.metrolist.android.playback

import com.meld.network.DataSaver
import com.metrolist.innertubex.extraction.AudioQuality
import com.metrolist.shared.settings.Settings

internal fun playbackAudioQuality(): AudioQuality = audioQuality(DataSaver.audioQuality(Settings.shared.audioQuality))

// A download is kept, so it is made at the quality chosen for every network, not the one for mobile data.
internal fun downloadAudioQuality(): AudioQuality = audioQuality(Settings.shared.audioQuality)

private fun audioQuality(name: String): AudioQuality =
    try {
        AudioQuality.valueOf(name)
    } catch (_: IllegalArgumentException) {
        AudioQuality.AUTO
    }
