package dev.kosuke.routeline.core

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Result of projecting a point onto a polyline: distance in meters and segment start index. */
data class NearestPoint(
    val distance: Double,
    val index: Int,
)

/** Geographic and polyline geometry helpers (distances in meters). */
object Geometry {
    private const val EARTH_RADIUS_METERS = 6_371_000.0
    private const val METERS_PER_DEGREE = 111_320.0

    /** Great-circle haversine distance in meters between [from] and [to]. */
    fun distance(from: Coordinate, to: Coordinate): Double {
        val dLat = Math.toRadians(to.latitude - from.latitude)
        val dLon = Math.toRadians(to.longitude - from.longitude)
        val lat1 = Math.toRadians(from.latitude)
        val lat2 = Math.toRadians(to.latitude)
        val sinLat = sin(dLat * 0.5)
        val sinLon = sin(dLon * 0.5)
        val a = sinLat * sinLat + cos(lat1) * cos(lat2) * sinLon * sinLon
        val c = 2.0 * atan2(sqrt(a), sqrt(maxOf(0.0, 1.0 - a)))
        return EARTH_RADIUS_METERS * c
    }

    /** Nearest point distance and segment index on [on] to [to]. */
    fun nearest(on: List<Coordinate>, to: Coordinate): NearestPoint {
        val projection = projectOntoPolyline(on, to) ?: return NearestPoint(Double.MAX_VALUE, 0)
        return NearestPoint(projection.distance, projection.segmentIndex)
    }

    /** Shortest distance in meters from [from] to polyline [line]. */
    fun distanceToLine(from: Coordinate, line: List<Coordinate>): Double =
        nearest(line, from).distance

    /**
     * Traces up to [meters] forward along [on] starting from the projection of [from].
     * Returns `null` if [on] has fewer than 2 points or [meters] is not positive and finite.
     */
    fun pathAhead(on: List<Coordinate>, from: Coordinate, meters: Double): List<Coordinate>? {
        if (on.size < 2 || meters <= 0.0 || !meters.isFinite()) return null
        val projection = projectOntoPolyline(on, from) ?: return null

        val a = on[projection.segmentIndex]
        val b = on[projection.segmentIndex + 1]
        val start = interpolate(a, b, projection.t)

        val result = mutableListOf(start)
        var current = start
        var remaining = meters

        for (i in (projection.segmentIndex + 1) until on.size) {
            val target = on[i]
            val segLen = distance(current, target)
            if (segLen <= 0.0) continue
            if (segLen >= remaining) {
                val endPt = interpolate(current, target, remaining / segLen)
                if (endPt != result.last()) {
                    result.add(endPt)
                }
                return result
            }
            if (target != result.last()) {
                result.add(target)
            }
            remaining -= segLen
            current = target
        }

        return result
    }

    /** Returns the point located [atMeters] along polyline [on], clamping to endpoints. */
    fun point(on: List<Coordinate>, atMeters: Double): Coordinate {
        if (on.isEmpty()) return Coordinate(0.0, 0.0)
        if (on.size == 1 || atMeters.isNaN() || atMeters <= 0.0) return on.first()
        if (atMeters == Double.POSITIVE_INFINITY) return on.last()

        var traveled = 0.0
        for (i in 0 until on.size - 1) {
            val a = on[i]
            val b = on[i + 1]
            val segLen = distance(a, b)
            if (segLen > 0.0 && traveled + segLen >= atMeters) {
                return interpolate(a, b, (atMeters - traveled) / segLen)
            }
            traveled += segLen
        }
        return on.last()
    }

    private data class Projection(
        val distance: Double,
        val segmentIndex: Int,
        val t: Double,
    )

    private fun projectOntoPolyline(on: List<Coordinate>, to: Coordinate): Projection? {
        if (on.isEmpty() || !to.latitude.isFinite() || !to.longitude.isFinite()) return null
        if (on.size == 1) {
            val only = on[0]
            if (!only.latitude.isFinite() || !only.longitude.isFinite()) return null
            return Projection(distance = distance(to, only), segmentIndex = 0, t = 0.0)
        }

        val cosLat = cos(Math.toRadians(to.latitude))
        var bestDistSq = Double.MAX_VALUE
        var bestIndex = -1
        var bestT = 0.0

        for (i in 0 until on.size - 1) {
            val a = on[i]
            val b = on[i + 1]
            if (!a.latitude.isFinite() || !a.longitude.isFinite() ||
                !b.latitude.isFinite() || !b.longitude.isFinite()
            ) {
                continue
            }
            val ax = (a.longitude - to.longitude) * METERS_PER_DEGREE * cosLat
            val ay = (a.latitude - to.latitude) * METERS_PER_DEGREE
            val bx = (b.longitude - to.longitude) * METERS_PER_DEGREE * cosLat
            val by = (b.latitude - to.latitude) * METERS_PER_DEGREE

            val dx = bx - ax
            val dy = by - ay
            val lenSq = dx * dx + dy * dy
            val t = if (lenSq <= 0.0) 0.0 else (-(ax * dx + ay * dy) / lenSq).coerceIn(0.0, 1.0)
            val px = ax + t * dx
            val py = ay + t * dy
            val distSq = px * px + py * py
            if (distSq < bestDistSq) {
                bestDistSq = distSq
                bestIndex = i
                bestT = t
            }
        }

        if (bestIndex < 0) return null
        return Projection(distance = sqrt(bestDistSq), segmentIndex = bestIndex, t = bestT)
    }

    private fun interpolate(a: Coordinate, b: Coordinate, t: Double): Coordinate =
        Coordinate(
            latitude = a.latitude + t * (b.latitude - a.latitude),
            longitude = a.longitude + t * (b.longitude - a.longitude),
        )
}

/** Distance in meters from [of] to its scheduled trip's shape polyline, or `null` if unavailable. */
fun Schedule.distanceFromRoute(of: VehicleSample): Double? {
    val trip = trips[of.tripId] ?: return null
    val shape = shapes[trip.shapeId] ?: return null
    if (shape.isEmpty()) return null
    return Geometry.distanceToLine(Coordinate(of.latitude, of.longitude), shape)
}

/**
 * Projects [seconds] of forward movement along [of]'s trip shape when the vehicle is moving
 * (`speed > 0.5` m/s), the shape has >1 point, and the vehicle is within 60 m of the route.
 */
fun Schedule.pathAhead(of: VehicleSample, seconds: Double): List<Coordinate>? {
    val speed = of.speed ?: return null
    if (!speed.isFinite() || !seconds.isFinite() || speed <= 0.5 || seconds <= 0.0) return null
    val trip = trips[of.tripId] ?: return null
    val shape = shapes[trip.shapeId] ?: return null
    if (shape.size <= 1) return null
    val position = Coordinate(of.latitude, of.longitude)
    if (Geometry.distanceToLine(position, shape) >= 60.0) return null
    return Geometry.pathAhead(shape, position, speed * seconds)
}
