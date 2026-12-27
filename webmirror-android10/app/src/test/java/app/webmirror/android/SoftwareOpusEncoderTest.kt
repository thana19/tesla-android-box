package app.webmirror.android

import app.webmirror.android.audio.SoftwareOpusEncoder
import app.webmirror.android.stream.AudioProfile
import app.webmirror.android.stream.AudioSpec
import io.github.jaredmdobson.concentus.OpusDecoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class SoftwareOpusEncoderTest {
    private val frames = AudioProfile.QUALITY.framesPerChunk
    private val chunkBytes = AudioProfile.QUALITY.chunkBytes

    /** The [n]th 20 ms chunk of a 440 Hz sine on both channels, s16le. */
    private fun sine(n: Int): ByteArray {
        val b = ByteArray(chunkBytes)
        for (i in 0 until frames) {
            val v = (10_000 * sin(2 * PI * 440 * (n * frames + i) / AudioSpec.SAMPLE_RATE)).toInt()
            for (c in 0 until AudioSpec.CHANNELS) {
                val at = (i * AudioSpec.CHANNELS + c) * 2
                b[at] = v.toByte()
                b[at + 1] = (v shr 8).toByte()
            }
        }
        return b
    }

    @Test
    fun `one second of sine becomes 50 packets that decode to the same tone`() {
        val enc = SoftwareOpusEncoder(AudioSpec.SOFTWARE_OPUS_BITRATE, 5)
        val packets = mutableListOf<Pair<ByteArray, Long>>()
        val pcm = ByteArray(chunkBytes) // reused, like the capture loop does
        for (n in 0 until 50) {
            sine(n).copyInto(pcm)
            enc.encode(pcm, 1_000_000L + n * 20_000L) { data, pts -> packets.add(data to pts) }
        }
        enc.release()

        assertEquals(50, packets.size)
        assertEquals(List(50) { 1_000_000L + it * 20_000L }, packets.map { it.second })
        assertTrue(packets.all { it.first.size in 3..1275 })
        // 128 kbit/s is 320 bytes per packet; VBR may spend less or a bit more on a pure tone.
        val average = packets.sumOf { it.first.size } / packets.size
        assertTrue("average packet $average bytes", average in 80..450)

        val decoder = OpusDecoder(AudioSpec.SAMPLE_RATE, AudioSpec.CHANNELS)
        val out = ShortArray(50 * frames * AudioSpec.CHANNELS)
        for ((n, p) in packets.withIndex()) {
            assertEquals(frames, decoder.decode(p.first, 0, p.first.size, out, n * frames * AudioSpec.CHANNELS, frames, false))
        }
        for (c in 0 until AudioSpec.CHANNELS) {
            // Skip the lookahead and the start, then see how much of the signal is the 440 Hz tone (any phase).
            var re = 0.0
            var im = 0.0
            var energy = 0.0
            val from = 2 * frames
            val count = 50 * frames - from
            for (i in from until from + count) {
                val v = out[i * AudioSpec.CHANNELS + c].toDouble()
                val a = 2 * PI * 440 * i / AudioSpec.SAMPLE_RATE
                re += v * cos(a)
                im += v * sin(a)
                energy += v * v
            }
            val amplitude = 2 * sqrt(re * re + im * im) / count
            assertEquals("amplitude, channel $c", 10_000.0, amplitude, 1_000.0)
            assertTrue("share of the tone, channel $c", amplitude * amplitude / 2 / (energy / count) > 0.98)
        }
    }

    @Test
    fun `complexity can be changed while encoding`() {
        val enc = SoftwareOpusEncoder(AudioSpec.SOFTWARE_OPUS_BITRATE, 5)
        var packets = 0
        for ((n, c) in listOf(5, 3, 1, 0).withIndex()) {
            enc.complexity = c
            assertEquals(c, enc.complexity)
            enc.encode(sine(n), 0) { _, _ -> packets++ }
        }
        assertEquals(4, packets)
    }

    @Test
    fun `a chunk of the wrong length is refused and the encoder stays usable`() {
        val enc = SoftwareOpusEncoder(AudioSpec.SOFTWARE_OPUS_BITRATE, 5)
        var packets = 0
        for (size in listOf(0, 1, chunkBytes / 2, chunkBytes - 1, chunkBytes + 4)) {
            assertThrows(IllegalArgumentException::class.java) { enc.encode(ByteArray(size), 0) { _, _ -> packets++ } }
        }
        assertEquals(0, packets)
        enc.encode(sine(0), 0) { _, _ -> packets++ }
        assertEquals(1, packets)
    }
}
