package dev.kosuke.routeline.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs

class RouteBundlingTests {
    /** A straight east-west street at [latitude], from longitude [from] to [to], one point every 0.0003 deg (~25 m). */
    private fun street(from: Double, to: Double, latitude: Double = 43.0): List<Coordinate> {
        val step = (if (to >= from) 1.0 else -1.0) * 0.0003
        val result = mutableListOf<Coordinate>()
        var lon = from
        if (step > 0) {
            while (lon <= to + 1e-12) {
                result.add(Coordinate(latitude, lon))
                lon += step
            }
        } else {
            while (lon >= to - 1e-12) {
                result.add(Coordinate(latitude, lon))
                lon += step
            }
        }
        return result
    }

    private fun input(
        route: String,
        order: Int,
        direction: Int = 0,
        id: String = "$route-$direction",
        points: List<Coordinate>,
    ) = BundleInput(route = route, order = order, direction = direction, shapeId = id, points = points)

    private fun lines(result: List<BundledLine>, route: String): List<BundledLine> =
        result.filter { it.route == route }

    private fun lane(result: List<BundledLine>, route: String, atLongitude: Double): Double? =
        lines(result, route).firstOrNull { line ->
            val lons = line.coordinates.map { it.longitude }
            val minLon = lons.minOrNull() ?: return@firstOrNull false
            val maxLon = lons.maxOrNull() ?: return@firstOrNull false
            atLongitude >= minLon - 0.00001 && atLongitude <= maxLon + 0.00001
        }?.lane

    private fun meters(coords: List<Coordinate>): Double {
        var total = 0.0
        for (i in 1 until coords.size) total += Geometry.distance(coords[i - 1], coords[i])
        return total
    }

    @Test
    fun aRouteAloneIsOneLineInTheMiddleOfTheStreet() {
        val result = RouteBundler.overview(listOf(input("A", order = 1, points = street(-89.40, -89.38))))
        assertEquals(1, lines(result, "A").size)
        assertTrue(result.all { it.lane == 0.0 })
    }

    @Test
    fun bothDirectionsOfARouteOnTheSameStreetBecomeOneLine() {
        val result = RouteBundler.overview(
            listOf(
                input("A", order = 1, direction = 0, points = street(-89.40, -89.38, latitude = 43.0)),
                input("A", order = 1, direction = 1, points = street(-89.38, -89.40, latitude = 43.00009)),
            ),
        )
        assertEquals(1, lines(result, "A").size)
        assertTrue(result.all { it.lane == 0.0 })
    }

    @Test
    fun aOneWayStretchStaysAsItsOwnLine() {
        val detour = street(-89.38, -89.385) + street(-89.385, -89.395, latitude = 43.0018) + street(-89.395, -89.40)
        val result = RouteBundler.overview(
            listOf(
                input("A", order = 1, direction = 0, points = street(-89.40, -89.38)),
                input("A", order = 1, direction = 1, points = detour),
            ),
        )
        assertEquals(2, lines(result, "A").size)
        assertTrue(lines(result, "A").any { line -> line.coordinates.any { it.latitude > 43.001 } })
    }

    @Test
    fun routesSharingAStreetLieSideBySideAndComeBackWhenAlone() {
        val result = RouteBundler.overview(
            listOf(
                input("A", order = 1, points = street(-89.400, -89.380)),
                input("B", order = 2, points = street(-89.392, -89.372)),
            ),
        )
        assertEquals(0.0, lane(result, "A", atLongitude = -89.398))
        assertEquals(-0.5, lane(result, "A", atLongitude = -89.386))
        assertEquals(0.5, lane(result, "B", atLongitude = -89.386))
        assertEquals(0.0, lane(result, "B", atLongitude = -89.374))
    }

    @Test
    fun routesOnOneStreetFollowOneCentreLine() {
        val result = RouteBundler.overview(
            listOf(
                input("A", order = 1, points = street(-89.400, -89.380)),
                input("B", order = 2, points = street(-89.400, -89.380, latitude = 43.00007)),
            ),
        )
        val b = lines(result, "B").flatMap { it.coordinates }
        assertTrue(b.isNotEmpty())
        assertTrue(b.all { abs(it.latitude - 43.0) < 0.000002 }, "B lies on A's centre line")
        assertEquals(-0.5, lane(result, "A", atLongitude = -89.39))
        assertEquals(0.5, lane(result, "B", atLongitude = -89.39))
    }

    @Test
    fun aRouteRunningTheOtherWayKeepsItsSide() {
        val result = RouteBundler.overview(
            listOf(
                input("A", order = 1, points = street(-89.400, -89.380)),
                input("B", order = 2, points = street(-89.380, -89.400)),
            ),
        )
        assertEquals(-0.5, lane(result, "A", atLongitude = -89.39))
        assertEquals(-0.5, lane(result, "B", atLongitude = -89.39))
    }

