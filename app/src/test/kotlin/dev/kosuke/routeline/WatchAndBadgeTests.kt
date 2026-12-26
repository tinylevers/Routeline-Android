package dev.kosuke.routeline

import dev.kosuke.routeline.core.WatchEvent
import dev.kosuke.routeline.core.WatchKind
import dev.kosuke.routeline.core.WatchNotice
import dev.kosuke.routeline.support.RouteColors
import dev.kosuke.routeline.watch.NotificationBadgeSpec
import dev.kosuke.routeline.watch.ReminderSchedulePolicy
import dev.kosuke.routeline.watch.WatchNotificationText
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

class WatchAndBadgeTests {
    private val english = resourceStrings()
    private val japanese = resourceStrings("values-ja")

    @Test
    fun lateAndEarlyWatchMessagesIncludePatternDestinationAndDirection() {
        val late = WatchEvent(
            kind = WatchKind.LATE,
            routeId = "D",
            buses = 1,
            seconds = 600,
            alertId = "",
            headline = "",
            detail = "",
            headsign = "2-EPIC CAMPUS",
            directionName = "Eastbound",
        )
        val lateCopy = WatchNotificationText.forEvent(english, late, routeName = "D")
        assertEquals("D2 · 10 min late", lateCopy.title)
        assertEquals("Epic Campus\nEastbound", lateCopy.body)

        val early = WatchEvent(
            kind = WatchKind.EARLY,
            routeId = "D",
            buses = 3,
            seconds = 200,
            alertId = "",
            headline = "",
            detail = "",
            headsign = "1-UW HOSPITAL",
            directionName = "Westbound",
        )
        val earlyCopy = WatchNotificationText.forEvent(english, early, routeName = "D")
        assertEquals("D1 · 3 min early", earlyCopy.title)
        assertEquals("UW Hospital\nWestbound · 3 buses", earlyCopy.body)
        assertNotEquals(lateCopy.title, earlyCopy.title)
    }

    @Test
    fun alertMessagesUseHeadlineAndCapBodyLength() {
        val longDetail = "detour ".repeat(60)
        val alert = WatchEvent(
            kind = WatchKind.ALERT,
            routeId = "A",
            buses = 0,
            seconds = 0,
            alertId = "a1",
            headline = "A - State detour",
            detail = longDetail,
        )
        val copy = WatchNotificationText.forEvent(english, alert, routeName = "A")
        assertEquals("A - State detour", copy.title)
        assertTrue(copy.body.length <= 160)

        val emptyAlert = WatchEvent(
            kind = WatchKind.ALERT,
            routeId = "J",
            buses = 0,
            seconds = 0,
            alertId = "a2",
            headline = "",
            detail = "",
        )
        val emptyCopy = WatchNotificationText.forEvent(english, emptyAlert, routeName = "J")
        assertTrue(emptyCopy.title.contains("J"))
        assertTrue(emptyCopy.body.contains("J"))
    }

    @Test
    fun notificationBadgeSpecUses120PxRedForLateBlueForEarlyAndRouteColorTop() {
        assertEquals(120, NotificationBadgeSpec.SIDE_PX)
        assertEquals(NotificationBadgeSpec.LATE_RED_ARGB, NotificationBadgeSpec.bandColorArgb(13))
        assertEquals(NotificationBadgeSpec.EARLY_BLUE_ARGB, NotificationBadgeSpec.bandColorArgb(-3))
        assertEquals("+13", NotificationBadgeSpec.minutesText(13))
        assertEquals("\u22123", NotificationBadgeSpec.minutesText(-3))
        assertEquals(RouteColors.parseHex("333366"), NotificationBadgeSpec.topFillArgb("333366"))
        assertEquals(RouteColors.WHITE, NotificationBadgeSpec.topTextArgb("333366"))
    }

