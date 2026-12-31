package com.meld.quran

import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.meld_sound_kind_adhkar
import com.metrolist.shared.generated.resources.meld_sound_kind_anasheed
import com.metrolist.shared.generated.resources.meld_sound_kind_lectures
import com.metrolist.shared.generated.resources.meld_sound_kind_recitations
import com.metrolist.shared.generated.resources.songs
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.settings.Settings
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.jetbrains.compose.resources.StringResource

/** Omar Music: what an item is. Everything but [SONG] is listed under the Quran, each kind on its own. */
enum class SoundKind(
    val title: StringResource,
) {
    SONG(Res.string.songs),
    QURAN(Res.string.meld_sound_kind_recitations),
    ANASHEED(Res.string.meld_sound_kind_anasheed),
    ADHKAR(Res.string.meld_sound_kind_adhkar),
    LECTURE(Res.string.meld_sound_kind_lectures),
    ;

    companion object {
        val ISLAMIC: Set<SoundKind> = entries.toSet() - SONG
    }
}

/**
 * Omar Music: the kinds the user gave by hand, to one song or to everything by one artist. They win over what
 * [Quran] tells from the names, a song's own over its artist's. They are kept in the settings, so an update and a
 * backup carry them along.
 */
object ManualKinds {
    // Names of kinds, not kinds: one that a later version added must not cost the user the others.
    @Serializable
    private data class Stored(
        val songs: Map<String, String> = emptyMap(),
        val artists: Map<String, String> = emptyMap(),
    )

    private val json = Json { ignoreUnknownKeys = true }
    private var parsed = "" to Stored()

    private val stored: Stored
        get() {
            val text = Settings.shared.meldSoundKinds
            parsed.let { (from, value) -> if (from == text) return value }
            val value = if (text.isEmpty()) Stored() else runCatching { json.decodeFromString<Stored>(text) }.getOrDefault(Stored())
            parsed = text to value
            return value
        }

    fun ofSong(song: SongItem): SoundKind? = stored.songs[song.id]?.let(::kind)

    fun ofArtists(song: SongItem): SoundKind? {
        val artists = stored.artists
        if (artists.isEmpty()) return null
        return song.artists.firstNotNullOfOrNull { artist -> artists[Quran.normalize(artist.name)]?.let(::kind) }
    }

    /** Gives [song] the [kind], or everything by its first artist when [wholeArtist]; null goes back to telling by name. */
    fun set(
        song: SongItem,
        kind: SoundKind?,
        wholeArtist: Boolean,
    ) {
        val artist =
            if (wholeArtist) {
                song.artists
                    .firstOrNull()
                    ?.name
                    ?.let(Quran::normalize)
            } else {
                null
            }
        val now = stored
        val next =
            if (artist == null) {
                now.copy(songs = now.songs.with(song.id, kind))
            } else {
                now.copy(songs = now.songs - song.id, artists = now.artists.with(artist, kind))
            }
        Settings.shared.meldSoundKinds = json.encodeToString(next)
        QuranMode.refresh()
    }

    private fun kind(name: String) = SoundKind.entries.firstOrNull { it.name == name }

    private fun Map<String, String>.with(
        key: String,
        kind: SoundKind?,
    ) = if (kind == null) this - key else this + (key to kind.name)
}
