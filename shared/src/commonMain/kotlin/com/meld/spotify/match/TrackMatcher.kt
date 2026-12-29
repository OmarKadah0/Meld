package com.meld.spotify.match

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

private const val TITLE_WEIGHT = 0.45
private const val ARTIST_WEIGHT = 0.30
private const val DURATION_WEIGHT = 0.20
private const val ALBUM_WEIGHT = 0.05

// A weighted sum alone lets one strong signal buy a match (same artist, other song), so each signal also has a floor.
private const val MIN_TITLE = 0.65
private const val MIN_TITLE_HIGH = 0.80
private const val MIN_ARTIST = 0.50
private const val DURATION_HIGH_LIMIT_MS = 15_000L
private const val DURATION_REJECT_LIMIT_MS = 45_000L

// Two uploads of one recording differ by the rounding of their length. That agreement is rare enough by chance to
// make up for a title spelled another way, or for a label's or a fan's channel standing where the artist should.
private const val SAME_LENGTH_MS = 3_000L
private const val MIN_TITLE_SAME_LENGTH = 0.60
private const val MIN_TITLE_OTHER_UPLOADER = 0.70
private const val MIN_WORDS_OTHER_UPLOADER = 3
private const val TITLE_WITHIN_TITLE = 0.95

// One name out of "幸せ - Shiawase". Without the length to back it, it may be a movement or a part of something longer.
private const val TITLE_PART_SAME_LENGTH = 0.95
private const val TITLE_PART = 0.75

private const val MIN_TITLE_EXACT = 0.90
private const val MIN_TITLE_CLOSE = 0.45
private const val MAX_LENGTH_RATIO = 1.6

private const val ARTIST_NAME_MATCH = 0.85
private const val EXTRAS_MISMATCH = 0.10
private const val UNKNOWN_DURATION = 0.5
private const val DURATION_SCALE_MS = 12_000.0
private const val VIDEO_PENALTY = 0.05
private const val EXPLICIT_PENALTY = 0.05

/** Scores YouTube candidates against a Spotify track. Stateless, so safe to call from any thread. */
object TrackMatcher {
    /** Bump when scoring changes enough that stored automatic matches should be recomputed. */
    const val VERSION = 4

    /**
     * 0.80 is the acceptance mark of spotDL's matcher (80/100). With the weights above it takes a matching
     * title and artist plus a duration within about 20 s to get there. Between the two thresholds is where
     * the right song in another version lands (one-sided live or remix marker, drifting duration): playable,
     * but worth flagging. Below 0.65 at least one of title, artist or version is plainly wrong.
     */
    const val ACCEPT_THRESHOLD = 0.80
    const val LOW_CONFIDENCE_THRESHOLD = 0.65

    fun score(
        query: MatchQuery,
        candidate: MatchCandidate,
    ): MatchScore = PreparedQuery(query).score(candidate)

    /** Every candidate, best first; equal scores keep the search order. Rejected ones come last. */
    fun rank(
        query: MatchQuery,
        candidates: List<MatchCandidate>,
    ): List<ScoredCandidate> {
        val prepared = PreparedQuery(query)
        return candidates
            .map { ScoredCandidate(it, prepared.score(it)) }
            .sortedWith(compareBy<ScoredCandidate> { it.score.confidence }.thenByDescending { it.score.total })
    }

    /** The best acceptable candidate (HIGH or LOW confidence), or null when none is a match. */
    fun best(
        query: MatchQuery,
        candidates: List<MatchCandidate>,
    ): ScoredCandidate? = rank(query, candidates).firstOrNull()?.takeIf { it.score.confidence != MatchConfidence.NONE }

    /**
     * For when every search is done and [best] accepted nothing: the candidate a listener would most likely settle
     * for, always LOW, or null when the results are about something else. [topHits] are the ids YouTube itself
     * ranked first for the track, which is what there is to go by when a title is only listed in translation.
     */
    fun closest(
        query: MatchQuery,
        candidates: List<MatchCandidate>,
        topHits: Set<String>,
    ): ScoredCandidate? =
        rank(query, candidates)
            .filter { (candidate, score) -> score.isTheSong && isClose(query, candidate, score, candidate.id in topHits) }
            .maxByOrNull { it.score.total }
            ?.let { it.copy(score = it.score.copy(confidence = MatchConfidence.LOW, rejectReason = null)) }

    private fun isClose(
        query: MatchQuery,
        candidate: MatchCandidate,
        score: MatchScore,
        isTopHit: Boolean,
    ): Boolean {
        val wanted = query.durationMs?.takeIf { it > 0 }
        val length = candidate.durationMs?.takeIf { it > 0 }
        val sameLength = wanted != null && length != null && abs(wanted - length) <= SAME_LENGTH_MS
        val otherLength = wanted != null && length != null && max(wanted, length) > MAX_LENGTH_RATIO * min(wanted, length)
        val sameArtist = score.artist == null || score.artist >= MIN_ARTIST
        return when {
            otherLength -> false
            !sameArtist -> score.title >= MIN_TITLE_EXACT && (sameLength || isTopHit)
            score.title >= MIN_TITLE -> true
            !sameLength -> false
            else -> score.title >= MIN_TITLE_CLOSE || (isTopHit && isTranslated(query.title, candidate.title))
        }
    }
}

