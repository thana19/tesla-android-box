package app.webmirror.android.box

/**
 * When a box session ends by itself: no charging power for [Limits.powerLostMs] in a row, or no viewer for
 * [Limits.noViewerMs] in a row. One per session (a paused capture keeps it). Pure; [clock] is monotonic, in ms.
 */
class AutoStop(private val clock: () -> Long, charging: Boolean, val limits: Limits = Limits()) {

    data class Limits(val powerLostMs: Long = 5 * 60_000L, val noViewerMs: Long = 15 * 60_000L)

    enum class Reason { POWER_LOST, NO_VIEWER }

    /** A session started on battery: the power rule waits until power has been there once. */
    private var powerSeen = charging
    private var powerLostSince: Long? = null
    private var noViewerSince: Long? = clock() // no viewer can be connected yet

    /** The current state of the phone. Returns why to stop, or null to go on; with both due, the one due first. */
    fun update(charging: Boolean, viewers: Int): Reason? {
        val now = clock()
        if (charging) {
            powerSeen = true
            powerLostSince = null
        } else if (powerSeen && powerLostSince == null) {
            powerLostSince = now
        }
        noViewerSince = if (viewers > 0) null else noViewerSince ?: now
        val power = powerLostSince?.let { it + limits.powerLostMs }
        val viewer = noViewerSince?.let { it + limits.noViewerMs }
        return when {
            power != null && now >= power && (viewer == null || power <= viewer) -> Reason.POWER_LOST
            viewer != null && now >= viewer -> Reason.NO_VIEWER
            else -> null
        }
    }
}
