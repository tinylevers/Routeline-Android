package dev.kosuke.routeline.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.LocalDateTime

class TripPlannerTests {
    private fun makePlannerFeed(
        dir: Path,
        stopAccess: Map<String, Int> = emptyMap(),
        tripAccess: Map<String, Int> = emptyMap(),
    ): Schedule {
        val stopTimes = StringBuilder("trip_id,arrival_time,departure_time,stop_id,stop_sequence\n")
        fun addTrip(id: String, stops: List<Pair<String, String>>) {
            stops.forEachIndexed { index, (stopId, time) ->
                stopTimes.append("$id,$time,$time,$stopId,${index + 1}\n")
            }
        }
        addTrip("r1a", listOf("A" to "08:00:00", "B" to "08:05:00", "C" to "08:10:00"))
        addTrip("r1b", listOf("A" to "09:00:00", "B" to "09:05:00", "C" to "09:10:00"))
        addTrip("r2a", listOf("C" to "08:15:00", "D" to "08:25:00"))
        addTrip("r2b", listOf("C" to "09:15:00", "D" to "09:25:00"))
        addTrip("r2tight", listOf("C" to "08:10:30", "D" to "08:20:30"))
        addTrip("r3", listOf("A" to "08:02:00", "D" to "09:00:00"))
        addTrip("r4a", listOf("C2" to "08:15:00", "E" to "08:30:00"))

        val routeOf = linkedMapOf(
            "r1a" to "R1", "r1b" to "R1", "r2a" to "R2", "r2b" to "R2",
            "r2tight" to "R2", "r3" to "R3", "r4a" to "R4",
        )
        val shapeOf = mapOf("R1" to "s1", "R2" to "s2", "R3" to "s3", "R4" to "s4")
        val trips = StringBuilder("trip_id,route_id,service_id,trip_headsign,direction_id,shape_id,block_id,wheelchair_accessible\n")
        for ((id, route) in routeOf.entries.sortedBy { it.key }) {
            trips.append("$id,$route,wk,To $route,0,${shapeOf[route]},b$id,${tripAccess[id] ?: 0}\n")
        }

        val stopRows = listOf(
            Triple("A", 43.0, -89.4),
            Triple("B", 43.0, -89.39),
            Triple("C", 43.0, -89.38),
            Triple("D", 43.01, -89.38),
            Triple("C2", 42.9991, -89.38),
            Triple("E", 43.01, -89.37),
            Triple("F", 43.1, -89.3),
        )
        val names = listOf("Alpha", "Bravo", "Charlie", "Delta", "Charlie South", "Echo", "Far")
        val stopsText = StringBuilder("stop_id,stop_code,stop_name,stop_lat,stop_lon,wheelchair_boarding\n")
        stopRows.forEachIndexed { index, (id, lat, lon) ->
            stopsText.append("$id,${index + 1},${names[index]},$lat,$lon,${stopAccess[id] ?: 0}\n")
        }

        val files = mapOf(
            "agency.txt" to "agency_id,agency_name,agency_timezone\n1,Test,America/Chicago\n",
            "routes.txt" to "route_id,route_short_name,route_long_name,route_color,route_text_color,route_sort_order\nR1,1,One,FF0000,FFFFFF,1\nR2,2,Two,00FF00,000000,2\nR3,3,Three,0000FF,FFFFFF,3\nR4,4,Four,FFFF00,000000,4\n",
            "stops.txt" to stopsText.toString(),
            "trips.txt" to trips.toString(),
            "stop_times.txt" to stopTimes.toString(),
            "shapes.txt" to """
                shape_id,shape_pt_lat,shape_pt_lon,shape_pt_sequence
                s1,43.0000,-89.4000,1
                s1,43.0000,-89.3950,2
                s1,43.0000,-89.3900,3
                s1,43.0000,-89.3850,4
                s1,43.0000,-89.3800,5
                s2,43.0000,-89.3800,1
                s2,43.0050,-89.3800,2
                s2,43.0100,-89.3800,3
                s3,43.0000,-89.4000,1
                s3,43.0100,-89.4000,2
                s3,43.0100,-89.3800,3
                s4,42.9991,-89.3800,1
                s4,43.0100,-89.3700,2
            """.trimIndent() + "\n",
            "calendar.txt" to "service_id,monday,tuesday,wednesday,thursday,friday,saturday,sunday,start_date,end_date\nwk,1,1,1,1,1,0,0,20261001,20261231\n",
            "feed_info.txt" to "feed_version,feed_start_date,feed_end_date\nv1,20261001,20261231\n",
        )
        for ((name, text) in files) Files.write(dir.resolve(name), text.toByteArray(Charsets.UTF_8))
        return Schedule.loadDirectory(dir)
    }

