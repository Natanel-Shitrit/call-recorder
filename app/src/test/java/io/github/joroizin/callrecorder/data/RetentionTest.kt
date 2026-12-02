package io.github.joroizin.callrecorder.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RetentionTest {
    private val day = 24L * 60 * 60 * 1000
    private val now = 1_800_000_000_000L

    @Test
    fun `default is 90 days`() {
        assertEquals(Retention.DAYS_90, AppSettings().retention)
    }

    @Test
    fun `options are offered from shortest to longest`() {
        assertEquals(
            listOf("1 day", "3 days", "7 days", "30 days", "90 days", "6 months", "1 year", "2 years", "Forever"),
            Retention.entries.map { it.label },
        )
        val days = Retention.entries.mapNotNull { it.days }
        assertEquals(days.sorted(), days)
    }

    @Test
    fun `cutoff lies the configured number of days in the past`() {
        assertEquals(now - day, Retention.DAY_1.cutoff(now))
        assertEquals(now - 90 * day, Retention.DAYS_90.cutoff(now))
        assertEquals(now - 730 * day, Retention.YEARS_2.cutoff(now))
    }

    @Test
    fun `forever never expires anything`() {
        assertNull(Retention.FOREVER.cutoff(now))
    }
}
