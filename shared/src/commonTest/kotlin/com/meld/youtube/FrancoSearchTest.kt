package com.meld.youtube

import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.SongItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FrancoSearchTest {
    private fun song(
        title: String,
        artist: String,
    ) = SongItem(title, title, null, listOf(ArtistTiny(null, artist)), null, null)

    @Test
    fun readsTheTransliteration() {
        val body = """["SUCCESS",[["nour el3ein",["نور العين"],[],{"candidate_type":[0]}]]]"""
        assertEquals("نور العين", parseTransliteration(body))
        assertNull(parseTransliteration("""["FAILED_TO_PARSE_REQUEST_BODY"]"""))
        assertNull(parseTransliteration("<html>"))
    }

    @Test
    fun arabicInLatinLettersIsToldFromOtherLanguages() {
        assertTrue(mayBeFranco("7abibi ya 3om", emptyList()))
        assertTrue(mayBeFranco("bent el geran", listOf(song("بنت الجيران", "حسن شاكوش"))))
        assertFalse(mayBeFranco("Bohemian Rhapsody", listOf(song("Bohemian Rhapsody", "Queen"))))
        assertFalse(mayBeFranco("حبيبي يا عم", emptyList()))
        assertEquals("bent elgeran", joinArticles("bent el geran"))
    }

    @Test
    fun aResultIsRecognisedByItsSound() {
        assertTrue(likeness("osad einy", song("قصاد عيني", "عمرو دياب")) > 0.6)
        assertTrue(likeness("batwanes beek warda", song("بتونس بيك", "وردة")) > 0.89)
        assertTrue(likeness("bent el geran", song("وحياتي خليكي", "عمرو دياب")) < 0.6)
        // What YouTube Music answers the first with, and what it has when asked in Arabic.
        val close = likeness("7abibi ya 3om", song("حبيبي يا عمري", "محمد عبده"))
        val exact = likeness("7abibi ya 3om", song("حبيبي يا عم (بمشاركة عنبة)", "عصام صاصا"))
        assertTrue(close < 0.89 && exact > 0.89, "$close $exact")
    }
}
