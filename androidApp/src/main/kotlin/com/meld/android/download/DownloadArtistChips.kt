package com.meld.android.download

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.filter_all
import com.metrolist.shared.model.SongItem
import org.jetbrains.compose.resources.stringResource

/**
 * Omar Music: one chip per artist in the downloads, the artists with the most songs first, to show a single
 * artist's songs. Artists with one song are left out, they would only make the row long.
 */
@Composable
internal fun DownloadArtistChips(
    songs: List<SongItem>,
    selected: String?,
    onSelect: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val artists =
        remember(songs) {
            songs
                .mapNotNull { song -> song.artists.firstOrNull()?.name?.takeIf(String::isNotBlank) }
                .groupingBy { it }
                .eachCount()
                .filterValues { it > 1 }
                .entries
                .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key.lowercase() })
                .map { it.key to it.value }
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
        items(artists, key = { it.first }) { (artist, count) ->
            FilterChip(
                selected = selected == artist,
                onClick = { onSelect(if (selected == artist) null else artist) },
                label = { Text("$artist · $count") },
            )
        }
    }
}
