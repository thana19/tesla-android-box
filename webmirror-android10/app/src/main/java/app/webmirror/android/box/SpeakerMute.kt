package app.webmirror.android.box

/**
 * Keeps the phone's own speaker silent while the car page plays the sound of a box session: the media volume is
 * remembered and set to 0, and comes back when the session is over (not when the capture stops: the viewer may
 * reconnect). A volume the user changed meanwhile is left alone. Pure; one per process, main thread only.
 */
class SpeakerMute(private val store: Store) {

    /** The remembered volume, on disk so that it survives a process death; non-null means we muted. */
    interface Store {
        var saved: Int?
    }

    private var decided = false
    private var releasing = false
    private var ticket = 0

    /** A new box session: a restore that is still waiting must not happen. A remembered volume is kept. */
    fun boxSessionStarted() {
        decided = false
        releasing = false
        ticket++
    }

    /**
     * Browser sound is being captured in a box session, the media volume is [volume]. True: set it to 0. Decided
     * once per session, so a capture restart does not undo what the user set.
     */
    fun captureStarted(volume: Int): Boolean {
        if (decided) return false
        decided = true
        if (volume <= 0) return false // nothing to do; an already remembered volume stays
        store.saved = volume
        return true
    }

    /**
     * The session is over, or a dead process left a remembered volume. Returns a ticket for [restore] after a short
     * wait, or null when there is nothing to restore.
     */
    fun release(volume: Int): Int? {
        decided = false
        if (store.saved == null) return null
        if (volume != 0) { // the user changed it
            store.saved = null
            return null
        }
        if (releasing) return null
        releasing = true
        return ++ticket
    }

    /** The wait is over: the volume to set, or null. Call [restored] once it is set. */
    fun restore(ticket: Int, volume: Int): Int? {
        if (ticket != this.ticket || !releasing) return null
        releasing = false
        val saved = store.saved ?: return null
        if (volume != 0) {
            store.saved = null
            return null
        }
        return saved
    }

    fun restored() {
        store.saved = null
    }
}
