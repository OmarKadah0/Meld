package com.meld.audio

import kotlin.math.log10
import kotlin.math.pow

/** The loudest Omar Music's volume booster goes, as a percentage of the song's own level. */
const val MAX_VOLUME_BOOST_PERCENT = 600f

/** The same limit in dB, which is how the setting is stored. */
val MAX_VOLUME_BOOST_DB: Float = volumeBoostDb(MAX_VOLUME_BOOST_PERCENT)

/** 0 dB is 100 %, +6 dB is about 200 %. */
fun volumeBoostPercent(db: Float): Float = 100f * 10f.pow(db / 20f)

fun volumeBoostDb(percent: Float): Float = 20f * log10(percent.coerceAtLeast(100f) / 100f)