private class PreparedQuery(
    private val query: MatchQuery,
) {
    private val title = parseTitle(query.title)
    private val artists = (query.artists.flatMap(::splitArtists) + title.featured).distinct()
    private val album = query.album?.let { parseTitle(it).primary }.orEmpty()
    private val titleWords = markersIn(title.primary)

    fun score(candidate: MatchCandidate): MatchScore {
        val parsed = parseTitle(candidate.title, artists)
        // Video titles often carry the artist ("Queen | Bohemian Rhapsody"): credit it and compare the rest.
        val named = artists.filter { " ${parsed.primary} ".contains(" $it ") && !" ${title.primary} ".contains(" $it ") }
        val primary =
            named
                .fold(" ${parsed.primary} ") { text, name -> text.replace(" $name ", " ") }
                .trim()
                .ifEmpty { parsed.primary }
        val wholeTitle = normalizeText(candidate.title)
        // The same in the other script, where the name cannot be cut out: "حبك عشقك يا موزتي - عصام صاصا" for Essam Sasa.
        val alsoNamed =
            if (candidate.kind == CandidateKind.VIDEO) {
                artists.filter { isNameWithin(it, wholeTitle) && !isNameWithin(it, title.primary) }
            } else {
                emptyList()
            }
        val candidateArtists = (candidate.artists.flatMap(::splitArtists) + parsed.featured + named + alsoNamed).distinct()

        val deltaMs =
            query.durationMs?.takeIf { it > 0 }?.let { wanted ->
                candidate.durationMs?.takeIf { it > 0 }?.let { abs(wanted - it) }
            }
        val sameLength = deltaMs != null && deltaMs <= SAME_LENGTH_MS
        // An uploader writes anything around a video's title and credits it to a channel; a release does neither.
        val sameLengthVideo = sameLength && candidate.kind == CandidateKind.VIDEO
        val crossScript = crossScriptSimilarity(title.primary, primary)
        val partScore = (if (sameLength) TITLE_PART_SAME_LENGTH else TITLE_PART) * partSimilarity(title, parsed)

        val titleScore =
            maxOf(
                similarity(join(title.primary, title.extras), join(primary, parsed.extras)),
                similarity(title.primary, primary) - if (title.extras == parsed.extras) 0.0 else EXTRAS_MISMATCH,
                crossScript ?: 0.0,
                partScore,
                if (sameLengthVideo) TITLE_WITHIN_TITLE * similarityWithin(title.primary, wholeTitle) else 0.0,
            )
        val creditedScore = if (artists.isEmpty()) null else artistSimilarity(artists, candidateArtists)
        // Somebody else's channel says nothing about who sings.
        val otherUploader =
            creditedScore != null && creditedScore < MIN_ARTIST && sameLengthVideo &&
                titleScore >= MIN_TITLE_OTHER_UPLOADER && title.primary.split(' ').size >= MIN_WORDS_OTHER_UPLOADER
        val artistScore = creditedScore.takeUnless { otherUploader }
        // Titles in one script and both from a release are spelled alike, so there the length excuses nothing.
        val spelledFreely = artistScore != null && (sameLengthVideo || (sameLength && crossScript != null))
        val durationScore = deltaMs?.let { exp(-(it / DURATION_SCALE_MS) * (it / DURATION_SCALE_MS)) }
        val albumScore =
            candidate.album
                ?.let { parseTitle(it).primary }
                ?.takeIf { album.isNotEmpty() && it.isNotEmpty() }
                ?.let { similarity(album, it) }

        // A marker word inside the song name itself ("Live Forever") only counts when the other side lacks it.
        val candidateWords = markersIn(primary)
        val queryMarkers = title.markers.keys + (titleWords - candidateWords)
        val candidateMarkers = parsed.markers.keys + (candidateWords - titleWords)
        val oneSided =
            (queryMarkers - candidateMarkers) + (candidateMarkers - queryMarkers) +
                title.markers
                    .filter { (marker, detail) ->
                        val other = parsed.markers[marker].orEmpty()
                        detail.isNotEmpty() && other.isNotEmpty() && detail.none { it in other }
                    }.keys

        val signals =
            listOfNotNull(
                TITLE_WEIGHT to titleScore,
                artistScore?.let { ARTIST_WEIGHT to it },
                DURATION_WEIGHT to (durationScore ?: UNKNOWN_DURATION),
                albumScore?.let { ALBUM_WEIGHT to it },
            )
        val explicitMismatch = query.explicit != null && candidate.explicit != null && query.explicit != candidate.explicit
        val penalty =
            oneSided.sumOf { it.penalty } +
                (if (candidate.kind == CandidateKind.VIDEO) VIDEO_PENALTY else 0.0) +
                (if (explicitMismatch) EXPLICIT_PENALTY else 0.0)
        val total = (signals.sumOf { it.first * it.second } / signals.sumOf { it.first } - penalty).coerceIn(0.0, 1.0)

        val rejectReason =
            when {
                titleScore < (if (spelledFreely) MIN_TITLE_SAME_LENGTH else MIN_TITLE) -> RejectReason.TITLE
                artistScore != null && artistScore < MIN_ARTIST -> RejectReason.ARTIST
                deltaMs != null && deltaMs > DURATION_REJECT_LIMIT_MS -> RejectReason.DURATION
                total < TrackMatcher.LOW_CONFIDENCE_THRESHOLD -> RejectReason.SCORE
                else -> null
            }
        val verified = titleScore >= MIN_TITLE_HIGH && artistScore != null && deltaMs != null && deltaMs <= DURATION_HIGH_LIMIT_MS
        return MatchScore(
            total = total,
            confidence =
                when {
                    rejectReason != null -> MatchConfidence.NONE
                    verified && total >= TrackMatcher.ACCEPT_THRESHOLD -> MatchConfidence.HIGH
                    else -> MatchConfidence.LOW
                },
            title = titleScore,
            artist = artistScore,
            duration = durationScore,
            album = albumScore,
            oneSidedMarkers = oneSided,
            penalty = penalty,
            rejectReason = rejectReason,
        )
    }
}

