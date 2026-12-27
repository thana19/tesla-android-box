package app.webmirror.android.audio

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioAttributes
import android.media.AudioRecord
import android.media.AudioTimestamp
import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.projection.MediaProjection
import android.os.Process
import android.util.Log
import app.webmirror.android.stream.AudioPlan
import app.webmirror.android.stream.AudioProfile
import app.webmirror.android.stream.AudioPtsMapper
import app.webmirror.android.stream.AudioSpec
import app.webmirror.android.stream.OpusCpuPolicy
import app.webmirror.android.stream.Packet
import app.webmirror.android.stream.StreamHub
import java.io.IOException

/** Which Opus encoder MediaCodec offers, if any (else [SoftwareOpusEncoder] is used); looked up once. */
object OpusSupport {
    val encoderName: String? by lazy {
        try {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
                .firstOrNull { it.isEncoder && it.supportedTypes.any { t -> t.equals(MediaFormat.MIMETYPE_AUDIO_OPUS, true) } }?.name
        } catch (e: Exception) {
            Log.w("WebMirror", "cannot list codecs for Opus: $e")
            null
        }
    }
}

/** An Opus encoder used on the capture thread only: s16le stereo PCM in, packets out. */
interface PacketEncoder {
    fun encode(pcm: ByteArray, ptsUs: Long, out: (ByteArray, Long) -> Unit)
    fun release()
}

/**
 * Captures what the phone plays (AudioPlaybackCapture on the screen-capture projection) and feeds it to [StreamHub.onAudio] as
 * Opus or PCM packets whose pts are on the video clock (System.nanoTime based). One instance per projection. [apply] starts,
 * stops or restarts the worker thread to match the plan; the video is never touched.
 */
