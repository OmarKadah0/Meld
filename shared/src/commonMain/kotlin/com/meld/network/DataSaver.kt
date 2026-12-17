package com.meld.network

import com.metrolist.shared.settings.MusicVideoQuality
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.settings.targetHeight
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Omar Music: what the app does differently on a network that is paid for by use, mobile data or a metered Wi-Fi
 * hotspot. The platform publishes whether the network in use is metered; each rule is off unless chosen in the data
 * saving settings.
 */
object DataSaver {
    const val SAME = "SAME"
    const val OFF = "OFF"

    /** The longest side, in pixels, of artwork loaded on a metered network when smaller artwork is chosen. */
    const val SMALL_ARTWORK_PX = 320

    private val meteredState = MutableStateFlow(false)
    val metered: StateFlow<Boolean> = meteredState.asStateFlow()

    fun publish(metered: Boolean) {
        meteredState.value = metered
    }

    private val onMeteredNetwork: Boolean
        get() = meteredState.value

    /** The audio quality to stream at; [chosen] is the quality chosen for every network. */
    fun audioQuality(chosen: String): String =
        Settings.shared.meldMobileAudioQuality.takeIf { onMeteredNetwork && it != SAME } ?: chosen

    fun videoAllowed(): Boolean = !(onMeteredNetwork && Settings.shared.meldMobileVideo == OFF)

    /** The video quality to stream at, never above the limit chosen for a metered network. */
    fun videoQuality(chosen: MusicVideoQuality): MusicVideoQuality {
        if (!onMeteredNetwork) return chosen
        val limit =
            when (Settings.shared.meldMobileVideo) {
                MusicVideoQuality.P720.name -> MusicVideoQuality.P720
                MusicVideoQuality.P480.name, OFF -> MusicVideoQuality.P480
                else -> return chosen
            }
        val chosenHeight = chosen.targetHeight ?: Int.MAX_VALUE
        return if (chosenHeight > (limit.targetHeight ?: Int.MAX_VALUE)) limit else chosen
    }

    fun downloadsAllowed(): Boolean = !(onMeteredNetwork && Settings.shared.meldDownloadsWifiOnly)

    /**
     * Whether a song being listened to may be kept automatically. On a metered network it is not when downloads wait
     * for Wi-Fi, or when the stream is at the lower mobile quality, which a download made from it would keep.
     */
    fun autoDownloadAllowed(): Boolean =
        !onMeteredNetwork || (!Settings.shared.meldDownloadsWifiOnly && Settings.shared.meldMobileAudioQuality == SAME)

    fun artworkLimitPx(): Int? = SMALL_ARTWORK_PX.takeIf { onMeteredNetwork && Settings.shared.meldMobileSmallArtwork }
}
