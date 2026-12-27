package app.webmirror.android.launcher

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.VpnService
import android.os.Bundle
import android.provider.Settings.ACTION_HOME_SETTINGS
import android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS
import android.provider.Settings.ACTION_MANAGE_WRITE_SETTINGS
import android.provider.Settings.ACTION_SETTINGS
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import app.webmirror.android.AudioMode
import app.webmirror.android.MainActivity
import app.webmirror.android.MirrorService
import app.webmirror.android.SafetyNoticeScreen
import app.webmirror.android.Settings
import app.webmirror.android.box.BoxStarter
import app.webmirror.android.box.SpeakerMuter
import app.webmirror.android.box.Hotspot
import app.webmirror.android.input.PhoneRotation
import app.webmirror.android.input.RemoteInputService
import app.webmirror.android.net.AutoCert
import app.webmirror.android.net.Ipv4
import app.webmirror.android.net.TlsStore
import app.webmirror.android.net.VirtualIpService
import app.webmirror.android.tile.StartCaptureActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val TAG = "WebMirror"

/** Pages of the launcher: the main page, the app list, the About page, or (0..4) the picker for that slot. */
const val PAGE_MAIN = -2
const val PAGE_APPS = -1
const val PAGE_ABOUT = -3

private const val EMAIL_URI = "mailto:thana.j@gmail.com"

/** The box's home screen: Start and Stop, five app slots and the list of all apps. */
class LauncherActivity : ComponentActivity() {

    private lateinit var settings: Settings
    private lateinit var appSlots: AppSlots
    private var poll: Job? = null
    private var safetyAccepted by mutableStateOf(false)
    private var page by mutableIntStateOf(PAGE_MAIN)
    /** Where About was opened from, so that closing it returns there. */
    private var aboutFrom by mutableIntStateOf(PAGE_MAIN)
    private var slots by mutableStateOf(emptyList<Slot>())
    private var isHome by mutableStateOf(true)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        settings = Settings(this)
        safetyAccepted = settings.safetyAcceptedVersion >= Settings.SAFETY_NOTICE_VERSION
        val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // The car page plays the sound. Set once, so a later change by the user stays.
        if (!prefs.getBoolean(KEY_AUDIO_SET, false)) {
            settings.audioMode = AudioMode.BROWSER
            prefs.edit().putBoolean(KEY_AUDIO_SET, true).apply()
            MirrorService.applySettings(this)
        }
        appSlots = AppSlots(object : SlotStore {
            override fun read() = prefs.getString(KEY_SLOTS, null)
            override fun write(data: String) = prefs.edit().putString(KEY_SLOTS, data).apply()
        })
        slots = appSlots.slots()
        page = savedInstanceState?.getInt(KEY_PAGE, PAGE_MAIN) ?: PAGE_MAIN
        aboutFrom = savedInstanceState?.getInt(KEY_ABOUT_FROM, PAGE_MAIN) ?: PAGE_MAIN

