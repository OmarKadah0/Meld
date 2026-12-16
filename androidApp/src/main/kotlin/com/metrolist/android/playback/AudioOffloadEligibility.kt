package com.metrolist.android.playback

import com.metrolist.shared.equalizer.EqualizerConfiguration

internal data class AudioOffloadEligibility(
    val equalizer: EqualizerConfiguration,
    val normalizationGain: Float,
    val skipSilence: Boolean,
    val speed: Float,
    val pitch: Float,
    val crossfade: Boolean,
    val meterActive: Boolean,
    val audioResourceAvailable: Boolean,
    val outputFailed: Boolean = false,
    // Omar Music: karaoke, reverb, the booster, balance and mono work on PCM, which offloaded audio skips.
    val meldEffects: Boolean = false,
) {
    val canOffload: Boolean
        get() =
            audioResourceAvailable && !outputFailed &&
                equalizer.isIdentity &&
                normalizationGain <= 1f &&
                !skipSilence &&
                speed == 1f && pitch == 1f &&
                !crossfade && !meterActive && !meldEffects
}
