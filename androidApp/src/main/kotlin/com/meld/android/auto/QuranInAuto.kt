package com.meld.android.auto

import com.meld.quran.Quran
import com.meld.quran.QuranSeparation
import com.meld.quran.SoundKind
import com.metrolist.android.playback.AutomotiveSongResolution
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.meld_quran
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.settings.Settings
import kotlinx.coroutines.runBlocking
import org.jetbrains.compose.resources.getString

/**
 * Omar Music: the Quran in the car, a folder with one folder for each kind the user has something of, from the
 * downloads and the liked songs. It is there while the Quran is kept apart from songs.
 */
internal object QuranInAuto {
    const val ROOT = "auto:quran"
    private const val KIND_PREFIX = "$ROOT:"

    class Folder(
        val mediaId: String,
        val title: String,
        val cover: String?,
    )

    val available: Boolean
        get() = Settings.shared.meldQuranSeparate

    // The root of the library is built outside a coroutine, and Android's own strings do not have Meld's.
    val title: String
        get() = runBlocking { getString(Res.string.meld_quran) }

    fun kind(mediaId: String): SoundKind? =
        mediaId.takeIf { it.startsWith(KIND_PREFIX) }?.removePrefix(KIND_PREFIX)?.let { name ->
            SoundKind.ISLAMIC.firstOrNull { it.name == name }
        }

    suspend fun folders(songs: List<SongItem>): List<Folder> {
        val byKind = songs.groupBy(Quran::kindOf)
        return SoundKind.ISLAMIC.mapNotNull { kind ->
            val own = byKind[kind] ?: return@mapNotNull null
            Folder(KIND_PREFIX + kind.name, getString(kind.title), own.firstNotNullOfOrNull(::autoCover))
        }
    }

    /** The queue without what [QuranSeparation] keeps out of it, as when it is started from the phone. */
    fun separated(queue: AutomotiveSongResolution): AutomotiveSongResolution =
        QuranSeparation
            .separate(queue.songs, queue.startIndex)
            ?.let { (songs, startIndex) -> queue.copy(songs = songs, startIndex = startIndex) }
            ?: queue
}
