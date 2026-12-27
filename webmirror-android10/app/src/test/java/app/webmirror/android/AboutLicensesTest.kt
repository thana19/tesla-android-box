package app.webmirror.android

import app.webmirror.android.launcher.LIBRARIES
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AboutLicensesTest {

    // Gradle runs unit tests in the module directory.
    private val dir = File("src/main/assets/licenses")

    @Test fun everyListedLicenceIsThere() {
        for (library in LIBRARIES) {
            val file = File(dir, library.asset)
            assertTrue("${library.asset} is missing or empty", file.isFile && file.readText().isNotBlank())
        }
    }

    @Test fun noLicenceFileIsLeftOut() {
        assertEquals(LIBRARIES.map { it.asset }.sorted(), dir.list().orEmpty().sorted())
    }

    @Test fun upstreamAuthorIsCredited() {
        assertTrue(File(dir, "webmirror.txt").readText().contains("Daniel Košč"))
    }
}
