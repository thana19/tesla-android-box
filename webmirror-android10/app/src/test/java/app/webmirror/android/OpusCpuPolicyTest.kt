package app.webmirror.android

import app.webmirror.android.stream.OpusCpuPolicy
import app.webmirror.android.stream.OpusCpuPolicy.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class OpusCpuPolicyTest {
    private val p = OpusCpuPolicy()

    /** One full window of frames taking [ms] each; the step of its last frame, all others must be KEEP. */
    private fun window(ms: Double): Step {
        repeat(OpusCpuPolicy.WINDOW_FRAMES - 1) { assertEquals(Step.KEEP, p.onFrame((ms * 1e6).toLong())) }
        return p.onFrame((ms * 1e6).toLong())
    }

    @Test
    fun `fast encoding keeps complexity 5`() {
        repeat(10) { assertEquals(Step.KEEP, window(3.0)) }
        assertEquals(Step.KEEP, window(8.0))
        assertEquals(5, p.complexity)
    }

    @Test
    fun `slow windows lower by 2 down to 0, then give up once`() {
        window(1.0) // warm-up
        for (expected in listOf(3, 1, 0)) {
            assertEquals(Step.LOWER, window(20.0))
            assertEquals(expected, p.complexity)
        }
        assertEquals(Step.GIVE_UP, window(14.1))
        assertEquals(Step.KEEP, window(20.0))
        assertEquals(0, p.complexity)
    }

    @Test
    fun `complexity 0 stays between the two limits and is never raised`() {
        window(1.0) // warm-up
        repeat(3) { window(10.0) }
        assertEquals(0, p.complexity)
        repeat(5) { assertEquals(Step.KEEP, window(14.0)) }
        assertEquals(Step.KEEP, window(1.0))
        assertEquals(0, p.complexity)
    }

    @Test
    fun `the average counts, not one slow frame`() {
        p.onFrame(500_000_000)
        repeat(OpusCpuPolicy.WINDOW_FRAMES - 1) { assertEquals(Step.KEEP, p.onFrame(1_000_000)) }
        assertEquals(5.99, p.windowMs, 0.001)
    }

    @Test
    fun `average is reported after the first window and then every 30`() {
        window(2.0)
        assertEquals(2.0, p.reportMs!!, 0.001)
        repeat(OpusCpuPolicy.REPORT_WINDOWS - 1) {
            window(4.0)
            assertNull(p.reportMs)
        }
        window(4.0)
        assertNotNull(p.reportMs)
        assertEquals(4.0, p.reportMs!!, 0.001)
    }

    @Test
    fun `the first window decides nothing, the second one does`() {
        assertEquals(Step.KEEP, window(40.0))
        assertEquals(5, p.complexity)
        assertEquals(Step.LOWER, window(9.0))
    }
}
