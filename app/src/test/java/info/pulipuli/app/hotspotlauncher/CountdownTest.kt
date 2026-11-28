package info.pulipuli.app.hotspotlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CountdownTest {
    @Test
    fun defaultDurationIsFourHoursAndUnlimitedHasNoDeadline() {
        assertEquals(14_400_001L, countdownDeadline(DEFAULT_MINUTES, 1))
        assertEquals(0L, countdownDeadline(0, 1))
    }

    @Test
    fun customTimeSupportsOneMinuteThroughExactly24Hours() {
        assertEquals(1, customMinutes(0, 1))
        assertEquals(1439, customMinutes(23, 59))
        assertEquals(1440, customMinutes(24, 0))
        assertNull(customMinutes(0, 0))
        assertNull(customMinutes(24, 1))
        assertNull(customMinutes(1, 60))
        assertNull(customMinutes(1, -1))
    }

    @Test
    fun countdownRoundsUpUntilDeadline() {
        assertEquals(2L, remainingSeconds(2_000, 999))
        assertEquals(1L, remainingSeconds(2_000, 1_999))
        assertEquals(0L, remainingSeconds(2_000, 2_000))
        assertEquals(0L, remainingSeconds(2_000, 2_001))
    }
}
