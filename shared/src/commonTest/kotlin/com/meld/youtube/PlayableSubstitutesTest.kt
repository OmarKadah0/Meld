package com.meld.youtube

import com.meld.spotify.match.SearchScope
import com.metrolist.innertubex.extraction.AudioQuality
import com.metrolist.innertubex.extraction.ContentHints
import com.metrolist.innertubex.extraction.StreamAttemptDiagnostic
import com.metrolist.innertubex.extraction.StreamDiagnostics
import com.metrolist.innertubex.extraction.StreamResolveException
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.youtube.playback.PlaybackResource
import com.metrolist.shared.youtube.playback.StreamResolver
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class PlayableSubstitutesTest {
    private fun song(id: String) = SongItem(id, "Habibi Ya Nour El Ein", null, listOf(ArtistTiny(null, "Amr Diab")), null, 200)

    private val refused = mutableMapOf<String, StreamResolveException>()
    private val asked = mutableListOf<String>()
    private var searches = 0

    private val youtube =
        object : StreamResolver {
            override suspend fun resolve(
                videoId: String,
                hints: ContentHints,
                audioQuality: AudioQuality,
                sourceSong: SongItem?,
            ): PlaybackResource {
                asked += videoId
                refused[videoId]?.let { throw it }
                return PlaybackResource(videoId, "https://example.com/$videoId", emptyMap(), null, null)
            }

            override suspend fun refresh(
                videoId: String,
                hints: ContentHints,
                audioQuality: AudioQuality,
                sourceSong: SongItem?,
            ) = resolve(videoId, hints, audioQuality, sourceSong)
        }

    private fun resolver(vararg found: String) =
        PlayableSubstitutes(youtube) { step ->
            searches++
            if (step.scope == SearchScope.SONGS) found.map(::song) else emptyList()
        }

    private fun refuse(
        id: String,
        reason: StreamResolveException.Reason = StreamResolveException.Reason.UNAVAILABLE,
        vararg outcomes: String,
    ) {
        val diagnostics = StreamDiagnostics(outcomes.map { StreamAttemptDiagnostic("client", "profile", "", it) }, false)
        refused[id] = StreamResolveException(reason, id, null, diagnostics)
    }

    @Test
    fun aRefusedSongPlaysTheFirstCopyThatIsNot() =
        runTest {
            refuse("song")
            refuse("copy1")
            val resolver = resolver("song", "copy1", "copy2")
            val resource = resolver.resolve("song", sourceSong = song("song"))
            assertEquals("song" to "copy2", resource.videoId to resource.musicVideoId)
            assertEquals("song", resource.canonicalMediaId)
            assertEquals("https://example.com/copy2", resource.url)

            asked.clear()
            // The renewal of a download names no song.
            assertEquals("copy2", resolver.resolveRemote("song", ContentHints(), AudioQuality.AUTO, refresh = true).musicVideoId)
            assertEquals(listOf("copy2"), asked)
        }

    @Test
    fun withoutACopyTheRefusalStandsAndIsNotSearchedAgain() =
        runTest {
            refuse("song")
            val resolver = resolver("song")
            repeat(2) {
                val failure = assertFailsWith<StreamResolveException> { resolver.resolve("song", sourceSong = song("song")) }
                assertEquals("song", failure.message)
            }
            assertTrue(searches in 1..7)
        }

    @Test
    fun onlyARefusalOfTheSongItselfIsAnsweredWithACopy() =
        runTest {
            val resolver = resolver("copy")
            refuse("signIn", StreamResolveException.Reason.NO_PLAYABLE_STREAM, "playability:LOGIN_REQUIRED", "request:403")
            refuse("offline", StreamResolveException.Reason.NETWORK)
            for (id in listOf("signIn", "offline")) {
                assertFailsWith<StreamResolveException> { resolver.resolve(id, sourceSong = song(id)) }
            }
            assertEquals(0, searches)

            refuse("blocked", StreamResolveException.Reason.NO_PLAYABLE_STREAM, "playability:LOGIN_REQUIRED", "playability:UNPLAYABLE")
            assertEquals("copy", resolver.resolve("blocked", sourceSong = song("blocked")).musicVideoId)
        }
}
