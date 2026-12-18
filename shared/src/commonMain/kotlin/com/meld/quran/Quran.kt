package com.meld.quran

import com.metrolist.shared.model.SongItem
import com.metrolist.shared.settings.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Omar Music: tells recitations of the Quran from songs.
 *
 * An item is a recitation when its title, album or artist names a surah or the Quran ("سورة الكهف", "Surah Al-Kahf",
 * "القرآن الكريم"), or when it is by a known reciter. Names are compared after Arabic spelling differences are
 * removed (hamza forms, taa marbuta, alif maqsura, diacritics and tatweel), so "سوره" and "سورة" match alike.
 */
object Quran {
    fun isQuran(song: SongItem): Boolean = isQuran(song.title, song.artists.map { it.name }, song.album?.name)

    fun isQuran(
        title: String,
        artists: List<String>,
        album: String?,
    ): Boolean {
        val texts = (listOf(title) + artists + listOfNotNull(album)).map(::normalize)
        return texts.any { text -> MARKERS.any { text.containsWords(it) } || RECITERS.any { text.containsWords(it) } }
    }

    /** Whether [song] is a recitation of Surat Al-Kahf. */
    fun isAlKahf(song: SongItem): Boolean {
        if (!isQuran(song)) return false
        val title = normalize(song.title)
        return KAHF.any { title.containsWords(it) }
    }

    /** Whether an artist is a reciter: a known one, or a name that says so. */
    fun isReciter(artist: String): Boolean {
        val text = normalize(artist)
        return RECITERS.any { text.containsWords(it) } || MARKERS.any { text.containsWords(it) }
    }

    private fun String.containsWords(words: String): Boolean = " $this ".contains(" $words ")

    internal fun normalize(text: String): String {
        val out = StringBuilder(text.length)
        for (char in text.lowercase()) {
            when (char) {
                'أ', 'إ', 'آ', 'ٱ' -> out.append('ا')
                'ة' -> out.append('ه')
                'ى' -> out.append('ي')
                'ؤ' -> out.append('و')
                'ئ' -> out.append('ي')
                // Diacritics, the superscript alif and tatweel carry no letters.
                in '\u064B'..'\u065F', '\u0670', '\u0640' -> Unit
                else -> out.append(if (char.isLetterOrDigit()) char else ' ')
            }
        }
        return out.toString().split(' ').filter(String::isNotEmpty).joinToString(" ")
    }

    private val KAHF = listOf("الكهف", "كهف", "kahf", "al kahf", "alkahf", "kahfi").map(::normalize)

    // Words that only a recitation uses, already normalized.
    private val MARKERS =
        listOf(
            "سوره", "القران الكريم", "قران كريم", "تلاوه", "تلاوات", "ختمه", "ختمه القران", "جزء عم", "جزء تبارك",
            "المصحف", "مصحف", "المصحف المرتل", "ترتيل", "مجود", "القارئ", "قارئ",
            "surah", "surat", "sourate", "quran", "qur an", "koran", "coran", "holy quran", "tilawa", "tilawat",
            "tilawah", "juz amma", "recitation", "qari",
        ).map(::normalize)