class BrowserAudio(
    private val context: Context,
    private val projection: MediaProjection,
    private val hub: StreamHub,
    /** Recording has started (called on the capture thread). */
    private val onCapturing: () -> Unit,
    /** A human-readable problem ("" never; null = problem gone) for the app. */
    private val onProblem: (String?) -> Unit,
) {
    private val lock = Any()
    private var worker: Worker? = null
    private var current = AudioPlan.OFF

    fun apply(plan: AudioPlan) {
        synchronized(lock) {
            if (plan == current && (worker != null) == plan.active) return
            stopWorker()
            current = plan
            if (plan.active) {
                val w = Worker(plan)
                worker = w
                w.start()
            }
        }
    }

    fun stop() {
        synchronized(lock) {
            stopWorker()
            current = AudioPlan.OFF
        }
    }

    private fun stopWorker() {
        val w = worker ?: return
        worker = null
        w.requestStop()
        if (Thread.currentThread() !== w) {
            try { w.join(1500) } catch (e: InterruptedException) { Thread.currentThread().interrupt() }
        }
    }

    private inner class Worker(private val plan: AudioPlan) : Thread("audio-capture") {
        @Volatile private var stopping = false
        @Volatile private var rec: AudioRecord? = null

        fun requestStop() {
            stopping = true
            try { rec?.stop() } catch (e: Exception) { /* not recording yet */ }
        }

        override fun run() {
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
            var record: AudioRecord? = null
            var enc: PacketEncoder? = null
            var usePcm = false
            try {
                record = createRecord()
                rec = record
                if (plan.codec == AudioSpec.CODEC_OPUS) {
                    enc = openEncoder()
                    if (enc == null) usePcm = true
                }
                if (!usePcm) {
                    onProblem(null)
                    usePcm = !loop(record, enc)
                }
            } catch (e: SecurityException) {
                Log.w(TAG, "audio capture not allowed: $e")
                onProblem("Sound capture was refused by Android (permission or the system).")
            } catch (e: Exception) {
                if (!stopping) {
                    Log.w(TAG, "audio capture failed: $e")
                    onProblem("Sound capture failed: ${e.message ?: e.javaClass.simpleName}")
                }
            } finally {
                try { record?.stop() } catch (e: Exception) { /* ignore */ }
                try { record?.release() } catch (e: Exception) { /* ignore */ }
                enc?.release()
            }
            // After the recorder is released: this replans (PCM for everybody) and starts the next worker.
            if (usePcm) hub.setAudioEncoders(false)
        }

        /** The phone's own encoder when it has one, else the software one; null = neither works. */
        private fun openEncoder(): PacketEncoder? {
            val name = OpusSupport.encoderName
            if (name != null) {
                try {
                    val e = OpusPacketEncoder(plan.profile)
                    Log.i(TAG, "Opus encoder: MediaCodec $name")
                    return e
                } catch (e: Exception) {
                    Log.w(TAG, "Opus encoder $name unusable, trying the software one: $e")
                }
            }
            return try {
                val e = SoftwareOpusEncoder(AudioSpec.SOFTWARE_OPUS_BITRATE, OpusCpuPolicy.START_COMPLEXITY)
                Log.i(TAG, "Opus encoder: software (Concentus), ${AudioSpec.SOFTWARE_OPUS_BITRATE / 1000} kbit/s, complexity ${e.complexity}")
                e
            } catch (e: Exception) {
                Log.w(TAG, "software Opus encoder unusable, switching to PCM: $e")
                null
            }
        }

        private fun createRecord(): AudioRecord {
            // Playback capture needs RECORD_AUDIO. The service only plans sound when it is granted, but the user can
            // withdraw it at any time; the SecurityException is reported by run() like a refusal from Android.
            if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                throw SecurityException("RECORD_AUDIO is not granted")
            }
            val cfg = AudioPlaybackCaptureConfiguration.Builder(projection)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .build()
            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(AudioSpec.SAMPLE_RATE)
                .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
                .build()
            val min = AudioRecord.getMinBufferSize(AudioSpec.SAMPLE_RATE, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT)
            val r = AudioRecord.Builder()
                .setAudioPlaybackCaptureConfig(cfg)
                .setAudioFormat(format)
                .setBufferSizeInBytes(maxOf(min * 2, plan.profile.chunkBytes * 10))
                .build()
            if (r.state != AudioRecord.STATE_INITIALIZED) {
                r.release()
                throw IllegalStateException("the audio recorder could not be initialised")
            }
            return r
        }

        /** Returns false when Opus has to be given up (the encoder failed or is too slow for this phone). */
        private fun loop(record: AudioRecord, enc: PacketEncoder?): Boolean {
            val chunkFrames = plan.profile.framesPerChunk
            val chunkBytes = plan.profile.chunkBytes
            val frameMs = plan.profile.frameMs
            val mapper = AudioPtsMapper()
            val ts = AudioTimestamp()
            var frameIndex = 0L
            val software = enc as? SoftwareOpusEncoder
            val cpu = OpusCpuPolicy()
            val send: (ByteArray, Long) -> Unit = { data, p -> hub.onAudio(Packet(Packet.TYPE_AUDIO, Packet.FLAG_AUDIO_OPUS, p, data), frameMs) }
            val pcm = ByteArray(chunkBytes) // the encoder copies out of it; a PCM packet keeps its array, so it gets its own
            record.startRecording()
            onCapturing()
            Log.i(TAG, "audio capture started: ${plan.codec}, ${frameMs} ms chunks, profile ${plan.profile.key}")
            while (!stopping) {
                val buf = if (enc != null) pcm else ByteArray(chunkBytes)
                var off = 0
                while (off < chunkBytes && !stopping) {
                    val n = record.read(buf, off, chunkBytes - off, AudioRecord.READ_BLOCKING)
                    if (n < 0) throw IOException("audio read error $n")
                    off += n
                }
                if (stopping) break
                val nowNs = System.nanoTime()
                val endFrame = frameIndex + chunkFrames
                if (record.getTimestamp(ts, AudioTimestamp.TIMEBASE_MONOTONIC) == AudioRecord.SUCCESS) {
                    mapper.measure(ts.framePosition, ts.nanoTime, true)
                } else {
                    mapper.measure(endFrame, nowNs, false) // fallback: the chunk ended about when the read returned
                }
                val pts = mapper.ptsUs(frameIndex)
                frameIndex = endFrame
                if (enc == null) {
                    hub.onAudio(Packet(Packet.TYPE_AUDIO, 0, pts, buf), frameMs)
                    continue
                }
                try {
                    val startNs = System.nanoTime()
                    enc.encode(buf, pts, send)
                    if (software != null && !keepsUp(software, cpu, System.nanoTime() - startNs)) return false
                } catch (e: Exception) {
                    Log.w(TAG, "Opus encoding failed, switching to PCM: $e")
                    return false
                } catch (e: AssertionError) { // the software encoder's internal checks
                    Log.w(TAG, "Opus encoding failed, switching to PCM: $e")
                    return false
                }
            }
            Log.i(TAG, "audio capture stopped")
            return true
        }

        /** Applies [OpusCpuPolicy] to the software encoder; false = give up. */
        private fun keepsUp(enc: SoftwareOpusEncoder, cpu: OpusCpuPolicy, encodeNs: Long): Boolean {
            val step = cpu.onFrame(encodeNs)
            cpu.reportMs?.let { Log.i(TAG, "Opus encode average %.1f ms per frame, complexity %d".format(it, enc.complexity)) }
            when (step) {
                OpusCpuPolicy.Step.KEEP -> Unit
                OpusCpuPolicy.Step.LOWER -> {
                    Log.i(TAG, "Opus complexity ${enc.complexity} -> ${cpu.complexity} (%.1f ms per frame)".format(cpu.windowMs))
                    enc.complexity = cpu.complexity
                }
                OpusCpuPolicy.Step.GIVE_UP -> {
                    Log.i(TAG, "Opus too slow even at complexity 0 (%.1f ms per frame), switching to PCM".format(cpu.windowMs))
                    return false
                }
            }
            return true
        }
    }

    companion object {
        private const val TAG = "WebMirror"
    }
}

