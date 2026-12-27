package app.webmirror.android.box

/**
 * The order of a start on the box: check the permission, turn the hotspot on, get the capture consent, ready.
 * A pure state machine (no Android): [next] takes the state and an event, and returns the new state and what the
 * driver ([BoxStarter]) has to do. Every attempt has a number; answers to an older number are ignored.
 */
object StartFlow {

    enum class Phase { IDLE, STARTING, PROBLEM, READY }

    enum class Step { CHECK, HOTSPOT, CAPTURE, READY }

    enum class Problem { NO_WRITE_PERMISSION, HOTSPOT_FAILED, CAPTURE_REFUSED, SERVER_FAILED }

    /** What the phone looks like right now. */
    data class Env(
        val canWrite: Boolean,
        val hotspotOn: Boolean,
        /** The mirroring server is up, capturing or paused. */
        val running: Boolean = false,
        val paused: Boolean = false,
    ) {
        val mirroring get() = running && !paused
    }

    data class State(
        val phase: Phase = Phase.IDLE,
        /** The current step; for [Phase.PROBLEM] the step that failed. */
        val step: Step = Step.CHECK,
        val problem: Problem? = null,
        /** With [Problem.SERVER_FAILED]: what the service said. */
        val serverError: String? = null,
        val attempt: Int = 0,
        /** This flow asked for the hotspot, so cancelling turns it off again. */
        val turnedOn: Boolean = false,
        /** The permission as last seen: being granted continues a stuck start. */
        val canWrite: Boolean = false,
    )

    sealed interface Event {
        data class Start(val env: Env) : Event
        data class Retry(val env: Env) : Event
        /** Something on the phone may have changed (poll, resume, service state). */
        data class Update(val env: Env) : Event
        data class HotspotResult(val attempt: Int, val ok: Boolean, val env: Env) : Event
        data class Timeout(val attempt: Int) : Event
        data class CaptureRefused(val attempt: Int) : Event
        data class ServerFailed(val message: String) : Event
        /** The user cancels a start, or stops when ready. */
        data class Cancel(val env: Env) : Event
    }

    sealed interface Command {
        /** Turn the hotspot on and answer with [Event.HotspotResult]; [Event.Timeout] after [HOTSPOT_TIMEOUT_MS]. */
        data class TurnHotspotOn(val attempt: Int) : Command
        data object TurnHotspotOff : Command
        data class RequestCapture(val attempt: Int) : Command
        data object StopService : Command
    }

    data class Result(val state: State, val commands: List<Command> = emptyList())

    const val HOTSPOT_TIMEOUT_MS = 15_000L

    fun next(s: State, e: Event): Result = when (e) {
        is Event.Start -> if (s.phase != Phase.IDLE) Result(s) else check(State(attempt = s.attempt + 1), e.env)
        is Event.Retry -> if (s.phase != Phase.PROBLEM) Result(s) else check(s.copy(attempt = s.attempt + 1), e.env)
        is Event.Update -> update(s, e.env)
        is Event.HotspotResult -> when {
            !s.waitsFor(Step.HOTSPOT, e.attempt) -> Result(s)
            e.ok -> capture(s, e.env)
            else -> problem(s.copy(turnedOn = false), Problem.HOTSPOT_FAILED)
        }
        // turnedOn stays: the request may still succeed, and a cancel has to undo it.
        is Event.Timeout -> if (s.waitsFor(Step.HOTSPOT, e.attempt)) problem(s, Problem.HOTSPOT_FAILED) else Result(s)
        is Event.CaptureRefused -> if (s.waitsFor(Step.CAPTURE, e.attempt)) problem(s, Problem.CAPTURE_REFUSED) else Result(s)
        is Event.ServerFailed ->
            if (s.waitsFor(Step.CAPTURE, s.attempt)) problem(s.copy(serverError = e.message), Problem.SERVER_FAILED) else Result(s)
        is Event.Cancel -> cancel(s, e.env)
    }

    private fun State.waitsFor(step: Step, attempt: Int) = phase == Phase.STARTING && this.step == step && this.attempt == attempt

    /** From the first step: a hotspot that is already on needs no permission. */
    private fun check(s: State, env: Env): Result {
        val c = s.copy(canWrite = env.canWrite, serverError = null)
        return when {
            env.hotspotOn -> capture(c, env)
            !env.canWrite -> problem(c.copy(step = Step.CHECK), Problem.NO_WRITE_PERMISSION)
            else -> Result(
                c.copy(phase = Phase.STARTING, step = Step.HOTSPOT, problem = null, turnedOn = true),
                listOf(Command.TurnHotspotOn(c.attempt)),
            )
        }
    }

    private fun capture(s: State, env: Env): Result {
        val c = s.copy(canWrite = env.canWrite, problem = null, serverError = null)
        return if (env.mirroring) Result(c.copy(phase = Phase.READY, step = Step.READY))
        else Result(c.copy(phase = Phase.STARTING, step = Step.CAPTURE), listOf(Command.RequestCapture(c.attempt)))
    }

    private fun problem(s: State, problem: Problem) = Result(s.copy(phase = Phase.PROBLEM, problem = problem))

    private fun update(s: State, env: Env): Result {
        val seen = s.copy(canWrite = env.canWrite)
        val ready = Result(seen.copy(phase = Phase.READY, step = Step.READY, problem = null, serverError = null))
        return when (s.phase) {
            Phase.IDLE -> Result(seen)
            Phase.STARTING -> when {
                s.step == Step.HOTSPOT && env.hotspotOn -> capture(s, env)
                s.step == Step.CAPTURE && env.mirroring -> ready
                else -> Result(seen)
            }
            Phase.PROBLEM -> when {
                s.problem == Problem.NO_WRITE_PERMISSION || s.problem == Problem.HOTSPOT_FAILED -> when {
                    // Turned on by hand (or late): no longer ours to undo on cancel.
                    env.hotspotOn -> capture(s.copy(attempt = s.attempt + 1, turnedOn = false), env)
                    env.canWrite && !s.canWrite -> check(s.copy(attempt = s.attempt + 1), env)
                    else -> Result(seen)
                }
                env.mirroring && env.hotspotOn -> ready
                else -> Result(seen)
            }
            // Stopped or paused from outside (notification, tile, screen lock): offer Start again.
            Phase.READY -> if (env.mirroring) Result(seen) else Result(State(attempt = s.attempt, canWrite = env.canWrite))
        }
    }

    private fun cancel(s: State, env: Env): Result {
        if (s.phase == Phase.IDLE) return Result(s)
        val commands = buildList {
            // At the capture step the service may be starting without saying so yet.
            if (env.running || s.phase == Phase.STARTING && s.step == Step.CAPTURE) add(Command.StopService)
            // A running service turns the hotspot off itself, after the server is down.
            if (!env.running && s.turnedOn) add(Command.TurnHotspotOff)
        }
        return Result(State(attempt = s.attempt + 1, canWrite = env.canWrite), commands)
    }
}
