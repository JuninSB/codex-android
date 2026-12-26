package local.codex.mobile.core

import org.junit.Assert.*
import org.junit.Test

class ReviewTest {
    @Test fun diffCoordinates() {
        val result = parseDiffLines("--- a/f\n+++ b/f\n@@ -1,2 +5,2 @@\n context\n-old\n+new\n@@ -15 +21 @@\n+++counter\n")
        assertEquals(DiffLine(null, null, "+++ b/f"), result[1])
        assertEquals(DiffLine(1, 5, " context"), result[3])
        assertEquals(DiffLine(2, null, "-old"), result[4])
        assertEquals(DiffLine(null, 6, "+new"), result[5])
        assertEquals(DiffLine(null, 21, "+++counter"), result[7])
    }
    @Test fun localOriginOnly() {
        assertEquals(5173, localProjectPort("http://127.0.0.1:5173/p?q=test"))
        listOf("file:///etc/hosts", "http://127.0.0.1:80/", "http://127.0.0.1:5173@example.com/",
            "https://127.0.0.1:5173/", "http://127.0.0.1.example.org:5173", "http://127.0.0.1:99999").forEach {
            assertTrue(it, runCatching { localProjectPort(it) }.isFailure)
        }
    }
}
