package app.webmirror.android

import app.webmirror.android.launcher.AllApps
import app.webmirror.android.launcher.AppEntry
import app.webmirror.android.launcher.AppRef
import app.webmirror.android.launcher.AppSlots
import app.webmirror.android.launcher.DefaultApp
import app.webmirror.android.launcher.SlotStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppSlotsTest {

    private class Store(var data: String? = null) : SlotStore {
        override fun read() = data
        override fun write(data: String) { this.data = data }
    }

    private val store = Store()
    private val slots = AppSlots(store)
    private val podcast = AppRef("com.example.podcast", "com.example.podcast.Main", "พอดแคสต์")

    private fun packages() = slots.slots().map { it.app.packageName }

    private val defaults = listOf(
        "com.google.android.apps.maps", "com.google.android.youtube", "com.google.android.apps.youtube.music",
        "jp.naver.line.android", "com.android.chrome", "com.android.vending",
    )

    @Test
    fun defaultSlots() {
        assertEquals(defaults, packages())
        assertEquals(listOf("แผนที่", "YouTube", "เพลง", "LINE", "Chrome", "Play Store"), slots.slots().map { it.label })
        assertTrue(slots.slots().all { it.custom == null })
    }

    @Test
    fun changedSlotIsPersisted() {
        slots.set(2, podcast)
        val reloaded = AppSlots(store).slots()
        assertEquals(podcast, reloaded[2].custom)
        assertEquals("พอดแคสต์", reloaded[2].label)
        assertEquals(defaults[1], reloaded[1].app.packageName)
    }

    @Test
    fun resetToDefault() {
        slots.set(0, podcast)
        slots.set(4, podcast)
        slots.reset(0)
        assertNull(slots.slots()[0].custom)
        assertEquals(podcast, slots.slots()[4].custom)
    }

    @Test
    fun choosingTheDefaultAppResets() {
        slots.set(0, podcast)
        slots.set(0, AppRef(DefaultApp.MAP.packageName, "x.Main", "Maps"))
        assertNull(slots.slots()[0].custom)
    }

    @Test
    fun uninstalledAppKeepsItsSlotAndComesBack() {
        slots.set(3, podcast)
        val slot = slots.slots()[3]
        assertFalse(slot.isInstalled(defaults.toSet()))
        assertEquals("พอดแคสต์", slot.label)
        assertEquals(podcast, slots.slots()[3].custom)
        assertTrue(slot.isInstalled(setOf(podcast.packageName)))
    }

    @Test
    fun nothingIsDimmedWhileAppsAreLoading() {
        assertTrue(slots.slots().all { it.isInstalled(null) })
    }

    /** A version line and [count] slot lines, the first one [first]. */
    private fun data(version: String, count: Int, first: String = "") =
        (listOf(version, first) + List(count - 1) { "" }).joinToString("\n")

    @Test
    fun versionOneDataKeepsItsFiveChoices() {
        val chosen = List(5) { AppRef("com.example.app$it", "com.example.app$it.Main", "แอป $it") }
        store.data = "1\n" + chosen.joinToString("\n") { "${it.packageName}\t${it.activity}\t${it.label}" }
        assertEquals(chosen + null, slots.slots().map { it.custom })
        assertEquals("com.android.vending", slots.slots()[5].app.packageName)
    }

    @Test
    fun versionOneDataWithDefaultsAndPartialEntries() {
        store.data = "1\n\ncom.example.video\t\t\n\n\ncom.example.web\t\tเว็บ"
        assertEquals(
            listOf(null, AppRef("com.example.video"), null, null, AppRef("com.example.web", label = "เว็บ"), null),
            slots.slots().map { it.custom },
        )
    }

    @Test
    fun changingASlotUpgradesVersionOneData() {
        store.data = data("1", 5, "com.example.podcast\tcom.example.podcast.Main\tพอดแคสต์")
        slots.set(5, podcast)
        assertEquals("2", store.data!!.substringBefore('\n'))
        assertEquals(listOf(podcast, null, null, null, null, podcast), AppSlots(store).slots().map { it.custom })
    }

    @Test
    fun versionTwoRoundTrip() {
        val chosen = List(6) { AppRef("com.example.app$it", null, "แอป $it") }
        chosen.forEachIndexed { i, app -> slots.set(i, app) }
        assertEquals("2", store.data!!.substringBefore('\n'))
        assertEquals(7, store.data!!.split('\n').size)
        assertEquals(chosen, AppSlots(store).slots().map { it.custom })
    }

    @Test
    fun playStoreSlotCanBeChangedAndReset() {
        slots.set(5, podcast)
        assertEquals(podcast, slots.slots()[5].custom)
        slots.set(5, AppRef("com.android.vending", "x.Main", "Store"))
        assertNull(slots.slots()[5].custom)
    }

    @Test
    fun corruptDataFallsBackToDefaults() {
        val custom = "com.example.podcast\t\tP"
        val malformed = listOf(
            "", "garbage", "1", "2",
            "1\nbroken\n\n\n\n", "1\nnot a package\t\t\n\n\n\n", "1\n$custom\n\n\n\ncom.a.b",
            "2\nbroken\n\n\n\n\n", "2\n$custom\n\n\n\n\nnot a package\t\t", "2\n$custom\ta\n\n\n\n\n",
        )
        // Unknown versions, and v1 / v2 with the wrong number of slot lines.
        val wrongCounts = listOf(
            data("0", 5, custom), data("3", 6, custom),
            data("1", 4, custom), data("1", 6, custom), data("2", 5, custom), data("2", 7, custom),
        )
        for (bad in malformed + wrongCounts) {
            store.data = bad
            assertEquals(bad, defaults, packages())
        }
    }

    @Test
    fun unreadableStoreFallsBackToDefaults() {
        val broken = AppSlots(object : SlotStore {
            override fun read(): String = throw ClassCastException()
            override fun write(data: String) = Unit
        })
        assertEquals(6, broken.slots().count { it.custom == null })
    }

    @Test
    fun labelWithSeparatorsDoesNotCorruptTheData() {
        slots.set(1, podcast.copy(label = "a\tb\nc"))
        assertEquals("a b c", slots.slots()[1].label)
    }

    @Test
    fun appListIsSortedWithoutThisApp() {
        val list = listOf(
            AppEntry("ข้อความ", "b.thai", "A"), AppEntry("zoom", "a.zoom", "A"), AppEntry("กล้อง", "c.cam", "A"),
            AppEntry("Box", "own", "A"), AppEntry("Maps", "d.maps", "A"), AppEntry("Maps", "d.maps", "A"),
        )
        val sorted = AllApps.arrange(list, "own").map { it.label }
        assertEquals(listOf("Maps", "zoom", "กล้อง", "ข้อความ"), sorted)
    }
}
