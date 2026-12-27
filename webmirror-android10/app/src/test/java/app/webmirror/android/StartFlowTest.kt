package app.webmirror.android

import app.webmirror.android.box.Hotspot
import app.webmirror.android.box.StartFlow
import app.webmirror.android.box.StartFlow.Command
import app.webmirror.android.box.StartFlow.Env
import app.webmirror.android.box.StartFlow.Event
import app.webmirror.android.box.StartFlow.Phase
import app.webmirror.android.box.StartFlow.Problem
import app.webmirror.android.box.StartFlow.Step
import org.junit.Assert.assertEquals
import org.junit.Test

class StartFlowTest {

    private val off = Env(canWrite = true, hotspotOn = false)
    private val on = Env(canWrite = true, hotspotOn = true)
    private val noPermission = Env(canWrite = false, hotspotOn = false)
    private val mirroring = Env(canWrite = true, hotspotOn = true, running = true)

    private var state = StartFlow.State()

    private fun send(event: Event): List<Command> {
        val result = StartFlow.next(state, event)
        state = result.state
        return result.commands
    }

    private fun assertAt(phase: Phase, step: Step, problem: Problem? = null) {
        assertEquals(phase, state.phase)
        assertEquals(step, state.step)
        assertEquals(problem, state.problem)
    }

    @Test
    fun allPermissionsPresent() {
        assertEquals(listOf(Command.TurnHotspotOn(1)), send(Event.Start(off)))
        assertAt(Phase.STARTING, Step.HOTSPOT)
        assertEquals(listOf(Command.RequestCapture(1)), send(Event.HotspotResult(1, true, on)))
        assertAt(Phase.STARTING, Step.CAPTURE)
        send(Event.Update(mirroring))
        assertAt(Phase.READY, Step.READY)
    }

    @Test
    fun pollSeeingTheHotspotContinuesWithoutTheCallback() {
        send(Event.Start(off))
        assertEquals(listOf(Command.RequestCapture(1)), send(Event.Update(on)))
        assertEquals(emptyList<Command>(), send(Event.HotspotResult(1, true, on)))
    }

    @Test
    fun permissionMissing() {
        assertEquals(emptyList<Command>(), send(Event.Start(noPermission)))
        assertAt(Phase.PROBLEM, Step.CHECK, Problem.NO_WRITE_PERMISSION)
        assertEquals(emptyList<Command>(), send(Event.Update(noPermission)))
    }

    @Test
    fun grantingThePermissionContinues() {
        send(Event.Start(noPermission))
        assertEquals(listOf(Command.TurnHotspotOn(2)), send(Event.Update(off)))
        assertAt(Phase.STARTING, Step.HOTSPOT)
    }

    @Test
    fun hotspotAlreadyOn() {
        assertEquals(listOf(Command.RequestCapture(1)), send(Event.Start(on)))
        assertEquals(false, state.turnedOn)
    }

    @Test
    fun hotspotAlreadyOnNeedsNoPermission() {
        assertEquals(listOf(Command.RequestCapture(1)), send(Event.Start(Env(canWrite = false, hotspotOn = true))))
        assertAt(Phase.STARTING, Step.CAPTURE)
    }

    @Test
    fun alreadyMirroringIsReadyAtOnce() {
        assertEquals(emptyList<Command>(), send(Event.Start(mirroring)))
        assertAt(Phase.READY, Step.READY)
    }

    @Test
    fun startWhilePausedAsksForCaptureAgain() {
        assertEquals(listOf(Command.RequestCapture(1)), send(Event.Start(mirroring.copy(paused = true))))
        send(Event.Update(mirroring.copy(paused = true)))
        assertAt(Phase.STARTING, Step.CAPTURE)
        send(Event.Update(mirroring))
        assertAt(Phase.READY, Step.READY)
    }

    @Test
    fun hotspotFailure() {
        send(Event.Start(off))
        send(Event.HotspotResult(1, false, off))
        assertAt(Phase.PROBLEM, Step.HOTSPOT, Problem.HOTSPOT_FAILED)
        // The permission was there all along: no automatic retry loop.
        assertEquals(emptyList<Command>(), send(Event.Update(off)))
    }

    @Test
    fun timeout() {
        send(Event.Start(off))
        send(Event.Timeout(1))
        assertAt(Phase.PROBLEM, Step.HOTSPOT, Problem.HOTSPOT_FAILED)
        // The request may still succeed: cancelling undoes it.
        assertEquals(listOf(Command.TurnHotspotOff), send(Event.Cancel(off)))
    }

    @Test
    fun lateCallbackAndTimeoutAreIgnored() {
        send(Event.Start(off))
        send(Event.Timeout(1))
        assertEquals(emptyList<Command>(), send(Event.HotspotResult(1, true, on)))
        assertAt(Phase.PROBLEM, Step.HOTSPOT, Problem.HOTSPOT_FAILED)
        send(Event.Retry(off))
        assertEquals(emptyList<Command>(), send(Event.HotspotResult(1, true, on)))
        send(Event.Timeout(1))
        assertAt(Phase.STARTING, Step.HOTSPOT)
    }

