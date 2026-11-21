package dev.kosuke.routeline.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.math.abs

class GeometryTests {
    @Test
    fun haversineMatchesKnownDistance() {
        // One degree of latitude is about 111.2 km.
        val d = Geometry.distance(Coordinate(43.0, -89.0), Coordinate(44.0, -89.0))
        assertTrue(abs(d - 111_195.0) < 300.0)
    }

    @Test
    fun distanceToLineUsesTheNearestPoint() {
        // A line running east along latitude 43.0.
        val line = listOf(Coordinate(43.0, -89.40), Coordinate(43.0, -89.38))
        // 100 m north of the middle of the line.
        val north = Coordinate(43.0 + 100.0 / 111_320.0, -89.39)
        assertTrue(abs(Geometry.distanceToLine(north, line) - 100.0) < 1.0)
        // On the line.
        assertTrue(Geometry.distanceToLine(Coordinate(43.0, -89.39), line) < 0.5)
        // Beyond the end: distance to the endpoint, not the infinite line.
        val beyond = Coordinate(43.0, -89.37)
        assertTrue(abs(Geometry.distanceToLine(beyond, line) - Geometry.distance(beyond, line[1])) < 5.0)
    }

    @Test
    fun nearestReportsTheSegment() {
        val line = listOf(
            Coordinate(43.00, -89.40),
            Coordinate(43.00, -89.39),
            Coordinate(43.01, -89.39),
        )
        val nearSecondSegment = Coordinate(43.005, -89.3899)
        assertEquals(1, Geometry.nearest(line, nearSecondSegment).index)
    }

    @Test
    fun degenerateLines() {
        assertEquals(Double.MAX_VALUE, Geometry.distanceToLine(Coordinate(43.0, -89.0), emptyList()))
        val single = listOf(Coordinate(43.0, -89.0))
        assertTrue(Geometry.distanceToLine(Coordinate(43.0, -89.0), single) < 0.001)
    }

    @Test
    fun pathAheadFollowsTheLine() {
        // A line east along latitude 43, then north.
        val line = listOf(
            Coordinate(43.000, -89.400),
            Coordinate(43.000, -89.390),
            Coordinate(43.010, -89.390),
        )
        val start = Coordinate(43.0, -89.399)
        // 1,000 m ahead covers the rest of the first segment (~0.81 km) and turns the corner.
        val path = Geometry.pathAhead(line, start, 1_000.0)
        assertNotNull(path)
        val pts = path!!
        assertTrue(pts.first().longitude > -89.3995 && pts.first().longitude < -89.3985)
        assertTrue(pts.contains(line[1]))
        val end = pts.last()
        assertTrue(end.latitude > 43.0 && abs(end.longitude + 89.390) < 1e-6)
        var length = 0.0
        for (i in 1 until pts.size) {
            length += Geometry.distance(pts[i - 1], pts[i])
        }
        assertTrue(abs(length - 1_000.0) < 5.0)
        // The point 500 m along is still on the first segment.
        val half = Geometry.point(pts, 500.0)
        assertTrue(abs(half.latitude - 43.0) < 1e-6)
    }

    @Test
    fun pathAheadClampsAtTheEndOfTheLine() {
        val line = listOf(Coordinate(43.0, -89.40), Coordinate(43.0, -89.39))
        val path = Geometry.pathAhead(line, line[0], 50_000.0)
        assertNotNull(path)
        assertEquals(line[1], path!!.last())
        assertEquals(line[1], Geometry.point(path, 1e9))
    }

    @Test
    fun pathAheadNeedsADirectionAndALine() {
        val line = listOf(Coordinate(43.0, -89.40), Coordinate(43.0, -89.39))
        assertNull(Geometry.pathAhead(line, line[0], 0.0))
        assertNull(Geometry.pathAhead(listOf(line[0]), line[0], 100.0))
    }

    @Test
    fun scheduleDistanceFromRouteAndPathAhead(@TempDir tempDir: Path) {
        val files = mapOf(
            "agency.txt" to "agency_id,agency_name,agency_timezone\n1,Test,America/Chicago\n",
            "routes.txt" to "route_id,route_short_name,route_long_name,route_color,route_text_color,route_sort_order\nA,A,Line,FF0000,FFFFFF,1\n",
            "stops.txt" to "stop_id,stop_code,stop_name,stop_lat,stop_lon\ns1,1,First,43.0,-89.40\ns2,2,Second,43.0,-89.38\n",
            "trips.txt" to "trip_id,route_id,service_id,trip_headsign,direction_id,shape_id,block_id\nt1,A,wk,East,0,sh1,b1\n",
            "stop_times.txt" to "trip_id,arrival_time,departure_time,stop_id,stop_sequence\nt1,08:00:00,08:00:00,s1,1\nt1,08:10:00,08:10:00,s2,2\n",
            "shapes.txt" to "shape_id,shape_pt_lat,shape_pt_lon,shape_pt_sequence\nsh1,43.0,-89.40,1\nsh1,43.0,-89.38,2\n",
        )
        for ((name, text) in files) Files.write(tempDir.resolve(name), text.toByteArray(Charsets.UTF_8))
        val sched = Schedule.loadDirectory(tempDir)

        val onRoute = VehicleSample(
            entityId = "v1", vehicleId = "1", label = "", tripId = "t1", routeId = "A",
            directionId = 0, startDate = "", latitude = 43.0, longitude = -89.395,
            bearing = 90.0, speed = 10.0, timestamp = null, currentStopSequence = null, stopId = "",
        )
        assertTrue((sched.distanceFromRoute(onRoute) ?: Double.MAX_VALUE) < 1.0)
        assertNotNull(sched.pathAhead(onRoute, seconds = 15.0))

        val stopped = onRoute.copy(speed = 0.2)
        assertNull(sched.pathAhead(stopped, seconds = 15.0))

        val offRoute = onRoute.copy(latitude = 43.005)
        assertTrue((sched.distanceFromRoute(offRoute) ?: 0.0) > 400.0)
        assertNull(sched.pathAhead(offRoute, seconds = 15.0))
    }
}
