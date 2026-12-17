package com.meld.playback

import kotlin.random.Random

/**
 * Omar Music: a shuffle that spreads each artist's songs over the whole queue, so the same artist rarely plays twice
 * in a row and does not bunch up at one end.
 *
 * Each artist's songs are put at evenly spaced points of [0, 1) from a random start, moved by a little jitter so that
 * artists with the same number of songs do not keep alternating in the same order, and the queue is ordered by those
 * points. A song with no artist is placed at random.
 */
fun <T> List<T>.spreadShuffled(
    random: Random = Random.Default,
    artistOf: (T) -> String?,
): List<T> {
    if (size < 3) return shuffled(random)
    val placed = ArrayList<Pair<Double, T>>(size)
    groupBy { artistOf(it)?.trim()?.lowercase()?.takeIf(String::isNotEmpty) }.forEach { (artist, songs) ->
        if (artist == null || songs.size == 1) {
            songs.forEach { placed += random.nextDouble() to it }
        } else {
            val gap = 1.0 / songs.size
            val start = random.nextDouble() * gap
            songs.shuffled(random).forEachIndexed { index, song ->
                placed += (start + index * gap + (random.nextDouble() - 0.5) * gap * JITTER) to song
            }
        }
    }
    return placed.sortedBy { it.first }.map { it.second }
}

private const val JITTER = 0.2
