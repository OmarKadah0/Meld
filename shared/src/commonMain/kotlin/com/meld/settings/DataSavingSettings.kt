package com.meld.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.meld.network.DataSaver
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.audio_quality_auto
import com.metrolist.shared.generated.resources.audio_quality_high
import com.metrolist.shared.generated.resources.audio_quality_low
import com.metrolist.shared.generated.resources.meld_data_saving
import com.metrolist.shared.generated.resources.meld_data_saving_description
import com.metrolist.shared.generated.resources.meld_data_usage_mobile
import com.metrolist.shared.generated.resources.meld_data_usage_reset
import com.metrolist.shared.generated.resources.meld_data_usage_reset_confirm
import com.metrolist.shared.generated.resources.meld_data_usage_reset_description
import com.metrolist.shared.generated.resources.meld_data_usage_this_month
import com.metrolist.shared.generated.resources.meld_data_usage_wifi
import com.metrolist.shared.generated.resources.meld_downloads_wifi_only
import com.metrolist.shared.generated.resources.meld_downloads_wifi_only_description
import com.metrolist.shared.generated.resources.meld_mobile_audio_quality
import com.metrolist.shared.generated.resources.meld_mobile_audio_quality_description
import com.metrolist.shared.generated.resources.meld_mobile_small_artwork
import com.metrolist.shared.generated.resources.meld_mobile_small_artwork_description
import com.metrolist.shared.generated.resources.meld_mobile_video
import com.metrolist.shared.generated.resources.meld_on_mobile_data
import com.metrolist.shared.generated.resources.meld_same_as_wifi
import com.metrolist.shared.generated.resources.meld_video_audio_only
import com.metrolist.shared.generated.resources.music_video_quality_resolution
import com.metrolist.shared.settings.MusicVideoQuality
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.ui.icons.MetrolistIcons
import com.metrolist.shared.ui.settings.SettingsChoice
import com.metrolist.shared.ui.settings.SettingsPageId
import com.metrolist.shared.ui.settings.SettingsPlatform
import com.metrolist.shared.ui.settings.SettingsTone
import com.metrolist.shared.ui.settings.SettingsUiRegistryBuilder
import com.metrolist.shared.ui.settings.SharedSettingsHost
import com.metrolist.shared.ui.utils.rememberFileSizeFormatter
import org.jetbrains.compose.resources.stringResource

/**
 * Omar Music: the data saving page. What the app used this month on mobile data and on Wi-Fi, and what it does
 * differently on mobile data. Android only, where the app knows whether the network is metered.
 */
