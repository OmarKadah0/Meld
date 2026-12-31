package com.meld.quran

import com.metrolist.shared.model.SongItem
import com.metrolist.shared.settings.Settings
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.random.Random

/**
 * Omar Music: tells recitations of the Quran, nasheeds, adhkar and lectures from songs, by what the user said
 * ([ManualKinds]) and otherwise by the names.
 *
 * The words of a title or an album come first ("أنشودة", "أذكار الصباح", "سورة الكهف", "Surah Al-Kahf"), so a nasheed by
 * a reciter is a nasheed; what they leave open, a known reciter, munshid or preacher tells. Names are compared after
 * Arabic spelling differences are removed (hamza forms, taa marbuta, alif maqsura, diacritics and tatweel), so "سوره"
 * and "سورة" match alike.
 */
object Quran {
    fun kindOf(song: SongItem): SoundKind = ManualKinds.ofSong(song) ?: ManualKinds.ofArtists(song) ?: automaticKind(song)

    fun isQuran(song: SongItem): Boolean = kindOf(song) == SoundKind.QURAN

    /** What the names tell, whatever the user said. */
    fun automaticKind(song: SongItem): SoundKind {
        val names = listOf(song.title, song.album?.name.orEmpty()) + song.artists.map { it.name }
        synchronized(lock) { known[names]?.let { return it } }
        val kind = kindOf(song.title, song.artists.map { it.name }, song.album?.name)
        synchronized(lock) {
            if (known.size >= MAX_KNOWN) known.clear()
            known[names] = kind
        }
        return kind
    }

    internal fun kindOf(
        title: String,
        artists: List<String>,
        album: String?,
    ): SoundKind {
        val works = listOfNotNull(title, album).map(::normalize)
        val people = artists.map { withoutSingers(normalize(it)) }
        val reciter = people.any { it.containsAny(RECITERS) }
        return when {
            works.any { it.containsAny(LECTURE_WORDS) } -> SoundKind.LECTURE

            works.any { it.containsAny(NASHEED_WORDS) } -> SoundKind.ANASHEED

            works.any { it.containsAny(ADHKAR_WORDS) || (reciter && it.containsWords("دعاء")) } -> SoundKind.ADHKAR

            (works + people).any { it.containsAny(MARKERS) || SURAT.containsMatchIn(it) } -> SoundKind.QURAN

            (works + people).any { it.containsAny(SONG_WORDS) } -> SoundKind.SONG

            reciter -> SoundKind.QURAN

            people.any { it.containsAny(MUNSHIDS) } -> SoundKind.ANASHEED

            people.any { it.containsAny(PREACHERS) } -> SoundKind.LECTURE

            // A title names people too, but a single word of it can be anything: "الحصري" is also "the exclusive".
            withoutSingers(normalize(title)).containsAny(RECITERS_IN_TITLES) -> SoundKind.QURAN

            else -> SoundKind.SONG
        }
    }

    /** Whether [song] is a recitation of Surat Al-Kahf. */
    fun isAlKahf(song: SongItem): Boolean {
        if (!isQuran(song)) return false
        val title = normalize(song.title)
        return KAHF.any { title.containsWords(it) }
    }

    private val lock = SynchronizedObject()
    private val known = HashMap<List<String>, SoundKind>()
    private const val MAX_KNOWN = 5_000

    private fun withoutSingers(names: String): String = SINGERS.fold(names) { rest, singer -> " $rest ".replace(" $singer ", " ").trim() }

