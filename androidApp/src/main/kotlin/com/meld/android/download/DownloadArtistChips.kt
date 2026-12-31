package com.meld.android.download

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.meld.quran.Quran
import com.meld.quran.SoundKind
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.filter_all
import com.metrolist.shared.generated.resources.meld_quran
import com.metrolist.shared.generated.resources.songs
import com.metrolist.shared.generated.resources.unknown_artist
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.ui.components.images.AsyncImage
import org.jetbrains.compose.resources.stringResource

/**
 * Omar Music: chips over the downloads. When the Quran is kept apart and there is anything of it, a first row switches
 * between the songs and the Quran, and with the Quran chosen a second one between its kinds: recitations, nasheeds,
 * adhkar and lectures. Under them, one chip per artist of what is shown, the artists with the most items first.
 * Artists with one item, and items whose artist is unknown, are left out.
 */
@Composable
internal fun DownloadArtistChips(
    songs: List<SongItem>,
    selected: String?,
    onSelect: (String?) -> Unit,
    kinds: Set<SoundKind>?,
    onKindsChange: (Set<SoundKind>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val unknown = stringResource(Res.string.unknown_artist)
    val byKind = remember(songs, Settings.shared.meldSoundKinds) { songs.groupBy(Quran::kindOf) }
    val shown = remember(byKind, kinds) { if (kinds == null) songs else songs.filter { Quran.kindOf(it) in kinds } }
    val songCount = byKind[SoundKind.SONG].orEmpty().size
    val songsChosen = kinds == setOf(SoundKind.SONG)
    val artists =
        remember(shown, unknown) {
            shown
                .groupBy { song ->
                    song.artists
                        .firstOrNull()
                        ?.name
                        ?.takeIf { it.isNotBlank() && it != unknown }
                }.filterKeys { it != null }
                .filterValues { it.size > 1 }
                .map { (artist, artistSongs) -> ArtistChip(artist!!, artistSongs.size, artistSongs.firstNotNullOfOrNull { it.thumbnail }) }
                .sortedWith(compareByDescending<ArtistChip> { it.count }.thenBy { it.name.lowercase() })
        }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (kinds != null && (songCount < songs.size || !songsChosen)) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 16.dp),
            ) {
                item(key = "songs") {
                    FilterChip(
                        selected = songsChosen,
                        onClick = { onKindsChange(setOf(SoundKind.SONG)) },
                        label = { Text("${stringResource(Res.string.songs)} · $songCount") },
                    )
                }
                item(key = "quran") {
                    FilterChip(
                        selected = !songsChosen,
                        onClick = { onKindsChange(SoundKind.ISLAMIC) },
                        label = { Text("${stringResource(Res.string.meld_quran)} · ${songs.size - songCount}") },
                    )
                }
            }
        }
        if (kinds != null && !songsChosen) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 16.dp),
            ) {
                item(key = "all") {
                    FilterChip(
                        selected = kinds == SoundKind.ISLAMIC,
                        onClick = { onKindsChange(SoundKind.ISLAMIC) },
                        label = { Text(stringResource(Res.string.filter_all)) },
                    )
                }
                items(SoundKind.ISLAMIC.filter { it in byKind || kinds == setOf(it) }, key = { it.name }) { kind ->
                    FilterChip(
                        selected = kinds == setOf(kind),
                        onClick = { onKindsChange(setOf(kind)) },
                        label = { Text("${stringResource(kind.title)} · ${byKind[kind].orEmpty().size}") },
                    )
                }
            }
        }
        if (artists.isNotEmpty()) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 16.dp),
            ) {
                item(key = "all") {
                    FilterChip(
                        selected = selected == null,
                        onClick = { onSelect(null) },
                        label = { Text(stringResource(Res.string.filter_all)) },
                    )
                }
                items(artists, key = { it.name }) { chip ->
                    FilterChip(
                        selected = selected == chip.name,
                        onClick = { onSelect(if (selected == chip.name) null else chip.name) },
                        label = { Text("${chip.name} · ${chip.count}") },
                        leadingIcon =
                            chip.artwork?.let { url ->
                                { AsyncImage(url = url, modifier = Modifier.size(24.dp), shape = CircleShape) }
                            },
                    )
                }
            }
        }
    }
}

private class ArtistChip(
    val name: String,
    val count: Int,
    /** The artwork of one of the artist's songs, as the artist's face in the chip. */
    val artwork: String?,
)
