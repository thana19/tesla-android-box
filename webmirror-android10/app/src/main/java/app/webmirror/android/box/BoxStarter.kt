package app.webmirror.android.box

import android.annotation.SuppressLint
import android.content.Context
import android.util.Log
import app.webmirror.android.MirrorService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Runs [StartFlow] on the phone. One per process, so it survives a recreated activity; main thread only.
 * The capture consent has to be launched by a visible activity (Android 10): the flow only raises
 * [captureRequest], and the launcher takes it while it is in front.
 */
@SuppressLint("StaticFieldLeak") // the application context only
object BoxStarter {
    private const val TAG = "WebMirror"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var app: Context
    private var timeout: Job? = null

    private val _state = MutableStateFlow(StartFlow.State())
    val state: StateFlow<StartFlow.State> = _state.asStateFlow()

    private val _hotspot = MutableStateFlow(Hotspot.State.UNKNOWN)
    val hotspot: StateFlow<Hotspot.State> = _hotspot.asStateFlow()

    private val _captureRequest = MutableStateFlow<Int?>(null)
    val captureRequest: StateFlow<Int?> = _captureRequest.asStateFlow()

    fun init(context: Context) {
        if (::app.isInitialized) return
        app = context.applicationContext
        BoxSession.loadStopNote(app)
        scope.launch {
            MirrorService.state.map { Triple(it.running, it.paused, it.serverError) }.distinctUntilChanged().collect { (_, _, error) ->
                if (error != null) dispatch(StartFlow.Event.ServerFailed(error))
                refresh()
            }
        }
    }

    fun start() {
        BoxSession.setStopNote(app, null)
        dispatch(StartFlow.Event.Start(env()))
    }

    fun retry() = dispatch(StartFlow.Event.Retry(env()))

    fun refresh() = dispatch(StartFlow.Event.Update(env()))

    /** Cancels a start, or stops a session (also one that is paused or was started elsewhere). */
    fun stop() {
        if (_state.value.phase == StartFlow.Phase.IDLE) MirrorService.stop(app)
        else dispatch(StartFlow.Event.Cancel(env()))
    }

    /** The pending consent request, once. */
    fun takeCaptureRequest(): Int? = _captureRequest.value.also { _captureRequest.value = null }

    /** False after a cancel: a consent given now must not start anything. */
    fun isCurrentCapture(attempt: Int): Boolean = _state.value.let {
        it.phase == StartFlow.Phase.STARTING && it.step == StartFlow.Step.CAPTURE && it.attempt == attempt
    }

    fun captureRefused(attempt: Int) = dispatch(StartFlow.Event.CaptureRefused(attempt))

    private fun env(): StartFlow.Env {
        val ap = Hotspot.read(app)
        _hotspot.value = ap
        val s = MirrorService.state.value
        return StartFlow.Env(Hotspot.canWrite(app), ap == Hotspot.State.ON, s.running, s.paused)
    }

    private fun dispatch(event: StartFlow.Event) {
        val before = _state.value
        val result = StartFlow.next(before, event)
        _state.value = result.state
        if (result.state.phase != before.phase || result.state.step != before.step) {
            Log.i(TAG, "box start: ${result.state.phase} ${result.state.step} ${result.state.problem ?: ""}")
        }
        if (result.state.phase != StartFlow.Phase.STARTING || result.state.step != StartFlow.Step.CAPTURE) _captureRequest.value = null
        result.commands.forEach(::run)
    }

    private fun run(command: StartFlow.Command) {
        when (command) {
            is StartFlow.Command.TurnHotspotOn -> {
                // Also for a session that is already running (paused): this flow turns it off again.
                BoxSession.setOwnsHotspot(app, true)
                timeout?.cancel()
                timeout = scope.launch {
                    delay(StartFlow.HOTSPOT_TIMEOUT_MS)
                    refresh() // the callback may be missing although the hotspot is on
                    dispatch(StartFlow.Event.Timeout(command.attempt))
                }
                Hotspot.turnOn(app) { ok -> dispatch(StartFlow.Event.HotspotResult(command.attempt, ok, env())) }
            }
            StartFlow.Command.TurnHotspotOff -> {
                BoxSession.setOwnsHotspot(app, false)
                Hotspot.turnOff(app)
            }
            is StartFlow.Command.RequestCapture -> {
                MirrorService.clearServerError() // an old error must not fail this attempt
                _captureRequest.value = command.attempt
            }
            StartFlow.Command.StopService -> MirrorService.stop(app)
        }
    }
}
