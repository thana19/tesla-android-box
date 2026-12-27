package app.webmirror.android.box

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.provider.Settings

/**
 * The phone's Wi-Fi hotspot through hidden system APIs (reflection). Turning it on and off needs "Modify system
 * settings". Every failure is caught and reported as a failure: these APIs differ between phones.
 */
@SuppressLint("PrivateApi", "DiscouragedPrivateApi")
object Hotspot {
    private const val TAG = "WebMirror"
    private const val TETHERING_WIFI = 0

    enum class State { OFF, TURNING_ON, ON, TURNING_OFF, UNKNOWN }

    /** WifiManager.WIFI_AP_STATE_*: 10 disabling, 11 off, 12 enabling, 13 on, 14 failed. Pure. */
    fun stateOf(apState: Int): State = when (apState) {
        10 -> State.TURNING_OFF
        11, 14 -> State.OFF
        12 -> State.TURNING_ON
        13 -> State.ON
        else -> State.UNKNOWN
    }

    fun canWrite(context: Context): Boolean = Settings.System.canWrite(context)

    fun read(context: Context): State = try {
        val wm = context.applicationContext.getSystemService(WifiManager::class.java)
        stateOf(WifiManager::class.java.getMethod("getWifiApState").invoke(wm) as Int)
    } catch (t: Throwable) {
        Log.w(TAG, "cannot read the hotspot state: $t")
        State.UNKNOWN
    }

    /** Asks the system to start the hotspot. [onResult] is called on the main thread, or never (use a timeout). */
    fun turnOn(context: Context, onResult: (Boolean) -> Unit) {
        try {
            val cm = context.applicationContext.getSystemService(ConnectivityManager::class.java)
            val callback = Class.forName("android.net.ConnectivityManager\$OnStartTetheringCallback")
            ConnectivityManager::class.java
                .getMethod("startTethering", Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType, callback, Handler::class.java)
                .invoke(cm, TETHERING_WIFI, false, TetherCallback { onResult(it) }, Handler(Looper.getMainLooper()))
        } catch (t: Throwable) {
            Log.w(TAG, "cannot start the hotspot: ${t.cause ?: t}")
            onResult(false)
        }
    }

    /** False when the system refused the request. */
    fun turnOff(context: Context): Boolean = try {
        val cm = context.applicationContext.getSystemService(ConnectivityManager::class.java)
        ConnectivityManager::class.java.getMethod("stopTethering", Int::class.javaPrimitiveType).invoke(cm, TETHERING_WIFI)
        true
    } catch (t: Throwable) {
        Log.w(TAG, "cannot stop the hotspot: ${t.cause ?: t}")
        false
    }

    /** Opens the phone's hotspot page in the caller's task, so Back returns. False when no page could be opened. */
    fun openSettings(activity: Activity): Boolean {
        val pages = listOf(
            Intent("com.android.settings.WIFI_TETHER_SETTINGS"),
            Intent().setComponent(ComponentName("com.android.settings", "com.android.settings.TetherSettings")),
            Intent(Settings.ACTION_WIRELESS_SETTINGS),
        )
        for (page in pages) {
            try {
                activity.startActivity(page)
                return true
            } catch (e: ActivityNotFoundException) {
                Log.w(TAG, "hotspot page not found: $e")
            } catch (e: SecurityException) {
                Log.w(TAG, "hotspot page refused: $e")
            }
        }
        return false
    }
}
