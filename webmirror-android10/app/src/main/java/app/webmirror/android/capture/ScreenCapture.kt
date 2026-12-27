package app.webmirror.android.capture

import android.content.Context
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.projection.MediaProjection
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Display
import app.webmirror.android.encode.CodecSupport
import app.webmirror.android.encode.FrameEncoder
import app.webmirror.android.encode.JpegEncoder
import app.webmirror.android.encode.VideoEncoder
import app.webmirror.android.stream.BitrateController
import app.webmirror.android.stream.EncoderRetry
import app.webmirror.android.stream.FpsGovernor
import app.webmirror.android.stream.StreamConfig
import app.webmirror.android.stream.StreamHub
import app.webmirror.android.stream.ThermalMonitor
import app.webmirror.android.stream.ThermalPolicy

/**
 * Owns the one VirtualDisplay of a MediaProjection (Android 14+ allows only one per projection, so it is
 * created once and later only resized and re-targeted with setSurface) and the encoder drawing from it.
 * Rotation comes from [onContentResized] (MediaProjection.Callback.onCapturedContentResize) on Android 14+,
 * and from the display listener before that. Preset and config changes go through their own methods.
 *
 * The projection itself (consent result, callback, stop) belongs to the service; this class only needs a
 * projection that already has its callback registered.
 */
