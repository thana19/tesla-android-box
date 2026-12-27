package app.webmirror.android

import app.webmirror.android.input.InputEvent
import app.webmirror.android.input.InputSink
import app.webmirror.android.input.NavAction
import app.webmirror.android.stream.Packet
import app.webmirror.android.stream.StreamHub
import app.webmirror.android.stream.StreamSink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** `{t:"home"}` / `{t:"back"}` behind the hub's gates. ClientSession only passes admitted (paired) viewers on. */
class NavigationTest {

    private class Viewer(override val viewerId: Int) : StreamSink {
        override fun onHello(json: String) {}
        override fun onPacket(p: Packet) {}
        override fun onText(json: String) {}
    }

    private class Rec(var works: Boolean = true) : InputSink {
        val actions = ArrayList<NavAction>()
        override fun submit(ev: InputEvent) {}
        override fun releaseAll() {}
        override fun navigate(action: NavAction, done: (Boolean) -> Unit) { actions.add(action); done(works) }
    }

    private var now = 10_000L
    private val rec = Rec()
    private val hub = StreamHub { now }.also { it.inputSink = rec }
    private val answers = ArrayList<String?>()

    private fun press(viewer: Int, action: NavAction = NavAction.HOME) = hub.navigate(viewer, action) { answers.add(it) }

    private fun controlling() {
        val v = Viewer(1)
        hub.register(v)
        hub.setControl(true, true)
        hub.controlRequest(v, true)
    }

    @Test
    fun theControllingViewerGetsOneAction() {
        controlling()
        press(1)
        press(1, NavAction.BACK)
        assertEquals(listOf(NavAction.HOME, NavAction.BACK), rec.actions)
        assertEquals(listOf<String?>(null, null), answers)
    }

    @Test
    fun aDoublePressIsOneAction() {
        controlling()
        press(1)
        now += StreamHub.NAV_DEBOUNCE_MS - 1
        press(1)
        assertEquals(1, rec.actions.size)
        assertEquals(1, answers.size)
        now += 1
        press(1)
        assertEquals(2, rec.actions.size)
    }

    @Test
    fun refusedWhenRemoteControlIsOff() {
        controlling()
        hub.setControl(false, true)
        press(1)
        assertEquals(listOf<String?>("notAllowed"), answers)
        assertEquals(emptyList<NavAction>(), rec.actions)
    }

    @Test
    fun refusedWithoutTheAccessibilityService() {
        hub.setControl(true, false)
        press(1)
        assertEquals(listOf<String?>("notReady"), answers)
    }

    @Test
    fun refusedForAViewerThatDoesNotControl() {
        hub.setControl(true, true)
        press(1) // e.g. not paired: it never got the control
        controlling()
        press(2)
        assertEquals(listOf<String?>("off", "busy"), answers)
        assertEquals(emptyList<NavAction>(), rec.actions)
    }

    @Test
    fun aRefusalByTheSystemIsReported() {
        controlling()
        rec.works = false
        press(1)
        assertEquals(listOf<String?>("failed"), answers)
    }

    @Test
    fun onlyHomeAndBackAreNavigationTypes() {
        assertEquals(listOf("home", "back"), NavAction.entries.map { it.key })
        assertNull(NavAction.entries.firstOrNull { it.key == "recents" })
    }
}
