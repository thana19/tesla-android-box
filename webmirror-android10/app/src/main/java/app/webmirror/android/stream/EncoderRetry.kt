package app.webmirror.android.stream

/**
 * When to try the video encoder again after its failure left the stream in JPEG: a failure can be temporary (e.g.
 * another app's decoder holds the codec hardware). Pure logic; the caller (`ScreenCapture`) uses it on one thread.
 *
 * The wait grows with every failure ([DELAYS_MS], the last one repeats). It starts over once a recovery lasted
 * [PROVE_MS], or after [cancel].
 */
class EncoderRetry {
    private var failures = 0
    private var retryAtMs = NEVER
    private var recoveredAtMs = NEVER

    /** True from a failure until [onSuccess] or [cancel]. */
    val pending: Boolean get() = retryAtMs != NEVER

    fun due(nowMs: Long): Boolean = pending && nowMs >= retryAtMs

    /** An encoder failure: at the first fallback, and at every retry or rebuild that fails again. */
    fun onFailure(nowMs: Long) {
        if (recoveredAtMs != NEVER && nowMs - recoveredAtMs >= PROVE_MS) failures = 0
        recoveredAtMs = NEVER
        retryAtMs = nowMs + DELAYS_MS[failures]
        failures = minOf(failures + 1, DELAYS_MS.lastIndex)
    }

    /** A video encoder runs. Only a recovery from a failure starts the [PROVE_MS] clock. */
    fun onSuccess(nowMs: Long) {
        if (!pending) return
        retryAtMs = NEVER
        recoveredAtMs = nowMs
    }

    /** Video is not wanted any more: nothing to retry, and the history is forgotten. */
    fun cancel() {
        failures = 0
        retryAtMs = NEVER
        recoveredAtMs = NEVER
    }

    companion object {
        val DELAYS_MS = longArrayOf(5_000L, 15_000L, 60_000L)

        /** A recovery that holds this long counts as a success. */
        const val PROVE_MS = 60_000L

        private const val NEVER = Long.MIN_VALUE
    }
}
