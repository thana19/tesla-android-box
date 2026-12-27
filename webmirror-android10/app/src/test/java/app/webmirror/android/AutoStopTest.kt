package app.webmirror.android

import app.webmirror.android.box.AutoStop
import app.webmirror.android.box.AutoStop.Reason
import app.webmirror.android.box.HotspotGuard
import app.webmirror.android.box.HotspotGuard.Action
import app.webmirror.android.box.StopNote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AutoStopTest {

    private var now = 1_000L
    private val minute = 60_000L

    private fun autoStop(charging: Boolean = true) = AutoStop({ now }, charging)

    private fun after(ms: Long) { now += ms }

    @Test
    fun powerLostForTheFullTime() {
        val a = autoStop()
        assertNull(a.update(false, 1))
        after(5 * minute)
        assertEquals(Reason.POWER_LOST, a.update(false, 1))
    }

    @Test
    fun exactlyAtTheLimit() {
        val a = autoStop()
        a.update(false, 1)
        after(5 * minute - 1)
        assertNull(a.update(false, 1))
        after(1)
        assertEquals(Reason.POWER_LOST, a.update(false, 1))
    }

    @Test
    fun powerBackBeforeTheLimitStartsOver() {
        val a = autoStop()
        a.update(false, 1)
        after(4 * minute)
        assertNull(a.update(true, 1))
        after(minute)
        assertNull(a.update(false, 1))
        after(4 * minute)
        assertNull(a.update(false, 1))
        after(minute)
        assertEquals(Reason.POWER_LOST, a.update(false, 1))
    }

    @Test
    fun noViewerFromTheStart() {
        val a = autoStop()
        after(15 * minute - 1)
        assertNull(a.update(true, 0))
        after(1)
        assertEquals(Reason.NO_VIEWER, a.update(true, 0))
    }

    @Test
    fun viewerBackBeforeTheLimitStartsOver() {
        val a = autoStop()
        a.update(true, 0)
        after(14 * minute)
        assertNull(a.update(true, 1))
        after(30 * minute)
        assertNull(a.update(true, 0))
        after(14 * minute)
        assertNull(a.update(true, 0))
        after(minute)
        assertEquals(Reason.NO_VIEWER, a.update(true, 0))
    }

    @Test
    fun startedWithoutPowerNeedsPowerOnceFirst() {
        val a = autoStop(charging = false)
        assertNull(a.update(false, 1))
        after(60 * minute)
        assertNull(a.update(false, 1))
        assertNull(a.update(true, 1))
        assertNull(a.update(false, 1))
        after(5 * minute)
        assertEquals(Reason.POWER_LOST, a.update(false, 1))
    }

    @Test
    fun bothRulesReportTheOneDueFirst() {
        val power = autoStop()
        power.update(false, 0)
        after(20 * minute)
        assertEquals(Reason.POWER_LOST, power.update(false, 0))

        val viewer = autoStop()
        after(14 * minute)
        viewer.update(false, 0)
        after(10 * minute)
        assertEquals(Reason.NO_VIEWER, viewer.update(false, 0))
    }

    @Test
    fun pauseAndResumeKeepTheTimers() {
        // Nothing is reset for a pause: the same object sees the session through.
        val a = autoStop()
        a.update(true, 0)
        after(10 * minute) // capture paused and resumed in between
        assertNull(a.update(true, 0))
        after(5 * minute)
        assertEquals(Reason.NO_VIEWER, a.update(true, 0))
    }

    // ---- hotspot ----

    private val guard = HotspotGuard { now }

    private fun running() { guard.update(true, false) }

    @Test
    fun hotspotLostOnceIsTurnedOnAgain() {
        running()
        assertEquals(Action.TURN_ON, guard.update(false, false))
        assertEquals(Action.NONE, guard.update(null, false))
        assertEquals(Action.NONE, guard.update(false, false))
        assertEquals(Action.NONE, guard.update(true, false))
        after(HotspotGuard.AGAIN_MS)
        assertEquals(Action.TURN_ON, guard.update(false, false))
    }

    @Test
    fun hotspotLostTwiceWithinAMinuteStops() {
        running()
        guard.update(false, false)
        after(3_000)
        guard.update(true, false)
        after(HotspotGuard.AGAIN_MS - 1)
        assertEquals(Action.STOP, guard.update(false, false))
        assertEquals(Action.NONE, guard.update(false, false))
    }

    @Test
    fun hotspotThatDoesNotComeBackStops() {
        running()
        guard.update(false, false)
        after(14_999)
        assertEquals(Action.NONE, guard.update(null, false))
        after(1)
        assertEquals(Action.STOP, guard.update(false, false))
    }

    @Test
    fun refusedTurnOnStops() {
        running()
        guard.update(false, false)
        assertEquals(Action.STOP, guard.turnOnFailed(false))
    }

    @Test
    fun hotspotIsLeftAloneDuringAStop() {
        running()
        assertEquals(Action.NONE, guard.update(false, true))
        assertEquals(Action.TURN_ON, guard.update(false, false))
        assertEquals(Action.NONE, guard.turnOnFailed(true))
        after(60_000)
        assertEquals(Action.NONE, guard.update(false, true))
    }

    @Test
    fun hotspotNeverSeenOnIsNotTouched() {
        assertEquals(Action.NONE, guard.update(false, false))
        assertEquals(Action.NONE, guard.turnOnFailed(false))
    }

    // ---- the note on the start page ----

    @Test
    fun stopNoteTexts() {
        assertEquals("หยุดเอง 18:42 ไฟชาร์จหายเกิน 5 นาที", StopNote(0, StopNote.Reason.POWER_LOST, 300).text("18:42"))
        assertEquals("หยุดเอง 18:42 ไม่มีจอรถเชื่อมต่อเกิน 15 นาที", StopNote(0, StopNote.Reason.NO_VIEWER, 900).text("18:42"))
        assertEquals("หยุดเอง 18:42 hotspot ดับ", StopNote(0, StopNote.Reason.HOTSPOT_LOST, 0).text("18:42"))
        assertEquals("หยุดเอง 1:00 ไฟชาร์จหายเกิน 30 วินาที", StopNote(0, StopNote.Reason.POWER_LOST, 30).text("1:00"))
    }

    @Test
    fun stopNoteIsStored() {
        val note = StopNote(123, StopNote.Reason.NO_VIEWER, 900)
        assertEquals(note, StopNote.decode(note.encode()))
        for (bad in listOf(null, "", "x|NO_VIEWER|1", "1|OTHER|1", "1|NO_VIEWER")) assertNull(StopNote.decode(bad))
    }
}
