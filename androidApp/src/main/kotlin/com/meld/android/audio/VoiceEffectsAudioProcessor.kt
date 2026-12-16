package com.meld.android.audio

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.meld.audio.MAX_VOLUME_BOOST_DB
import com.metrolist.shared.settings.Settings
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.tanh

/** What the effects read from the settings once per buffer. */
internal data class VoiceEffects(
    /** 0 = off, 1 = the centre (where the lead vocal sits) fully removed above the bass. */
    val karaoke: Float,
    /** 0 = off, 1 = the most reverb. */
    val reverb: Float,
    /** 0 = a small room, 1 = a hall. */
    val room: Float,
    /** Linear gain of the volume booster, 1 = off. */
    val boost: Float = 1f,
    /** -1 = left only, 0 = centre, 1 = right only. */
    val balance: Float = 0f,
    /** Both channels mixed into each ear. */
    val mono: Boolean = false,
) {
    val off: Boolean get() = karaoke <= 0f && reverb <= 0f && boost <= 1f && balance == 0f && !mono

    companion object {
        fun fromSettings(): VoiceEffects {
            val settings = Settings.shared
            return VoiceEffects(
                karaoke = if (settings.meldKaraokeEnabled) settings.meldKaraokeStrength.coerceIn(0f, 1f) else 0f,
                reverb = settings.meldReverbAmount.coerceIn(0f, 1f),
                room = settings.meldReverbRoom.coerceIn(0f, 1f),
                boost = 10f.pow(settings.meldVolumeBoostDb.coerceIn(0f, MAX_VOLUME_BOOST_DB) / 20f),
                balance = settings.meldBalance.coerceIn(-1f, 1f),
                mono = settings.meldMono,
            )
        }
    }
}

/**
 * Omar Music: karaoke (vocal removal), reverb, mono, balance and the volume booster on the PCM the player
 * plays, after the equalizer.
 *
 * Karaoke removes what both channels share, which in most mixes is the lead vocal, and keeps that shared part
 * below [KARAOKE_BASS_HZ] so kick and bass stay. Mono audio has no stereo picture to separate, so karaoke leaves
 * it alone. Reverb is a Schroeder/Freeverb network of four combs and two allpasses per channel.
 * Everything is worked in floats and goes through one peak limiter at the end, so the booster and the reverb
 * turn the gain down on loud passages instead of clipping them.
 * 16-bit PCM only, like the equalizer; any other encoding passes through untouched.
 */
