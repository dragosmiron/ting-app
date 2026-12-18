package work.miron.ting.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class UrlLinkingTest {
    @Test
    fun `extracts http and https urls and trims trailing punctuation`() {
        val text = "Check https://gatus.miron.work/status?foo=1&bar=2#top, or http://10.0.0.1:8080/logs."
        val ranges = extractUrlRanges(text)

        assertEquals(2, ranges.size)
        assertEquals("https://gatus.miron.work/status?foo=1&bar=2#top", ranges[0].url)
        assertEquals(
            "https://gatus.miron.work/status?foo=1&bar=2#top",
            text.substring(ranges[0].start, ranges[0].endExclusive),
        )
        assertEquals("http://10.0.0.1:8080/logs", ranges[1].url)
        assertEquals(
            "http://10.0.0.1:8080/logs",
            text.substring(ranges[1].start, ranges[1].endExclusive),
        )
    }

    @Test
    fun `preserves balanced parentheses in urls while trimming unmatched closing paren`() {
        val text = "Docs (see https://en.wikipedia.org/wiki/Foo_(bar)) for details."
        val ranges = extractUrlRanges(text)

        assertEquals(1, ranges.size)
        assertEquals("https://en.wikipedia.org/wiki/Foo_(bar)", ranges[0].url)
    }

    @Test
    fun `returns empty list when body has no urls`() {
        assertEquals(emptyList<UrlRange>(), extractUrlRanges("Disk usage at 92% on neo2"))
    }
}
