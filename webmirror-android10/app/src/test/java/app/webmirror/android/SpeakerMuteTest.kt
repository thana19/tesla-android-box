package app.webmirror.android

import app.webmirror.android.box.SpeakerMute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeakerMuteTest {
    private class FakeStore(override var saved: Int? = null) : SpeakerMute.Store

    private val store = FakeStore()
    private val mute = SpeakerMute(store).apply { boxSessionStarted() }

    @Test
    fun mutesOnceAndRestoresAtTheEnd() {
        assertTrue(mute.captureStarted(7))
        assertEquals(7, store.saved)
        val ticket = mute.release(0)!!
        assertEquals(7, mute.restore(ticket, 0))
        mute.restored()
        assertNull(store.saved)
        assertNull(mute.release(0))
    }

    @Test
    fun captureRestartDoesNothing() {
        assertTrue(mute.captureStarted(7))
        assertFalse(mute.captureStarted(0))
        assertFalse(mute.captureStarted(4)) // the user turned it up again: leave it
        assertEquals(7, store.saved)
    }

    @Test
    fun aVolumeChangedByTheUserIsKept() {
        mute.captureStarted(7)
        assertNull(mute.release(3))
        assertNull(store.saved)
    }

    @Test
    fun aVolumeChangedDuringTheWaitIsKept() {
        mute.captureStarted(7)
        val ticket = mute.release(0)!!
        assertNull(mute.restore(ticket, 3))
        assertNull(store.saved)
    }

    @Test
    fun alreadySilentRemembersNothing() {
        assertFalse(mute.captureStarted(0))
        assertNull(store.saved)
        assertNull(mute.release(0))
    }

    @Test
    fun aDeadProcessLeavesAValueThatIsRestored() {
        val fresh = SpeakerMute(FakeStore(9))
        val ticket = fresh.release(0)!!
        assertNull(fresh.release(0)) // a second start during the wait adds nothing
        assertEquals(9, fresh.restore(ticket, 0))
    }

    @Test
    fun aNewBoxSessionKeepsALeftValue() {
        store.saved = 9
        assertFalse(mute.captureStarted(0))
        assertEquals(9, store.saved)
    }

    @Test
    fun sessionRestartedDuringTheWaitStaysMuted() {
        mute.captureStarted(7)
        val old = mute.release(0)!!
        mute.boxSessionStarted()
        assertNull(mute.restore(old, 0))
        assertFalse(mute.captureStarted(0))
        assertEquals(7, mute.restore(mute.release(0)!!, 0))
    }

    @Test
    fun aRefusedRestoreIsTriedAgainLater() {
        mute.captureStarted(7)
        mute.restore(mute.release(0)!!, 0) // setting it failed: restored() is not called
        assertEquals(7, mute.restore(mute.release(0)!!, 0))
    }
}
