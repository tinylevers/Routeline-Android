package dev.kosuke.routeline.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos

class PunctualityTests {
    private val chicago: ZoneId = ZoneId.of("America/Chicago")
    private val step = 1_000.0 / (111_320.0 * cos(43.0 * PI / 180.0))

    private fun makeLineSchedule(dir: Path): Schedule {
        fun lon(k: Double): Double = -89.40 + k * step
        val stopsBody = (0 until 4).joinToString("\n") { "s$it,$it,Stop $it,43.0,${lon(it.toDouble())}" }
        val shapesBody = (0 until 7).joinToString("\n") { "sh,43.0,${lon(it * 0.5)},${it + 1}" }
        val files = mapOf(
            "agency.txt" to "agency_id,agency_name,agency_timezone\n1,Test,America/Chicago\n",
            "routes.txt" to "route_id,route_short_name,route_long_name,route_color,route_text_color,route_sort_order\nR,R,Line,FF0000,FFFFFF,1\n",
            "stops.txt" to "stop_id,stop_code,stop_name,stop_lat,stop_lon\n$stopsBody\n",
            "trips.txt" to "trip_id,route_id,service_id,trip_headsign,direction_id,shape_id,block_id\nt,R,wk,East,0,sh,b\n",
            "stop_times.txt" to "trip_id,arrival_time,departure_time,stop_id,stop_sequence\nt,08:00:00,08:00:00,s0,1\nt,08:05:00,08:05:00,s1,2\nt,08:10:00,08:10:00,s2,3\nt,08:15:00,08:15:00,s3,4\n",
            "shapes.txt" to "shape_id,shape_pt_lat,shape_pt_lon,shape_pt_sequence\n$shapesBody\n",
            "calendar.txt" to "service_id,monday,tuesday,wednesday,thursday,friday,saturday,sunday,start_date,end_date\nwk,1,1,1,1,1,0,0,20261001,20261231\n",
        )
        for ((name, text) in files) Files.write(dir.resolve(name), text.toByteArray(Charsets.UTF_8))
        return Schedule.loadDirectory(dir)
    }

    private fun monday(h: Int, m: Int = 30, s: Int = 0): Instant =
        LocalDateTime.of(2026, 10, 5, h, m, s).atZone(chicago).toInstant()

    private fun reports(
        delay: Double,
        every: Double = 30.0,
        from: Double = -120.0,
        to: Double = 15.0 * 60.0 + 300.0,
    ): List<PositionSample> {
        val base = monday(8, 0, 0)
        val samples = mutableListOf<PositionSample>()
        var t = from
        while (t <= to) {
            val along = (t - delay) / 300.0
            samples.add(
                PositionSample(
                    time = base.plusMillis((t * 1000.0).toLong()),
                    coordinate = Coordinate(43.0, -89.40 + along * step),
                ),
            )
            t += every
        }
        return samples
    }

    @Test
    fun measuresTheDelayAtEachStop(@TempDir dir: Path) {
        val estimator = ArrivalEstimator(makeLineSchedule(dir))
        val found = estimator.observations("t", ServiceDate(20_261_005), reports(delay = 180.0))
        assertEquals(3, found.size)
        for (obs in found.filter { it.sequence >= 2 }) {
            assertTrue(abs(obs.delay - 180.0) < 8.0, "stop ${obs.sequence}: ${obs.delay}")
        }
    }

    @Test
    fun measuresEarlyBuses(@TempDir dir: Path) {
        val estimator = ArrivalEstimator(makeLineSchedule(dir))
        val found = estimator.observations("t", ServiceDate(20_261_005), reports(delay = -90.0, from = -400.0))
        val third = found.firstOrNull { it.sequence == 3 }
        assertNotNull(third)
        assertTrue(abs(third!!.delay + 90.0) < 8.0)
    }

    @Test
    fun doesNotInterpolateAcrossALongGap(@TempDir dir: Path) {
        val estimator = ArrivalEstimator(makeLineSchedule(dir))
        val gap = reports(delay = 0.0).filter { it.time.isBefore(monday(8, 6, 0)) || it.time.isAfter(monday(8, 12, 0)) }
        val found = estimator.observations("t", ServiceDate(20_261_005), gap)
        assertFalse(found.any { it.sequence == 3 })
        assertTrue(found.any { it.sequence == 4 })
    }