    private fun monday(schedule: Schedule, h: Int, m: Int, s: Int = 0): Instant =
        LocalDateTime.of(2026, 10, 5, h, m, s).atZone(schedule.timeZone).toInstant()

    private fun stop(schedule: Schedule, id: String): PlanPoint {
        val s = schedule.stops[id]!!
        return PlanPoint(name = s.name, coordinate = Coordinate(s.latitude, s.longitude), stopId = id)
    }

    private fun point(lat: Double, lon: Double, name: String = "Somewhere"): PlanPoint =
        PlanPoint(name = name, coordinate = Coordinate(lat, lon))

    // MARK: Accessibility

    @Test
    fun inaccessibleStopsCannotBeUsedForTransfers(@TempDir dir: Path) {
        val schedule = makePlannerFeed(dir, stopAccess = mapOf("C" to 2))
        val options = PlanOptions(accessibleOnly = true)
        val journeys = TripPlanner(schedule).planDepartAt(stop(schedule, "A"), stop(schedule, "D"), monday(schedule, 7, 55), options)
        assertTrue(journeys.isNotEmpty())
        assertTrue(journeys.all { it.transfers == 0 })

        val all = TripPlanner(schedule).planDepartAt(stop(schedule, "A"), stop(schedule, "D"), monday(schedule, 7, 55))
        assertTrue(all.any { it.transfers == 1 })
    }

    @Test
    fun inaccessibleTripsAreSkipped(@TempDir dir: Path) {
        val schedule = makePlannerFeed(dir, tripAccess = mapOf("r3" to 2))
        val options = PlanOptions(accessibleOnly = true)
        val journeys = TripPlanner(schedule).planDepartAt(stop(schedule, "A"), stop(schedule, "D"), monday(schedule, 7, 55), options)
        assertFalse(journeys.any { j -> j.rides.any { it.tripId == "r3" } })
        assertTrue(journeys.any { j -> j.rides.map { it.tripId } == listOf("r1a", "r2a") })
    }

    @Test
    fun unknownAccessibilityIsAllowed(@TempDir dir: Path) {
        val schedule = makePlannerFeed(dir)
        val options = PlanOptions(accessibleOnly = true)
        assertTrue(TripPlanner(schedule).planDepartAt(stop(schedule, "A"), stop(schedule, "D"), monday(schedule, 7, 55), options).isNotEmpty())
    }

    // MARK: Stop access

    @Test
    fun aChosenStopCanBeLeftForTheOneAcrossTheStreet(@TempDir dir: Path) {
        val schedule = makePlannerFeed(dir)
        val journeys = TripPlanner(schedule).planDepartAt(stop(schedule, "C2"), stop(schedule, "D"), monday(schedule, 8, 0))
        val best = journeys.firstOrNull()
        assertNotNull(best)
        assertEquals(listOf("R2"), best!!.rides.map { it.routeId })
        assertTrue(best.walkingMeters > 50.0 && best.walkingMeters < 200.0)
    }

    @Test
    fun theChosenStopIsStillPreferredWhenItWorks(@TempDir dir: Path) {
        val schedule = makePlannerFeed(dir)
        val journeys = TripPlanner(schedule).planDepartAt(stop(schedule, "C2"), stop(schedule, "E"), monday(schedule, 8, 0))
        val best = journeys.firstOrNull()
        assertNotNull(best)
        assertEquals(listOf("r4a"), best!!.rides.map { it.tripId })
        assertEquals(0.0, best.walkingMeters)
    }

    @Test
    fun stopsBeyondTheAccessRadiusAreNotUsed(@TempDir dir: Path) {
        val schedule = makePlannerFeed(dir)
        val options = PlanOptions(stopAccessMeters = 50.0)
        val journeys = TripPlanner(schedule).planDepartAt(stop(schedule, "C2"), stop(schedule, "D"), monday(schedule, 8, 0), options)
        assertTrue(journeys.isEmpty())
    }

    // MARK: Core TripPlanner

