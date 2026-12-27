package app.webmirror.android.audio

import app.webmirror.android.stream.AudioProfile
import app.webmirror.android.stream.AudioSpec
import io.github.jaredmdobson.concentus.OpusApplication
import io.github.jaredmdobson.concentus.OpusEncoder
import io.github.jaredmdobson.concentus.OpusSignal

/**
 * Opus in pure Java (Concentus), for phones whose MediaCodec has no Opus encoder: exactly one 20 ms chunk of s16le stereo
 * in, one packet out, with the pts of the input. Free of Android classes so it is unit-tested on the JVM.
 */
class SoftwareOpusEncoder(bitrate: Int, complexity: Int) : PacketEncoder {
    private val encoder = OpusEncoder(AudioSpec.SAMPLE_RATE, AudioSpec.CHANNELS, OpusApplication.OPUS_APPLICATION_AUDIO).also {
        it.bitrate = bitrate
        it.complexity = complexity
        it.signalType = OpusSignal.OPUS_SIGNAL_MUSIC
        it.useVBR = true
    }
    private val samples = ShortArray(FRAMES * AudioSpec.CHANNELS)
    private val packet = ByteArray(MAX_PACKET)

    var complexity: Int
        get() = encoder.complexity
        set(value) { encoder.complexity = value }

    override fun encode(pcm: ByteArray, ptsUs: Long, out: (ByteArray, Long) -> Unit) {
        require(pcm.size == samples.size * 2) { "Opus needs ${samples.size * 2} bytes of PCM, got ${pcm.size}" }
        for (i in samples.indices) {
            samples[i] = ((pcm[2 * i].toInt() and 0xff) or (pcm[2 * i + 1].toInt() shl 8)).toShort()
        }
        val n = encoder.encode(samples, 0, FRAMES, packet, 0, packet.size)
        out(packet.copyOf(n), ptsUs)
    }

    override fun release() {} // nothing native to free

    private companion object {
        val FRAMES = AudioProfile.QUALITY.framesPerChunk // 20 ms

        /** Largest Opus packet of one frame. */
        const val MAX_PACKET = 1275 + 1
    }
}