    // Reciters, by the names they are listed under in Arabic and in Latin letters, already normalized.
    private val RECITERS =
        listOf(
            "العفاسي", "مشاري راشد", "عبد الباسط", "عبدالباسط", "المنشاوي", "الحصري", "المعيقلي", "السديس", "الشريم",
            "ياسر الدوسري", "سعد الغامدي", "احمد العجمي", "فارس عباد", "ناصر القطامي", "ادريس ابكر", "اللحيدان",
            "عبدالله الجهني", "عبد الله الجهني", "هزاع البلوشي", "اسلام صبحي", "منصور السالمي", "بندر بليله",
            "محمد ايوب", "علي جابر", "خالد الجليل", "الشاطري", "هاني الرفاعي", "عبدالله بصفر", "عبد الله بصفر",
            "محمد جبريل", "محمد رفعت", "مصطفي اسماعيل", "الطبلاوي", "الشعشاعي", "احمد نعينع", "عبدالرحمن مسعد",
            "عبد الرحمن مسعد", "رعد الكردي", "صلاح بو خاطر", "عبدالولي الاركاني", "محمد البراك", "ياسين الجزائري",
            "عبدالعزيز الزهراني", "محمود علي البنا", "عبدالرشيد صوفي", "ابو بكر الشاطري", "صلاح البدير",
            "خليفه الطنيجي", "شيخ ابو بكر", "محمد المحيسني", "ماهر المعيقلي", "سعود الشريم", "عبدالرحمن السديس",
            "alafasy", "afasy", "mishary", "mishari", "abdul basit", "abdulbasit", "abdel basset", "abdelbasset",
            "minshawi", "menshawi", "husary", "hussary", "husari", "muaiqly", "mueaqly", "sudais", "shuraim", "shuraym",
            "yasser al dosari", "yasser al dossari", "yasser dossary", "saad al ghamdi", "saad alghamdi", "ahmed al ajmi",
            "ajamy", "fares abbad", "qatami", "qatamy",
            "idris abkar", "luhaidan", "juhany", "juhani", "hazza al balushi", "islam sobhi", "mansour al salimi",
            "bandar baleela", "balilah", "muhammad ayyub", "mohammed ayyub", "ali jaber", "khalid al jalil", "shatri",
            "shatree", "hani ar rifai", "hani rifai", "basfar", "muhammad jibreel", "mohamed jebril", "muhammad refaat",
            "mohamed refaat", "mustafa ismail", "tablawi", "shashai", "ahmed naina", "ahmad naina", "abdulrahman mossad",
            "abdul rahman mossad", "raad al kurdi", "bukhatir", "muhaisny", "tunaiji", "budair",
        ).map(::normalize)
}

/** Omar Music: whether the item playing now is a recitation, for the look of the app while it plays. */
object QuranMode {
    private val playingState = MutableStateFlow(false)
    val playing: StateFlow<Boolean> = playingState.asStateFlow()

    fun update(song: SongItem?) {
        playingState.value = song != null && Quran.isQuran(song)
    }

    val themeActive: Boolean
        get() = playingState.value && Settings.shared.meldQuranTheme
}

/**
 * Omar Music: keeps recitations and songs out of one queue. A list started from a recitation keeps only the
 * recitations, and one started from a song keeps only the songs; songs suggested to follow a recitation are left out,
 * and the other way round. What the user adds to the queue by hand stays.
 */
object QuranSeparation {
    private val enabled: Boolean
        get() = Settings.shared.meldQuranSeparate

    /** The list without the items of the other kind than the one at [startIndex], or null when nothing changes. */
    fun separate(
        songs: List<SongItem>,
        startIndex: Int,
    ): Pair<List<SongItem>, Int>? {
        if (!enabled) return null
        val start = songs.getOrNull(startIndex) ?: return null
        val quran = Quran.isQuran(start)
        val kept = songs.withIndex().filter { (index, song) -> index == startIndex || Quran.isQuran(song) == quran }
        if (kept.size == songs.size) return null
        return kept.map { it.value } to kept.indexOfFirst { it.index == startIndex }
    }

    /** The suggested [songs] of the same kind as [current]. */
    fun likeCurrent(
        songs: List<SongItem>,
        current: SongItem?,
    ): List<SongItem> {
        if (!enabled || current == null) return songs
        val quran = Quran.isQuran(current)
        return songs.filter { Quran.isQuran(it) == quran }
    }

    /** Where a shuffle of [songs] starts: a song, unless there are only recitations, so a shuffle plays songs. */
    fun shuffleStart(songs: List<SongItem>): Int {
        if (!enabled) return songs.indices.random()
        val nonQuran = songs.indices.filterNot { Quran.isQuran(songs[it]) }
        return nonQuran.ifEmpty { songs.indices.toList() }.random()
    }
}
