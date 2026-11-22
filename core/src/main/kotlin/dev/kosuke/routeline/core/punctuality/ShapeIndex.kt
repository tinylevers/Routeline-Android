package dev.kosuke.routeline.core

import kotlin.math.cos
import kotlin.math.sqrt

/**
 * Cumulative-distance index over a route shape polyline enabling fast monotonic projections
 * onto a slice of segments.
 */
class ShapeIndex(points: List<Coordinate>) {
    /** Immutable copy of the shape points indexed by this instance. */
    val points: List<Coordinate> = points.toList()

    /** Result of projecting a coordinate onto the shape polyline. */
    data class Projection(
        val along: Double,
        val offset: Double,
        val segment: Int,
    )

    val cumulative: List<Double>
    val length: Double

    init {
        if (this.points.isEmpty()) {
            cumulative = emptyList()
            length = 0.0
        } else {
            val dists = ArrayList<Double>(this.points.size)
            dists.add(0.0)
            var running = 0.0
            for (i in 1 until this.points.size) {
                val prev = this.points[i - 1]
                val curr = this.points[i]
                val seg = if (isFiniteCoord(prev) && isFiniteCoord(curr)) {
                    val d = Geometry.distance(prev, curr)
                    if (d.isFinite()) d else 0.0
                } else {
                    0.0
                }
                running += seg
                dists.add(running)
            }
            cumulative = dists
            length = running
        }
    }

    /**
     * Projects [point] onto segments `first..last` (clamped safely to `0..points.size - 2`),
     * returning `null` if the shape has fewer than 2 points or coordinates are non-finite.
     */
    fun project(point: Coordinate, first: Int = 0, last: Int? = null): Projection? {
        if (points.size < 2 || !isFiniteCoord(point)) return null
        val maxSeg = points.size - 2
        val startSeg = first.coerceIn(0, maxSeg)
        val endSeg = (last ?: maxSeg).coerceIn(0, maxSeg)
        if (endSeg < startSeg) return null

        val cosLat = cos(Math.toRadians(point.latitude))
        var bestDistSq = Double.MAX_VALUE
        var bestSeg = startSeg
        var bestT = 0.0

        for (i in startSeg..endSeg) {
            val a = points[i]
            val b = points[i + 1]
            if (!isFiniteCoord(a) || !isFiniteCoord(b)) continue

            val ax = (a.longitude - point.longitude) * METERS_PER_DEGREE * cosLat
            val ay = (a.latitude - point.latitude) * METERS_PER_DEGREE
            val bx = (b.longitude - point.longitude) * METERS_PER_DEGREE * cosLat
            val by = (b.latitude - point.latitude) * METERS_PER_DEGREE

            val dx = bx - ax
            val dy = by - ay
            val lenSq = dx * dx + dy * dy
            val t = if (lenSq <= 0.0) 0.0 else (-(ax * dx + ay * dy) / lenSq).coerceIn(0.0, 1.0)
            val px = ax + t * dx
            val py = ay + t * dy
            val distSq = px * px + py * py
            if (distSq.isFinite() && distSq < bestDistSq) {
                bestDistSq = distSq
                bestSeg = i
                bestT = t
            }
        }

        if (bestDistSq == Double.MAX_VALUE) return null
        val segLength = cumulative[bestSeg + 1] - cumulative[bestSeg]
        val along = cumulative[bestSeg] + bestT * segLength
        return Projection(along = along, offset = sqrt(bestDistSq), segment = bestSeg)
    }

    private companion object {
        const val METERS_PER_DEGREE = 111_320.0

        fun isFiniteCoord(coord: Coordinate): Boolean =
            coord.latitude.isFinite() && coord.longitude.isFinite()
    }
}
