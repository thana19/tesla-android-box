package app.webmirror.android.box

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Whether the running mirroring session belongs to the box flow, which then turns the hotspot off when it stops.
 * Kept in SharedPreferences so a process death cannot leave it wrong: every new session writes it again.
 */
object BoxSession {
    private const val TAG = "WebMirror"
    private const val PREFS = "box_session"
    private const val KEY_OWNS_HOTSPOT = "ownsHotspot"
    private const val KEY_STOP_NOTE = "stopNote"

    private val _stopNote = MutableStateFlow<StopNote?>(null)

    /** Why the last box session stopped by itself; null after the next start. */
    val stopNote: StateFlow<StopNote?> = _stopNote.asStateFlow()

    fun loadStopNote(context: Context) {
        _stopNote.value = StopNote.decode(prefs(context).getString(KEY_STOP_NOTE, null))
    }

    fun setStopNote(context: Context, note: StopNote?) {
        prefs(context).edit().putString(KEY_STOP_NOTE, note?.encode()).apply()
        _stopNote.value = note
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun setOwnsHotspot(context: Context, owns: Boolean) {
        // commit(): must be on disk before the hotspot changes.
        prefs(context).edit().putBoolean(KEY_OWNS_HOTSPOT, owns).commit()
    }

    /** Turns the hotspot off if this session is the box's. Sessions from MainActivity or the tile never do. */
    fun stopHotspot(context: Context) {
        if (!prefs(context).getBoolean(KEY_OWNS_HOTSPOT, false)) return
        setOwnsHotspot(context, false)
        Log.i(TAG, "box session ended, turning the hotspot off")
        Hotspot.turnOff(context)
    }
}