    @Test
    fun reminderSchedulePolicyRejectsTooLateAndComputesPositiveDelay() {
        val now = Instant.ofEpochSecond(1_800_000_000L)
        // Departure in 10 min with 5 min lead -> fire in 5 min (300_000 ms)
        val delay = ReminderSchedulePolicy.fireDelayMillis(
            departure = now.plusSeconds(600L),
            leadMinutes = 5,
            now = now,
        )
        assertNotNull(delay)
        assertEquals(300_000L, delay)

        // Departure in 5 min with 5 min lead -> <= 5s away -> too late
        assertNull(
            ReminderSchedulePolicy.fireDelayMillis(
                departure = now.plusSeconds(300L),
                leadMinutes = 5,
                now = now,
            ),
        )
    }

    @Test
    fun commuteNoticeFormattingCoversLateEarlyAndCancelled() {
        val scheduled = Instant.ofEpochSecond(1_800_000_000L)
        val late = WatchNotice(
            id = "r1|t1@20261005#1",
            ruleId = "r1",
            stopId = "s1",
            routeId = "D",
            headsign = "2-EPIC CAMPUS",
            kind = WatchNotice.Kind.LATE,
            scheduled = scheduled,
            expected = scheduled.plusSeconds(420L),
            minutes = 7,
        )
        val lateCopy = WatchNotificationText.forNotice(
            strings = english,
            notice = late,
            routeName = "D",
            stopName = "Langdon & Park",
            expectedClock = "8:07 AM",
            scheduledClock = "8:00 AM",
        )
        assertEquals("D2 · 7 min late", lateCopy.title)
        assertEquals("Epic Campus at Langdon & Park · now 8:07 AM (was 8:00 AM)", lateCopy.body)

        val early = late.copy(kind = WatchNotice.Kind.EARLY, minutes = -3)
        val earlyCopy = WatchNotificationText.forNotice(
            strings = english,
            notice = early,
            routeName = "D",
            stopName = "Langdon & Park",
            expectedClock = "7:57 AM",
            scheduledClock = "8:00 AM",
        )
        assertEquals("D2 · 3 min early", earlyCopy.title)
        assertTrue(earlyCopy.body.contains("7:57 AM"))

        val cancelled = late.copy(kind = WatchNotice.Kind.CANCELLED, minutes = 0)
        val cancelCopy = WatchNotificationText.forNotice(
            strings = english,
            notice = cancelled,
            routeName = "D",
            stopName = "Langdon & Park",
            expectedClock = "8:00 AM",
            scheduledClock = "8:00 AM",
        )
        assertEquals("D2 · cancelled", cancelCopy.title)
        assertEquals("8:00 AM Epic Campus at Langdon & Park", cancelCopy.body)

        val japaneseCopy = WatchNotificationText.forNotice(
            strings = japanese,
            notice = late,
            routeName = "D",
            stopName = "Langdon & Park",
            expectedClock = "8:07 AM",
            scheduledClock = "8:00 AM",
        )
        assertEquals("D2 · 7分遅れ", japaneseCopy.title)
        assertEquals("Epic Campus行き（Langdon & Park） · 8:07 AM（時刻表は8:00 AM）", japaneseCopy.body)
    }

    @Test
    fun japaneseRouteMessagesContainNoEnglishTemplates() {
        val early = WatchEvent(
            kind = WatchKind.EARLY,
            routeId = "D",
            buses = 3,
            seconds = 200,
            alertId = "",
            headline = "",
            detail = "",
            headsign = "1-UW HOSPITAL",
            directionName = "Westbound",
        )
        val copy = WatchNotificationText.forEvent(japanese, early, routeName = "D")
        assertEquals("D1 · 3分早い", copy.title)
        assertEquals("UW Hospital\n西行き · 3台", copy.body)

        val alert = early.copy(kind = WatchKind.ALERT, alertId = "a", headsign = "")
        val alertCopy = WatchNotificationText.forEvent(japanese, alert, routeName = "J")
        assertEquals("路線Jのお知らせ", alertCopy.title)
        assertEquals("路線Jに影響する運行情報があります", alertCopy.body)
    }
}