    @Test
    fun findsTheFastJourneyWithATransfer(@TempDir dir: Path) {
        val schedule = makePlannerFeed(dir)
        val journeys = TripPlanner(schedule).planDepartAt(stop(schedule, "A"), stop(schedule, "D"), monday(schedule, 7, 55))
        val fastest = journeys.minByOrNull { it.arrival }
        assertNotNull(fastest)
        assertEquals(monday(schedule, 8, 25), fastest!!.arrival)
        assertEquals(1, fastest.transfers)
        assertEquals(listOf("r1a", "r2a"), fastest.rides.map { it.tripId })
    }

    @Test
    fun offersTheDirectBusAsAnAlternative(@TempDir dir: Path) {
        val schedule = makePlannerFeed(dir)
        val journeys = TripPlanner(schedule).planDepartAt(stop(schedule, "A"), stop(schedule, "D"), monday(schedule, 7, 55))
        val direct = journeys.firstOrNull { it.transfers == 0 }
        assertNotNull(direct)
        assertEquals(listOf("r3"), direct!!.rides.map { it.tripId })
        assertEquals(monday(schedule, 9, 0), direct.arrival)
    }

    @Test
    fun laterBusesAreOffered(@TempDir dir: Path) {
        val schedule = makePlannerFeed(dir)
        val journeys = TripPlanner(schedule).planDepartAt(stop(schedule, "A"), stop(schedule, "D"), monday(schedule, 7, 55))
        assertTrue(journeys.any { it.rides.firstOrNull()?.tripId == "r1b" })
    }

    @Test
    fun tooTightATransferIsNotUsed(@TempDir dir: Path) {
        val schedule = makePlannerFeed(dir)
        val journeys = TripPlanner(schedule).planDepartAt(stop(schedule, "A"), stop(schedule, "D"), monday(schedule, 7, 55))
        assertFalse(journeys.any { j -> j.rides.any { it.tripId == "r2tight" } })
    }

    @Test
    fun walksBetweenNearbyStopsToTransfer(@TempDir dir: Path) {
        val schedule = makePlannerFeed(dir)
        val journeys = TripPlanner(schedule).planDepartAt(stop(schedule, "A"), stop(schedule, "E"), monday(schedule, 7, 55))
        val journey = journeys.firstOrNull()
        assertNotNull(journey)
        assertEquals(listOf("r1a", "r4a"), journey!!.rides.map { it.tripId })
        assertEquals(monday(schedule, 8, 30), journey.arrival)
        val walks = journey.legs.filterIsInstance<JourneyLeg.Walk>().map { it.leg }
        assertEquals(1, walks.size)
        assertTrue(walks[0].meters > 80.0 && walks[0].meters < 130.0)
        assertTrue(walks[0].end.isBefore(monday(schedule, 8, 15)))
    }

    @Test
    fun walksToTheFirstStopFromAnArbitraryPoint(@TempDir dir: Path) {
        val schedule = makePlannerFeed(dir)
        val origin = point(43.0, -89.4018, "Home")
        val journeys = TripPlanner(schedule).planDepartAt(origin, stop(schedule, "C"), monday(schedule, 7, 55))
        val journey = journeys.firstOrNull()
        assertNotNull(journey)
        val firstLeg = journey!!.legs[0] as? JourneyLeg.Walk
        assertNotNull(firstLeg, "expected a walking leg first")
        val lead = firstLeg!!.leg
        assertTrue(lead.meters > 120.0 && lead.meters < 180.0)
        assertEquals("r1a", journey.rides.firstOrNull()?.tripId)
        assertEquals(monday(schedule, 8, 10), journey.arrival)
        assertTrue(journey.departure.isBefore(monday(schedule, 8, 0)))
        assertEquals(monday(schedule, 8, 0), lead.end)
        assertTrue(journey.departure.isAfter(monday(schedule, 7, 56)))
    }

    @Test
    fun walksFromTheLastStopToAnArbitraryPoint(@TempDir dir: Path) {
        val schedule = makePlannerFeed(dir)
        val destination = point(43.0, -89.3789, "Office")
        val journeys = TripPlanner(schedule).planDepartAt(stop(schedule, "A"), destination, monday(schedule, 7, 55))
        val journey = journeys.firstOrNull()
        assertNotNull(journey)
        val lastLeg = journey!!.legs.last() as? JourneyLeg.Walk
        assertNotNull(lastLeg, "expected a walking leg last")
        val tail = lastLeg!!.leg
        assertTrue(tail.meters > 80.0 && tail.meters < 130.0)
        assertTrue(journey.arrival.isAfter(monday(schedule, 8, 10)))
    }