/**
 * Opus through MediaCodec, synchronous mode on the capture thread: one 20 ms PCM chunk in, zero or more packets out. The pts of an
 * output packet is the pts of the oldest input not yet answered (one packet per input, so the order is the match); the
 * encoder's own timestamps are not relied on. The codec-config buffer (OpusHead) is dropped: WebCodecs needs no `description`
 * for plain stereo Opus.
 */
class OpusPacketEncoder(private val profile: AudioProfile) : PacketEncoder {
    private val codec: MediaCodec
    private val info = MediaCodec.BufferInfo()
    private val ptsFifo = ArrayDeque<Long>()

    init {
        val name = OpusSupport.encoderName ?: throw IllegalStateException("no Opus encoder")
        val mime = MediaFormat.MIMETYPE_AUDIO_OPUS
        val c = MediaCodec.createByCodecName(name)
        try {
            val f = MediaFormat.createAudioFormat(mime, AudioSpec.SAMPLE_RATE, AudioSpec.CHANNELS).apply {
                setInteger(MediaFormat.KEY_BIT_RATE, profile.opusBitrate)
                val range = try { c.codecInfo.getCapabilitiesForType(mime).encoderCapabilities?.complexityRange } catch (e: Exception) { null }
                setInteger(MediaFormat.KEY_COMPLEXITY, range?.clamp(profile.opusComplexity) ?: profile.opusComplexity)
            }
            c.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            c.start()
        } catch (e: Exception) {
            try { c.release() } catch (ignored: Exception) { }
            throw e
        }
        codec = c
    }

    override fun encode(pcm: ByteArray, ptsUs: Long, out: (ByteArray, Long) -> Unit) {
        val idx = codec.dequeueInputBuffer(20_000)
        if (idx >= 0) {
            val ib = codec.getInputBuffer(idx) ?: throw IllegalStateException("no input buffer")
            if (ib.capacity() < pcm.size) throw IllegalStateException("Opus input buffer too small (${ib.capacity()})")
            ib.clear()
            ib.put(pcm)
            codec.queueInputBuffer(idx, 0, pcm.size, ptsUs, 0)
            ptsFifo.addLast(ptsUs)
            if (ptsFifo.size > 50) ptsFifo.removeFirst()
        }
        while (true) {
            val oi = codec.dequeueOutputBuffer(info, 0)
            if (oi == MediaCodec.INFO_TRY_AGAIN_LATER) break
            if (oi < 0) continue // format / buffers changed
            val isConfig = (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
            if (!isConfig && info.size > 0) {
                val data = ByteArray(info.size)
                val ob = codec.getOutputBuffer(oi)
                if (ob != null) {
                    ob.position(info.offset)
                    ob.limit(info.offset + info.size)
                    ob.get(data)
                    out(data, ptsFifo.removeFirstOrNull() ?: info.presentationTimeUs)
                }
            }
            codec.releaseOutputBuffer(oi, false)
        }
    }

    override fun release() {
        try { codec.stop() } catch (e: Exception) { /* ignore */ }
        try { codec.release() } catch (e: Exception) { /* ignore */ }
    }
}
