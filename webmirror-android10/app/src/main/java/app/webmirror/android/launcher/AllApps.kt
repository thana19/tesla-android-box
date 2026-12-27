package app.webmirror.android.launcher

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.Collator
import java.util.Locale

/** One launcher entry of an installed app. */
data class AppEntry(val label: String, val packageName: String, val activity: String, val icon: ImageBitmap? = null)

/**
 * The launchable apps, loaded off the main thread and reloaded when packages change. One per process, so the
 * icons survive a recreated activity.
 */
@SuppressLint("StaticFieldLeak") // the application context only
object AllApps {
    private const val TAG = "WebMirror"
    private const val ICON_PX = 128

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var app: Context
    private var loading: Job? = null

    /** Null until the first load finished. */
    private val _apps = MutableStateFlow<List<AppEntry>?>(null)
    val apps: StateFlow<List<AppEntry>?> = _apps.asStateFlow()

    /** Sorted the Thai way by label, one row per activity, without this app (it has its own entry). Pure. */
    fun arrange(list: List<AppEntry>, ownPackage: String): List<AppEntry> {
        val collator = Collator.getInstance(Locale.forLanguageTag("th-TH"))
        return list.filter { it.packageName != ownPackage }
            .distinctBy { it.packageName to it.activity }
            .sortedWith { a, b -> collator.compare(a.label, b.label) }
    }

    /** Main thread. */
    fun init(context: Context) {
        if (::app.isInitialized) return
        app = context.applicationContext
        try {
            app.getSystemService(LauncherApps::class.java).registerCallback(
                object : LauncherApps.Callback() {
                    override fun onPackageAdded(packageName: String, user: UserHandle) = reload()
                    override fun onPackageRemoved(packageName: String, user: UserHandle) = reload()
                    override fun onPackageChanged(packageName: String, user: UserHandle) = reload()
                    override fun onPackagesAvailable(packageNames: Array<String>, user: UserHandle, replacing: Boolean) = reload()
                    override fun onPackagesUnavailable(packageNames: Array<String>, user: UserHandle, replacing: Boolean) = reload()
                },
                Handler(Looper.getMainLooper()),
            )
        } catch (e: Exception) {
            Log.w(TAG, "cannot watch for app changes: $e")
        }
        reload()
    }

    fun reload() {
        loading?.cancel()
        loading = scope.launch {
            val list = withContext(Dispatchers.IO) {
                try {
                    val pm = app.packageManager
                    val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                    val found = pm.queryIntentActivities(main, 0).map {
                        ensureActive()
                        val icon = runCatching { it.loadIcon(pm).toBitmap(ICON_PX, ICON_PX).asImageBitmap() }.getOrNull()
                        AppEntry(it.loadLabel(pm).toString(), it.activityInfo.packageName, it.activityInfo.name, icon)
                    }
                    arrange(found, app.packageName)
                } catch (e: RuntimeException) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    Log.w(TAG, "cannot list the apps: $e")
                    null
                }
            }
            if (list != null) _apps.value = list
        }
    }
}
