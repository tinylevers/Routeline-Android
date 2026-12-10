package dev.kosuke.routeline.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.time.ZoneId
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class FeedSelectionTests {
    // Current feed runs 2026-08-16..2026-12-05; next one, published on 12-02, runs from 12-06.
    private val currentStart = ServiceDate(20_260_816)
    private val currentEnd = ServiceDate(20_261_205)
    private val nextStart = ServiceDate(20_261_206)

    private fun replace(day: Int): Boolean =
        FeedSelection.shouldReplace(
            currentStart = currentStart,
            currentEnd = currentEnd,
            newStart = nextStart,
            today = ServiceDate(day),
        )

    @Test
    fun aFeedPublishedEarlyWaitsForItsFirstDay() {
        assertFalse(replace(20_261_202))
        assertFalse(replace(20_261_205)) // current feed's last day
        assertTrue(replace(20_261_206))
        assertTrue(replace(20_261_220))
    }

    @Test
    fun aCurrentFeedThatCannotServeTodayGivesWay() {
        assertTrue(
            FeedSelection.shouldReplace(
                currentStart = currentStart,
                currentEnd = ServiceDate(20_261_201),
                newStart = nextStart,
                today = ServiceDate(20_261_203),
            ),
        )
    }

    @Test
    fun aFeedThatHasStartedOrHasNoDatesReplaces() {
        assertTrue(
            FeedSelection.shouldReplace(
                currentStart = currentStart,
                currentEnd = currentEnd,
                newStart = ServiceDate(20_261_001),
                today = ServiceDate(20_261_110),
            ),
        )
        assertTrue(
            FeedSelection.shouldReplace(
                currentStart = currentStart,
                currentEnd = currentEnd,
                newStart = null,
                today = ServiceDate(20_261_110),
            ),
        )
    }

    @Test
    fun coverageUsesBothEnds() {
        assertTrue(FeedSelection.covers(currentStart, currentEnd, currentStart))
        assertTrue(FeedSelection.covers(currentStart, currentEnd, currentEnd))
        assertFalse(FeedSelection.covers(currentStart, currentEnd, nextStart))
        assertFalse(FeedSelection.covers(nextStart, null, currentEnd))
        assertTrue(FeedSelection.covers(null, null, currentEnd))
    }

    @Test
    fun eachRecordedDayIsReadWithTheFeedThatCoversIt() {
        val feeds = listOf<Pair<ServiceDate?, ServiceDate?>>(
            currentStart to currentEnd,
            nextStart to ServiceDate(20_270_306),
        )
        assertEquals(0, FeedSelection.index(ServiceDate(20_261_201), feeds))
        assertEquals(1, FeedSelection.index(ServiceDate(20_261_206), feeds))
        assertEquals(1, FeedSelection.index(ServiceDate(20_270_401), feeds)) // after both: newest started
        assertEquals(1, FeedSelection.index(ServiceDate(20_260_101), feeds)) // before both: newest
        assertNull(FeedSelection.index(ServiceDate(20_261_201), emptyList()))
    }

    // --- LinkHealth & TimetableSwitch ---

    private val zone = ZoneId.of("America/Chicago")

    private fun index(version: String, trips: List<Pair<String, String>>, start: Int? = null, end: Int? = null) =
        TimetableIndex(
            feedVersion = version,
            start = start?.let { ServiceDate(it) },
            end = end?.let { ServiceDate(it) },
            trips = trips,
        )

    @Test
    fun aTripCountsOnlyWithItsRoute() {
        val old = index("S072", listOf("t1" to "A", "t2" to "B"))
        assertTrue(old.contains("t1", "A"))
        assertFalse(old.contains("t1", "B"))
        val buses = listOf("t1" to "A", "t2" to "A", "t9" to "A")
        assertEquals(LinkRate(matched = 1, total = 3), LinkHealth.rate(buses, old))
    }

    @Test
    fun theBusesTellWhichTimetableTheyBelongTo() {
        val active = LinkRate(matched = 2, total = 50)
        val next = LinkRate(matched = 50, total = 50)
        assertEquals(LinkHealth.Verdict.Mismatch(better = 0), LinkHealth.verdict(active, listOf(next)))
        assertEquals(
            LinkHealth.Verdict.Healthy,
            LinkHealth.verdict(LinkRate(50, 50), listOf(LinkRate(0, 50))),
        )
        assertEquals(
            LinkHealth.Verdict.Mismatch(better = null),
            LinkHealth.verdict(active, listOf(LinkRate(3, 50))),
        )
        assertEquals(
            LinkHealth.Verdict.Unknown,
            LinkHealth.verdict(LinkRate(0, 3), listOf(next)),
        )
    }

    private fun adopt(day: Int, nextRate: LinkRate, activeRate: LinkRate, activeEnd: Int = 20_261_205): Boolean =
        TimetableSwitch.shouldAdopt(
            nextStart = ServiceDate(20_261_206),
            nextRate = nextRate,
            activeEnd = ServiceDate(activeEnd),
            activeRate = activeRate,
            today = ServiceDate(day),
            zoneId = zone,
        )

    @Test
    fun theNewTimetableTakesOverWhenItHasStartedAndTheBusesBelongToIt() {
        val old = LinkRate(50, 50)
        val none = LinkRate(0, 50)
        assertFalse(adopt(20_261_203, nextRate = none, activeRate = old))
        assertFalse(adopt(20_261_206, nextRate = none, activeRate = old))
        assertTrue(adopt(20_261_206, nextRate = old, activeRate = none))
        assertFalse(adopt(20_261_203, nextRate = old, activeRate = none))
        // Revision that keeps trip numbers fits as well as the current one -> newer takes over.
        assertTrue(adopt(20_261_206, nextRate = old, activeRate = old))
    }

    @Test
    fun withNoBusesToAskTheExpiredOneGivesWayAndAfterTwoDaysAlways() {
        val few = LinkRate(0, 0)
        val old = LinkRate(50, 50)
        val none = LinkRate(0, 50)
        assertTrue(adopt(20_261_206, nextRate = few, activeRate = few))
        assertFalse(adopt(20_261_205, nextRate = few, activeRate = few))
        assertFalse(adopt(20_261_206, nextRate = none, activeRate = old))
        assertTrue(adopt(20_261_207, nextRate = none, activeRate = old))
    }

    @Test
    fun timetableIndexLoadsFromZip(@TempDir dir: Path) {
        val zipPath = dir.resolve("gtfs.zip")
        ZipOutputStream(Files.newOutputStream(zipPath)).use { out ->
            out.putNextEntry(ZipEntry("feed_info.txt"))
            out.write(
                "feed_publisher_name,feed_version,feed_start_date,feed_end_date\nMetro,S073,20261206,20270306\n"
                    .toByteArray(Charsets.UTF_8),
            )
            out.closeEntry()
            out.putNextEntry(ZipEntry("trips.txt"))
            out.write(
                "trip_id,route_id,service_id\nt1,A,wk\nt2,B,wk\n".toByteArray(Charsets.UTF_8),
            )
            out.closeEntry()
        }

        val loaded = TimetableIndex.loadZip(zipPath)
        assertEquals("S073", loaded.feedVersion)
        assertEquals(ServiceDate(20_261_206), loaded.start)
        assertEquals(ServiceDate(20_270_306), loaded.end)
        assertEquals(2, loaded.tripCount)
        assertTrue(loaded.contains("t1", "A"))
        assertTrue(loaded.contains("t2", "B"))
        assertFalse(loaded.contains("t1", "B"))
    }
}