    @Test
    fun callbackAfterCancelIsIgnored() {
        send(Event.Start(off))
        send(Event.Cancel(off))
        send(Event.Start(off))
        assertEquals(emptyList<Command>(), send(Event.HotspotResult(1, true, on)))
        assertAt(Phase.STARTING, Step.HOTSPOT)
    }

    @Test
    fun hotspotTurnedOnByHandAfterAFailure() {
        send(Event.Start(off))
        send(Event.HotspotResult(1, false, off))
        assertEquals(listOf(Command.RequestCapture(2)), send(Event.Update(on)))
        assertEquals(false, state.turnedOn)
    }

    @Test
    fun hotspotTurnedOnByHandWithoutPermission() {
        send(Event.Start(noPermission))
        assertEquals(listOf(Command.RequestCapture(2)), send(Event.Update(Env(canWrite = false, hotspotOn = true))))
        assertAt(Phase.STARTING, Step.CAPTURE)
    }

    @Test
    fun captureRefused() {
        send(Event.Start(off))
        send(Event.HotspotResult(1, true, on))
        send(Event.CaptureRefused(1))
        assertAt(Phase.PROBLEM, Step.CAPTURE, Problem.CAPTURE_REFUSED)
        // A hotspot that stays on does not ask again by itself.
        assertEquals(emptyList<Command>(), send(Event.Update(on)))
    }

    @Test
    fun serverFailure() {
        send(Event.Start(on))
        send(Event.ServerFailed("port in use"))
        assertAt(Phase.PROBLEM, Step.CAPTURE, Problem.SERVER_FAILED)
        assertEquals("port in use", state.serverError)
    }

    @Test
    fun serverErrorOutsideACaptureStepIsIgnored() {
        send(Event.ServerFailed("old"))
        assertAt(Phase.IDLE, Step.CHECK)
    }

    @Test
    fun retry() {
        send(Event.Start(off))
        send(Event.HotspotResult(1, false, off))
        assertEquals(listOf(Command.TurnHotspotOn(2)), send(Event.Retry(off)))
        send(Event.HotspotResult(2, true, on))
        send(Event.CaptureRefused(2))
        assertEquals(listOf(Command.RequestCapture(3)), send(Event.Retry(on)))
        // Turned on two attempts ago: still ours.
        assertEquals(true, state.turnedOn)
    }

    @Test
    fun cancelAtTheHotspotStep() {
        send(Event.Start(off))
        assertEquals(listOf(Command.TurnHotspotOff), send(Event.Cancel(off)))
        assertAt(Phase.IDLE, Step.CHECK)
    }

    @Test
    fun cancelAtTheCaptureStepUndoesTheHotspot() {
        send(Event.Start(off))
        send(Event.HotspotResult(1, true, on))
        assertEquals(listOf(Command.StopService, Command.TurnHotspotOff), send(Event.Cancel(on)))
    }

    @Test
    fun cancelLeavesAHotspotThatWasAlreadyOn() {
        send(Event.Start(on))
        send(Event.CaptureRefused(1))
        assertEquals(emptyList<Command>(), send(Event.Cancel(on)))
        assertAt(Phase.IDLE, Step.CHECK)
    }

    @Test
    fun stopWhenReadyLeavesTheHotspotToTheService() {
        send(Event.Start(off))
        send(Event.HotspotResult(1, true, on))
        send(Event.Update(mirroring))
        assertEquals(listOf(Command.StopService), send(Event.Cancel(mirroring)))
        assertAt(Phase.IDLE, Step.CHECK)
    }

    @Test
    fun stoppedOrPausedFromOutsideGoesBackToStart() {
        send(Event.Start(mirroring))
        send(Event.Update(mirroring.copy(paused = true)))
        assertAt(Phase.IDLE, Step.CHECK)
    }

    @Test
    fun duplicateStartIsIgnored() {
        send(Event.Start(off))
        assertEquals(emptyList<Command>(), send(Event.Start(off)))
        assertEquals(1, state.attempt)
        send(Event.HotspotResult(1, false, off))
        assertEquals(emptyList<Command>(), send(Event.Start(off)))
        assertAt(Phase.PROBLEM, Step.HOTSPOT, Problem.HOTSPOT_FAILED)
    }

    @Test
    fun hotspotStates() {
        assertEquals(Hotspot.State.OFF, Hotspot.stateOf(11))
        assertEquals(Hotspot.State.ON, Hotspot.stateOf(13))
        assertEquals(Hotspot.State.TURNING_ON, Hotspot.stateOf(12))
        assertEquals(Hotspot.State.OFF, Hotspot.stateOf(14))
        assertEquals(Hotspot.State.UNKNOWN, Hotspot.stateOf(-1))
    }
}
