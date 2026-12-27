package app.webmirror.android.box

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.KeyEvent

/** The Android side of [SpeakerMute]. Main thread only; outlives the service, so a restore can wait. */
@SuppressLint("StaticFieldLeak") // the application context only
object SpeakerMuter {
    private const val TAG = "WebMirror"
    private const val PREFS = "speaker_mute"
    private const val KEY_VOLUME = "volume"

    /** Time for a player to pause before the speaker is audible again. */
    private const val RESTORE_DELAY_MS = 500L

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var app: Context
    private val audio: AudioManager get() = app.getSystemService(AudioManager::class.java)
    private val volume: Int get() = audio.getStreamVolume(AudioManager.STREAM_MUSIC)

    private val mute = SpeakerMute(object : SpeakerMute.Store {
        private val prefs get() = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        override var saved: Int?
            get() = prefs.getInt(KEY_VOLUME, -1).takeIf { it >= 0 }
            set(value) {
                // commit(): must be on disk before the volume changes.
                prefs.edit().apply { if (value == null) remove(KEY_VOLUME) else putInt(KEY_VOLUME, value) }.commit()
            }
    })

    fun boxSessionStarted(context: Context) {
        app = context.applicationContext
        mute.boxSessionStarted()
    }

    fun captureStarted(context: Context) {
        app = context.applicationContext
        val before = volume
        if (mute.captureStarted(before) && setVolume(0)) Log.i(TAG, "phone speaker muted: media volume $before -> 0")
    }

    /**
     * Gives the volume back, if we muted it: at the end of a session, and on a start without one (a process that
     * died while muted). Playback is paused first, or the parked car would suddenly hear the phone.
     */
    fun release(context: Context) {
        app = context.applicationContext
        val ticket = mute.release(volume) ?: return
        if (audio.isMusicActive) {
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE))
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE))
        }
        handler.postDelayed({
            val before = volume
            val saved = mute.restore(ticket, before) ?: return@postDelayed
            if (setVolume(saved)) {
                mute.restored()
                Log.i(TAG, "phone speaker restored: media volume $before -> $saved")
            }
        }, RESTORE_DELAY_MS)
    }

    /** False when the system refused (Do Not Disturb). */
    private fun setVolume(value: Int): Boolean = try {
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, value, 0)
        true
    } catch (e: SecurityException) {
        Log.w(TAG, "cannot set the media volume to $value: $e")
        false
    }
}