@Composable
internal fun SettingsUiRegistryBuilder.registerMeldDataSaving(host: SharedSettingsHost): SettingsPageId? {
    if (host.platform != SettingsPlatform.ANDROID) return null
    val settings = Settings.shared
    val size = rememberFileSizeFormatter()
    val same = SettingsChoice(DataSaver.SAME, stringResource(Res.string.meld_same_as_wifi))
    val audioChoices =
        listOf(
            same,
            SettingsChoice("LOW", stringResource(Res.string.audio_quality_low)),
            SettingsChoice("AUTO", stringResource(Res.string.audio_quality_auto)),
            SettingsChoice("HIGH", stringResource(Res.string.audio_quality_high)),
        )
    val videoChoices =
        listOf(
            same,
            SettingsChoice(MusicVideoQuality.P720.name, stringResource(Res.string.music_video_quality_resolution, "720")),
            SettingsChoice(MusicVideoQuality.P480.name, stringResource(Res.string.music_video_quality_resolution, "480")),
            SettingsChoice(DataSaver.OFF, stringResource(Res.string.meld_video_audio_only)),
        )
    page(
        id = SettingsPageId.DATA_SAVING,
        title = stringResource(Res.string.meld_data_saving),
        subtitle = stringResource(Res.string.meld_data_saving_description),
        icon = MetrolistIcons.Outlined.SsidChart,
        tone = SettingsTone.GREEN,
    ) {
        group("meldDataUsage", stringResource(Res.string.meld_data_usage_this_month)) {
            custom(id = "meldDataUsageMeter", title = stringResource(Res.string.meld_data_usage_this_month)) {
                DataUsageMeter(settings.meldDataUsageMobile, settings.meldDataUsageWifi, size)
            }
            action(
                id = "meldDataUsageReset",
                title = stringResource(Res.string.meld_data_usage_reset),
                description = stringResource(Res.string.meld_data_usage_reset_description),
                confirmationMessage = stringResource(Res.string.meld_data_usage_reset_confirm),
            ) {
                settings.meldDataUsageMobile = 0L
                settings.meldDataUsageWifi = 0L
            }
        }
        group("meldMobileData", stringResource(Res.string.meld_on_mobile_data)) {
            choice(
                id = "meldMobileAudioQuality",
                title = stringResource(Res.string.meld_mobile_audio_quality),
                description = stringResource(Res.string.meld_mobile_audio_quality_description),
                valueLabel = audioChoices.firstOrNull { it.id == settings.meldMobileAudioQuality }?.label,
                choices = audioChoices,
                selectedChoiceId = settings.meldMobileAudioQuality,
            ) { settings.meldMobileAudioQuality = it }
            choice(
                id = "meldMobileVideo",
                title = stringResource(Res.string.meld_mobile_video),
                valueLabel = videoChoices.firstOrNull { it.id == settings.meldMobileVideo }?.label,
                choices = videoChoices,
                selectedChoiceId = settings.meldMobileVideo,
            ) { settings.meldMobileVideo = it }
            switch(
                id = "meldDownloadsWifiOnly",
                title = stringResource(Res.string.meld_downloads_wifi_only),
                description = stringResource(Res.string.meld_downloads_wifi_only_description),
                checked = settings.meldDownloadsWifiOnly,
            ) { settings.meldDownloadsWifiOnly = it }
            switch(
                id = "meldMobileSmallArtwork",
                title = stringResource(Res.string.meld_mobile_small_artwork),
                description = stringResource(Res.string.meld_mobile_small_artwork_description),
                checked = settings.meldMobileSmallArtwork,
            ) { settings.meldMobileSmallArtwork = it }
        }
    }
    return SettingsPageId.DATA_SAVING
}

/** This month's data as one bar split between mobile data and Wi-Fi, with the two amounts under it. */
@Composable
private fun DataUsageMeter(
    mobile: Long,
    wifi: Long,
    size: (Long) -> String,
) {
    val mobileColor = MaterialTheme.colorScheme.tertiary
    val wifiColor = MaterialTheme.colorScheme.primary
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                stringResource(Res.string.meld_data_usage_this_month),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            Text(size(mobile + wifi), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
        }
        Row(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp))) {
            if (mobile + wifi == 0L) {
                Box(Modifier.weight(1f).height(10.dp).background(MaterialTheme.colorScheme.surfaceVariant))
            } else {
                if (mobile > 0) Box(Modifier.weight(mobile.toFloat()).height(10.dp).background(mobileColor))
                if (mobile > 0 && wifi > 0) Spacer(Modifier.width(2.dp))
                if (wifi > 0) Box(Modifier.weight(wifi.toFloat()).height(10.dp).background(wifiColor))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            UsageLegend(mobileColor, stringResource(Res.string.meld_data_usage_mobile), size(mobile), Modifier.weight(1f))
            UsageLegend(wifiColor, stringResource(Res.string.meld_data_usage_wifi), size(wifi), Modifier.weight(1f))
        }
    }
}

@Composable
private fun UsageLegend(
    color: Color,
    label: String,
    amount: String,
    modifier: Modifier,
) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
        Column {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(amount, style = MaterialTheme.typography.titleSmall)
        }
    }
}
