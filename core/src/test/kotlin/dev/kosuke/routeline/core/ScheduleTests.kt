package dev.kosuke.routeline.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ScheduleTests {
    private fun sampleFiles(): Map<String, String> = mapOf(
        "agency.txt" to "agency_id,agency_name,agency_timezone\n1,Test,America/Chicago\n",
        "routes.txt" to "route_id,route_short_name,route_long_name,route_color,route_text_color,route_sort_order\nA,A,Route A,FF0000,FFFFFF,1\n",
        "stops.txt" to "stop_id,stop_code,stop_name,stop_lat,stop_lon,cardinal_direction,wheelchair_boarding\ns1,1,First,43.07,-89.40,180,1\ns2,2,Second,43.08,-89.39,,0\n",
        "trips.txt" to "trip_id,route_id,service_id,trip_headsign,direction_id,shape_id,block_id\nt1,A,wk,East,0,shp1,b1\nt2,A,wk,East,0,shp1,b2\n",
        // t2 runs past midnight: 23:50 to 24:20 of the service day.
        "stop_times.txt" to "trip_id,arrival_time,departure_time,stop_id,stop_sequence\nt1,08:00:00,08:00:00,s1,1\nt1,08:10:00,08:10:00,s2,2\nt2,23:50:00,23:50:00,s1,1\nt2,24:20:00,24:20:00,s2,2\n",
        "shapes.txt" to "shape_id,shape_pt_lat,shape_pt_lon,shape_pt_sequence\nshp1,43.08,-89.39,2\nshp1,43.07,-89.40,1\n",
        // 2026-10-05 is a Monday.
        "calendar.txt" to "service_id,monday,tuesday,wednesday,thursday,friday,saturday,sunday,start_date,end_date\nwk,1,1,1,1,1,0,0,20261001,20261231\n",
        "calendar_dates.txt" to "service_id,date,exception_type\nwk,20261012,2\nwk,20261010,1\n",
        "feed_info.txt" to "feed_version,feed_start_date,feed_end_date\nv1,20261001,20261231\n",
    )

    private fun writeFeedDir(dir: Path, files: Map<String, String> = sampleFiles()): Path {
        for ((name, text) in files) {
            Files.write(dir.resolve(name), text.toByteArray(Charsets.UTF_8))
        }
        return dir
    }

    private fun writeFeedZip(zipPath: Path, files: Map<String, String> = sampleFiles()): Path {
        ZipOutputStream(Files.newOutputStream(zipPath)).use { zos ->
            for ((name, text) in files) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(text.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }
        return zipPath
    }

    private fun localInstant(schedule: Schedule, y: Int, m: Int, d: Int, h: Int, min: Int): Instant =
        LocalDateTime.of(y, m, d, h, min).atZone(schedule.timeZone).toInstant()

    @Test
    fun loadsEverythingFromDirectory(@TempDir tempDir: Path) {
        val schedule = Schedule.loadDirectory(writeFeedDir(tempDir))
        assertEquals("FF0000", schedule.routes["A"]?.colorHex)
        assertEquals(2, schedule.stops.size)
        assertEquals(180, schedule.stops["s1"]?.facing)
        assertEquals(1, schedule.stops["s1"]?.wheelchairBoarding)
        assertEquals(2, schedule.trips.size)
        assertEquals(24 * 3600 + 20 * 60, schedule.stopTimes["t2"]?.last()?.arrival)
        assertEquals("v1", schedule.feedVersion)
        assertEquals(ServiceDate(20_261_001), schedule.feedStart)
        assertEquals(ServiceDate(20_261_231), schedule.feedEnd)
        assertEquals(ZoneId.of("America/Chicago"), schedule.timeZone)
    }

    @Test
    fun loadsEverythingFromZipUsingJvmZip(@TempDir tempDir: Path) {
        val zipPath = writeFeedZip(tempDir.resolve("mmt_gtfs.zip"))
        val schedule = Schedule.loadZip(zipPath)
        assertEquals("FF0000", schedule.routes["A"]?.colorHex)
        assertEquals(2, schedule.stops.size)
        assertEquals(2, schedule.trips.size)
        assertEquals("v1", schedule.feedVersion)
        assertEquals(Coordinate(43.07, -89.40), schedule.shapes["shp1"]?.first())
    }

    @Test
    fun missingRequiredFileAndBadArchiveThrowScheduleException(@TempDir tempDir: Path) {
        val missingDir = tempDir.resolve("missing")
        Files.createDirectories(missingDir)
        assertThrows(ScheduleException.MissingFile::class.java) {
            Schedule.loadDirectory(missingDir)
        }

        val badZip = tempDir.resolve("bad.zip")
        Files.write(badZip, byteArrayOf(0x01, 0x02, 0x03))
        assertThrows(ScheduleException.UnreadableArchive::class.java) {
            Schedule.loadZip(badZip)
        }

        val incompleteZip = writeFeedZip(
            tempDir.resolve("incomplete.zip"),
            sampleFiles() - "stops.txt",
        )
        assertThrows(ScheduleException.MissingFile::class.java) {
            Schedule.loadZip(incompleteZip)
        }
    }

    @Test
    fun shapePointsAreOrderedBySequence(@TempDir tempDir: Path) {
        val schedule = Schedule.loadDirectory(writeFeedDir(tempDir))
        assertEquals(Coordinate(43.07, -89.40), schedule.shapes["shp1"]?.first())
        assertEquals(Coordinate(43.08, -89.39), schedule.shapes["shp1"]?.last())
    }

    @Test
    fun serviceFollowsWeekdayAndExceptions(@TempDir tempDir: Path) {
        val schedule = Schedule.loadDirectory(writeFeedDir(tempDir))
        assertEquals(setOf("wk"), schedule.activeServiceIds(ServiceDate(20_261_005))) // Monday
        assertTrue(schedule.activeServiceIds(ServiceDate(20_261_004)).isEmpty()) // Sunday
        assertEquals(setOf("wk"), schedule.activeServiceIds(ServiceDate(20_261_010))) // Saturday, added
        assertTrue(schedule.activeServiceIds(ServiceDate(20_261_012)).isEmpty()) // Monday, removed
    }

    @Test
    fun findsTripsInProgress(@TempDir tempDir: Path) {
        val schedule = Schedule.loadDirectory(writeFeedDir(tempDir))
        val morning = schedule.scheduledTrips(localInstant(schedule, 2026, 10, 5, 8, 5)).map { it.trip.id }
        assertEquals(listOf("t1"), morning)
        assertTrue(schedule.scheduledTrips(localInstant(schedule, 2026, 10, 5, 12, 0)).isEmpty())
    }

    @Test
    fun tripPastMidnightBelongsToThePreviousServiceDate(@TempDir tempDir: Path) {
        val schedule = Schedule.loadDirectory(writeFeedDir(tempDir))
        // Tuesday 00:10 is still inside Monday's 23:50-24:20 trip.
        val found = schedule.scheduledTrips(localInstant(schedule, 2026, 10, 6, 0, 10))
        assertEquals(listOf("t2"), found.map { it.trip.id })
        assertEquals(ServiceDate(20_261_005), found.first().serviceDate)
    }

    @Test
    fun insetKeepsTripsThatAreJustStarting(@TempDir tempDir: Path) {
        val schedule = Schedule.loadDirectory(writeFeedDir(tempDir))
        val atStart = localInstant(schedule, 2026, 10, 5, 8, 0)
        assertEquals(1, schedule.scheduledTrips(atStart).size)
        assertTrue(schedule.scheduledTrips(atStart, inset = 120).isEmpty())
    }

    @Test
    fun scheduledArrivalUsesServiceDateTimeOrigin(@TempDir tempDir: Path) {
        val schedule = Schedule.loadDirectory(writeFeedDir(tempDir))
        val arrival = schedule.scheduledArrival("t1", 2, ServiceDate(20_261_005))
        assertEquals(localInstant(schedule, 2026, 10, 5, 8, 10), arrival)
    }

    @Test
    fun scheduledDeparturesExcludeTerminalStop(@TempDir tempDir: Path) {
        val schedule = Schedule.loadDirectory(writeFeedDir(tempDir))
        val from = localInstant(schedule, 2026, 10, 5, 7, 50)
        val until = localInstant(schedule, 2026, 10, 5, 8, 30)
        val fromS1 = schedule.scheduledDepartures("s1", from, until)
        assertEquals(listOf("t1"), fromS1.map { it.tripId })
        assertTrue(schedule.scheduledDepartures("s2", from, until).isEmpty())
    }
}
