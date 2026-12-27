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
        "jp.naver.line.android", "com.android.chrome",
    )

    @Test
    fun defaultSlots() {
        assertEquals(defaults, packages())
        assertEquals(listOf("แผนที่", "YouTube", "เพลง", "LINE", "Chrome"), slots.slots().map { it.label })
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

    @Test
    fun corruptDataFallsBackToDefaults() {
        for (bad in listOf("", "garbage", "2\n\n\n\n\n", "1\n\n\n", "1\nbroken\n\n\n\n", "1\nnot a package\t\t\n\n\n\n")) {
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
        assertEquals(5, broken.slots().count { it.custom == null })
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
