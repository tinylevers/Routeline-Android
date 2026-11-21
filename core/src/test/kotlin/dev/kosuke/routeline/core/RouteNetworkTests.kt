package dev.kosuke.routeline.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class RouteNetworkTests {
    private fun makeNetworkSchedule(dir: Path): Schedule {
        val files = mapOf(
            "agency.txt" to "agency_id,agency_name,agency_timezone\n1,Test,America/Chicago\n",
            "routes.txt" to "route_id,route_short_name,route_long_name,route_color,route_text_color,route_sort_order\nX,X,Ex,FF0000,FFFFFF,2\nY,Y,Why,00FF00,000000,1\n",
            "stops.txt" to "stop_id,stop_code,stop_name,stop_lat,stop_lon\nA,1,Alpha,43.0,-89.4\nB,2,Bravo,43.0,-89.39\nC,3,Charlie,43.01,-89.395\n",
            "trips.txt" to """
                trip_id,route_id,service_id,trip_headsign,trip_direction_name,direction_id,shape_id,block_id
                e1,X,wk,To Bravo,Eastbound,1,s,b1
                w1,X,wk,To Alpha,Westbound,0,s,b2
                w2,X,wk,To Alpha,Westbound,0,s,b3
                w3,X,wk,To Airport,Westbound,0,s,b4
                y1,Y,wk,To Charlie,Northbound,0,s,b5
            """.trimIndent() + "\n",
            "stop_times.txt" to """
                trip_id,arrival_time,departure_time,stop_id,stop_sequence
                e1,08:00:00,08:00:00,A,1
                e1,08:05:00,08:05:00,B,2
                w1,08:10:00,08:10:00,B,1
                w1,08:15:00,08:15:00,C,2
                w1,08:20:00,08:20:00,A,3
                w2,09:10:00,09:10:00,B,1
                w2,09:20:00,09:20:00,A,2
                w3,10:10:00,10:10:00,B,1
                w3,10:20:00,10:20:00,A,2
                y1,08:00:00,08:00:00,A,1
                y1,08:10:00,08:10:00,C,2
            """.trimIndent() + "\n",
            "shapes.txt" to "shape_id,shape_pt_lat,shape_pt_lon,shape_pt_sequence\ns,43.0,-89.4,1\ns,43.0,-89.39,2\n",
            "calendar.txt" to "service_id,monday,tuesday,wednesday,thursday,friday,saturday,sunday,start_date,end_date\nwk,1,1,1,1,1,0,0,20261001,20261231\n",
        )
        for ((name, text) in files) {
            Files.write(dir.resolve(name), text.toByteArray(Charsets.UTF_8))
        }
        return Schedule.loadDirectory(dir)
    }

    @Test
    fun routesAtAStopAreOrderedLikeTheRouteList(@TempDir tempDir: Path) {
        val network = RouteNetwork.from(makeNetworkSchedule(tempDir))
        // Y has sort order 1 and X has 2.
        assertEquals(listOf("Y", "X"), network.routesByStop["A"])
        assertEquals(listOf("Y", "X"), network.routesByStop["C"])
        assertEquals(listOf("X"), network.routesByStop["B"])
    }

    @Test
    fun eachDirectionHasItsOwnDestinationsAndName(@TempDir tempDir: Path) {
        val network = RouteNetwork.from(makeNetworkSchedule(tempDir))
        val west = network.variants.firstOrNull { it.route == "X" && it.direction == 0 }
        assertNotNull(west)
        assertEquals("Westbound", west!!.directionName)
        assertEquals(listOf("To Alpha", "To Airport"), west.headsigns) // 2 trips, then 1
        assertEquals(3, west.trips)

        val east = network.variants.firstOrNull { it.route == "X" && it.direction == 1 }
        assertNotNull(east)
        assertEquals("Eastbound", east!!.directionName)
        assertEquals(listOf("To Bravo"), east.headsigns)
    }

    @Test
    fun variantsAreOrderedByRouteThenDirection(@TempDir tempDir: Path) {
        val network = RouteNetwork.from(makeNetworkSchedule(tempDir))
        assertEquals(listOf("Y0", "X0", "X1"), network.variants.map { "${it.route}${it.direction}" })
        assertEquals(2, network.variantsOf("X").size)
    }

    @Test
    fun stopsDifferByDirection(@TempDir tempDir: Path) {
        val network = RouteNetwork.from(makeNetworkSchedule(tempDir))
        assertEquals(setOf("A", "B", "C"), network.stops("X", 0))
        assertEquals(setOf("A", "B"), network.stops("X", 1))
        assertEquals(setOf("A", "B", "C"), network.stops("X", null))
        assertTrue(network.stops("Z", 0).isEmpty())
    }

    @Test
    fun eachDestinationOfADirectionIsAPatternWithItsOwnStops(@TempDir tempDir: Path) {
        val network = RouteNetwork.from(makeNetworkSchedule(tempDir))
        val west = network.patternsOf("X", 0)
        assertEquals(listOf("To Alpha", "To Airport"), west.map { it.headsign })
        assertEquals(listOf(2, 1), west.map { it.trips })
        // "To Alpha" runs B, C, A on its first trip and B, A on its second: union of stops.
        assertEquals(setOf("A", "B", "C"), west.first().stops.toSet())
        assertEquals(setOf("A", "B"), west.last().stops.toSet())
        assertEquals(listOf("To Bravo"), network.patternsOf("X", 1).map { it.headsign })
        assertEquals(3, network.patternsOf("X").size)
        assertTrue(network.patternsOf("Z").isEmpty())
    }

    @Test
    fun theNumberBeforeADashIsThePatternNumber() {
        fun pattern(headsign: String) = RoutePattern(route = "D", direction = 0, headsign = headsign, trips = 1, stops = emptyList())
        assertEquals("2", pattern("2-EPIC CAMPUS").number)
        assertEquals("EPIC CAMPUS", pattern("2-EPIC CAMPUS").destination)
        assertEquals("1", pattern("1-JUNCTION VIA HIGH CROSSING").number)
        assertNull(pattern("SEGOE").number)
        assertEquals("SEGOE", pattern("SEGOE").destination)
        assertNull(pattern("UW-MADISON").number)
        assertEquals("UW-MADISON", pattern("UW-MADISON").destination)
    }

    @Test
    fun aCopySavedBeforePatternsExistStillDecodes(@TempDir tempDir: Path) {
        val network = RouteNetwork.from(makeNetworkSchedule(tempDir))
        val encoded = RouteNetwork.encodeJson(network)
        val obj = Json.parseToJsonElement(encoded).jsonObject
        val withoutPatterns = JsonObject(obj.filterKeys { it != "patterns" }).toString()
        val decoded = RouteNetwork.decodeJson(withoutPatterns)
        assertTrue(decoded.patterns.isEmpty())
        assertEquals(network.variants, decoded.variants)
    }

    @Test
    fun survivesEncodingAndDecoding(@TempDir tempDir: Path) {
        val network = RouteNetwork.from(makeNetworkSchedule(tempDir))
        val encoded = RouteNetwork.encodeJson(network)
        assertEquals(network, RouteNetwork.decodeJson(encoded))
    }

    @Test
    fun aPatternKnowsWhereItsTripsStartAndEnd(@TempDir tempDir: Path) {
        val network = RouteNetwork.from(makeNetworkSchedule(tempDir))
        val alpha = network.patternsOf("X", 0).firstOrNull { it.headsign == "To Alpha" }
        assertNotNull(alpha)
        assertEquals("B", alpha!!.first)
        assertEquals("A", alpha.last)
        val east = network.patternsOf("X", 1).firstOrNull()
        assertNotNull(east)
        assertEquals("A", east!!.first)
        assertEquals("B", east.last)
    }

    @Test
    fun aPatternSavedWithoutItsEndsStillDecodes() {
        val json = """{"route":"X","direction":0,"headsign":"To Alpha","trips":2,"stops":["A","B"]}"""
        val pattern = RoutePattern.decodeJson(json)
        assertTrue(pattern.first.isEmpty() && pattern.last.isEmpty())
    }
}
