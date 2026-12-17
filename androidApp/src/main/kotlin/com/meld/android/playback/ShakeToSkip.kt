package com.meld.android.playback

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.runtime.snapshotFlow
import com.metrolist.shared.settings.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Omar Music: a firm shake of the phone skips to the next song, with a short tick to confirm it.
 *
 * The accelerometer is listened to only while the setting is on and music is playing. A shake is half a second in
 * which most readings are well above gravity, so walking or a bump in a pocket does not count; after a skip, shakes
 * are ignored for [COOLDOWN_NS].
 */
internal object ShakeToSkip {
    fun start(
        context: Context,
        scope: CoroutineScope,
        isPlaying: StateFlow<Boolean>,
        skip: () -> Unit,
    ) {
        val sensors = context.getSystemService(SensorManager::class.java) ?: return
        val accelerometer = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        scope.launch {
            combine(snapshotFlow { Settings.shared.meldShakeToSkip }, isPlaying) { enabled, playing -> enabled && playing }
                .distinctUntilChanged()
                .collectLatest { listen ->
                    if (!listen) return@collectLatest
                    val detector =
                        ShakeDetector {
                            skip()
                            context.tick()
                        }
                    sensors.registerListener(detector, accelerometer, SensorManager.SENSOR_DELAY_GAME)
                    try {
                        awaitCancellation()
                    } finally {
                        sensors.unregisterListener(detector)
                    }
                }
        }
    }

    private class ShakeDetector(
        private val onShake: () -> Unit,
    ) : SensorEventListener {
        private val times = ArrayDeque<Long>()
        private val strong = ArrayDeque<Boolean>()
        private var strongCount = 0
        private var lastShake = 0L

        override fun onSensorChanged(event: SensorEvent) {
            val (x, y, z) = event.values
            val now = event.timestamp
            val isStrong = x * x + y * y + z * z > THRESHOLD * THRESHOLD
            times.addLast(now)
            strong.addLast(isStrong)
            if (isStrong) strongCount++
            while (times.isNotEmpty() && now - times.first() > WINDOW_NS) {
                times.removeFirst()
                if (strong.removeFirst()) strongCount--
            }
            val span = now - times.first()
            if (times.size >= MIN_SAMPLES && span >= WINDOW_NS / 2 && strongCount * 4 >= times.size * 3 &&
                now - lastShake > COOLDOWN_NS
            ) {
                lastShake = now
                times.clear()
                strong.clear()
                strongCount = 0
                onShake()
            }
        }

        override fun onAccuracyChanged(
            sensor: Sensor,
            accuracy: Int,
        ) = Unit
    }

    private fun Context.tick() {
        val vibrator =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Vibrator::class.java)
            } ?: return
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> {
                vibrator.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
            }

            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O -> {
                vibrator.vibrate(VibrationEffect.createOneShot(TICK_MS, VibrationEffect.DEFAULT_AMPLITUDE))
            }
        }
    }

    // In m/s²: gravity alone is about 9.8.
    private const val THRESHOLD = 14f
    private const val WINDOW_NS = 500_000_000L
    private const val MIN_SAMPLES = 6
    private const val COOLDOWN_NS = 1_500_000_000L
    private const val TICK_MS = 20L
}
