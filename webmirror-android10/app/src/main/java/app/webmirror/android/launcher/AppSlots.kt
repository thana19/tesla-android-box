package app.webmirror.android.launcher

/** An app a slot opens. [activity] null = the package's own launch activity; [label] names it when it is gone. */
data class AppRef(val packageName: String, val activity: String? = null, val label: String? = null)

/** The six changeable slots as delivered, in screen order. */
enum class DefaultApp(val packageName: String, val label: String) {
    MAP("com.google.android.apps.maps", "แผนที่"),
    VIDEO("com.google.android.youtube", "YouTube"),
    MUSIC("com.google.android.apps.youtube.music", "เพลง"),
    CHAT("jp.naver.line.android", "LINE"),
    WEB("com.android.chrome", "Chrome"),
    STORE("com.android.vending", "Play Store"),
}

/** [custom] null = the default app of this slot. */
data class Slot(val index: Int, val default: DefaultApp, val custom: AppRef?) {
    val app: AppRef get() = custom ?: AppRef(default.packageName)
    val label: String get() = if (custom == null) default.label else custom.label ?: custom.packageName

    /** [packages]: the launchable ones, or null while they are still loading (nothing is dimmed then). */
    fun isInstalled(packages: Set<String>?): Boolean = packages == null || app.packageName in packages
}

interface SlotStore {
    fun read(): String?
    fun write(data: String)
}

/**
 * Which app each slot opens. No Android classes. Stored as a version line and one line per slot (empty = default,
 * else package, activity and label separated by tabs); anything unreadable means all defaults. Version 1 data, from
 * when there were five slots, is still read: its choices are kept and the sixth slot is the default. Writing always
 * uses version 2.
 */
class AppSlots(private val store: SlotStore) {

    fun slots(): List<Slot> {
        val custom = parse(runCatching { store.read() }.getOrNull())
        return DefaultApp.entries.map { Slot(it.ordinal, it, custom?.get(it.ordinal)) }
    }

    /** Choosing the slot's own default app is the same as [reset]. */
    fun set(index: Int, app: AppRef) = save(index, app.takeIf { it.packageName != DefaultApp.entries[index].packageName })

    fun reset(index: Int) = save(index, null)

    private fun save(index: Int, app: AppRef?) {
        val custom = slots().map { it.custom }.toMutableList()
        custom[index] = app
        val lines = custom.map { ref ->
            if (ref == null) "" else listOf(ref.packageName, ref.activity.orEmpty(), clean(ref.label.orEmpty())).joinToString("\t")
        }
        store.write((listOf(VERSION) + lines).joinToString("\n"))
    }

    private fun clean(label: String) = label.replace('\t', ' ').replace('\n', ' ')

    private fun parse(data: String?): List<AppRef?>? {
        val lines = data?.split('\n') ?: return null
        val count = when (lines[0]) {
            VERSION -> DefaultApp.entries.size
            VERSION_FIVE_SLOTS -> FIVE_SLOTS
            else -> return null
        }
        if (lines.size != count + 1) return null
        val refs = lines.drop(1).map { line ->
            if (line.isEmpty()) return@map null
            val f = line.split('\t')
            if (f.size != 3 || !PACKAGE.matches(f[0])) return null
            AppRef(f[0], f[1].ifEmpty { null }, f[2].ifEmpty { null })
        }
        return refs + List(DefaultApp.entries.size - count) { null }
    }

    private companion object {
        const val VERSION = "2"
        const val VERSION_FIVE_SLOTS = "1"
        const val FIVE_SLOTS = 5
        val PACKAGE = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+")
    }
}
