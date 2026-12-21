package work.miron.ting.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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

    @Test
    fun `formats sent lag only when lag is at least 60 seconds and clamps negative lag`() {
        val received = 1_700_000_000_000L
        assertNull(formatSentLag(sentAtEpochMs = received, receivedAtEpochMs = received))
        assertNull(formatSentLag(sentAtEpochMs = received - 59_999L, receivedAtEpochMs = received))
        assertNull(formatSentLag(sentAtEpochMs = received + 120_000L, receivedAtEpochMs = received))

        val oneMinSent = received - 60_000L
        assertEquals(
            "sent ${formatTimestamp(oneMinSent)} · 1m earlier",
            formatSentLag(sentAtEpochMs = oneMinSent, receivedAtEpochMs = received),
        )
        val threeHourSent = received - 3 * 3_600_000L
        assertEquals(
            "sent ${formatTimestamp(threeHourSent)} · 3h earlier",
            formatSentLag(sentAtEpochMs = threeHourSent, receivedAtEpochMs = received),
        )
        val twoDaySent = received - 2 * 86_400_000L
        assertEquals(
            "sent ${formatTimestamp(twoDaySent)} · 2d earlier",
            formatSentLag(sentAtEpochMs = twoDaySent, receivedAtEpochMs = received),
        )
    }
}
