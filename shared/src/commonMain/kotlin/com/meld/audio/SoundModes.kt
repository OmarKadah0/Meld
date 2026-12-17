package com.meld.audio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.meld_karaoke
import com.metrolist.shared.generated.resources.meld_mode_concert
import com.metrolist.shared.generated.resources.meld_mode_nightcore
import com.metrolist.shared.generated.resources.meld_mode_normal
import com.metrolist.shared.generated.resources.meld_mode_slowed_reverb
import com.metrolist.shared.generated.resources.meld_sound_modes
import com.metrolist.shared.settings.Settings
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs

/** Omar Music: one tap for a whole sound, made of the player's speed and pitch and the voice effects. */
enum class SoundMode(
    val label: StringResource,
    val speed: Float,
    val pitch: Float,
    val reverb: Float,
    val room: Float,
    val karaoke: Boolean,
) {
    NORMAL(Res.string.meld_mode_normal, 1f, 1f, 0f, 0.6f, false),

    // Slower and lower with a long tail, the way "slowed + reverb" edits sound.
    SLOWED_REVERB(Res.string.meld_mode_slowed_reverb, 0.85f, 0.85f, 0.45f, 0.9f, false),

    // Faster and higher.
    NIGHTCORE(Res.string.meld_mode_nightcore, 1.2f, 1.2f, 0f, 0.6f, false),
    CONCERT(Res.string.meld_mode_concert, 1f, 1f, 0.35f, 1f, false),
    KARAOKE(Res.string.meld_karaoke, 1f, 1f, 0.2f, 0.6f, true),
    ;

    fun matches(
        speed: Float,
        pitch: Float,
    ): Boolean {
        val settings = Settings.shared
        return abs(speed - this.speed) < EPSILON &&
            abs(pitch - this.pitch) < EPSILON &&
            abs(settings.meldReverbAmount - reverb) < EPSILON &&
            settings.meldKaraokeEnabled == karaoke
    }
}

/**
 * The sound modes as a row of chips. The player's own speed and pitch callbacks are used, so the change goes
 * through the same path as the speed and pitch sliders.
 */
@Composable
fun SoundModeChips(
    speed: Float,
    pitch: Float,
    onSpeedChange: (Float) -> Unit,
    onPitchChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth()) {
        Text(stringResource(Res.string.meld_sound_modes), style = MaterialTheme.typography.titleMedium)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(SoundMode.entries, key = { it.name }) { mode ->
                FilterChip(
                    selected = mode.matches(speed, pitch),
                    onClick = {
                        val settings = Settings.shared
                        settings.meldReverbAmount = mode.reverb
                        settings.meldReverbRoom = mode.room
                        settings.meldKaraokeEnabled = mode.karaoke
                        onSpeedChange(mode.speed)
                        onPitchChange(mode.pitch)
                    },
                    label = { Text(stringResource(mode.label)) },
                )
            }
        }
    }
}

private const val EPSILON = 0.01f