    @Test
    fun aCrossingRouteIsNotPushedAside() {
        val across = mutableListOf<Coordinate>()
        var lat = 43.0 - 0.003
        while (lat <= 43.0 + 0.003 + 1e-12) {
            across.add(Coordinate(lat, -89.39))
            lat += 0.0002
        }
        val result = RouteBundler.overview(
            listOf(
                input("A", order = 1, points = street(-89.40, -89.38)),
                input("B", order = 2, points = across),
            ),
        )
        assertTrue(result.all { it.lane == 0.0 })
    }

    @Test
    fun aBriefBrushDoesNotMakeALane() {
        val brush = listOf(
            Coordinate(43.003, -89.3905),
            Coordinate(43.0, -89.3905),
            Coordinate(43.0, -89.3900),
            Coordinate(43.003, -89.3900),
        )
        val result = RouteBundler.overview(
            listOf(
                input("A", order = 1, points = street(-89.40, -89.38)),
                input("B", order = 2, points = brush),
            ),
        )
        assertTrue(lines(result, "A").all { it.lane == 0.0 })
    }

    @Test
    fun changesOfLaneAreRampedNotJumped() {
        val result = RouteBundler.overview(
            listOf(
                input("A", order = 1, points = street(-89.400, -89.380)),
                input("B", order = 2, points = street(-89.392, -89.372)),
            ),
        )
        val a = lines(result, "A").map { it.lane }
        assertEquals(0.0, a.first())
        assertEquals(-0.5, a.last())
        assertTrue(a.any { it != 0.0 && it != -0.5 }, "there is a step between the two lanes")

        val pieces = lines(result, "A")
        for (i in 1 until pieces.size) {
            assertEquals(pieces[i - 1].coordinates.last(), pieces[i].coordinates.first())
        }
    }

    @Test
    fun spikesOutToAStopAreRemoved() {
        val points = street(-89.40, -89.38).toMutableList()
        points.add(31, Coordinate(43.00036, points[30].longitude))
        points.add(32, points[30])
        val result = RouteBundler.overview(listOf(input("A", order = 1, points = points)))
        assertTrue(result.flatMap { it.coordinates }.all { it.latitude < 43.0001 })
    }

    @Test
    fun aLittleDetourToAStopDoesNotBendTheLines() {
        // The shape steps about 20 m off the street into a bay and comes back onto the same course 90 m on.
        val points = street(-89.40, -89.38).toMutableList()
        points[31] = Coordinate(43.00018, points[31].longitude)
        points[32] = Coordinate(43.00018, points[32].longitude)
        val result = RouteBundler.overview(listOf(input("A", order = 1, points = points)))
        assertTrue(result.flatMap { it.coordinates }.all { abs(it.latitude - 43.0) < 0.00003 })
    }

    @Test
    fun aMoveToAnotherStreetIsNotStraightenedAway() {
        val points = street(-89.40, -89.39) + street(-89.39, -89.38, latitude = 43.0006)
        val latitudes = RouteBundler.overview(listOf(input("A", order = 1, points = points)))
            .flatMap { it.coordinates }.map { it.latitude }
        assertTrue(latitudes.min() < 43.00005 && latitudes.max() > 43.00055)
    }

    @Test
    fun aRouteJoiningForAWhileDoesNotMoveTheOthers() {
        // C rides along the middle of the street that A and B share: A and B keep the lanes they had.
        val result = RouteBundler.overview(
            listOf(
                input("A", order = 1, points = street(-89.400, -89.370)),
                input("B", order = 2, points = street(-89.400, -89.370)),
                input("C", order = 3, points = street(-89.390, -89.380)),
            ),
        )
        assertEquals(1, lines(result, "A").map { it.lane }.toSet().size)
        assertEquals(1, lines(result, "B").map { it.lane }.toSet().size)
    }

    /** A walk through the points, in metres east and north. */
    private fun walk(points: List<Pair<Double, Double>>): List<RouteBundler.Piece> =
        points.zipWithNext { a, b ->
            RouteBundler.Piece(
                RouteBundler.Point(a.first, a.second),
                RouteBundler.Point(b.first, b.second),
                key = null,
                sign = 1.0,
            )
        }

    @Test
    fun aZigZagAtACornerIsTakenOut() {
        // West along a street, then south, out and back twice on the way: what snapping can leave at a corner.
        val pieces = walk(
            listOf(
                20.0 to 0.0, 6.0 to 1.0, 10.0 to -15.0, 5.0 to -7.0, -1.0 to 1.0, 5.0 to -7.0, 10.0 to -15.0,
                7.0 to -20.0, 3.0 to -26.0,
            ),
        )
        assertEquals(listOf(1.0, -15.0, -20.0, -26.0), RouteBundler.unlooped(pieces).map { it.to.y })
    }

    @Test
    fun aStraightStreetOfShortStepsIsKept() {
        assertEquals(20, RouteBundler.unlooped(walk((0..20).map { it.toDouble() to 0.0 })).size)
    }

    @Test
    fun aLongSpurTheBusDrivesIntoIsKept() {
        val spur = walk(listOf(0.0 to 0.0, 100.0 to 0.0, 100.0 to 100.0, 100.0 to 0.0, 200.0 to 0.0))
        assertEquals(4, RouteBundler.unlooped(spur).size)
    }

