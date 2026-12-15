package com.meld.android.audio

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.metrolist.shared.settings.Settings
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.roundToInt

/** What the effects read from the settings once per buffer. */
internal data class VoiceEffects(
    /** 0 = off, 1 = the centre (where the lead vocal sits) fully removed above the bass. */
    val karaoke: Float,
    /** 0 = off, 1 = the most reverb. */
    val reverb: Float,
    /** 0 = a small room, 1 = a hall. */
    val room: Float,
) {
    val off: Boolean get() = karaoke <= 0f && reverb <= 0f

    companion object {
        fun fromSettings(): VoiceEffects {
            val settings = Settings.shared
            return VoiceEffects(
                karaoke = if (settings.meldKaraokeEnabled) settings.meldKaraokeStrength.coerceIn(0f, 1f) else 0f,
                reverb = settings.meldReverbAmount.coerceIn(0f, 1f),
                room = settings.meldReverbRoom.coerceIn(0f, 1f),
            )
        }
    }
}

/**
 * Omar Music: karaoke (vocal removal) and reverb on the PCM the player plays, after the equalizer.
 *
 * Karaoke removes what both channels share, which in most mixes is the lead vocal, and keeps that shared part
 * below [KARAOKE_BASS_HZ] so kick and bass stay. Mono audio has no stereo picture to separate, so karaoke leaves
 * it alone. Reverb is a Schroeder/Freeverb network of four combs and two allpasses per channel.
 * 16-bit PCM only, like the equalizer; any other encoding passes through untouched.
 */
@OptIn(UnstableApi::class)
internal class VoiceEffectsAudioProcessor(
    private val effects: () -> VoiceEffects = VoiceEffects::fromSettings,
) : BaseAudioProcessor() {
    private var channels = 0
    private var sampleRate = 0
    private var samples = ShortArray(0)
    private var bassState = 0f
    private var bassState2 = 0f
    private var bassCoefficient = 0f
    private var reverbs: Array<Reverb> = emptyArray()

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT || inputAudioFormat.channelCount !in 1..2) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        channels = inputAudioFormat.channelCount
        sampleRate = inputAudioFormat.sampleRate
        bassCoefficient = (1.0 - exp(-2.0 * PI * KARAOKE_BASS_HZ / sampleRate)).toFloat()
        reverbs = Array(channels) { channel -> Reverb(sampleRate, stereoSpread = if (channel == 1) STEREO_SPREAD else 0) }
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val output = replaceOutputBuffer(size)
        val current = effects()
        if (current.off) {
            output.put(inputBuffer)
            output.flip()
            return
        }
        val count = size / 2
        if (samples.size < count) samples = ShortArray(count)
        // Media3 PCM buffers use native byte order, which the short views inherit.
        inputBuffer.asShortBuffer().get(samples, 0, count)
        inputBuffer.position(inputBuffer.limit())

        if (channels == 2 && current.karaoke > 0f) removeCentre(count, current.karaoke)
        if (current.reverb > 0f) addReverb(count, current.reverb, current.room)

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
            val left = samples[i].toFloat()
            val right = samples[i + 1].toFloat()
            val mid = (left + right) * 0.5f
            val side = (left - right) * 0.5f
            // Two one-pole stages: one lets too much of the voice's lower range through.
            bassState += bassCoefficient * (mid - bassState)
            bassState2 += bassCoefficient * (bassState - bassState2)
            val keptMid = mid + (bassState2 - mid) * strength
            samples[i] = clip(keptMid + side)
            samples[i + 1] = clip(keptMid - side)
            i += 2
        }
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
            val input = samples[i].toFloat()
            samples[i] = clip(input * dry + reverb.process(input, feedback) * wet)
            i++
        }
    }

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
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

        fun clip(value: Float): Short = value.coerceIn(Short.MIN_VALUE.toFloat(), Short.MAX_VALUE.toFloat()).toInt().toShort()
    }
}