/** Whether the titles are written in scripts nothing here can compare, so that their difference says nothing. */
private fun isTranslated(
    a: String,
    b: String,
): Boolean {
    val lettersA = normalizeText(a).filter(Char::isLetter).toSet()
    val lettersB = normalizeText(b).filter(Char::isLetter).toSet()
    return lettersA.none { it in lettersB } && crossScriptSimilarity(normalizeText(a), normalizeText(b)) == null
}

/** Same script or not. */
private fun anySimilarity(
    a: String,
    b: String,
): Double = max(similarity(a, b), crossScriptSimilarity(a, b) ?: 0.0)

/**
 * Either title against the pieces of the other: YouTube writes "幸せ - Shiawase" where Spotify has one of the two, and
 * Spotify adds "- فيلم ..." where YouTube has the song's name alone.
 */
private fun partSimilarity(
    query: ParsedTitle,
    candidate: ParsedTitle,
): Double {
    val ofCandidate = candidate.parts.takeIf { it.size > 1 }.orEmpty().maxOfOrNull { anySimilarity(query.primary, it) } ?: 0.0
    val ofQuery = if (query.parts.size > 1) anySimilarity(query.parts.first(), candidate.primary) else 0.0
    return max(ofCandidate, ofQuery)
}

/** How well [title] is found inside [text], whose uploader may have put anything before and after it. */
private fun similarityWithin(
    title: String,
    text: String,
): Double {
    val titleWords = title.split(' ')
    val size = titleWords.size
    val words = text.split(' ')
    // One word is found inside too many other titles, and "No. 5" is not in a title that says "No. 9".
    if (size < 2 || titleWords.any { it.all(Char::isDigit) && it !in words }) return 0.0
    return (max(size - 1, 2)..size + 1)
        .flatMap { words.windowed(it) }
        .maxOfOrNull { window -> window.joinToString(" ").let { anySimilarity(title, it) } }
        ?: 0.0
}

private fun isNameWithin(
    name: String,
    text: String,
): Boolean = similarityWithin(name, text) >= ARTIST_NAME_MATCH

private fun join(
    primary: String,
    extras: String,
): String = if (extras.isEmpty()) primary else "$primary $extras".trim()

// "Essam Sasa" and "Essam Saasa" are one singer, and a short name is too short for the similarity to say so.
private fun withoutDoubledLetters(name: String): String = name.filterIndexed { index, char -> index == 0 || name[index - 1] != char }

private fun isSameName(
    a: String,
    b: String,
): Boolean = anySimilarity(a, b) >= ARTIST_NAME_MATCH || withoutDoubledLetters(a) == withoutDoubledLetters(b)

private const val ARABIC_AND = " و"

/** The Arabic "and" is written onto the next name, so it only looks like one: "وعلي بدر" has it, "وائل كفوري" does not. */
private fun joinedNames(credit: String): List<String> =
    if (ARABIC_AND in credit) listOf(credit) + credit.split(ARABIC_AND) else listOf(credit)

// Order-insensitive. Either side may list only some of the artists, so the smaller list carries most of the weight.
private fun artistSimilarity(
    query: List<String>,
    candidate: List<String>,
): Double {
    if (candidate.isEmpty()) return 0.0
    val matched =
        query.count { name ->
            candidate.any { other -> joinedNames(name).any { a -> joinedNames(other).any { b -> isSameName(a, b) } } }
        }
    val score = 0.7 * matched / min(query.size, candidate.size) + 0.3 * matched / max(query.size, candidate.size)
    return score.coerceAtMost(1.0)
}
