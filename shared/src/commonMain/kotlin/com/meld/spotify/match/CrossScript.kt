package com.meld.spotify.match

/*
 * Spotify often lists Arabic songs and artists in Latin letters ("Wehyati Khaliki", "Amr Diab") while
 * YouTube Music lists the same release in Arabic script ("وحياتي خليكي", "عمرو دياب"), so plain text
 * similarity is zero. Both sides are reduced to a consonant skeleton in one shared alphabet and compared.
 * Vowels are dropped because romanisations disagree on them; letters that romanisations merge
 * (ت/ط, س/ص, د/ض, ح/ه, ق/ك, ج/g/j, ذ/ز/ظ) share a symbol; Arabizi digits (7, 5, 9, 6, 8) are honoured.
 */

private val ARABIC_CONSONANTS: Map<Char, Char> =
    buildMap {
        fun map(
            target: Char,
            letters: String,
        ) = letters.forEach { put(it, target) }
        map('b', "بپ")
        map('t', "تطث")
        map('g', "جغگ")
        map('h', "حهھ")
        map('x', "خ")
        map('d', "دض")
        map('z', "ذزظژ")
        map('r', "ر")
        map('s', "سص")
        map('c', "شچ")
        map('f', "فڤ")
        map('k', "قكک")
        map('l', "ل")
        map('m', "م")
        map('n', "ن")
    }

// Long vowels, hamza carriers, ain and taa marbuta: romanisations write these inconsistently or not at all.
private const val ARABIC_SILENT = "اأإآٱىءئؤعة"
private const val ARABIC_WAW = 'و'

// At the end of a word it is mostly a taa marbuta or a vowel ("كده" is "keda"), and Latin's "h" there is no surer.
private const val ARABIC_FINAL_HAA = 'ه'
private val ARABIC_YAA = "يی"

private val LATIN_DIGRAPHS: Map<String, Char> =
    mapOf("kh" to 'x', "sh" to 'c', "ch" to 'c', "gh" to 'g', "th" to 't', "dh" to 'z', "ph" to 'f')

private val LATIN_CONSONANTS: Map<Char, Char> =
    mapOf(
        'b' to 'b', 'p' to 'b', 't' to 't', 'd' to 'd', 'r' to 'r', 'z' to 'z', 's' to 's',
        'f' to 'f', 'v' to 'f', 'q' to 'k', 'k' to 'k', 'c' to 'k', 'g' to 'g', 'j' to 'g',
        'l' to 'l', 'm' to 'm', 'n' to 'n', 'h' to 'h', 'x' to 'x',
        // Arabizi: 7 = ح, 5 = خ, 9 = ص, 6 = ط, 8 = غ. 2 (hamza) and 3 (ain) are silent like their letters.
        '7' to 'h', '5' to 'x', '9' to 's', '6' to 't', '8' to 'g',
    )
private const val LATIN_SILENT = "aeiou23"

private fun Char.isArabicLetter(): Boolean = this in '؀'..'ۿ' || this in 'ݐ'..'ݿ'

private fun Char.isBasicLatin(): Boolean = this in 'a'..'z'

private enum class Script { ARABIC, LATIN, OTHER }

private fun scriptOf(normalized: String): Script {
    var arabic = 0
    var latin = 0
    for (char in normalized) {
        when {
            char.isArabicLetter() -> arabic++
            char.isBasicLatin() -> latin++
        }
    }
    return when {
        arabic > 0 && arabic >= latin -> Script.ARABIC
        latin > 0 && arabic == 0 -> Script.LATIN
        else -> Script.OTHER
    }
}

private fun arabicWord(word: String): String =
    buildString {
        word.forEachIndexed { index, char ->
            when {
                char == ARABIC_FINAL_HAA && index > 1 && index == word.lastIndex -> Unit
                char == ARABIC_WAW -> if (index == 0) append('w')
                char in ARABIC_YAA -> if (index == 0) append('y')
                char in ARABIC_SILENT -> Unit
                else -> ARABIC_CONSONANTS[char]?.let(::append)
            }
        }
    }

private fun latinWord(word: String): String =
    buildString {
        var index = 0
        while (index < word.length) {
            val digraph = if (index + 1 < word.length) LATIN_DIGRAPHS[word.substring(index, index + 2)] else null
            if (digraph != null) {
                append(digraph)
                index += 2
                continue
            }
            val char = word[index]
            when {
                char == 'w' -> if (index == 0) append('w')
                char == 'y' -> if (index == 0) append('y')
                char in LATIN_SILENT -> Unit
                char == 'h' && index > 1 && index == word.lastIndex -> Unit
                // Soft c, as in "Nancy" (نانسي) or "Cyrine" (سيرين).
                char == 'c' && word.getOrNull(index + 1)?.let { it in "eiy" } == true -> append('s')
                else -> LATIN_CONSONANTS[char]?.let(::append)
            }
            index++
        }
    }

/** Consonant skeleton of a normalised Arabic or Latin string, words joined, doubled letters collapsed. */
private fun skeleton(
    normalized: String,
    script: Script,
): String {
    val joined =
        normalized
            .split(' ')
            .joinToString("") { if (script == Script.ARABIC) arabicWord(it) else latinWord(it) }
    return buildString {
        for (char in joined) if (isEmpty() || last() != char) append(char)
    }
}

// A skeleton throws away information, so a perfect cross-script match is worth a little less than an exact one.
private const val CROSS_SCRIPT_DISCOUNT = 0.9
private const val MIN_SKELETON_LENGTH = 2

/**
 * 0..1 similarity of two normalised strings when one is Arabic script and the other Latin; null when the
 * pair is not Arabic against Latin, so callers keep their usual comparison.
 */
internal fun crossScriptSimilarity(
    a: String,
    b: String,
): Double? {
    val scriptA = scriptOf(a)
    val scriptB = scriptOf(b)
    val pair = setOf(scriptA, scriptB)
    if (pair != setOf(Script.ARABIC, Script.LATIN)) return null
    val skeletonA = skeleton(a, scriptA)
    val skeletonB = skeleton(b, scriptB)
    if (skeletonA.length < MIN_SKELETON_LENGTH || skeletonB.length < MIN_SKELETON_LENGTH) {
        return if (skeletonA.isNotEmpty() && skeletonA == skeletonB) CROSS_SCRIPT_DISCOUNT else 0.0
    }
    if (skeletonA == skeletonB) return CROSS_SCRIPT_DISCOUNT
    val bigramsA = skeletonA.windowed(2).toSet()
    val bigramsB = skeletonB.windowed(2).toSet()
    val dice = 2.0 * bigramsA.count { it in bigramsB } / (bigramsA.size + bigramsB.size)
    return dice * CROSS_SCRIPT_DISCOUNT
}
