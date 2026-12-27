package app.webmirror.android.box

/**
 * What to do when the hotspot goes off during a box session (MIUI switches an unused one off): turn it on again once.
 * Give the session up when that fails, or when it drops again within [AGAIN_MS] of being back. Pure; [clock] is
 * monotonic, in ms.
 */
class HotspotGuard(private val clock: () -> Long) {

    enum class Action { NONE, TURN_ON, STOP }

    private var seenOn = false
    private var restoringSince: Long? = null
    private var backAt: Long? = null
    private var gaveUp = false

    /** [on]: null while changing or unknown. [stopping]: the session is ending, leave the hotspot alone. */
    fun update(on: Boolean?, stopping: Boolean): Action {
        if (stopping || gaveUp) return Action.NONE
        val now = clock()
        if (on == true) {
            if (restoringSince != null) backAt = now
            restoringSince = null
            seenOn = true
            return Action.NONE
        }
        restoringSince?.let { return if (now - it >= StartFlow.HOTSPOT_TIMEOUT_MS) giveUp() else Action.NONE }
        if (on == null || !seenOn) return Action.NONE
        if (backAt?.let { now - it < AGAIN_MS } == true) return giveUp()
        restoringSince = now
        return Action.TURN_ON
    }

    /** The system refused [Action.TURN_ON]. */
    fun turnOnFailed(stopping: Boolean): Action =
        if (stopping || gaveUp || restoringSince == null) Action.NONE else giveUp()

    private fun giveUp(): Action {
        gaveUp = true
        return Action.STOP
    }

    companion object {
        const val AGAIN_MS = 60_000L
    }
}