    private fun String.containsAny(words: List<String>): Boolean = words.any { containsWords(it) }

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
        return out
            .toString()
            .split(' ')
            .filter(String::isNotEmpty)
            .joinToString(" ")
    }

    private val KAHF = listOf("الكهف", "كهف", "kahf", "al kahf", "alkahf", "kahfi").map(::normalize)

    // Words that only a recitation uses, already normalized.
    private val MARKERS =
        listOf(
            "سوره",
            "القران الكريم",
            "قران كريم",
            "تلاوه",
            "تلاوات",
            "ختمه القران",
            "الختمه",
            "ختمه مرتله",
            "جزء عم",
            "جزء تبارك",
            "المصحف",
            "مصحف",
            "ترتيل",
            "مجود",
            "القارئ",
            "قارئ",
            "ايه الكرسي",
            "المعوذتين",
            "المعوذات",
            "surah",
            "sourate",
            "quran",
            "qur an",
            "koran",
            "coran",
            "tilawa",
            "tilawat",
            "tilawah",
            "juz amma",
            "quran recitation",
            "ayat al kursi",
            "ayatul kursi",
            "qari",
        ).map(::normalize)

    // "Surat" is also a letter in Indonesian and "sura" a name, so they count only before a surah.
    private val SURAT =
        Regex(
            "(^| )(surat|sura|soura|sourat|surate) (al|an|ar|as|ash|at|ad|adh|az|ya|yasin|yaseen|yassin|taha|maryam|mariam|yusuf|yousef|" +
                "yunus|hud|ibrahim|luqman|saba|fatir|sad|qaf|nuh|muhammad|quraish)( |$)",
        )

    private val LECTURE_WORDS =
        listOf(
            "خطبه الجمعه",
            "خطبه جمعه",
            "خطبه العيد",
            "خطبه الشيخ",
            "خطبه للشيخ",
            "محاضره دينيه",
            "محاضرات دينيه",
            "محاضره اسلاميه",
            "درس ديني",
            "دروس دينيه",
            "موعظه",
            "مواعظ",
            "تفسير سوره",
            "تفسير القران",
            "تفسير ايه",
            "تفسير ايات",
            "قصص الانبياء",
            "السيره النبويه",
            "khutbah",
            "khutba",
            "khutbat",
            "tafsir",
            "tafseer",
            "islamic lecture",
            "seerah",
        ).map(::normalize)

    private val NASHEED_WORDS =
        listOf(
            "انشوده",
            "اناشيد",
            "الاناشيد",
            "نشيد اسلامي",
            "النشيد الاسلامي",
            "ابتهال",
            "ابتهالات",
            "الابتهالات",
            "تواشيح",
            "التواشيح",
            "مدائح نبويه",
            "المدائح النبويه",
            "مديح نبوي",
            "بدون ايقاع",
            "nasheed",
            "nasheeds",
            "nashid",
            "nasyid",
            "anasheed",
            "anachid",
            "nachid",
            "ibtihal",
            "ibtihalat",
        ).map(::normalize)

    private val ADHKAR_WORDS =
        listOf(
            "اذكار",
            "الاذكار",
            "ادعيه",
            "الادعيه",
            "الرقيه",
            "رقيه شرعيه",
            "اذان",
            "الاذان",
            "تكبيرات",
            "لبيك اللهم",
            "استغفار",
            "الاستغفار",
            "دعاء ختم",
            "دعاء القنوت",
            "دعاء السفر",
            "دعاء الصباح",
            "دعاء المساء",
            "دعاء الاستفتاح",
            "دعاء الاستخاره",
            "دعاء مستجاب",
            "دعاء يوم",
            "دعاء ليله",
            "دعاء رمضان",
            "دعاء موثر",
            "دعاء جميل",
            "دعاء الشيخ",
            "دعاء للميت",
            "دعاء كميل",
            "adhkar",
            "azkar",
            "athkar",
            "ruqyah",
            "ruqya",
            "adhan",
            "azan",
            "athan",
            "duas",
            "dua for",
            "dua qunoot",
            "dua e qunoot",
            "takbeerat",
            "takbirat",
            "istighfar",
        ).map(::normalize)

    // What says that a title with a reciter's name in its artist is a song all the same.
    private val SONG_WORDS = listOf("اغنيه", "اغاني", "الاغنيه", "مهرجان", "ريمكس", "كليب", "remix", "karaoke").map(::normalize)

    // Singers who share a name with a reciter.
    private val SINGERS =
        listOf(
            "عبد الباسط حموده",
            "عبدالباسط حموده",
            "abdel basset hamouda",
            "abdel basset hamoudah",
            "abdelbasset hamouda",
            "abdul basit hamouda",
            "abdel baset hamouda",
        ).map(::normalize)

    private val MUNSHIDS =
        listOf(
            "ماهر زين",
            "سامي يوسف",
            "حمود الخضر",
            "مشاري العراده",
            "محمد المقيط",
            "احمد بوخاطر",
            "احمد ابو خاطر",
            "موسي مصطفي",
            "عبد الفتاح العوينات",
            "عبدالفتاح العوينات",
            "سمير البشيري",
            "منصور السالمي",
            "النقشبندي",
            "نصر الدين طوبار",
            "ابو راتب",
            "عماد رامي",
            "المنشد",
            "maher zain",
            "sami yusuf",
            "humood alkhudher",
            "humood al khudher",
            "mishari al arada",
            "muhammad al muqit",
            "mohammed al muqit",
            "ahmed bukhatir",
            "ahmad bukhatir",
            "mansour al salimi",
            "naqshabandi",
            "nakshabandi",
            "zain bhikha",
            "native deen",
            "mesut kurtis",
            "harris j",
            "omar esa",
            "raef",
        ).map(::normalize)

    private val PREACHERS =
        listOf(
            "الشعراوي",
            "محمد حسان",
            "الحويني",
            "العريفي",
            "نبيل العوضي",
            "بدر المشاري",
            "راتب النابلسي",
            "عمر عبد الكافي",
            "عمر عبدالكافي",
            "عمرو خالد",
            "مصطفي حسني",
            "محمود المصري",
            "حازم شومان",
            "عثمان الخميس",
            "سعيد الكملي",
            "الشيخ كشك",
            "عبد الحميد كشك",
            "عبدالحميد كشك",
            "shaarawy",
            "sharawi",
            "zakir naik",
            "mufti menk",
            "nouman ali khan",
            "omar suleiman",
            "yasir qadhi",
        ).map(::normalize)

    // Reciters, by the names they are listed under in Arabic and in Latin letters, already normalized.
    private val RECITERS =
        listOf(
            "العفاسي",
            "مشاري راشد",
            "عبد الباسط",
            "عبدالباسط",
            "المنشاوي",
            "الحصري",
            "المعيقلي",
            "السديس",
            "الشريم",
            "ياسر الدوسري",
            "سعد الغامدي",
            "احمد العجمي",
            "فارس عباد",
            "ناصر القطامي",
            "ادريس ابكر",
            "اللحيدان",
            "عبدالله الجهني",
            "عبد الله الجهني",
            "هزاع البلوشي",
            "اسلام صبحي",
            "بندر بليله",
            "محمد ايوب",
            "علي جابر",
            "خالد الجليل",
            "الشاطري",
            "هاني الرفاعي",
            "عبدالله بصفر",
            "عبد الله بصفر",
            "محمد جبريل",
            "محمد رفعت",
            "مصطفي اسماعيل",
            "الطبلاوي",
            "الشعشاعي",
            "احمد نعينع",
            "عبدالرحمن مسعد",
            "عبد الرحمن مسعد",
            "رعد الكردي",
            "صلاح بو خاطر",
            "عبدالولي الاركاني",
            "محمد البراك",
            "ياسين الجزائري",
            "عبدالعزيز الزهراني",
            "محمود علي البنا",
            "عبدالرشيد صوفي",
            "ابو بكر الشاطري",
            "صلاح البدير",
            "خليفه الطنيجي",
            "شيخ ابو بكر",
            "محمد المحيسني",
            "ماهر المعيقلي",
            "سعود الشريم",
            "عبدالرحمن السديس",
            "alafasy",
            "afasy",
            "mishary",
            "mishari",
            "abdul basit",
            "abdulbasit",
            "abdel basset",
            "abdelbasset",
            "minshawi",
            "menshawi",
            "husary",
            "hussary",
            "husari",
            "muaiqly",
            "mueaqly",
            "sudais",
            "shuraim",
            "shuraym",
            "yasser al dosari",
            "yasser al dossari",
            "yasser dossary",
            "saad al ghamdi",
            "saad alghamdi",
            "ahmed al ajmi",
            "ajamy",
            "fares abbad",
            "qatami",
            "qatamy",
            "idris abkar",
            "luhaidan",
            "juhany",
            "juhani",
            "hazza al balushi",
            "islam sobhi",
            "bandar baleela",
            "balilah",
            "muhammad ayyub",
            "mohammed ayyub",
            "ali jaber",
            "khalid al jalil",
            "shatri",
            "shatree",
            "hani ar rifai",
            "hani rifai",
            "basfar",
            "muhammad jibreel",
            "mohamed jebril",
            "muhammad refaat",
            "mohamed refaat",
            "mustafa ismail",
            "tablawi",
            "shashai",
            "ahmed naina",
            "ahmad naina",
            "abdulrahman mossad",
            "abdul rahman mossad",
            "raad al kurdi",
            "salah bukhatir",
            "muhaisny",
            "tunaiji",
            "budair",
        ).map(::normalize)

    private val RECITERS_IN_TITLES =
        RECITERS.filter { ' ' in it } +
            listOf(
                "العفاسي",
                "المنشاوي",
                "السديس",
                "المعيقلي",
                "اللحيدان",
                "الطبلاوي",
                "alafasy",
                "minshawi",
                "sudais",
                "husary",
            ).map(::normalize)
}

