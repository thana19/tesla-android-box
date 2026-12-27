package app.webmirror.android

import app.webmirror.android.stream.EncoderRetry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EncoderRetryTest {
    private val retry = EncoderRetry()

    /** Asserts that the pending retry is due exactly [waitMs] after [nowMs]. */
    private fun assertDueAfter(nowMs: Long, waitMs: Long) {
        assertTrue(retry.pending)
        assertFalse(retry.due(nowMs + waitMs - 1))
        assertTrue(retry.due(nowMs + waitMs))
    }

    @Test
    fun nothingPendingBeforeAFailure() {
        assertFalse(retry.pending)
        assertFalse(retry.due(1_000_000))
        retry.onSuccess(0)
        assertFalse(retry.pending)
    }

    @Test
    fun waitGrowsAndStopsAtSixtySeconds() {
        retry.onFailure(0)
        assertDueAfter(0, 5_000)
        retry.onFailure(5_000)
        assertDueAfter(5_000, 15_000)
        retry.onFailure(20_000)
        assertDueAfter(20_000, 60_000)
        retry.onFailure(80_000)
        assertDueAfter(80_000, 60_000)
    }

    @Test
    fun successStopsRetrying() {
        retry.onFailure(0)
        retry.onSuccess(5_000)
        assertFalse(retry.pending)
        assertFalse(retry.due(1_000_000))
    }

    @Test
    fun recoveryThatLastedResetsTheWait() {
        retry.onFailure(0)
        retry.onFailure(5_000)
        retry.onSuccess(20_000)
        val later = 20_000 + EncoderRetry.PROVE_MS
        retry.onFailure(later)
        assertDueAfter(later, 5_000)
    }

    @Test
    fun shortRecoveryKeepsGrowingTheWait() {
        retry.onFailure(0)
        retry.onSuccess(5_000)
        retry.onFailure(10_000)
        assertDueAfter(10_000, 15_000)
    }

    @Test
    fun laterRebuildsDoNotRestartTheProveClock() {
        retry.onFailure(0)
        retry.onSuccess(5_000)
        retry.onSuccess(60_000) // a rotation that worked
        retry.onFailure(5_000 + EncoderRetry.PROVE_MS)
        assertDueAfter(5_000 + EncoderRetry.PROVE_MS, 5_000)
    }

    @Test
    fun cancelForgetsEverything() {
        retry.onFailure(0)
        retry.onFailure(5_000)
        retry.cancel()
        assertFalse(retry.pending)
        retry.onFailure(30_000)
        assertDueAfter(30_000, 5_000)
    }
}
