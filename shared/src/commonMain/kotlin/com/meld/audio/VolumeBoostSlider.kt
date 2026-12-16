package com.meld.audio

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.meld_volume_boost
import com.metrolist.shared.generated.resources.percent_symbol
import com.metrolist.shared.settings.Settings
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

/** Steps the booster moves in, as a percentage of the song's level. */
const val VOLUME_BOOST_STEP_PERCENT = 25f

/** Omar Music: the volume booster where the player's sound controls are, so it can be set while listening. */
@Composable
fun VolumeBoostSlider(modifier: Modifier = Modifier) {
    val settings = Settings.shared
    val percent = volumeBoostPercent(settings.meldVolumeBoostDb)
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(Res.string.meld_volume_boost), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Text("${percent.roundToInt()}${stringResource(Res.string.percent_symbol)}", style = MaterialTheme.typography.labelLarge)
        }
        Slider(
            value = percent,
            onValueChange = { settings.meldVolumeBoostDb = volumeBoostDb(snapVolumeBoostPercent(it)) },
            valueRange = 100f..MAX_VOLUME_BOOST_PERCENT,
            steps = ((MAX_VOLUME_BOOST_PERCENT - 100f) / VOLUME_BOOST_STEP_PERCENT).toInt() - 1,
        )
    }
}

fun snapVolumeBoostPercent(percent: Float): Float = (percent / VOLUME_BOOST_STEP_PERCENT).roundToInt() * VOLUME_BOOST_STEP_PERCENT
