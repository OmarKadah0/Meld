package com.meld.android.glass

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.meld.glass.GlassLight
import com.metrolist.shared.settings.Settings
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2

/**
 * Omar Music: turns the glass rim's light with the phone, like light catching real glass. The gravity sensor is
 * read only while the app is on screen and the full glass is on; small or steady changes are ignored, so a phone at
 * rest causes no redraws.
 */
suspend fun ComponentActivity.followGlassTilt() {
    val sensors = getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return
    val gravity = sensors.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
    repeatOnLifecycle(Lifecycle.State.RESUMED) {
        snapshotFlow { Settings.shared.meldGlassEnabled && !Settings.shared.meldGlassLite }.collectLatest { active ->
            if (!active) {
                GlassLight.angle = GlassLight.RESTING_ANGLE
                return@collectLatest
            }
            var smoothed = GlassLight.angle
            val listener =
                object : SensorEventListener {
                    override fun onSensorChanged(event: SensorEvent) {
                        // Roll: how far the phone leans left or right while held upright, in degrees.
                        val roll = atan2(event.values[0], event.values[1]) * DEGREES
                        val target = GlassLight.RESTING_ANGLE + roll.coerceIn(-MAX_LEAN, MAX_LEAN) * LIGHT_FOLLOW
                        smoothed += (target - smoothed) * SMOOTHING
                        if (abs(smoothed - GlassLight.angle) >= MIN_STEP) GlassLight.angle = smoothed
                    }

                    override fun onAccuracyChanged(
                        sensor: Sensor,
                        accuracy: Int,
                    ) = Unit
                }
            sensors.registerListener(listener, gravity, SensorManager.SENSOR_DELAY_GAME)
            try {
                awaitCancellation()
            } finally {
                sensors.unregisterListener(listener)
            }
        }
    }
}

private const val DEGREES = (180.0 / PI).toFloat()
private const val MAX_LEAN = 60f
private const val LIGHT_FOLLOW = 1.5f
private const val SMOOTHING = 0.15f
private const val MIN_STEP = 0.75f
