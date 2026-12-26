package dev.kosuke.routeline

import dev.kosuke.routeline.support.WebLinks
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.URI

class WebLinksTest {
    @Test
    fun allExternalLinksUseValidHttpsUrls() {
        assertEquals(4, WebLinks.all.size)
        assertEquals("https://github.com/tinylevers/Routeline-Android", WebLinks.SOURCE_CODE)
        assertEquals("https://github.com/tinylevers/Routeline-Android/blob/main/PRIVACY.md", WebLinks.PRIVACY_POLICY)
        assertEquals("https://github.com/tinylevers/Routeline-Android/issues", WebLinks.SUPPORT)
        for (raw in WebLinks.all) {
            val uri = URI(raw)
            assertEquals("https", uri.scheme, "Expected https scheme for $raw")
            assertTrue(!uri.host.isNullOrBlank(), "Expected non-blank host for $raw")
        }
    }
}
