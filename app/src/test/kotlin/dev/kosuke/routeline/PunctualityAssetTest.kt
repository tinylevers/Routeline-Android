package dev.kosuke.routeline

import dev.kosuke.routeline.core.DayType
import dev.kosuke.routeline.core.PunctualityTable
import dev.kosuke.routeline.support.ClockFormat
import dev.kosuke.routeline.support.OkHttpTransport
import dev.kosuke.routeline.support.TimeText
import dev.kosuke.routeline.ui.formatHourLabel
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class PunctualityAssetTest {
    @Test
    fun bundledPunctualityJsonDecodesAndMatchesStopsWhenPresent() {
        val assetFile = File("src/main/assets/punctuality/punctuality.json")
        if (!assetFile.isFile) return

        val table = PunctualityTable.decodeJson(assetFile.readText(Charsets.UTF_8))
        assertTrue(table.days > 0, "Expected positive recorded days")
        assertTrue(table.observations > 0, "Expected positive observation count")
        assertTrue(table.stopCells.isNotEmpty(), "Expected non-empty stopCells")
        assertTrue(table.routeCells.isNotEmpty(), "Expected non-empty routeCells")

        // Pick a real stopCell key that satisfies MINIMUM_STOP and verify lookup returns Scope.STOP
        val sampleEntry = table.stopCells.entries.first { it.value.n >= PunctualityTable.MINIMUM_STOP }
        val parts = sampleEntry.key.split("|")
        assertEquals(4, parts.size)
        val routeId = parts[0]
        val stopId = parts[1]
        val dayTypeRaw = parts[2].toInt()
        val block = parts[3].toInt()

        val zone = ZoneId.of("America/Chicago")
        // 2026-10-14 is a Wednesday (WEEKDAY=0); 2026-10-17 is a Saturday (WEEKEND=1)
        val date = if (dayTypeRaw == DayType.WEEKDAY.rawValue) {
            LocalDate.of(2026, 10, 14)
        } else {
            LocalDate.of(2026, 10, 17)
        }
        val at = date.atTime(LocalTime.of(block * 2, 15)).atZone(zone).toInstant()

        val match = table.match(route = routeId, stop = stopId, at = at, zoneId = zone)
        assertNotNull(match, "Expected match for $routeId at stop $stopId")
        assertEquals(PunctualityTable.Scope.STOP, match!!.scope)
        assertTrue(match.cell.n >= PunctualityTable.MINIMUM_STOP)
    }

    @Test
    fun formatHourLabelRespectsClockFormat() {
        val zone = ZoneId.of("America/Chicago")
        val time12 = TimeText(zoneId = zone, clockFormat = ClockFormat.TWELVE_HOUR)
        val time24 = TimeText(zoneId = zone, clockFormat = ClockFormat.TWENTY_FOUR_HOUR)

        assertEquals("12 AM", formatHourLabel(0, time12))
        assertEquals("6 PM", formatHourLabel(18, time12))
        assertEquals("00:00", formatHourLabel(0, time24))
        assertEquals("18:00", formatHourLabel(18, time24))
    }

    @Test
    fun madisonStaticGtfsUrlMatchesCanonicalEndpoint() {
        assertEquals(
            "https://transitdata.cityofmadison.com/GTFS/mmt_gtfs.zip",
            OkHttpTransport.MADISON_GTFS_ZIP_URL,
        )
    }
}