    @Test
    fun closePointsAreJustAWalk(@TempDir dir: Path) {
        val schedule = makePlannerFeed(dir)
        val a = point(43.0, -89.4, "One")
        val b = point(43.0, -89.396, "Two")
        val journeys = TripPlanner(schedule).planDepartAt(a, b, monday(schedule, 7, 55))
        val journey = journeys.firstOrNull()
        assertNotNull(journey)
        assertTrue(journey!!.rides.isEmpty())
        assertEquals(1, journey.legs.size)
    }

    @Test
    fun nothingRunsAtNight(@TempDir dir: Path) {
        val schedule = makePlannerFeed(dir)
        assertTrue(TripPlanner(schedule).planDepartAt(stop(schedule, "A"), stop(schedule, "D"), monday(schedule, 3, 0)).isEmpty())
    }

    @Test
    fun unreachableDestinationGivesNoJourney(@TempDir dir: Path) {
        val schedule = makePlannerFeed(dir)
        // Far from every stop.
        val far = point(43.1, -89.3, "Far")
        assertTrue(TripPlanner(schedule).planDepartAt(stop(schedule, "A"), far, monday(schedule, 7, 55)).isEmpty())
    }

    @Test
    fun aLiveDelayCausesAMissedConnection(@TempDir dir: Path) {
        val schedule = makePlannerFeed(dir)
        val delayed = TripPrediction(
            entityId = "1", tripId = "r1a", routeId = "R1", directionId = null, startDate = "", startTime = "",
            scheduleRelationship = "SCHEDULED", vehicleId = "bus1", timestamp = null, delay = null,
            stops = listOf(Triple("A", 1, 10), Triple("B", 2, 15), Triple("C", 3, 20)).map { (id, seq, min) ->
                StopPrediction(id, seq, monday(schedule, 8, min), null, null, null, false)
            },
        )
        val bus = VehicleSample("1", "bus1", "", "r1a", "R1", null, "", 43.0, -89.4, null, null, null, null, "")
        val journeys = TripPlanner(schedule).planDepartAt(
            stop(schedule, "A"), stop(schedule, "D"), monday(schedule, 7, 55),
            predictions = listOf(delayed), vehicles = listOf(bus),
        )
        assertFalse(journeys.any { j -> j.rides.map { it.tripId } == listOf("r1a", "r2a") })
        assertTrue(
            journeys.any { j -> j.rides.map { it.tripId } == listOf("r1a", "r2b") } ||
                journeys.any { j -> j.rides.map { it.tripId } == listOf("r3") },
        )
    }

    @Test
    fun liveRidesCarryTheirDelay(@TempDir dir: Path) {
        val schedule = makePlannerFeed(dir)
        val delayed = TripPrediction(
            entityId = "1", tripId = "r1a", routeId = "R1", directionId = null, startDate = "", startTime = "",
            scheduleRelationship = "SCHEDULED", vehicleId = "bus1", timestamp = null, delay = null,
            stops = listOf(Triple("A", 1, 10), Triple("B", 2, 15), Triple("C", 3, 20)).map { (id, seq, min) ->
                StopPrediction(id, seq, monday(schedule, 8, min), null, null, null, false)
            },
        )
        val bus = VehicleSample("1", "bus1", "", "r1a", "R1", null, "", 43.0, -89.4, null, null, null, null, "")
        val journeys = TripPlanner(schedule).planDepartAt(
            stop(schedule, "A"), stop(schedule, "C"), monday(schedule, 7, 55),
            predictions = listOf(delayed), vehicles = listOf(bus),
        )
        val journey = journeys.firstOrNull { it.rides.firstOrNull()?.tripId == "r1a" }
        assertNotNull(journey)
        assertTrue(journey!!.usesLiveData)
        assertEquals(600, journey.rides[0].delay)
        assertEquals(monday(schedule, 8, 20), journey.arrival)
    }

    @Test
    fun journeyDetails(@TempDir dir: Path) {
        val schedule = makePlannerFeed(dir)
        val journeys = TripPlanner(schedule).planDepartAt(stop(schedule, "A"), stop(schedule, "D"), monday(schedule, 7, 55))
        val journey = journeys.firstOrNull { it.transfers == 1 }
        assertNotNull(journey)
        assertEquals(2, journey!!.rides.size)
        assertEquals(25.0 * 60.0, journey.durationSeconds)
        assertEquals(listOf(300.0), journey.transferBuffersSeconds)
        assertEquals(2, journey.rides[0].stopCount)
        assertEquals(1, journey.rides[1].stopCount)
        assertFalse(journey.usesLiveData)
    }

