package com.meld.android.download

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.filter_all
import com.metrolist.shared.generated.resources.unknown_artist
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.ui.components.images.AsyncImage
import org.jetbrains.compose.resources.stringResource

/**
 * Omar Music: one chip per artist in the downloads, the artists with the most songs first, to show a single
 * artist's songs. Artists with one song, and songs whose artist is unknown, are left out.
 */
@Composable
internal fun DownloadArtistChips(
    songs: List<SongItem>,
    selected: String?,
    onSelect: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val unknown = stringResource(Res.string.unknown_artist)
    val artists =
        remember(songs, unknown) {
            songs
                .groupBy { song -> song.artists.firstOrNull()?.name?.takeIf { it.isNotBlank() && it != unknown } }
                .filterKeys { it != null }
                .filterValues { it.size > 1 }
                .map { (artist, artistSongs) -> ArtistChip(artist!!, artistSongs.size, artistSongs.firstNotNullOfOrNull { it.thumbnail }) }
                .sortedWith(compareByDescending<ArtistChip> { it.count }.thenBy { it.name.lowercase() })
        }
    if (artists.isEmpty()) return
    LazyRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(horizontal = 16.dp),
    ) {
        item(key = "all") {
            FilterChip(selected = selected == null, onClick = { onSelect(null) }, label = { Text(stringResource(Res.string.filter_all)) })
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

private class ArtistChip(
    val name: String,
    val count: Int,
    /** The artwork of one of the artist's songs, as the artist's face in the chip. */
    val artwork: String?,
)
