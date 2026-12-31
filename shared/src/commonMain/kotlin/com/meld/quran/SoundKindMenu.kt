package com.meld.quran

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.cancel
import com.metrolist.shared.generated.resources.meld_sound_kind
import com.metrolist.shared.generated.resources.meld_sound_kind_artist
import com.metrolist.shared.generated.resources.meld_sound_kind_automatic
import com.metrolist.shared.generated.resources.save
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.ui.components.AlertDialog
import com.metrolist.shared.ui.components.PlayerMenuAction
import com.metrolist.shared.ui.icons.MetrolistIcons
import org.jetbrains.compose.resources.stringResource

private var editing by mutableStateOf<SongItem?>(null)

/** Omar Music: the entry of the song menus that says what kind the item is and opens the choice of another. */
@Composable
fun soundKindMenuActions(
    song: SongItem?,
    onDismiss: () -> Unit,
): List<PlayerMenuAction> {
    if (song == null) return emptyList()
    return listOf(
        PlayerMenuAction(
            MetrolistIcons.Outlined.Tune,
            stringResource(Res.string.meld_sound_kind),
            stringResource(Quran.kindOf(song).title),
        ) {
            editing = song
            onDismiss()
        },
    )
}

/** Draws the choice [soundKindMenuActions] opens; each host has it once, above its screens. */
@Composable
internal fun SoundKindHost() {
    val song = editing ?: return
    val own = remember(song) { ManualKinds.ofSong(song) }
    val ofArtist = remember(song) { ManualKinds.ofArtists(song) }
    val artist =
        remember(song) {
            song.artists
                .firstOrNull()
                ?.name
                ?.takeIf { Quran.normalize(it).isNotEmpty() }
        }
    var kind by remember(song) { mutableStateOf(own ?: ofArtist) }
    var wholeArtist by remember(song) { mutableStateOf(artist != null && own == null && ofArtist != null) }
    val automatic = stringResource(Quran.automaticKind(song).title)
    AlertDialog(
        onDismissRequest = { editing = null },
        title = { Text(stringResource(Res.string.meld_sound_kind)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                KindRow(stringResource(Res.string.meld_sound_kind_automatic, automatic), kind == null) { kind = null }
                SoundKind.entries.forEach { entry ->
                    KindRow(stringResource(entry.title), kind == entry) { kind = entry }
                }
                if (artist != null) {
                    HorizontalDivider()
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .toggleable(wholeArtist, role = Role.Checkbox) { wholeArtist = it },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = wholeArtist, onCheckedChange = null)
                        Text(stringResource(Res.string.meld_sound_kind_artist, artist), Modifier.rowText())
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    ManualKinds.set(song, kind, wholeArtist)
                    editing = null
                },
            ) { Text(stringResource(Res.string.save)) }
        },
        dismissButton = { TextButton(onClick = { editing = null }) { Text(stringResource(Res.string.cancel)) } },
    )
}

@Composable
private fun KindRow(
    text: String,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .selectable(selected, role = Role.RadioButton, onClick = onSelect),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(text, Modifier.rowText())
    }
}

private fun Modifier.rowText() = padding(start = 12.dp)
