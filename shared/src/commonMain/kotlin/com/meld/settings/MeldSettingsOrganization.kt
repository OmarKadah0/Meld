package com.meld.settings

import androidx.compose.runtime.Composable
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.meld_glass_display_page
import com.metrolist.shared.generated.resources.meld_glass_display_page_description
import com.metrolist.shared.generated.resources.meld_sound_effects_page
import com.metrolist.shared.generated.resources.meld_sound_effects_page_description
import com.metrolist.shared.generated.resources.settings_more_options
import com.metrolist.shared.ui.settings.SettingsPageId
import com.metrolist.shared.ui.settings.SettingsUiRegistry
import com.metrolist.shared.ui.settings.withSubpage
import org.jetbrains.compose.resources.stringResource

/**
 * Omar Music: shorter settings pages. The sound settings (normalization, volume booster, karaoke and reverb) get a
 * page of their own under the player's, and the glass and display settings one under appearance's.
 */
@Composable
internal fun SettingsUiRegistry.organizeMeldSettings(): SettingsUiRegistry {
    val moreSettings = stringResource(Res.string.settings_more_options)
    return withSubpage(
        SettingsPageId.PLAYER,
        SettingsPageId.MELD_SOUND_EFFECTS,
        stringResource(Res.string.meld_sound_effects_page),
        stringResource(Res.string.meld_sound_effects_page_description),
        moreSettings,
        groupIds = setOf("sound", "voiceEffects", "meldSound"),
    ).withSubpage(
        SettingsPageId.APPEARANCE,
        SettingsPageId.MELD_GLASS_DISPLAY,
        stringResource(Res.string.meld_glass_display_page),
        stringResource(Res.string.meld_glass_display_page_description),
        moreSettings,
        groupIds = setOf("meldDisplay", "glass"),
    )
}