    @Test
    fun ignoresReportsFarFromTheRoute(@TempDir dir: Path) {
        val estimator = ArrivalEstimator(makeLineSchedule(dir))
        val all = reports(delay = 60.0) + PositionSample(
            time = monday(8, 7, 20),
            coordinate = Coordinate(43.0045, -89.40 + 1.5 * step),
        )
        val found = estimator.observations("t", ServiceDate(20_261_005), all)
        for (obs in found.filter { it.sequence >= 2 }) {
            assertTrue(abs(obs.delay - 60.0) < 8.0)
        }
    }

    @Test
    fun ignoresBackwardsGPSJumps(@TempDir dir: Path) {
        val estimator = ArrivalEstimator(makeLineSchedule(dir))
        val all = reports(delay = 0.0) + PositionSample(
            time = monday(8, 7, 30),
            coordinate = Coordinate(43.0, -89.40 + 0.9 * step),
        )
        val found = estimator.observations("t", ServiceDate(20_261_005), all)
        for (obs in found.filter { it.sequence >= 2 }) {
            assertTrue(abs(obs.delay) < 10.0)
        }
    }

    @Test
    fun needsAtLeastTwoReportsAndKnownShape(@TempDir dir: Path) {
        val estimator = ArrivalEstimator(makeLineSchedule(dir))
        assertTrue(estimator.observations("t", ServiceDate(20_261_005), listOf(reports(0.0).first())).isEmpty())
        assertTrue(estimator.observations("t", ServiceDate(20_261_005), emptyList()).isEmpty())
        assertTrue(estimator.observations("missing", ServiceDate(20_261_005), reports(0.0)).isEmpty())
    }

    @Test
    fun cellFromDelaysAndExclusiveThresholds() {
        val delays = List(4) { -120.0 } + List(12) { 0.0 } + List(4) { 600.0 }
        val cell = PunctualityCell.fromDelays(delays)
        assertNotNull(cell)
        assertEquals(20, cell!!.n)
        assertEquals(4, cell.early)
        assertEquals(4, cell.late)
        assertEquals(12, cell.onTime)
        assertEquals(0.2, cell.earlyShare)
        assertEquals(0.6, cell.onTimeShare)
        assertEquals(0, cell.p50)
        assertEquals(-120, cell.p10)
        assertEquals(600, cell.p90)
        assertNull(PunctualityCell.fromDelays(emptyList()))

        val boundary = PunctualityCell.fromDelays(listOf(-60.0, 300.0, -61.0, 301.0))!!
        assertEquals(1, boundary.early)
        assertEquals(1, boundary.late)
    }

    private fun sampleTable(): PunctualityTable = PunctualityTable(
        generated = Instant.ofEpochSecond(1_790_000_000L),
        firstDay = "2026-10-03",
        lastDay = "2026-10-30",
        days = 20,
        observations = 1000,
        routeCells = mapOf(
            PunctualityTable.routeKey("A", DayType.WEEKDAY, 17) to PunctualityCell(200, 10, 40, -30, 60, 400),
            PunctualityTable.routeKey("A", DayType.WEEKDAY, 18) to PunctualityCell(100, 5, 10, -20, 30, 200),
            PunctualityTable.routeKey("B", DayType.WEEKDAY, 17) to PunctualityCell(5, 0, 0, 0, 0, 0),
        ),
        stopCells = mapOf(
            PunctualityTable.stopKey("A", "s1", DayType.WEEKDAY, 17) to PunctualityCell(20, 8, 2, -90, -30, 100),
            PunctualityTable.stopKey("A", "s2", DayType.WEEKDAY, 17) to PunctualityCell(4, 0, 0, 0, 0, 0),
        ),
    )

    @Test
    fun prefersTheStopThenFallsBackToTheRouteAndNeighbouringHour() {
        val table = sampleTable()
        val atStop = table.match("A", "s1", monday(17), chicago)
        assertNotNull(atStop)
        assertEquals(PunctualityTable.Scope.STOP, atStop!!.scope)
        assertEquals(20, atStop.cell.n)

        val fallback = table.match("A", "s2", monday(17), chicago)
        assertNotNull(fallback)
        assertEquals(PunctualityTable.Scope.ROUTE, fallback!!.scope)
        assertEquals(200, fallback.cell.n)

        assertEquals(PunctualityTable.Scope.ROUTE, table.match("A", null, monday(17), chicago)?.scope)
        assertEquals(18, table.match("A", null, monday(19), chicago)?.hour)

        assertNull(table.match("B", null, monday(17), chicago))
        assertNull(table.match("Z", null, monday(17), chicago))
        assertNull(table.match("A", null, monday(3), chicago))
    }

