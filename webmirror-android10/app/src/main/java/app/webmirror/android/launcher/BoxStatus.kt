package app.webmirror.android.launcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import java.util.Date

/** Clock, charging and battery temperature for the status bar. [temperature] is null when the phone does not say. */
data class BoxStatus(val time: String = "", val charging: Boolean = false, val temperature: Int? = null)

@Composable
fun rememberBoxStatus(): BoxStatus {
    val context = LocalContext.current
    var status by remember { mutableStateOf(BoxStatus()) }
    DisposableEffect(context) {
        fun now() = DateFormat.getTimeFormat(context).format(Date())
        status = status.copy(time = now())
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                status = if (intent.action == Intent.ACTION_BATTERY_CHANGED) {
                    val tenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
                    status.copy(
                        time = now(),
                        charging = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0,
                        temperature = if (tenths == Int.MIN_VALUE) null else (tenths + 5) / 10,
                    )
                } else {
                    status.copy(time = now())
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED) // sticky: the current values arrive at once
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        // EXPORTED: only protected system broadcasts here, and before Android 13 NOT_EXPORTED adds a permission that the
        // sticky battery broadcast does not pass.
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        onDispose { context.unregisterReceiver(receiver) }
    }
    return status
}