        // The same start-up care as MainActivity: the box may never open that one. Disk, key store and WorkManager
        // work goes off the main thread (all of it is thread-safe), so a cold start as home stays quick.
        val app = applicationContext
        lifecycleScope.launch(Dispatchers.IO) {
            TlsStore.refresh(app)
            if (!MirrorService.state.value.running) PhoneRotation.restore(app)
            AutoCert.onAppStart(app)
        }
        // On the main thread on purpose: in the background it could undo what a starting service has just enabled.
        if (!MirrorService.state.value.running) RemoteInputService.releaseIfStale(this)
        // A process that died while the speaker was muted left the volume at 0.
        if (!MirrorService.state.value.running) SpeakerMuter.release(this)
        BoxStarter.init(this)
        AllApps.init(this)
        lifecycleScope.launch { BoxStarter.captureRequest.collect { launchPendingCapture() } }
        setContent {
            LauncherTheme {
                if (!safetyAccepted) {
                    SafetyNoticeScreen(
                        onAccept = { settings.safetyAcceptedVersion = Settings.SAFETY_NOTICE_VERSION; safetyAccepted = true },
                        onExit = ::finish,
                    )
                    return@LauncherTheme
                }
                val apps by AllApps.apps.collectAsState()
                // Back never leaves the home screen.
                BackHandler { page = if (page == PAGE_ABOUT) aboutFrom else PAGE_MAIN }
                if (page == PAGE_MAIN) {
                    LauncherScreen(
                        slots = slots,
                        apps = apps,
                        onSlot = { openSlot(it, apps) },
                        onSlotHeld = { page = it.index },
                        onAllApps = { page = PAGE_APPS },
                        onAbout = { aboutFrom = PAGE_MAIN; page = PAGE_ABOUT },
                        onGrantPermission = ::grantPermission,
                        onHotspotSettings = ::openHotspotSettings,
                    )
                } else if (page == PAGE_ABOUT) {
                    AboutScreen(
                        onOpenUrl = { openLink(Intent(Intent.ACTION_VIEW, it.toUri())) },
                        onEmail = { openLink(Intent(Intent.ACTION_SENDTO, EMAIL_URI.toUri())) },
                        onClose = { page = aboutFrom },
                    )
                } else {
                    val slot = slots.getOrNull(page)
                    AppsScreen(
                        apps = apps,
                        slot = slot,
                        offerHome = !isHome,
                        onApp = { entry ->
                            if (slot == null) {
                                if (open(entry.packageName, entry.activity)) page = PAGE_MAIN
                            } else {
                                appSlots.set(slot.index, AppRef(entry.packageName, entry.activity, entry.label))
                                slots = appSlots.slots()
                                page = PAGE_MAIN
                            }
                        },
                        onUseDefault = {
                            if (slot != null) appSlots.reset(slot.index)
                            slots = appSlots.slots()
                            page = PAGE_MAIN
                        },
                        onDeviceSettings = { if (launch(Intent(ACTION_SETTINGS))) page = PAGE_MAIN },
                        onMirrorSettings = { if (launch(Intent(this, MainActivity::class.java))) page = PAGE_MAIN },
                        onAbout = { aboutFrom = PAGE_APPS; page = PAGE_ABOUT },
                        onSetHome = ::openHomeSettings,
                        onClose = { page = PAGE_MAIN },
                    )
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_PAGE, page)
        outState.putInt(KEY_ABOUT_FROM, aboutFrom)
    }

    /** Home (or the icon) pressed while the launcher is already there. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        page = PAGE_MAIN
    }

    override fun onResume() {
        super.onResume()
        isHome = isDefaultHome()
        // Watches the hotspot and the permission, e.g. after a visit to the settings pages.
        poll = lifecycleScope.launch {
            while (isActive) {
                BoxStarter.refresh()
                launchPendingCapture()
                delay(1_000)
            }
        }
        if (MirrorService.state.value.running && settings.virtualIpEnabled && !VirtualIpService.state.value.active &&
            Ipv4.isValid(settings.virtualIp) && VpnService.prepare(this) == null
        ) {
            VirtualIpService.start(this, settings.virtualIp)
        }
        MirrorService.refresh(this)
    }

    override fun onPause() {
        poll?.cancel()
        poll = null
        super.onPause()
    }

    /** Only while in front: Android 10 blocks activity starts from the background. */
    private fun launchPendingCapture() {
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        val attempt = BoxStarter.takeCaptureRequest() ?: return
        startActivity(Intent(this, StartCaptureActivity::class.java).putExtra(StartCaptureActivity.EXTRA_BOX_ATTEMPT, attempt))
    }

    /** A missing app opens the picker, which says so. */
    private fun openSlot(slot: Slot, apps: List<AppEntry>?) {
        if (!slot.isInstalled(apps?.map { it.packageName }?.toSet())) {
            page = slot.index
            return
        }
        open(slot.app.packageName, slot.app.activity)
    }

    /** Opens an app: [activity] if it still exists, else the package's own launch activity. */
    private fun open(packageName: String, activity: String?): Boolean {
        if (activity != null) {
            val exact = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(ComponentName(packageName, activity))
            if (tryStart(exact)) return true
        }
        return launch(packageManager.getLaunchIntentForPackage(packageName))
    }

    /** [tryStart] with a message when it fails. */
    private fun launch(intent: Intent?): Boolean {
        val started = intent != null && tryStart(intent)
        if (!started) toast("เปิดแอปไม่ได้")
        return started
    }

    private fun openLink(intent: Intent) {
        if (!tryStart(intent)) toast("ไม่มีแอปสำหรับเปิดลิงก์นี้")
    }

    private fun tryStart(intent: Intent): Boolean = try {
        startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED))
        true
    } catch (e: ActivityNotFoundException) {
        Log.w(TAG, "cannot open: $e")
        false
    } catch (e: SecurityException) {
        Log.w(TAG, "not allowed to open: $e")
        false
    }

    private fun isDefaultHome(): Boolean {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName == packageName
    }

    /** The user chooses the home app there; it is never set from here. */
    private fun openHomeSettings() {
        if (!tryStart(Intent(ACTION_HOME_SETTINGS)) && !tryStart(Intent(ACTION_MANAGE_DEFAULT_APPS_SETTINGS))) {
            toast("เปิดหน้าตั้งค่าหน้าโฮมไม่ได้ ให้เลือกจากการตั้งค่าเครื่อง")
        }
    }

    private fun grantPermission() {
        try {
            startActivity(Intent(ACTION_MANAGE_WRITE_SETTINGS, Uri.fromParts("package", packageName, null)))
        } catch (e: Exception) {
            Log.w(TAG, "cannot open the permission page: $e")
            toast("เปิดหน้าให้สิทธิ์ไม่ได้")
        }
    }

    private fun openHotspotSettings() {
        if (!Hotspot.openSettings(this)) toast("เปิดหน้า hotspot ไม่ได้ ให้เปิดจากการตั้งค่าเครื่อง")
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    private companion object {
        const val PREFS = "launcher"
        const val KEY_SLOTS = "slots"
        const val KEY_AUDIO_SET = "audioSet"
        const val KEY_PAGE = "page"
        const val KEY_ABOUT_FROM = "aboutFrom"
    }
}
