package dev.kosuke.routeline

import dev.kosuke.routeline.core.Route
import dev.kosuke.routeline.support.ArrivalStyle
import dev.kosuke.routeline.support.ClockFormat
import dev.kosuke.routeline.support.LiveStatusText
import dev.kosuke.routeline.support.NetworkStatusClassifier
import dev.kosuke.routeline.support.RouteColors
import dev.kosuke.routeline.support.RoutePalette
import dev.kosuke.routeline.support.TimeText
import dev.kosuke.routeline.support.prettyHeadsign
import kotlinx.coroutines.CancellationException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.abs

class FormattingAndThemeTests {
    @Test
    fun headsignsAreTidied() {
        assertEquals("UW Hospital via Regent", "UW HOSPITAL VIA REGENT".prettyHeadsign())
        assertEquals("E Towne Mall", "E TOWNE MALL".prettyHeadsign())
        assertEquals("Fitchburg/Caddis", "FITCHBURG/CADDIS".prettyHeadsign())
    }

    @Test
    fun delayWordingAndDelayMarks() {
        assertNull(TimeText.delay(null))
        val onTime = TimeText.delay(0)
        assertNotNull(onTime)
        assertEquals(onTime, TimeText.delay(20))
        assertEquals(onTime, TimeText.delay(-25))
        val late = TimeText.delay(125)!!
        val early = TimeText.delay(-190)!!
        assertNotEquals(onTime, late)
        assertNotEquals(onTime, early)
        assertNotEquals(late, early)
        assertTrue(late.contains("2"))
        assertTrue(early.contains("3"))

        assertNull(TimeText.delayMark(0))
        assertNull(TimeText.delayMark(29))
        assertNull(TimeText.delayMark(-29))
        val lateMark = TimeText.delayMark(180)!!
        assertEquals("+3", lateMark.text)
        assertEquals(3, lateMark.minutes)
        val earlyMark = TimeText.delayMark(-125)!!
        assertEquals("\u22122", earlyMark.text)
        assertEquals(-2, earlyMark.minutes)
        assertEquals("+1", TimeText.delayMark(31)!!.text)
    }

    @Test
    fun durationsAndClockFormats() {
        assertTrue(TimeText.duration(30.0).contains("1"))
        assertTrue(TimeText.duration((29 * 60 + 20).toDouble()).contains("29"))
        val longDuration = TimeText.duration((65 * 60).toDouble())
        assertTrue(longDuration.contains("1") && longDuration.contains("5"))

        val zone = ZoneId.of("America/Chicago")
        val evening = ZonedDateTime.of(2026, 10, 5, 20, 5, 0, 0, zone).toInstant()
        assertEquals("20:05", TimeText(zone, ClockFormat.TWENTY_FOUR_HOUR, ArrivalStyle.CLOCK).clock(evening))
        assertEquals("8:05 PM", TimeText(zone, ClockFormat.TWELVE_HOUR, ArrivalStyle.CLOCK).clock(evening))
        val twelve = TimeText(zone, ClockFormat.TWELVE_HOUR, ArrivalStyle.CLOCK)
        assertEquals("8 PM", twelve.hourLabel(evening))
        assertEquals("05", twelve.minuteLabel(evening))
    }

    @Test
    fun routeColorsDarkMapAndTextContrast() {
        val orange = RouteColors.parseHex("FF8000")
        assertTrue(abs(RouteColors.red(orange) - 1.0) < 0.01)
        assertTrue(abs(RouteColors.green(orange) - 0.5) < 0.01)
        assertTrue(RouteColors.blue(orange) < 0.01)

        val navy = RouteColors.parseHex("1B1B6B")
        val lightenedNavy = RouteColors.forDarkMap(navy)
        assertTrue(RouteColors.perceivedLuminance(lightenedNavy) > RouteColors.perceivedLuminance(navy) + 0.1)

        val sky = RouteColors.parseHex("56B4E9")
        assertEquals(sky, RouteColors.forDarkMap(sky))

        assertNotEquals(RouteColors.WHITE, RouteColors.textOn(RouteColors.parseHex("FFFF00")))
        assertEquals(RouteColors.WHITE, RouteColors.textOn(RouteColors.parseHex("101060")))

        val route = Route("A", "A", "", "FF0000", "FFFFFF", 1)
        assertEquals("8E8E93", RouteColors.fillHex(route, RoutePalette.QUIET, listOf(route)))
        assertEquals("FF0000", RouteColors.fillHex(route, RoutePalette.AGENCY, listOf(route)))
    }

    @Test
    fun offlineStatusNeverReadsLikeADelayAndConnectivityClassification() {
        val offlineNoBuses = LiveStatusText.pill(ageSeconds = null, buses = 0, offline = true, failing = true, late = true)
        val offlineWithAge = LiveStatusText.pill(ageSeconds = 125.0, buses = 90, offline = true, failing = true, late = true)
        val delayed = LiveStatusText.pill(ageSeconds = 125.0, buses = 90, offline = false, failing = false, late = true)
        val failing = LiveStatusText.pill(ageSeconds = 125.0, buses = 90, offline = false, failing = true, late = true)
        val connecting = LiveStatusText.pill(ageSeconds = null, buses = 0, offline = false, failing = false, late = false)
        val live = LiveStatusText.pill(ageSeconds = 20.0, buses = 90, offline = false, failing = false, late = false)
        assertEquals(6, setOf(offlineNoBuses, offlineWithAge, delayed, failing, connecting, live).size)
        assertTrue(offlineWithAge.contains("125"))
        assertTrue(live.contains("90") && live.contains("20"))
        assertEquals(offlineWithAge, LiveStatusText.pill(ageSeconds = 125.0, buses = 90, offline = true, failing = false, late = false))

        assertTrue(NetworkStatusClassifier.isConnectivityError(UnknownHostException("no dns")))
        assertTrue(NetworkStatusClassifier.isConnectivityError(ConnectException("unreachable")))
        assertTrue(NetworkStatusClassifier.isConnectivityError(NoRouteToHostException("no route")))
        assertFalse(NetworkStatusClassifier.isConnectivityError(SocketTimeoutException("slow city server")))
        assertFalse(NetworkStatusClassifier.isConnectivityError(CancellationException("cancelled")))
        assertFalse(NetworkStatusClassifier.isConnectivityError(IllegalStateException("other")))
    }

    @Test
    fun distancesFollowTheUnitsOfTheRegion() {
        assertEquals("290 m", TimeText.distance(287.0))
        assertEquals("1 km", TimeText.distance(998.0))
        assertEquals("1.2 km", TimeText.distance(1_200.0))
        assertEquals("328 ft", TimeText.distance(101.0, imperial = true))
        assertEquals("437 yd", TimeText.distance(400.0, imperial = true))
        assertEquals("0.6 mi", TimeText.distance(990.0, imperial = true))
        assertEquals("1.2 mi", TimeText.distance(2_000.0, imperial = true))
    }

    @Test
    fun halfAMinuteOffTheTimetableCountsAsAMinute() {
        assertEquals("On time", TimeText.delay(29))
        assertEquals("1 min late", TimeText.delay(30))
        assertEquals("1 min early", TimeText.delay(-30))
        assertEquals("2 min early", TimeText.delay(-90))
    }
}
