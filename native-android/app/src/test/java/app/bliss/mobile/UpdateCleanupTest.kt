package app.bliss.mobile

import org.junit.Assert.assertEquals
import org.junit.Test

class UpdateCleanupTest {
    @Test fun deletesInstalledAndOlderBuildsButKeepsNewerDownloads() {
        val names = listOf("bliss-50-aaaaaaaaaaaa.apk", "bliss-51.part", "bliss-52-bbbbbbbbbbbb.part", "junk.tmp")
        assertEquals(listOf("bliss-50-aaaaaaaaaaaa.apk", "junk.tmp"), staleUpdateFiles(names, installedCode = 50, keepPrefix = null))
        assertEquals(listOf("bliss-50-aaaaaaaaaaaa.apk", "bliss-51.part", "junk.tmp"),
            staleUpdateFiles(names, installedCode = 50, keepPrefix = "bliss-52-bbbbbbbbbbbb"))
    }
}
