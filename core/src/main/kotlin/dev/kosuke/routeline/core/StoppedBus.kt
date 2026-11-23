package dev.kosuke.routeline.core

import kotlin.math.min

/**
 * Heuristics for estimating whether a currently standing bus has just pulled into a stop
 * and will likely depart soon, plus forward creep distance along its route shape.
 */
object StoppedBus {
    const val STANDING_SPEED: Double = 0.5
    const val SAME_PLACE: Double = 15.0
    const val LONGEST_GAP_SECONDS: Double = 75.0
    const val MAX_CREEP: Double = 350.0

    /**
     * Returns true when [current] reports a standing vehicle (`speed < 0.5` m/s) on an active trip
     * whose [previous] sample (within [LONGEST_GAP_SECONDS]) was either moving or at least
     * [SAME_PLACE] meters away.
     */
    fun isProbablyLeaving(previous: VehicleSample?, current: VehicleSample): Boolean {
        if (previous == null) return false
        if (previous.tripId.isBlank() || current.tripId.isBlank()) return false

        val currentSpeed = current.speed ?: return false
        if (!currentSpeed.isFinite() || currentSpeed < 0.0 || currentSpeed >= STANDING_SPEED) return false

        val prevTime = previous.timestamp
        val curTime = current.timestamp
        if (prevTime != null && curTime != null) {
            val gap = secondsBetween(prevTime, curTime)
            if (!gap.isFinite() || gap < 0.0 || gap > LONGEST_GAP_SECONDS) return false
        }

        val prevSpeed = previous.speed ?: 0.0
        if (prevSpeed.isFinite() && prevSpeed >= STANDING_SPEED) return true

        val moved = Geometry.distance(
            Coordinate(previous.latitude, previous.longitude),
            Coordinate(current.latitude, current.longitude),
        )
        return moved.isFinite() && moved >= SAME_PLACE
    }

    /**
     * Empirical forward distance in meters a bus that just stopped has typically traveled
     * [afterSeconds] after its standing report, capped at [MAX_CREEP].
     */
    fun creepDistance(afterSeconds: Double): Double {
        if (!afterSeconds.isFinite() || afterSeconds < 10.0) return 0.0
        return when {
            afterSeconds < 30.0 -> 75.0 * (afterSeconds - 10.0) / 20.0
            afterSeconds < 60.0 -> 75.0 + 170.0 * (afterSeconds - 30.0) / 30.0
            else -> min(MAX_CREEP, 245.0 + 5.0 * (afterSeconds - 60.0))
        }
    }
}

/**
 * Traces up to [meters] forward along [vehicle]'s scheduled trip shape when the vehicle is
 * within [maxDistanceFromRoute] meters of the route polyline.
 */
fun Schedule.pathAhead(
    vehicle: VehicleSample,
    meters: Double,
    maxDistanceFromRoute: Double = 60.0,
): List<Coordinate>? {
    if (!meters.isFinite() || meters <= 0.0) return null
    val trip = trips[vehicle.tripId] ?: return null
    val shape = shapes[trip.shapeId] ?: return null
    if (shape.size <= 1) return null
    val point = Coordinate(vehicle.latitude, vehicle.longitude)
    if (Geometry.distanceToLine(point, shape) >= maxDistanceFromRoute) return null
    return Geometry.pathAhead(shape, point, meters)
}