/** Omar Music: whether the item playing now is a recitation, for the look of the app while it plays. */
object QuranMode {
    private val playingState = MutableStateFlow(false)
    val playing: StateFlow<Boolean> = playingState.asStateFlow()

    private var current: SongItem? = null

    fun update(song: SongItem?) {
        current = song
        refresh()
    }

    /** Looks again at the current item, after the user gave it another kind. */
    fun refresh() {
        playingState.value = current?.let(Quran::isQuran) == true
    }

    val themeActive: Boolean
        get() = playingState.value && Settings.shared.meldQuranTheme
}

/**
 * Omar Music: keeps recitations and songs out of one queue. A list started from a recitation or adhkar keeps only
 * those, and one started from anything else leaves them out; the same goes for what is suggested to follow, where a
 * song is followed by songs alone. What the user adds to the queue by hand stays.
 */
object QuranSeparation {
    private val enabled: Boolean
        get() = Settings.shared.meldQuranSeparate

    // Nasheeds and lectures are not told apart as surely, so a list of the user's own is never thinned out over them.
    private fun SongItem.isWorship(): Boolean = Quran.kindOf(this).let { it == SoundKind.QURAN || it == SoundKind.ADHKAR }

    /** The list without the items of the other kind than the one at [startIndex], or null when nothing changes. */
    fun separate(
        songs: List<SongItem>,
        startIndex: Int,
    ): Pair<List<SongItem>, Int>? {
        if (!enabled) return null
        val worship = songs.getOrNull(startIndex)?.isWorship() ?: return null
        val kept = songs.withIndex().filter { (index, song) -> index == startIndex || song.isWorship() == worship }
        if (kept.size == songs.size) return null
        return kept.map { it.value } to kept.indexOfFirst { it.index == startIndex }
    }

    /** The suggested [songs] that may follow [current]. */
    fun likeCurrent(
        songs: List<SongItem>,
        current: SongItem?,
    ): List<SongItem> {
        if (!enabled || current == null) return songs
        if (Quran.kindOf(current) == SoundKind.SONG) return songs.filter { Quran.kindOf(it) == SoundKind.SONG }
        val worship = current.isWorship()
        return songs.filter { it.isWorship() == worship }
    }

    /** Where a shuffle of [songs] starts: a song when there is one, so a shuffle plays songs. */
    fun shuffleStart(
        songs: List<SongItem>,
        random: Random = Random,
    ): Int {
        if (!enabled) return songs.indices.random(random)
        val singable = songs.indices.filter { Quran.kindOf(songs[it]) == SoundKind.SONG }
        return singable.ifEmpty { songs.indices.toList() }.random(random)
    }
}