    @Test
    fun aTurnIsOneCornerAndAGentleBendNone() {
        val turn = walk((0..10).map { it * 10.0 to 0.0 } + (1..10).map { 100.0 to it * 10.0 })
        assertEquals(setOf(10), RouteBundler.corners(turn))
        val bend = walk((0..20).map { it * 10.0 to it * it / 4.0 })
        assertTrue(RouteBundler.corners(bend).isEmpty())
    }

    @Test
    fun crowdCountsTheRoutesOnAStreet() {
        val result = RouteBundler.overview(
            listOf(
                input("A", order = 1, points = street(-89.400, -89.380)),
                input("B", order = 2, points = street(-89.392, -89.372)),
                input("C", order = 3, points = street(-89.392, -89.372)),
            ),
        )
        assertEquals(1.0, lines(result, "A").firstOrNull()?.crowd)
        assertEquals(3.0, lines(result, "B").firstOrNull()?.crowd)
        assertEquals(2.0, lines(result, "B").lastOrNull()?.crowd)
    }

    @Test
    fun directionLinesMergeVariantsOfADirection() {
        val main = street(-89.40, -89.38)
        val variant = street(-89.40, -89.388) + street(-89.388, -89.384, latitude = 43.0006)
        val back = street(-89.38, -89.40, latitude = 43.00005)
        val result = RouteBundler.directionLines(
            listOf(
                input("D", order = 1, direction = 0, id = "to-a", points = main),
                input("D", order = 1, direction = 0, id = "to-b", points = variant),
                input("D", order = 1, direction = 1, id = "back", points = back),
            ),
        )
        assertEquals(2, result.count { it.direction == 0 }, "the main line and the branch of the second destination")
        assertEquals(1, result.count { it.direction == 1 })
        val branchLength = result.filter { it.direction == 0 }.minOf { meters(it.coordinates) }
        assertTrue(branchLength < 700.0)
    }

    @Test
    fun simplifyingKeepsTheEndsAndTheCorners() {
        val east = street(-89.40, -89.394)
        val corner = east.last()
        val north = (1..5).map { Coordinate(43.0 + it * 0.0003, corner.longitude) }
        val path = east + north
        val slim = RouteBundler.simplified(path, tolerance = 1.0)
        assertEquals(3, slim.size)
        assertEquals(path.first(), slim.first())
        assertEquals(path.last(), slim.last())
        assertTrue(slim.contains(corner))

        val wiggle = street(-89.40, -89.394).toMutableList()
        wiggle[10] = Coordinate(43.0002, wiggle[10].longitude)
        assertTrue(RouteBundler.simplified(wiggle, tolerance = 1.0).contains(wiggle[10]))
        assertEquals(2, RouteBundler.simplified(path.take(2), tolerance = 1.0).size)
    }

    @Test
    fun cityCorridorNetworkStaysUnderPieceBudgetInOverviewAndDetail() {
        // 10 overlapping/branching routes along a shared 4 km corridor with north/south branches and both directions.
        val inputs = mutableListOf<BundleInput>()
        for (i in 0 until 10) {
            val routeId = "R$i"
            val entryLon = -89.460 + i * 0.004
            val exitLon = -89.370 + (i % 5) * 0.004
            val branchLat = 43.0 + (if (i % 2 == 0) 1 else -1) * (0.004 + (i % 3) * 0.001)
            val northApproach = listOf(Coordinate(branchLat, entryLon), Coordinate(43.0, entryLon))
            val trunk = street(entryLon, exitLon, latitude = 43.0 + (i % 3) * 0.00003)
            val exitBranch = listOf(Coordinate(43.0, exitLon), Coordinate(-branchLat + 86.0, exitLon))
            inputs.add(input(routeId, order = i + 1, direction = 0, points = northApproach + trunk + exitBranch))
            inputs.add(
                input(
                    routeId,
                    order = i + 1,
                    direction = 1,
                    points = (northApproach + trunk + exitBranch).reversed().map { Coordinate(it.latitude + 0.00005, it.longitude) },
                ),
            )
        }

        val overview = RouteBundler.overview(inputs)
        val detail = RouteBundler.detail(inputs)

        assertTrue(overview.isNotEmpty())
        assertTrue(detail.isNotEmpty())
        assertTrue(overview.size < RouteBundler.MAX_PIECES_BUDGET, "overview pieces ${overview.size} must be < 15,000")
        assertTrue(detail.size < RouteBundler.MAX_PIECES_BUDGET, "detail pieces ${detail.size} must be < 15,000")
        assertTrue(overview.all { abs(it.lane) <= 6.0 })
        assertTrue(detail.all { abs(it.lane) <= 6.0 })

        val totalOverview = overview.sumOf { meters(it.coordinates) }
        val longOverview = overview.filter { meters(it.coordinates) >= 150.0 }.sumOf { meters(it.coordinates) }
        assertTrue(longOverview / totalOverview > 0.85, "expected >85% of overview length in >=150m pieces, got ${longOverview / totalOverview}")
    }
}
