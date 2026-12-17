package com.meld.android.audio

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.snapshotFlow
import com.metrolist.shared.settings.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch

/**
 * Omar Music: the volume boost is kept for each output on its own. A boost set for the phone's speaker comes back
 * when the speaker plays again, and a pair of headphones keeps its own level, starting at no boost the first time it
 * is used, so a loud setting for the speaker never reaches the ears.
 *
 * Bluetooth outputs are told apart by name; wired and USB headphones share one level.
 */
internal object BoostPerOutput {
    fun start(
        context: Context,
        scope: CoroutineScope,
    ) {
        val audio = context.getSystemService(AudioManager::class.java) ?: return
        var current: String? = null

        fun switchTo(output: String) {
            val previous = current
            if (output == previous) return
            current = output
            val settings = Settings.shared
            if (!settings.meldBoostPerOutput) return
            val levels = readLevels(settings.meldBoostPerOutputLevels)
            val level =
                levels[output]
                    // At start, or back on the speaker, the level in use stays; new headphones start without a boost.
                    ?: if (previous == null || output == SPEAKER) settings.meldVolumeBoostDb else 0f
            settings.meldVolumeBoostDb = level
            settings.meldBoostPerOutputLevels = writeLevels(levels + (output to level))
        }

        val callback =
            object : AudioDeviceCallback() {
                override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) = switchTo(audio.outputKey())

                override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) = switchTo(audio.outputKey())
            }
        switchTo(audio.outputKey())
        audio.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper()))
        scope.launch {
            try {
                awaitCancellation()
            } finally {
                audio.unregisterAudioDeviceCallback(callback)
            }
        }
        scope.launch {
            snapshotFlow { Settings.shared.meldVolumeBoostDb }.collect { level ->
                val settings = Settings.shared
                val output = current ?: return@collect
                if (!settings.meldBoostPerOutput) return@collect
                val levels = readLevels(settings.meldBoostPerOutputLevels)
                if (levels[output] != level) settings.meldBoostPerOutputLevels = writeLevels(levels + (output to level))
            }
        }
    }

    private fun AudioManager.outputKey(): String {
        val outputs = getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        outputs.firstOrNull { it.type in BLUETOOTH }?.let { return "bt:" + it.productName.toString().replace('\n', ' ') }
        if (outputs.any { it.type in WIRED }) return "wired"
        return SPEAKER
    }

    private fun readLevels(text: String): Map<String, Float> =
        text
            .lineSequence()
            .mapNotNull { line ->
                val cut = line.lastIndexOf(SEPARATOR)
                if (cut <= 0) return@mapNotNull null
                line.substring(cut + 1).toFloatOrNull()?.let { line.substring(0, cut) to it }
            }.toMap()

    private fun writeLevels(levels: Map<String, Float>): String = levels.entries.joinToString("\n") { "${it.key}$SEPARATOR${it.value}" }

    private const val SPEAKER = "speaker"
    private const val SEPARATOR = '\u001F'
    private val BLUETOOTH =
        setOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER)
    private val WIRED =
        setOf(
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_USB_DEVICE,
        )
}
