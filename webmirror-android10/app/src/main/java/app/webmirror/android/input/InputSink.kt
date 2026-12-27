package app.webmirror.android.input

/** Executes validated input of the control owner on the phone (implemented by the accessibility service bridge). */
interface InputSink {
    fun submit(ev: InputEvent)

    /** Lift every touch that is down (owner left, switch off, rotation, stop). */
    fun releaseAll()

    /** Tesla keyboard: watch for focused text fields and hide the phone keyboard (true), or stop and restore it (false). */
    fun setTypingActive(active: Boolean) {}

    /** Commit [text] (already validated) into the focused text field. */
    fun typeText(text: String) {}

    /** Press [key] in the focused text field. */
    fun pressKey(key: TypingKey) {}

    /** The phone's Home or Back button, after lifting any touch. [done] says whether the system did it. */
    fun navigate(action: NavAction, done: (Boolean) -> Unit) = done(false)
}

/** The "home" and "back" buttons of the car page. [key] is the message type. */
enum class NavAction(val key: String) { HOME("home"), BACK("back") }

/** Receives what the accessibility service learned about text focus (kind of field only, never its content). */
fun interface KbdListener {
    fun onKbd(state: KbdState)
}
