package app.webmirror.android.box

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Watches a box session for [AutoStop] and [HotspotGuard]. Runs in the mirroring service, main thread. It keeps
 * ticking with the screen off because the service holds a partial wake lock from start to stop, paused included.
 *
 * For tests on the phone the limits can be shortened (seconds, read when a session starts):
 * `adb shell settings put global webmirror_box_power_lost_seconds 60` and `..._no_viewer_seconds`;
 * `settings delete global <name>` restores 5 and 15 minutes.
 */
object BoxMonitor {
    private const val TAG = "WebMirror"
    private const val TICK_MS = 2_000L
    private const val KEY_POWER_LOST = "webmirror_box_power_lost_seconds"
    private const val KEY_NO_VIEWER = "webmirror_box_no_viewer_seconds"

    /** [onStop] is called at most once. Cancel the returned job before stopping the session. */
    fun start(context: Context, scope: CoroutineScope, viewers: () -> Int, onStop: (StopNote) -> Unit): Job = scope.launch {
        val defaults = AutoStop.Limits()
        val limits = AutoStop.Limits(
            limitMs(context, KEY_POWER_LOST, defaults.powerLostMs),
            limitMs(context, KEY_NO_VIEWER, defaults.noViewerMs),
        )
        val autoStop = AutoStop(SystemClock::elapsedRealtime, charging(context), limits)
        val guard = HotspotGuard(SystemClock::elapsedRealtime)
        val job = coroutineContext[Job]!!
        var done = false
        fun stop(reason: StopNote.Reason, limitMs: Long) {
            if (done || !job.isActive) return
            done = true
            onStop(StopNote(System.currentTimeMillis(), reason, (limitMs / 1000).toInt()))
        }
        Log.i(TAG, "box session watched: stops after ${limits.powerLostMs / 1000} s without power, ${limits.noViewerMs / 1000} s without a viewer")
        while (isActive && !done) {
            when (autoStop.update(charging(context), viewers())) {
                AutoStop.Reason.POWER_LOST -> stop(StopNote.Reason.POWER_LOST, limits.powerLostMs)
                AutoStop.Reason.NO_VIEWER -> stop(StopNote.Reason.NO_VIEWER, limits.noViewerMs)
                null -> {
                    val on = when (Hotspot.read(context)) {
                        Hotspot.State.ON -> true
                        Hotspot.State.OFF -> false
                        else -> null
                    }
                    when (guard.update(on, stopping = false)) {
                        HotspotGuard.Action.TURN_ON -> {
                            Log.i(TAG, "the hotspot went off, turning it on again")
                            Hotspot.turnOn(context) { ok ->
                                if (!ok && guard.turnOnFailed(!job.isActive) == HotspotGuard.Action.STOP) stop(StopNote.Reason.HOTSPOT_LOST, 0)
                            }
                        }
                        HotspotGuard.Action.STOP -> stop(StopNote.Reason.HOTSPOT_LOST, 0)
                        HotspotGuard.Action.NONE -> Unit
                    }
                }
            }
            delay(TICK_MS)
        }
    }

    private fun limitMs(context: Context, key: String, default: Long): Long {
        val seconds = try {
            Settings.Global.getInt(context.contentResolver, key, 0)
        } catch (e: Exception) {
            Log.w(TAG, "cannot read $key: $e")
            0
        }
        return if (seconds > 0) seconds * 1000L else default
    }

    /** From the sticky battery broadcast. True when the phone does not say: never stop on a guess. */
    private fun charging(context: Context): Boolean {
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return true
        return battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 1) != 0
    }
}
