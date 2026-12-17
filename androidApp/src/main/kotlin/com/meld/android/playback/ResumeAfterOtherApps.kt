package com.meld.android.playback

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.RequiresApi
import androidx.media3.common.Player
import com.metrolist.shared.settings.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Omar Music: picks the song up where it stopped once another app is done with its sound.
 *
 * An app such as Facebook that plays a video takes audio focus for good, so the player pauses and, unlike after a
 * short interruption, never hears that the focus is free again. This watches what is playing on the phone instead:
 * after such a pause, once another app was heard and then nothing else has played for [QUIET_MS], playback resumes.
 * A play or pause of our own, a later pause for another reason, headphones that were in use going away, or
 * [GIVE_UP_MS] passing cancels it.
 */
internal object ResumeAfterOtherApps {
    @Volatile private var pausedAt = 0L

    @Volatile private var otherAppHeard = false

    @Volatile private var hadHeadphones = false

    private var audioManager: AudioManager? = null
    private var pending: Job? = null

    /** Called by the player for every change of its intent to play. */
    fun onPlayWhenReadyChanged(
        playWhenReady: Boolean,
        reason: Int,
    ) {
        if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS) {
            pausedAt = SystemClock.elapsedRealtime()
            otherAppHeard = false
            hadHeadphones = audioManager?.hasHeadphones() == true
        } else {
            cancel()
        }
    }

    /** Called for any playback command of the user's, which settles what should be playing. */
    fun cancel() {
        pausedAt = 0L
        pending?.cancel()
        pending = null
    }

    fun start(
        context: Context,
        scope: CoroutineScope,
        resume: () -> Unit,
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(AudioManager::class.java) ?: return
        audioManager = manager
        manager.registerAudioPlaybackCallback(
            object : AudioManager.AudioPlaybackCallback() {
                override fun onPlaybackConfigChanged(configs: List<AudioPlaybackConfiguration>) {
                    if (pausedAt == 0L) return
                    if (!Settings.shared.meldResumeAfterOtherApps ||
                        SystemClock.elapsedRealtime() - pausedAt > GIVE_UP_MS
                    ) {
                        cancel()
                        return
                    }
                    if (configs.anyOtherSound()) {
                        otherAppHeard = true
                        pending?.cancel()
                        pending = null
                    } else if (otherAppHeard && pending == null) {
                        pending =
                            scope.launch {
                                delay(QUIET_MS)
                                pending = null
                                if (pausedAt == 0L || manager.activePlaybackConfigurations.anyOtherSound()) return@launch
                                if (hadHeadphones && !manager.hasHeadphones()) {
                                    cancel()
                                    return@launch
                                }
                                cancel()
                                resume()
                            }
                    }
                }
            },
            Handler(Looper.getMainLooper()),
        )
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun List<AudioPlaybackConfiguration>.anyOtherSound(): Boolean =
        any { config ->
            val active = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || config.isActive
            active && config.audioAttributes.usage !in IGNORED_USAGES
        }

    private fun AudioManager.hasHeadphones(): Boolean =
        getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in HEADPHONE_TYPES }

    // Short system sounds that come and go without anyone meaning to replace the music.
    private val IGNORED_USAGES =
        setOf(
            AudioAttributes.USAGE_NOTIFICATION,
            AudioAttributes.USAGE_NOTIFICATION_EVENT,
            AudioAttributes.USAGE_ASSISTANCE_SONIFICATION,
            AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE,
        )

    private val HEADPHONE_TYPES =
        setOf(
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
        )

    // Long enough to ride over the gap between two videos in a feed.
    private const val QUIET_MS = 2_000L

    // After this long the music is not what the user is waiting for any more.
    private const val GIVE_UP_MS = 30L * 60 * 1000
}
