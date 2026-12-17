package work.miron.ting.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class RelativeTimestampTest {

    @Test
    fun `formats relative timestamps across seconds minutes hours and days`() {
        val now = 1_700_000_000_000L
        assertEquals("just now", formatRelativeTimestamp(now, now))
        assertEquals("just now", formatRelativeTimestamp(now - 59_000L, now))
        assertEquals("5m ago", formatRelativeTimestamp(now - 5 * 60_000L, now))
        assertEquals("2h ago", formatRelativeTimestamp(now - 2 * 3_600_000L, now))
        assertEquals("3d ago", formatRelativeTimestamp(now - 3 * 86_400_000L, now))
    }

    @Test
    fun `clamps future timestamps to just now`() {
        val now = 1_700_000_000_000L
        assertEquals("just now", formatRelativeTimestamp(now + 10_000L, now))
    }
}