    @Test
    fun hourlyAndTotalsAndTwoHourStopBlocks() {
        val table = sampleTable()
        assertEquals(listOf(17, 18), table.hourly("A", dayType = DayType.WEEKDAY).map { it.hour })
        assertTrue(table.hourly("B", dayType = DayType.WEEKDAY).isEmpty())
        assertTrue(table.hourly("A", dayType = DayType.WEEKEND).isEmpty())

        val slices = table.hourly("A", stop = "s1", dayType = DayType.WEEKDAY)
        assertEquals(listOf(16, 17), slices.map { it.hour })
        assertTrue(slices.all { it.cell.n == 20 })
        assertTrue(table.hourly("A", stop = "s2", dayType = DayType.WEEKDAY).isEmpty())

        val routeTotals = table.totals("A", dayType = DayType.WEEKDAY)!!
        assertEquals(300, routeTotals.n)
        assertEquals(15, routeTotals.early)
        assertEquals(50, routeTotals.late)
        assertEquals(235, routeTotals.onTime)

        val stopTotals = table.totals("A", stop = "s1", dayType = DayType.WEEKDAY)!!
        assertEquals(20, stopTotals.n)
        assertEquals(8, stopTotals.early)
        assertEquals(2, stopTotals.late)
        assertNull(table.totals("B", dayType = DayType.WEEKDAY))
    }

    @Test
    fun dayTypesAreKeptApart() {
        val saturday = LocalDateTime.of(2026, 10, 3, 17, 30).atZone(chicago).toInstant()
        assertNull(sampleTable().match("A", null, saturday, chicago))
        assertEquals(DayType.WEEKDAY, DayType.from(ServiceDate(20_261_002), chicago)) // Friday
        assertEquals(DayType.WEEKEND, DayType.from(ServiceDate(20_261_003), chicago)) // Saturday
        assertEquals(DayType.WEEKEND, DayType.from(ServiceDate(20_261_004), chicago)) // Sunday
        assertEquals(DayType.WEEKDAY, DayType.from(ServiceDate(20_261_005), chicago)) // Monday
    }

    @Test
    fun roundTripsThroughJsonAndDecodesOldFilesWithoutPredictionBins() {
        val original = sampleTable()
        val decoded = PunctualityTable.decodeJson(PunctualityTable.encodeJson(original))
        assertEquals(original.routeCells, decoded.routeCells)
        assertEquals(original.stopCells, decoded.stopCells)
        assertEquals(20, decoded.days)
        assertEquals(original.generated, decoded.generated)

        val oldJson = """{"generated":"2026-10-04T00:00:00Z","firstDay":"2026-10-03","lastDay":"2026-10-03","days":1,"observations":0,"routeCells":{},"stopCells":{}}"""
        val oldDecoded = PunctualityTable.decodeJson(oldJson)
        assertTrue(oldDecoded.predictionBins.isEmpty())
    }

    @Test
    fun predictionWindowUsesTheHorizonBin() {
        val table = PunctualityTable.EMPTY.copy(
            predictionBins = listOf(
                PredictionBin(horizon = 120, n = 500, q05 = -40, q50 = 0, q95 = 50),
                PredictionBin(horizon = 300, n = 400, q05 = -90, q50 = 5, q95 = 100),
                PredictionBin(horizon = 1800, n = 50, q05 = -300, q50 = 0, q95 = 300),
            ),
        )
        val near = table.window(predictedInSeconds = 60.0)!!
        assertEquals(-50.0, near.earliest)
        assertEquals(40.0, near.latest)

        val mid = table.window(predictedInSeconds = 200.0)!!
        assertEquals(-100.0, mid.earliest)
        assertEquals(90.0, mid.latest)

        assertNull(table.window(predictedInSeconds = 1_000.0))
        assertNull(PunctualityTable.EMPTY.window(predictedInSeconds = 60.0))
    }
}