class ScreenCapture(
    context: Context,
    private val projection: MediaProjection,
    private val hub: StreamHub,
    initialPreset: Preset,
    initialConfig: StreamConfig = StreamConfig(),
    /** Called with a multi-line description of the encoder state whenever it is (re)built or learns more. */
    private val onEncoderReport: (String?) -> Unit = {},
) {
    private val appContext = context.applicationContext
    private val displayManager = appContext.getSystemService(DisplayManager::class.java)
    private val thread = HandlerThread("capture").apply { start() }
    private val handler = Handler(thread.looper)

    /** Adaptive bitrate (H.264) / quality (JPEG): evaluated every [BitrateController.TICK_MS] on [handler]. */
    private val controller = BitrateController(0, 0)
    private val reportLock = Any()
    private var baseReport: String? = null
    private var lastTargetLogMs = 0L

    /**
     * Automatic fallback from 60 to 30 fps when the viewer cannot keep up (preset Smoothest only). Evaluated every
     * [FpsGovernor.WINDOW_MS] on [handler]; a change rebuilds the encoder at the new rate (same path as a preset change).
     */
    private val governor = FpsGovernor()
    private var lastGovernorMs = 0L

    /**
     * Heat protection (always on): the phone's thermal status caps the frame rate and the bitrate ceiling. Evaluated in [thermalTick]
     * every [BitrateController.TICK_MS]; effective fps = min(preset/governor fps, cap), ceiling = min(existing ceiling, cap).
     */
    private val thermalMonitor = ThermalMonitor(appContext)
    private val thermal = ThermalPolicy()
    private var governorPaused = false

    /** Brings video back after an encoder failure left the stream in JPEG (or without an encoder). */
    private val retry = EncoderRetry()

    /** The frame rate the running video encoder was built with. */
    private var encoderFps = 0

    private var preset = initialPreset
    private var config = initialConfig
    private var virtualDisplay: VirtualDisplay? = null
    private var encoder: FrameEncoder? = null
    private var mode = StreamHub.MODE_JPEG

    /** MediaCodec name of the video encoder in use (null in JPEG mode). */
    private var activeEncoder: String? = null
    private var size = CaptureSize.Size(0, 0)
    private var released = false

    /** Size of the mirrored content as the system reports it (API 34+, via [onContentResized]); null until the first report. */
    private var contentSize: CaptureSize.Size? = null

    /** Registered only before API 34 (see [start]); on 34+ the content-resize callback is the single source of rotation. */
    private var displayListenerRegistered = false

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {}
        override fun onDisplayRemoved(displayId: Int) {}
        override fun onDisplayChanged(displayId: Int) {
            if (displayId == Display.DEFAULT_DISPLAY) reconfigure()
        }
    }

    /**
     * The projection reports the mirrored content's new size (API 34+, MediaProjection.Callback.onCapturedContentResize).
     * The VirtualDisplay is resized to it and given a surface of the same size, in that order.
     */
    fun onContentResized(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        handler.post {
            synchronized(this) {
                if (released) return@synchronized
                contentSize = CaptureSize.Size(width, height)
                applyChange(forceEncoder = false)
            }
        }
    }

    /** Creates the display and the first encoder. Call once, after `projection.registerCallback`. */
    @Synchronized
    fun start() {
        check(virtualDisplay == null && !released) { "already started" }
        size = targetSize()
        governor.configure(preset.fps, System.nanoTime() / 1_000_000)
        thermalMonitor.start()
        thermalMonitor.poll(System.nanoTime() / 1_000_000)
        thermal.update(thermalMonitor.status, thermalMonitor.headroom, System.nanoTime() / 1_000_000)?.let { Log.i(TAG, "thermal: ${it.reason}") }
        updatePhone(size)
        CodecSupport.logOnce(size.width, size.height, preset.fps)
        mode = hub.wantedMode()
        val enc = newEncoderOrFallback(size)
        encoder = enc
        virtualDisplay = projection.createVirtualDisplay(
            "WebMirror", size.width, size.height, densityDpi(),
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            enc.surface, null, handler,
        )
        publish()
        handler.postDelayed(adaptiveTick, BitrateController.TICK_MS)
        hub.keyframeRequester = { encoder?.requestKeyframe() }
        hub.fpsFallbackResetter = { resetFpsFallback() }
        hub.modeRequester = { m -> setMode(m) }
        hub.viewListener = { if (config.fitToViewer) reconfigure() }
        if (Build.VERSION.SDK_INT < 34) {
            displayManager.registerDisplayListener(displayListener, handler)
            displayListenerRegistered = true
        }
        Log.i(TAG, "capture started ${size.width}x${size.height} ${preset.label}")
    }

    /**
     * Forgets the automatic fps fallback and its retry wait, as a preset change does. The automatic test calls it at the start of
     * every phase, so a fallback in one phase does not carry into the next (the retry wait is 60 s, longer than a phase).
     */
    fun resetFpsFallback() {
        handler.post {
            synchronized(this) {
                if (released) return@synchronized
                val wasFallback = governor.inFallback
                governor.configure(preset.fps, System.nanoTime() / 1_000_000)
                if (wasFallback) applyChange(forceEncoder = true) // back to the preset's rate
            }
        }
    }

    /** Applies a new preset to the running capture (resize + setSurface on the same display). */
    fun setPreset(p: Preset) {
        handler.post {
            synchronized(this) {
                if (preset == p) return@synchronized
                preset = p
                governor.configure(p.fps, System.nanoTime() / 1_000_000) // a preset change forgets any fallback
                applyChange(forceEncoder = true)
            }
        }
    }

    /**
     * Applies a new configuration live: a changed encoder option rebuilds the encoder (H.264 mode only, JPEG
     * ignores them); a changed "fit to viewer" only re-evaluates the size. Same display, new surface.
     */
    fun applyConfig(c: StreamConfig) {
        handler.post {
            synchronized(this) {
                val old = config
                config = c
                resetController() // any applied config: the target goes back to the ceiling, with a grace period
                encoder?.setTarget(controller.value)
                // A codec-only change is handled by the mode switch (hub.recomputeMode -> setMode).
                val video = StreamHub.isVideoMode(mode)
                val keyChanged = old.copy(codec = c.codec, allowSoftwareEncoder = c.allowSoftwareEncoder).encoderKey != c.encoderKey
                // Same mode but another encoder (hardware <-> software, allowed or not): rebuild too.
                val nameChanged = video && hub.encoderFor(mode)?.first != activeEncoder
                val rebuild = video && (keyChanged || nameChanged)
                if (rebuild || old.fitToViewer != c.fitToViewer) applyChange(forceEncoder = rebuild)
            }
        }
    }

    /** Switches between jpeg and h264 on the same display (plan 2.2). Safe to call from any thread. */
    fun setMode(m: String) {
        handler.post {
            synchronized(this) {
                if (mode == m) return@synchronized
                mode = m
                applyChange(forceEncoder = true)
            }
        }
    }

    /** Recomputes the size (rotation) and reconfigures if it changed. Safe to call from any thread. */
    fun reconfigure() {
        handler.post { synchronized(this) { applyChange(forceEncoder = false) } }
    }

    @Synchronized
    fun stop() {
        if (released) return
        released = true
        hub.modeRequester = null
        hub.keyframeRequester = null
        hub.fpsFallbackResetter = null
        hub.viewListener = null
        thermalMonitor.stop()
        if (displayListenerRegistered) {
            displayListenerRegistered = false
            try {
                displayManager.unregisterDisplayListener(displayListener)
            } catch (e: Exception) {
                Log.w(TAG, "unregister listener: $e")
            }
        }
        try {
            virtualDisplay?.release()
        } catch (e: Exception) {
            Log.w(TAG, "release display: $e")
        }
        virtualDisplay = null
        encoder?.stop()
        encoder = null
        handler.removeCallbacksAndMessages(null)
        thread.quitSafely()
    }

    private fun applyChange(forceEncoder: Boolean) {
        val vd = virtualDisplay
        if (released || vd == null) return
        val newSize = targetSize()
        val sizeChanged = newSize != size
        // No encoder means the last rebuild failed: any call may try again.
        val missing = encoder == null
        if (!sizeChanged && !forceEncoder && !missing) return
        updatePhone(newSize)
        // After a video encoder failure every rebuild is another chance for the wanted mode.
        if (retry.pending && !StreamHub.isVideoMode(mode)) mode = hub.wantedMode()
        var old = encoder
        var enc: FrameEncoder? = null
        try {
            // The phone's hardware may not hold two video encoders: retire the old one before building the next.
            // A JPEG encoder holds no codec, so there the new encoder is built first.
            if (old is VideoEncoder && StreamHub.isVideoMode(mode)) {
                retire(vd, old)
                old = null
            }
            enc = newEncoderOrFallback(newSize)
            old?.pause()
            if (sizeChanged || missing) vd.resize(newSize.width, newSize.height, densityDpi())
            vd.setSurface(enc.surface)
            encoder = enc
            size = newSize
            old?.stop()
            publish()
            Log.i(TAG, "capture reconfigured ${size.width}x${size.height} ${preset.label}")
        } catch (e: Exception) {
            Log.w(TAG, "reconfigure failed: $e")
            if (enc != null && encoder !== enc) {
                enc.stop()
                encoder?.let { retire(vd, it) } // it may be paused already, which cannot be undone
            }
            val now = System.nanoTime() / 1_000_000
            if (encoder == null || retry.due(now)) retry.onFailure(now)
        }
    }

    /** Detaches the display from [e] and stops it. A video encoder has released its MediaCodec when this returns. */
    private fun retire(vd: VirtualDisplay, e: FrameEncoder) {
        encoder = null
        e.pause()
        try {
            vd.surface = null
        } catch (ex: Exception) {
            Log.w(TAG, "detach surface: $ex")
        }
        e.stop()
    }

    /**
     * The due retry after an encoder failure. From a running JPEG stream the video encoder is built first and takes
     * over only if that worked, so a failed attempt changes nothing for the viewers.
     */
    private fun retryTick(now: Long) {
        if (!retry.due(now)) return
        val vd = virtualDisplay ?: return
        val wanted = hub.wantedMode()
        val current = encoder
        if (current == null || targetSize() != size) {
            if (current == null) mode = wanted
            applyChange(forceEncoder = true)
            return
        }
        if (current !is JpegEncoder || !StreamHub.isVideoMode(wanted)) {
            retry.cancel()
            return
        }
        for (m in listOf(wanted, StreamHub.MODE_H264).distinct()) {
            val choice = hub.encoderFor(m) ?: continue
            val fps = effectiveFps()
            val video = try {
                openVideo(size, m, choice, fps, bitrateCeiling())
            } catch (e: Exception) {
                Log.w(TAG, "$m encoder retry failed, staying in JPEG: $e")
                continue
            }
            try {
                current.pause()
                vd.setSurface(video.surface)
            } catch (e: Exception) {
                Log.w(TAG, "cannot switch to the $m encoder: $e")
                video.stop()
                retire(vd, current)
                retry.onFailure(now)
                return
            }
            mode = m
            encoder = video
            current.stop()
            adoptVideo(choice.first, fps)
            resetController()
            video.setTarget(controller.value)
            hub.noteFallback(if (m == wanted) null else "$wanted encoder failed")
            retry.onSuccess(now)
            Log.i(TAG, "$m encoder is back ${size.width}x${size.height}")
            return
        }
        retry.onFailure(now)
    }

    /** Tells the hub which encoders fit this size and rate (the codec choice depends on it). */
    private fun updatePhone(s: CaptureSize.Size) {
        hub.setPhone(CodecSupport.phoneCaps(s.width, s.height, preset.fps))
    }

    private fun newEncoder(s: CaptureSize.Size): FrameEncoder =
        if (StreamHub.isVideoMode(mode)) {
            resetController()
            val choice = hub.encoderFor(mode) ?: throw IllegalStateException("the phone has no usable $mode encoder")
            val fps = effectiveFps()
            val e = openVideo(s, mode, choice, fps, controller.value)
            adoptVideo(choice.first, fps)
            e
        } else {
            activeEncoder = null
            hub.fpsFallback = false
            hub.fpsLimit = ""
            resetController()
            setBaseReport("JPEG ${s.width}x${s.height} @${preset.jpegFps} fps, quality ${preset.jpegQuality}\n(H.264 encoder options do not apply in JPEG mode)")
            JpegEncoder(s.width, s.height, preset.jpegFps, controller.value, hub)
        }

    private fun openVideo(s: CaptureSize.Size, m: String, choice: Pair<String, Boolean>, fps: Int, bitrate: Int): VideoEncoder =
        VideoEncoder(s.width, s.height, fps, bitrate, hub, config, m, choice.first, choice.second) { setBaseReport(it) }

    /** Records that a new video encoder is in use. */
    private fun adoptVideo(name: String, fps: Int) {
        governor.holdOff(System.nanoTime() / 1_000_000) // a new encoder: no verdict on the viewer for a few seconds
        hub.fpsFallback = governor.inFallback
        hub.fpsLimit = thermalLabel()
        encoderFps = fps
        activeEncoder = name
    }

    /** Floor and ceiling of the adaptive target for the current mode: bit/s for H.264, quality for JPEG. */
    private fun limits(): Pair<Int, Int> =
        if (StreamHub.isVideoMode(mode)) {
            Pair(config.minBitrateKbps * 1000, bitrateCeiling())
        } else {
            Pair(BitrateController.MIN_JPEG_QUALITY, preset.jpegQuality)
        }

    /** The frame rate now: the preset's or the governor's, capped by heat protection. */
    private fun effectiveFps(): Int = thermal.limit.capFps(governor.effectiveFps)

    /** The bitrate ceiling now (video): the preset's at the governor's rate, capped by heat protection. */
    private fun bitrateCeiling(): Int = thermal.limit.capBitrate(preset.bitrateAt(effectiveFps()))

    /** True while heat protection really lowers something (it does nothing to a 30 fps preset at a 30 fps cap and no bitrate cap). */
    private fun thermalLimiting(): Boolean {
        val l = thermal.limit
        return l.active && (l.maxFps < governor.effectiveFps || l.maxBitrate < preset.bitrateAt(governor.effectiveFps))
    }

    private fun thermalLabel(): String = if (StreamHub.isVideoMode(mode) && thermalLimiting()) StreamHub.FPS_LIMIT_HOT else ""

    /** Reads the thermal state and applies a changed limit: a new frame rate rebuilds the encoder, a bitrate-only change is live. */
    private fun thermalTick(now: Long) {
        thermalMonitor.poll(now)
        val change = thermal.update(thermalMonitor.status, thermalMonitor.headroom, now) ?: return
        Log.i(TAG, "thermal: ${change.reason}")
        if (!StreamHub.isVideoMode(mode)) return
        if (effectiveFps() != encoderFps) {
            applyChange(forceEncoder = true) // same path as the governor: one new encoder, one keyframe
            return
        }
        val enc = encoder ?: return
        resetController()
        enc.setTarget(controller.value)
        val label = thermalLabel()
        hub.fpsLimit = label
        hub.update { it.copy(fpsLimit = label) }
    }

    /** The target goes back to the preset's value (new encoder, new limits, adaptive switched). */
    private fun resetController() {
        val (floor, ceiling) = limits()
        controller.configure(floor, ceiling, System.nanoTime() / 1_000_000)
        publishTarget()
    }

    private fun targetText(): String {
        val video = StreamHub.isVideoMode(mode)
        val unit = if (video) "kbps" else "quality"
        val div = if (video) 1000 else 1
        val text = "${controller.value / div}/${controller.ceiling / div} $unit"
        return if (config.adaptiveBitrate) text else "$text fixed"
    }

    /** Makes the current target visible: to viewers (ping), and in the app's encoder state. */
    private fun publishTarget() {
        hub.targetText = targetText()
        emitReport()
    }

    private fun setBaseReport(text: String) {
        synchronized(reportLock) { baseReport = text }
        emitReport()
    }

    private fun emitReport() {
        val text = synchronized(reportLock) {
            val base = baseReport ?: return
            val hot = if (thermalLimiting()) "\nheat protection: ${thermalStatusText()}, max ${thermal.limit.maxFps} fps" + (if (thermal.limit.maxBitrate < Int.MAX_VALUE) ", max ${thermal.limit.maxBitrate / 1000} kbps" else "") else ""
            val fallback = if (governor.inFallback) "\nfps: ${governor.effectiveFps} (automatic fallback from ${preset.fps}; ${preset.fps} fps is retried after ${governor.currentWaitMs / 1000} s)" else ""
            "$base$fallback$hot\ntarget: ${hub.targetText}" + if (config.adaptiveBitrate) " (adaptive, floor ${controller.floor / (if (StreamHub.isVideoMode(mode)) 1000 else 1)})" else ""
        }
        onEncoderReport(text)
    }

    private fun thermalStatusText(): String = "phone thermal status ${ThermalPolicy.statusName(thermalMonitor.status)}"

    private var lastViewers = 0

    /** Judges the viewers' stats once per [FpsGovernor.WINDOW_MS]; a decision rebuilds the encoder at the new rate. */
    private fun governorTick(now: Long) {
        if (!governor.enabled || !StreamHub.isVideoMode(mode) || now - lastGovernorMs < FpsGovernor.WINDOW_MS) return
        // Heat protection holds the rate below the preset's: the low rate says nothing about the viewer, so the governor rests.
        if (thermal.limit.maxFps < preset.fps) {
            governorPaused = true
            return
        }
        if (governorPaused) {
            governorPaused = false
            governor.holdOff(now)
        }
        lastGovernorMs = now
        val change = governor.onWindow(now, hub.metrics.encodedFrames.get(), hub.fpsSignals(now)) ?: return
        Log.i(TAG, "fps governor: ${change.fps} fps, ${change.reason}")
        applyChange(forceEncoder = true)
    }

    private val adaptiveTick = object : Runnable {
        override fun run() {
            if (released) return
            try {
                synchronized(this@ScreenCapture) {
                    if (!released) retryTick(System.nanoTime() / 1_000_000)
                    thermalTick(System.nanoTime() / 1_000_000)
                    governorTick(System.nanoTime() / 1_000_000)
                    val enc = encoder
                    if (config.adaptiveBitrate && enc != null && !released) {
                        val now = System.nanoTime() / 1_000_000
                        val viewers = hub.viewerCount
                        if (viewers > 0 && lastViewers == 0) { // the first viewer connects: start at the ceiling
                            resetController()
                            enc.setTarget(controller.value)
                        }
                        lastViewers = viewers
                        val n = controller.tick(now, hub.congestionSignals(now), config.dropAfterMs)
                        if (n != null) {
                            enc.setTarget(n)
                            publishTarget()
                            if (now - lastTargetLogMs >= TARGET_LOG_MS) {
                                lastTargetLogMs = now
                                Log.i(TAG, "adaptive target now ${hub.targetText}")
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "adaptive tick failed: $e")
            }
            handler.postDelayed(this, BitrateController.TICK_MS)
        }
    }

    /**
     * An encoder that cannot be created or configured falls back: the chosen codec -> H.264 -> JPEG (the reason goes
     * into `hello.why`). A device without a usable H.264 encoder falls back to JPEG instead of failing the capture.
     */
    private fun newEncoderOrFallback(s: CaptureSize.Size): FrameEncoder {
        var failed = false
        var retryWorthIt = false // false when the phone has no such encoder at all
        while (true) {
            try {
                val e = newEncoder(s)
                if (!failed) hub.noteFallback(null)
                val now = System.nanoTime() / 1_000_000
                if (StreamHub.isVideoMode(mode)) retry.onSuccess(now) else if (retryWorthIt) retry.onFailure(now) else retry.cancel()
                return e
            } catch (ex: Exception) {
                if (!StreamHub.isVideoMode(mode)) throw ex
                val next = if (mode != StreamHub.MODE_H264) StreamHub.MODE_H264 else StreamHub.MODE_JPEG
                Log.w(TAG, "$mode encoder unavailable or refused its configuration, using $next: $ex")
                failed = true
                if (hub.encoderFor(mode) != null) retryWorthIt = true
                hub.noteFallback("$mode encoder failed: ${ex.message ?: ex.javaClass.simpleName}")
                mode = next
            }
        }
    }

    /**
     * Tells the hub (and so every viewer, in a new hello) what the stream looks like now. In h264 mode the
     * encoder does it itself once it knows its codec string (hub.onVideoConfig).
     */
    private fun publish() {
        if (StreamHub.isVideoMode(mode)) return
        hub.update { it.copy(mode = StreamHub.MODE_JPEG, codec = "", encoder = "", hardware = null, why = hub.whyFor(StreamHub.MODE_JPEG), width = size.width, height = size.height, fps = preset.jpegFps, fpsFallback = false, fpsLimit = "") }
    }

    private fun targetSize(): CaptureSize.Size {
        val real = realScreenSize()
        val box = if (config.fitToViewer) hub.viewerBox() else null
        if (box == null) return CaptureSize.compute(real.x, real.y, preset.maxLongSide)
        val fit = CaptureSize.fit(real.x, real.y, preset.maxLongSide, box.width, box.height)
        // Only re-encode when the viewer's window changed the size by more than 10%.
        return CaptureSize.keepIfClose(size.takeIf { it.width > 0 }, fit)
    }

    /**
     * Size to capture: on API 34+ the content size the system reported (see [CaptureSize.contentOrReal]), otherwise
     * the real size of the default display in its current rotation. Plan M2.5 suggests maximumWindowMetrics on
     * API 30+, but that is resolved through a (non-visual) service context whose rotation is not
     * guaranteed to be current; the display itself always is.
     */
    @Suppress("DEPRECATION")
    private fun realScreenSize(): Point {
        val p = Point()
        displayManager.getDisplay(Display.DEFAULT_DISPLAY).getRealSize(p)
        val real = CaptureSize.Size(p.x, p.y)
        val chosen = CaptureSize.contentOrReal(Build.VERSION.SDK_INT, contentSize, real)
        return Point(chosen.width, chosen.height)
    }

    private fun densityDpi(): Int = appContext.resources.displayMetrics.densityDpi

    companion object {
        private const val TAG = "WebMirror"
        private const val TARGET_LOG_MS = 2000L
    }
}
