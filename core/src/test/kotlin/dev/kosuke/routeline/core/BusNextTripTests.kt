package dev.kosuke.routeline.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant

class BusNextTripTests {
    private fun makeNetworkSchedule(dir: Path): Schedule {
        val files = mapOf(
            "agency.txt" to "agency_id,agency_name,agency_timezone\n1,Test,America/Chicago\n",
            "routes.txt" to "route_id,route_short_name,route_long_name,route_color,route_text_color,route_sort_order\nX,X,Ex,FF0000,FFFFFF,2\n",
            "stops.txt" to "stop_id,stop_code,stop_name,stop_lat,stop_lon\nA,1,Alpha,43.0,-89.4\nB,2,Bravo,43.0,-89.39\n",
            "trips.txt" to """
                trip_id,route_id,service_id,trip_headsign,trip_direction_name,direction_id,shape_id,block_id
                e1,X,wk,To Bravo,Eastbound,1,s,b1
                w1,X,wk,To Alpha,Westbound,0,s,b2
                w2,X,wk,To Alpha,Westbound,0,s,b3
                w3,X,wk,To Airport,Westbound,0,s,b4
            """.trimIndent() + "\n",
            "stop_times.txt" to """
                trip_id,arrival_time,departure_time,stop_id,stop_sequence
                e1,08:00:00,08:00:00,A,1
                e1,08:05:00,08:05:00,B,2
                w1,08:10:00,08:10:00,B,1
                w1,08:20:00,08:20:00,A,2
                w2,09:10:00,09:10:00,B,1
                w2,09:20:00,09:20:00,A,2
                w3,10:10:00,10:10:00,B,1
                w3,10:20:00,10:20:00,A,2
            """.trimIndent() + "\n",
            "calendar.txt" to "service_id,monday,tuesday,wednesday,thursday,friday,saturday,sunday,start_date,end_date\nwk,1,1,1,1,1,0,0,20261001,20261231\n",
        )
        for ((name, text) in files) Files.write(dir.resolve(name), text.toByteArray(Charsets.UTF_8))
        return Schedule.loadDirectory(dir)
    }

    private fun prediction(trip: String, vehicle: String, first: String, at: Instant, skipped: Boolean = false) =
        TripPrediction(
            entityId = trip, tripId = trip, routeId = "X", directionId = null,
            startDate = "", startTime = "", scheduleRelationship = "SCHEDULED",
            vehicleId = vehicle, timestamp = null, delay = null,
            stops = listOf(
                StopPrediction(
                    stopId = first, sequence = 1, arrival = at, arrivalDelay = null,
                    departure = at, departureDelay = null, skipped = skipped,
                ),
            ),
        )

    private fun bus(id: String, trip: String) = VehicleSample(
        entityId = id, vehicleId = id, label = "", tripId = trip,
        routeId = if (trip.isEmpty()) "" else "X", directionId = null, startDate = "",
        latitude = 43.0, longitude = -89.4, bearing = null, speed = null,
        timestamp = null, currentStopSequence = null, stopId = "",
    )

    @Test
    fun aBusWithNoTripGetsTheEarliestTripListedForIt(@TempDir dir: Path) {
        val schedule = makeNetworkSchedule(dir)
        val now = Instant.ofEpochSecond(1_790_000_000L)
        val found = BusNextTrip.of(
            bus("V1", trip = ""),
            predictions = listOf(
                prediction("w2", "V1", "B", now.plusSeconds(1800)),
                prediction("w1", "V1", "B", now.plusSeconds(600)),
                prediction("w3", "V2", "B", now.plusSeconds(60)),
            ),
            schedule = schedule,
            now = now,
        )
        assertNotNull(found)
        assertEquals("w1", found!!.tripId)
        assertEquals("X", found.routeId)
        assertEquals("To Alpha", found.headsign)
        assertEquals("Westbound", found.directionName)
        assertEquals("B", found.firstStopId)
    }

    @Test
    fun theTripABusIsOnIsNotItsNextOne(@TempDir dir: Path) {
        val schedule = makeNetworkSchedule(dir)
        val now = Instant.ofEpochSecond(1_790_000_000L)
        val found = BusNextTrip.of(
            bus("V1", trip = "e1"),
            predictions = listOf(prediction("e1", "V1", "A", now.plusSeconds(60))),
            schedule = schedule,
            now = now,
        )
        assertNull(found)
    }

    @Test
    fun tripsAlreadyGoneAndBusesWithoutAnIdAreIgnored(@TempDir dir: Path) {
        val schedule = makeNetworkSchedule(dir)
        val now = Instant.ofEpochSecond(1_790_000_000L)
        val gone = prediction("w1", "V1", "B", now.minusSeconds(600))
        assertNull(BusNextTrip.of(bus("V1", trip = ""), listOf(gone), schedule, now))
        assertNull(BusNextTrip.of(bus("", trip = ""), listOf(prediction("w1", "", "B", now)), schedule, now))
    }
}