@OptIn(UnstableApi::class)
internal class VoiceEffectsAudioProcessor(
    private val effects: () -> VoiceEffects = VoiceEffects::fromSettings,
) : BaseAudioProcessor() {
    private var channels = 0
    private var sampleRate = 0
    private var samples = ShortArray(0)
    private var work = FloatArray(0)
    private var bassState = 0f
    private var bassState2 = 0f
    private var bassCoefficient = 0f
    private var reverbs: Array<Reverb> = emptyArray()
    private var limiterGain = 1f
    private var limiterRelease = 0f
    private var limiterAttack = 0f
    private var lookaheadFrames = 1
    private var delay = FloatArray(0)
    private var queueGain = FloatArray(0)
    private var queueFrame = LongArray(0)
    private var queueHead = 0
    private var queueSize = 0
    private var frameCount = 0L

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT || inputAudioFormat.channelCount !in 1..2) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        channels = inputAudioFormat.channelCount
        sampleRate = inputAudioFormat.sampleRate
        bassCoefficient = (1.0 - exp(-2.0 * PI * KARAOKE_BASS_HZ / sampleRate)).toFloat()
        limiterRelease = exp(-1.0 / (LIMITER_RELEASE_SECONDS * sampleRate)).toFloat()
        lookaheadFrames = (LIMITER_LOOKAHEAD_SECONDS * sampleRate).roundToInt().coerceAtLeast(1)
        // Most of the way down within the look-ahead, so the gain is low by the time the peak leaves the delay.
        limiterAttack = (1.0 - exp(-LIMITER_ATTACK_SPEED / lookaheadFrames)).toFloat()
        delay = FloatArray(lookaheadFrames * channels)
        queueGain = FloatArray(lookaheadFrames + 1)
        queueFrame = LongArray(lookaheadFrames + 1)
        resetLimiter()
        reverbs = Array(channels) { channel -> Reverb(sampleRate, stereoSpread = if (channel == 1) STEREO_SPREAD else 0) }
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val output = replaceOutputBuffer(size)
        val current = effects()
        if (current.off) {
            if (frameCount != 0L) resetLimiter()
            output.put(inputBuffer)
            output.flip()
            return
        }
        val count = size / 2
        if (samples.size < count) {
            samples = ShortArray(count)
            work = FloatArray(count)
        }
        // Media3 PCM buffers use native byte order, which the short views inherit.
        inputBuffer.asShortBuffer().get(samples, 0, count)
        inputBuffer.position(inputBuffer.limit())
        for (i in 0 until count) work[i] = samples[i].toFloat()

        if (channels == 2 && current.karaoke > 0f) removeCentre(count, current.karaoke)
        if (current.reverb > 0f) addReverb(count, current.reverb, current.room)
        if (channels == 2 && (current.mono || current.balance != 0f)) shapeStereo(count, current.mono, current.balance)
        val boost = current.boost.coerceAtLeast(1f)
        if (boost > 1f) {
            // A limiter alone only turns a loud master back down to where it was; rounding the peaks off is
            // what makes it louder. The limiter caps how hard the clipper is driven, which bounds the distortion.
            limit(count, boost, BOOST_DRIVE_CEILING)
            softClip(count)
        } else {
            limit(count, 1f, LIMITER_CEILING)
        }

        for (i in 0 until count) samples[i] = clip(work[i])
        output.asShortBuffer().put(samples, 0, count)
        output.position(count * 2)
        output.flip()
    }

    private fun removeCentre(
        count: Int,
        strength: Float,
    ) {
        var i = 0
        while (i + 1 < count) {
            val left = work[i]
            val right = work[i + 1]
            val mid = (left + right) * 0.5f
            val side = (left - right) * 0.5f
            // Two one-pole stages: one lets too much of the voice's lower range through.
            bassState += bassCoefficient * (mid - bassState)
            bassState2 += bassCoefficient * (bassState - bassState2)
            val keptMid = mid + (bassState2 - mid) * strength
            work[i] = keptMid + side
            work[i + 1] = keptMid - side
            i += 2
        }
    }

    private fun shapeStereo(
        count: Int,
        mono: Boolean,
        balance: Float,
    ) {
        val leftGain = (1f - balance).coerceAtMost(1f)
        val rightGain = (1f + balance).coerceAtMost(1f)
        var i = 0
        while (i + 1 < count) {
            var left = work[i]
            var right = work[i + 1]
            if (mono) {
                val mid = (left + right) * 0.5f
                left = mid
                right = mid
            }
            work[i] = left * leftGain
            work[i + 1] = right * rightGain
            i += 2
        }
    }

    /**
     * Applies [gain] and holds every frame under [ceiling] with a look-ahead limiter: the audio is delayed by
     * [LIMITER_LOOKAHEAD_SECONDS], the gain starts falling that much before a peak arrives instead of on it, and it
     * comes back over [LIMITER_RELEASE_SECONDS]. Falling early is what keeps a large boost (200 %, 400 %) from
     * crackling on drums. The gain needed over the look-ahead window is its minimum, kept in a monotonic queue.
     */
    private fun limit(
        count: Int,
        gain: Float,
        ceiling: Float,
    ) {
        val window = lookaheadFrames
        var frame = 0
        while (frame < count) {
            val end = minOf(frame + channels, count)
            var peak = 0f
            for (i in frame until end) peak = maxOf(peak, abs(work[i] * gain))
            val needed = if (peak > ceiling) ceiling / peak else 1f

            // Window minimum of the needed gain over the frames still in the delay line.
            while (queueSize > 0 && queueGain[(queueHead + queueSize - 1) % queueGain.size] >= needed) queueSize--
            val tail = (queueHead + queueSize) % queueGain.size
            queueGain[tail] = needed
            queueFrame[tail] = frameCount
            queueSize++
            while (queueFrame[queueHead] < frameCount - window) {
                queueHead = (queueHead + 1) % queueGain.size
                queueSize--
            }
            val target = queueGain[queueHead]
            limiterGain =
                if (target < limiterGain) {
                    limiterGain + (target - limiterGain) * limiterAttack
                } else {
                    target + (limiterGain - target) * limiterRelease
                }

            val applied = gain * limiterGain
            val slot = (frameCount % window).toInt() * channels
            for (i in frame until end) {
                val channel = i - frame
                val delayed = delay[slot + channel]
                delay[slot + channel] = work[i]
                work[i] = delayed * applied
            }
            frameCount++
            frame = end
        }
    }

    /** Linear up to [CLIP_KNEE], then bends smoothly towards [LIMITER_CEILING] without ever reaching it. */
    private fun softClip(count: Int) {
        val range = LIMITER_CEILING - CLIP_KNEE
        for (i in 0 until count) {
            val sample = work[i]
            val magnitude = abs(sample)
            if (magnitude > CLIP_KNEE) {
                val bent = CLIP_KNEE + range * tanh((magnitude - CLIP_KNEE) / range)
                work[i] = if (sample < 0f) -bent else bent
            }
        }
    }

    private fun resetLimiter() {
        limiterGain = 1f
        frameCount = 0L
        queueHead = 0
        queueSize = 0
        delay.fill(0f)
    }

    private fun addReverb(
        count: Int,
        amount: Float,
        room: Float,
    ) {
        val feedback = ROOM_FEEDBACK_MIN + room * ROOM_FEEDBACK_RANGE
        val dry = 1f - amount * DRY_DUCK
        val wet = amount * WET_GAIN
        var i = 0
        while (i < count) {
            val reverb = reverbs[i % channels]
            val input = work[i]
            work[i] = input * dry + reverb.process(input, feedback) * wet
            i++
        }
    }

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        resetLimiter()
        bassState = 0f
        bassState2 = 0f
        reverbs.forEach(Reverb::clear)
    }

    override fun onReset() {
        channels = 0
        sampleRate = 0
        bassState = 0f
        bassState2 = 0f
        reverbs = emptyArray()
    }

    private class Reverb(
        sampleRate: Int,
        stereoSpread: Int,
    ) {
        private val scale = sampleRate / 44_100f
        private val combs = COMB_TUNINGS.map { Comb(((it + stereoSpread) * scale).roundToInt().coerceAtLeast(1)) }
        private val allpasses = ALLPASS_TUNINGS.map { Allpass(((it + stereoSpread) * scale).roundToInt().coerceAtLeast(1)) }

        fun process(
            input: Float,
            feedback: Float,
        ): Float {
            val scaled = input * INPUT_GAIN
            var out = 0f
            for (comb in combs) out += comb.process(scaled, feedback)
            for (allpass in allpasses) out = allpass.process(out)
            return out
        }

        fun clear() {
            combs.forEach(Comb::clear)
            allpasses.forEach(Allpass::clear)
        }
    }

    private class Comb(
        length: Int,
    ) {
        private val buffer = FloatArray(length)
        private var index = 0
        private var filtered = 0f

        fun process(
            input: Float,
            feedback: Float,
        ): Float {
            val output = buffer[index]
            filtered = output * (1f - DAMPING) + filtered * DAMPING
            buffer[index] = input + filtered * feedback
            if (++index == buffer.size) index = 0
            return output
        }

        fun clear() {
            buffer.fill(0f)
            filtered = 0f
        }
    }

    private class Allpass(
        length: Int,
    ) {
        private val buffer = FloatArray(length)
        private var index = 0

        fun process(input: Float): Float {
            val buffered = buffer[index]
            val output = buffered - input
            buffer[index] = input + buffered * ALLPASS_FEEDBACK
            if (++index == buffer.size) index = 0
            return output
        }

        fun clear() = buffer.fill(0f)
    }

    private companion object {
        const val KARAOKE_BASS_HZ = 160.0

        // Freeverb's tunings at 44.1 kHz; the right channel's lines are a little longer, for width.
        val COMB_TUNINGS = intArrayOf(1116, 1188, 1277, 1356)
        val ALLPASS_TUNINGS = intArrayOf(556, 441)
        const val STEREO_SPREAD = 23
        const val INPUT_GAIN = 0.03f
        const val DAMPING = 0.25f
        const val ALLPASS_FEEDBACK = 0.5f
        const val ROOM_FEEDBACK_MIN = 0.7f
        const val ROOM_FEEDBACK_RANGE = 0.28f
        const val DRY_DUCK = 0.35f
        const val WET_GAIN = 3f
        const val LIMITER_CEILING = 31_784f // 0.97 of full scale
        const val LIMITER_RELEASE_SECONDS = 0.1
        const val CLIP_KNEE = 18_022f // 0.55 of full scale
        const val BOOST_DRIVE_CEILING = 65_534f // twice full scale: at most about 6 dB into the clipper
        const val LIMITER_LOOKAHEAD_SECONDS = 0.004
        const val LIMITER_ATTACK_SPEED = 6.0

        fun clip(value: Float): Short = value.coerceIn(Short.MIN_VALUE.toFloat(), Short.MAX_VALUE.toFloat()).toInt().toShort()
    }
}