    @Test
    fun polylinesFollowTheRouteShape(@TempDir dir: Path) {
        val schedule = makePlannerFeed(dir)
        val journeys = TripPlanner(schedule).planDepartAt(stop(schedule, "A"), stop(schedule, "C"), monday(schedule, 7, 55))
        val journey = journeys.firstOrNull()
        assertNotNull(journey)
        val lines = journey!!.polylines(schedule)
        assertEquals(1, lines.size)
        assertEquals("R1", lines[0].routeId)
        assertTrue(lines[0].coordinates.size >= 5)
        assertEquals(stop(schedule, "A").coordinate, lines[0].coordinates.first())
        assertEquals(stop(schedule, "C").coordinate, lines[0].coordinates.last())
    }

    @Test
    fun arriveByFindsTheLatestBusThatIsStillInTime(@TempDir dir: Path) {
        val schedule = makePlannerFeed(dir)
        val journeys = TripPlanner(schedule).planArriveBy(
            stop(schedule, "A"), stop(schedule, "D"), arriveBy = monday(schedule, 9, 30), earliestStart = monday(schedule, 7, 0),
        )
        val best = journeys.firstOrNull()
        assertNotNull(best)
        assertFalse(best!!.arrival.isAfter(monday(schedule, 9, 30)))
        assertEquals("r1b", best.rides.firstOrNull()?.tripId)
        assertEquals(monday(schedule, 9, 25), best.arrival)
        for (i in 1 until journeys.size) {
            assertFalse(journeys[i - 1].departure.isBefore(journeys[i].departure))
        }
    }

    @Test
    fun arriveByIgnoresJourneysThatAreTooLate(@TempDir dir: Path) {
        val schedule = makePlannerFeed(dir)
        val journeys = TripPlanner(schedule).planArriveBy(
            stop(schedule, "A"), stop(schedule, "D"), arriveBy = monday(schedule, 8, 30), earliestStart = monday(schedule, 7, 0),
        )
        assertTrue(journeys.isNotEmpty())
        assertTrue(journeys.all { !it.arrival.isAfter(monday(schedule, 8, 30)) })
        assertFalse(journeys.any { it.rides.firstOrNull()?.tripId == "r1b" })
    }

    @Test
    fun arriveByWithNothingInTimeIsEmpty(@TempDir dir: Path) {
        val schedule = makePlannerFeed(dir)
        assertTrue(
            TripPlanner(schedule).planArriveBy(
                stop(schedule, "A"), stop(schedule, "D"), arriveBy = monday(schedule, 7, 30), earliestStart = monday(schedule, 7, 0),
            ).isEmpty(),
        )
    }

    @Test
    fun limitingRidesRemovesTransferJourneys(@TempDir dir: Path) {
        val schedule = makePlannerFeed(dir)
        val options = PlanOptions(maxRides = 1)
        val journeys = TripPlanner(schedule).planDepartAt(stop(schedule, "A"), stop(schedule, "D"), monday(schedule, 7, 55), options)
        assertTrue(journeys.isNotEmpty())
        assertTrue(journeys.all { it.transfers == 0 })
        assertEquals("r3", journeys.first().rides.first().tripId)
    }

    @Test
    fun slowerWalkingTakesLonger(@TempDir dir: Path) {
        val schedule = makePlannerFeed(dir)
        val origin = point(43.0, -89.4018, "Home")
        val slow = PlanOptions(walkSpeed = 0.7)
        val normal = TripPlanner(schedule).planDepartAt(origin, stop(schedule, "C"), monday(schedule, 7, 55)).first()
        val slower = TripPlanner(schedule).planDepartAt(origin, stop(schedule, "C"), monday(schedule, 7, 55), slow).first()
        fun walkTime(j: Journey): Double {
            val leg = j.legs[0] as? JourneyLeg.Walk ?: return 0.0
            return (leg.leg.end.toEpochMilli() - leg.leg.start.toEpochMilli()) / 1000.0
        }
        assertTrue(walkTime(slower) > walkTime(normal) * 1.5)
    }

    @Test
    fun longerRequiredTransferTimeRulesOutTightConnections(@TempDir dir: Path) {
        val schedule = makePlannerFeed(dir)
        val options = PlanOptions(minTransferSeconds = 600.0)
        val journeys = TripPlanner(schedule).planDepartAt(stop(schedule, "A"), stop(schedule, "D"), monday(schedule, 7, 55), options)
        assertFalse(journeys.any { j -> j.rides.map { it.tripId } == listOf("r1a", "r2a") })
    }

