package cleaninglady.core.designsystem.format

import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals

class FormatTest {

    private val labels = TimeLabels(TimeZone.UTC)

    // 2026-09-24T15:00:00Z
    private val now = 1_790_262_000_000L
    private val hour = 3_600_000L

    @Test
    fun `times relative to now`() {
        assertEquals("today at 09:00", labels.at(now - 6 * hour, now))
        assertEquals("yesterday at 14:12", labels.at(now - 24 * hour - 48 * 60_000, now))
        assertEquals("2026-09-18 at 15:00", labels.at(now - 6 * 24 * hour, now))
        assertEquals("2025-09-24", labels.at(now - 365 * 24 * hour, now))
    }

    @Test
    fun `short times drop today`() {
        assertEquals("at 09:00", labels.atShort(now - 6 * hour, now))
        assertEquals("yesterday at 14:12", labels.atShort(now - 24 * hour - 48 * 60_000, now))
        assertEquals("2026-09-24", labels.fullDate(now))
    }

    @Test
    fun `days relative to now`() {
        assertEquals("Today", labels.day(now, now))
        assertEquals("Yesterday", labels.day(now - 24 * hour, now))
        assertEquals("2026-09-02", labels.day(now - 22 * 24 * hour, now))
    }

    @Test
    fun `sizes in decimal units`() {
        assertEquals("0 KB", formatSize(0))
        assertEquals("248 KB", formatSize(248_000))
        assertEquals("3.7 MB", formatSize(3_682_000))
        assertEquals("1.2 GB", formatSize(1_234_000_000))
    }
}
