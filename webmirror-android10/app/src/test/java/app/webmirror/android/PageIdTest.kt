package app.webmirror.android

import app.webmirror.android.server.PageId
import app.webmirror.android.stream.StreamHub
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PageIdTest {
    private fun id(vararg files: Pair<String, String>) = PageId.of(files.associate { it.first to it.second.toByteArray() })

    @Test
    fun sameFilesGiveTheSameIdInAnyOrder() {
        assertEquals(id("a.js" to "1", "b.css" to "2"), id("b.css" to "2", "a.js" to "1"))
        assertTrue(id("a.js" to "1").matches(Regex("[0-9a-f]{12}")))
    }

    @Test
    fun changedContentNameOrBoundaryGivesAnotherId() {
        val base = id("a.js" to "12", "b.css" to "3")
        assertNotEquals(base, id("a.js" to "13", "b.css" to "3"))
        assertNotEquals(base, id("c.js" to "12", "b.css" to "3"))
        assertNotEquals(base, id("a.js" to "1", "b.css" to "23"))
    }

    @Test
    fun helloCarriesThePageIdOnlyWhenKnown() {
        val hub = StreamHub()
        assertFalse(hub.helloJson().contains("\"page\""))
        hub.update { it.copy(pageId = "0123456789ab") }
        assertTrue(hub.helloJson().startsWith("""{"t":"hello","v":1,"page":"0123456789ab","mode":"""))
    }

    /** The hub is reset at every start of mirroring; without the id the page in the car never noticed an update. */
    @Test
    fun pageIdSurvivesTheResetBetweenSessions() {
        val hub = StreamHub()
        hub.update { it.copy(pageId = "0123456789ab") }
        hub.reset()
        assertTrue(hub.helloJson().contains(""""page":"0123456789ab""""))
    }
}
