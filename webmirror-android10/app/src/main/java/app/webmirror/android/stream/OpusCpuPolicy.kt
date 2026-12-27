package app.webmirror.android.stream

/**
 * How hard the software Opus encoder may work: it must leave the CPU to the video. Pure logic; the caller
 * (`BrowserAudio`) uses it on the capture thread, one instance per encoder.
 *
 * Encode times are averaged over windows of [WINDOW_FRAMES]. A window above [LOWER_ABOVE_MS] lowers the complexity by
 * [STEP]; at complexity 0 a window above [GIVE_UP_ABOVE_MS] gives Opus up. The complexity is never raised again.
 * The first window decides nothing: the Java code is not compiled yet and runs much slower than later.
 */
class OpusCpuPolicy {
    enum class Step { KEEP, LOWER, GIVE_UP }

    var complexity = START_COMPLEXITY
        private set

    /** Average encode time of the last full window. */
    var windowMs = 0.0
        private set

    /** Set by [onFrame] when an average is due for the log: after the first window, then every [REPORT_WINDOWS]. */
    var reportMs: Double? = null
        private set

    private var frames = 0
    private var windowNs = 0L
    private var windows = 0
    private var reportNs = 0L
    private var reportFrames = 0
    private var gaveUp = false

    fun onFrame(encodeNs: Long): Step {
        reportMs = null
        windowNs += encodeNs
        reportNs += encodeNs
        reportFrames++
        if (++frames < WINDOW_FRAMES) return Step.KEEP
        windowMs = windowNs / 1e6 / frames
        frames = 0
        windowNs = 0
        if (windows++ % REPORT_WINDOWS == 0) {
            reportMs = reportNs / 1e6 / reportFrames
            reportNs = 0
            reportFrames = 0
        }
        return when {
            gaveUp || windows == 1 -> Step.KEEP
            complexity > 0 && windowMs > LOWER_ABOVE_MS -> {
                complexity = maxOf(complexity - STEP, 0)
                Step.LOWER
            }
            complexity == 0 && windowMs > GIVE_UP_ABOVE_MS -> {
                gaveUp = true
                Step.GIVE_UP
            }
            else -> Step.KEEP
        }
    }

    companion object {
        const val START_COMPLEXITY = 5
        const val STEP = 2
        const val WINDOW_FRAMES = 100 // 2 s of 20 ms frames
        const val LOWER_ABOVE_MS = 8.0
        const val GIVE_UP_ABOVE_MS = 14.0
        const val REPORT_WINDOWS = 30 // about 60 s
    }
}