    // MARK: MultiStop

    @Test
    fun aTripThroughAStopStaysThereForAtLeastTheAskedTime(@TempDir dir: Path) {
        val schedule = makePlannerFeed(dir)
        val shortWalks = PlanOptions(maxWalkMeters = 400.0)
        val journeys = TripPlanner(schedule).planViaDepartAt(
            from = stop(schedule, "A"),
            via = listOf(ViaStop(stop(schedule, "C"), dwellSeconds = 600.0)),
            to = stop(schedule, "D"),
            departAt = monday(schedule, 7, 55),
            options = shortWalks,
        )
        val best = journeys.firstOrNull()
        assertNotNull(best)
        assertEquals(listOf("R1", "R2"), best!!.rides.map { it.routeId })
        assertEquals(1, best.stopovers.size)
        val stay = best.stopovers.first()
        assertEquals("C", stay.place.stopId)
        assertEquals(0, stay.afterLeg)
        assertEquals(monday(schedule, 8, 10), stay.arrive)
        assertFalse(stay.leave.isBefore(stay.arrive.plusSeconds(600)))
        assertFalse(best.arrival.isBefore(stay.leave))
    }

    @Test
    fun theStayIsNotCountedAsATransfer(@TempDir dir: Path) {
        val schedule = makePlannerFeed(dir)
        val shortWalks = PlanOptions(maxWalkMeters = 400.0)
        val journeys = TripPlanner(schedule).planViaDepartAt(
            from = stop(schedule, "A"),
            via = listOf(ViaStop(stop(schedule, "C"), dwellSeconds = 600.0)),
            to = stop(schedule, "D"),
            departAt = monday(schedule, 7, 55),
            options = shortWalks,
        )
        val best = journeys.firstOrNull()
        assertNotNull(best)
        assertTrue(best!!.transferBuffersSeconds.isEmpty())
    }

    @Test
    fun withoutStopsItIsTheOrdinaryPlan(@TempDir dir: Path) {
        val schedule = makePlannerFeed(dir)
        val planner = TripPlanner(schedule)
        val plain = planner.planDepartAt(stop(schedule, "A"), stop(schedule, "D"), monday(schedule, 7, 55))
        val via = planner.planViaDepartAt(stop(schedule, "A"), emptyList(), stop(schedule, "D"), monday(schedule, 7, 55))
        assertTrue(via.isNotEmpty())
        assertTrue(via.all { it.stopovers.isEmpty() })
        assertTrue(
            via.map { it.id }.sorted() == plain.take(4).map { it.id }.sorted() ||
                via.first().arrival == plain.minOf { it.arrival },
        )
    }

    @Test
    fun arrivingByWorksBackwardsThroughTheStay(@TempDir dir: Path) {
        val schedule = makePlannerFeed(dir)
        val shortWalks = PlanOptions(maxWalkMeters = 400.0)
        val journeys = TripPlanner(schedule).planViaArriveBy(
            from = stop(schedule, "A"),
            via = listOf(ViaStop(stop(schedule, "C"), dwellSeconds = 300.0)),
            to = stop(schedule, "D"),
            arriveBy = monday(schedule, 9, 30),
            options = shortWalks,
            earliestStart = monday(schedule, 6, 0),
        )
        val best = journeys.lastOrNull()
        assertNotNull(best)
        assertFalse(best!!.arrival.isAfter(monday(schedule, 9, 30)))
        val stay = best.stopovers.firstOrNull()
        assertNotNull(stay)
        assertTrue(stay!!.durationSeconds >= 300.0)
        assertEquals(listOf("R1", "R2"), best.rides.map { it.routeId })
    }

    @Test
    fun ifAPartCannotBeDoneThereIsNoJourney(@TempDir dir: Path) {
        val schedule = makePlannerFeed(dir)
        val journeys = TripPlanner(schedule).planViaDepartAt(
            from = stop(schedule, "A"),
            // A place far from every stop, so nothing reaches it.
            via = listOf(ViaStop(point(43.1, -89.3, "Far"), dwellSeconds = 600.0)),
            to = stop(schedule, "D"),
            departAt = monday(schedule, 7, 55),
        )
        assertTrue(journeys.isEmpty())
    }
}
