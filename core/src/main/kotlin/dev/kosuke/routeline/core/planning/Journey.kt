package dev.kosuke.routeline.core

import java.time.Instant

/** Endpoint, stop, or intermediate place in a planned [Journey]. */
data class PlanPoint(
    val name: String,
    val coordinate: Coordinate,
    val stopId: String? = null,
)

/** Walking segment between two [PlanPoint]s. */
data class WalkLeg(
    val from: PlanPoint,
    val to: PlanPoint,
    val start: Instant,
    val end: Instant,
    val meters: Double,
)

/** Transit ride segment aboard a single scheduled or live trip. */
data class RideLeg(
    val tripId: String,
    val routeId: String,
    val headsign: String,
    val fromStop: PlanPoint,
    val toStop: PlanPoint,
    val depart: Instant,
    val arrive: Instant,
    val stopCount: Int,
    val delay: Int?,
    val isLive: Boolean,
)

/** A single leg within a [Journey], either walking or riding transit. */
sealed class JourneyLeg {
    abstract val start: Instant
    abstract val end: Instant

    data class Walk(val leg: WalkLeg) : JourneyLeg() {
        override val start: Instant get() = leg.start
        override val end: Instant get() = leg.end
    }

    data class Ride(val leg: RideLeg) : JourneyLeg() {
        override val start: Instant get() = leg.depart
        override val end: Instant get() = leg.arrive
    }
}

/** Planned intermediate stopover with arrival, departure, and the leg index it follows. */
data class Stopover(
    val place: PlanPoint,
    val arrive: Instant,
    val leave: Instant,
    val afterLeg: Int,
) {
    /** Elapsed stay duration in seconds. */
    val durationSeconds: Double
        get() = secondsBetween(arrive, leave)
}

/** Map-ready polyline for a single walk or ride leg of a [Journey]. */
class JourneyPolyline(
    coordinates: List<Coordinate>,
    val routeId: String?,
) {
    val coordinates: List<Coordinate> = coordinates.toList()

    operator fun component1(): List<Coordinate> = coordinates
    operator fun component2(): String? = routeId

    fun copy(
        coordinates: List<Coordinate> = this.coordinates,
        routeId: String? = this.routeId,
    ): JourneyPolyline = JourneyPolyline(coordinates = coordinates, routeId = routeId)

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is JourneyPolyline) return false
        return coordinates == other.coordinates && routeId == other.routeId
    }

    override fun hashCode(): Int = 31 * coordinates.hashCode() + (routeId?.hashCode() ?: 0)

    override fun toString(): String = "JourneyPolyline(coordinates=$coordinates, routeId=$routeId)"
}

/** Complete planned itinerary composed of [legs] and optional [stopovers]. */
class Journey(
    legs: List<JourneyLeg>,
    stopovers: List<Stopover> = emptyList(),
) {
    val legs: List<JourneyLeg> = legs.toList()
    val stopovers: List<Stopover> = stopovers.toList()

    val id: String
        get() = rides.joinToString(">") { "${it.tripId}@${it.fromStop.stopId ?: ""}" } + "|${departure.epochSecond}"

    val departure: Instant
        get() = legs.firstOrNull()?.start ?: Instant.MIN

    val arrival: Instant
        get() = legs.lastOrNull()?.end ?: Instant.MIN

    val durationSeconds: Double
        get() = if (legs.isEmpty()) 0.0 else secondsBetween(departure, arrival)

    val rides: List<RideLeg>
        get() = legs.mapNotNull { (it as? JourneyLeg.Ride)?.leg }

    val transfers: Int
        get() = maxOf(0, rides.size - 1)

    val walkingMeters: Double
        get() = normalizeZero(legs.sumOf { (it as? JourneyLeg.Walk)?.leg?.meters ?: 0.0 })

    val usesLiveData: Boolean
        get() = rides.any { it.isLive }

    /**
     * Transfer slack times in seconds between consecutive transit rides, excluding stayovers
     * whose [Stopover.afterLeg] index separates independent legs.
     */
    val transferBuffersSeconds: List<Double>
        get() {
            val stopoverIndices = stopovers.mapTo(HashSet()) { it.afterLeg }
            val buffers = mutableListOf<Double>()
            var lastArrival: Instant? = null
            for (index in legs.indices) {
                when (val leg = legs[index]) {
                    is JourneyLeg.Ride -> {
                        if (lastArrival != null) {
                            buffers.add(secondsBetween(lastArrival, leg.leg.depart))
                        }
                        lastArrival = leg.leg.arrive
                    }
                    is JourneyLeg.Walk -> {
                        if (lastArrival != null) {
                            lastArrival = leg.leg.end
                        }
                    }
                }
                if (index in stopoverIndices) {
                    lastArrival = null
                }
            }
            return buffers
        }

    /** Produces map polylines for every leg of this journey using [schedule] trip shapes. */
    fun polylines(schedule: Schedule): List<JourneyPolyline> = legs.map { leg ->
        when (leg) {
            is JourneyLeg.Walk -> JourneyPolyline(
                coordinates = listOf(leg.leg.from.coordinate, leg.leg.to.coordinate),
                routeId = null,
            )
            is JourneyLeg.Ride -> JourneyPolyline(
                coordinates = schedule.shapeSegment(leg.leg.tripId, leg.leg.fromStop, leg.leg.toStop),
                routeId = leg.leg.routeId,
            )
        }
    }

    operator fun component1(): List<JourneyLeg> = legs
    operator fun component2(): List<Stopover> = stopovers

    fun copy(
        legs: List<JourneyLeg> = this.legs,
        stopovers: List<Stopover> = this.stopovers,
    ): Journey = Journey(legs = legs, stopovers = stopovers)

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Journey) return false
        return legs == other.legs && stopovers == other.stopovers
    }

    override fun hashCode(): Int = 31 * legs.hashCode() + stopovers.hashCode()

    override fun toString(): String = "Journey(legs=$legs, stopovers=$stopovers)"
}

/** Slices the shape polyline of [tripId] between [from] and [to], falling back to a straight line. */
fun Schedule.shapeSegment(tripId: String, from: PlanPoint, to: PlanPoint): List<Coordinate> {
    val trip = trips[tripId] ?: return listOf(from.coordinate, to.coordinate)
    val shape = shapes[trip.shapeId] ?: return listOf(from.coordinate, to.coordinate)
    if (shape.size < 2) return listOf(from.coordinate, to.coordinate)

    val start = Geometry.nearest(shape, from.coordinate).index
    val tail = shape.subList(start, shape.size)
    val end = start + Geometry.nearest(tail, to.coordinate).index
    if (end <= start) {
        return listOf(from.coordinate, to.coordinate)
    }

    val result = ArrayList<Coordinate>(end - start + 2)
    result.add(from.coordinate)
    result.addAll(shape.subList(start + 1, end + 1))
    result.add(to.coordinate)
    return result
}
