package dev.kosuke.routeline.map

import dev.kosuke.routeline.core.Coordinate
import dev.kosuke.routeline.core.Geometry
import dev.kosuke.routeline.core.Schedule
import dev.kosuke.routeline.core.StoppedBus
import dev.kosuke.routeline.core.VehicleSample
import dev.kosuke.routeline.core.pathAhead
import dev.kosuke.routeline.support.safeSecondsBetween
import java.time.Instant

/** Current rendered position and dead-reckoning status of a single bus on the map. */
data class DrawnBus(
    val vehicle: VehicleSample,
    val coordinate: Coordinate,
    val bearing: Double?,
    val estimated: Boolean,
)

/** Frame snapshot returned by [BusAnimator.positions], indicating whether animation has settled. */
data class BusAnimationFrame(
    val list: List<DrawnBus>,
    val finished: Boolean,
)

/**
 * Animates live vehicles between GTFS-Realtime reports by dead-reckoning along the trip's shape
 * polyline (for moving buses and buses about to depart a stop) and smoothly blending across updates.
 */
class BusAnimator {
    private class TrackedBus(
        var sample: VehicleSample,
        var receivedAtSeconds: Double,
        var reportAgeAtReceipt: Double,
        var limitSeconds: Double,
        var path: List<Coordinate>?,
        var isLeavingStop: Boolean,
        var blendFrom: Coordinate?,
        var blendStartSeconds: Double,
        var hadSchedule: Boolean,
        var scheduleVersion: String?,
        var builtWithEstimate: Boolean,
    )

    private val tracked = LinkedHashMap<String, TrackedBus>()
    private var estimateEnabled: Boolean = true
    private var smoothEnabled: Boolean = true

    @Synchronized
    fun update(
        vehicles: List<VehicleSample>,
        schedule: Schedule?,
        estimate: Boolean,
        smooth: Boolean,
        nowSeconds: Double,
        wall: Instant = Instant.now(),
    ) {
        val safeNow = if (nowSeconds.isFinite()) nowSeconds else 0.0
        val currentDrawn = if (tracked.isNotEmpty()) {
            positionsInternal(safeNow).list.associateBy({ it.vehicle.id }, { it.coordinate })
        } else {
            emptyMap()
        }

        estimateEnabled = estimate
        smoothEnabled = smooth
        val hasSchedule = schedule != null
        val scheduleVersion = schedule?.feedVersion

        val nextTracked = LinkedHashMap<String, TrackedBus>(vehicles.size)
        for (vehicle in vehicles) {
            val id = vehicle.id
            val existing = tracked[id]
            val prevSample = existing?.sample
            val isSameReport = prevSample != null &&
                prevSample.timestamp == vehicle.timestamp &&
                prevSample.latitude == vehicle.latitude &&
                prevSample.longitude == vehicle.longitude &&
                prevSample.tripId == vehicle.tripId

            val canReuse = isSameReport &&
                existing.hadSchedule == hasSchedule &&
                existing.scheduleVersion == scheduleVersion &&
                existing.builtWithEstimate == estimate

            if (canReuse) {
                nextTracked[id] = existing
                continue
            }

            val reportAge = vehicle.timestamp?.let { ts ->
                safeSecondsBetween(ts, wall).takeIf { it.isFinite() }?.coerceAtLeast(0.0)
            } ?: 0.0
            val limit = extrapolationLimit(reportAge)

            val speed = vehicle.speed ?: 0.0
            val moving = speed.isFinite() && speed >= StoppedBus.STANDING_SPEED
            val leaving = if (isSameReport) {
                existing.isLeavingStop
            } else {
                !moving && StoppedBus.isProbablyLeaving(prevSample, vehicle)
            }

            val path: List<Coordinate>? = if (estimate && schedule != null) {
                when {
                    moving -> schedule.pathAhead(of = vehicle, seconds = limit)
                    leaving -> schedule.pathAhead(vehicle = vehicle, meters = StoppedBus.MAX_CREEP)
                    else -> null
                }
            } else {
                null
            }

            val receivedAt = if (isSameReport) existing.receivedAtSeconds else safeNow
            val ageAtReceipt = if (isSameReport) existing.reportAgeAtReceipt else reportAge
            val totalAgeNow = ageAtReceipt + (safeNow - receivedAt).coerceAtLeast(0.0)

            val targetAtReceipt = extrapolateCoordinate(
                sample = vehicle,
                path = path,
                isLeavingStop = leaving,
                totalAge = totalAgeNow,
                limitSeconds = limit,
                estimate = estimate,
            ).first

            val prevDrawn = currentDrawn[id]
            val blendFrom = if (!isSameReport && smooth && prevDrawn != null) {
                val jump = Geometry.distance(prevDrawn, targetAtReceipt)
                if (jump.isFinite() && jump > 0.5 && jump <= MAX_BLEND_DISTANCE_METERS) {
                    prevDrawn
                } else {
                    null
                }
            } else if (isSameReport) {
                existing.blendFrom
            } else {
                null
            }

            nextTracked[id] = TrackedBus(
                sample = vehicle,
                receivedAtSeconds = receivedAt,
                reportAgeAtReceipt = ageAtReceipt,
                limitSeconds = limit,
                path = path,
                isLeavingStop = leaving,
                blendFrom = blendFrom,
                blendStartSeconds = if (isSameReport) existing.blendStartSeconds else safeNow,
                hadSchedule = hasSchedule,
                scheduleVersion = scheduleVersion,
                builtWithEstimate = estimate,
            )
        }

        tracked.clear()
        tracked.putAll(nextTracked)
    }

    @Synchronized
    fun positions(nowSeconds: Double): BusAnimationFrame = positionsInternal(nowSeconds)

    private fun positionsInternal(nowSeconds: Double): BusAnimationFrame {
        if (tracked.isEmpty()) return BusAnimationFrame(emptyList(), finished = true)

        val result = ArrayList<DrawnBus>(tracked.size)
        var allFinished = true

        for (bus in tracked.values) {
            val safeNow = if (nowSeconds.isFinite()) nowSeconds else bus.receivedAtSeconds
            val elapsed = (safeNow - bus.receivedAtSeconds).takeIf { it.isFinite() }?.coerceAtLeast(0.0) ?: 0.0
            val totalAge = bus.reportAgeAtReceipt + elapsed

            val (extrapolated, estimated, stillExtrapolating) = extrapolateCoordinate(
                sample = bus.sample,
                path = bus.path,
                isLeavingStop = bus.isLeavingStop,
                totalAge = totalAge,
                limitSeconds = bus.limitSeconds,
                estimate = estimateEnabled,
            )

            var coord = extrapolated
            var stillBlending = false
            val from = bus.blendFrom
            if (smoothEnabled && from != null) {
                val blendElapsed = safeNow - bus.blendStartSeconds
                if (blendElapsed.isFinite() && blendElapsed >= 0.0 && blendElapsed < BLEND_DURATION_SECONDS) {
                    val u = (blendElapsed / BLEND_DURATION_SECONDS).coerceIn(0.0, 1.0)
                    val ease = u * u * (3.0 - 2.0 * u)
                    coord = Coordinate(
                        latitude = from.latitude + ease * (extrapolated.latitude - from.latitude),
                        longitude = from.longitude + ease * (extrapolated.longitude - from.longitude),
                    )
                    stillBlending = true
                }
            }

            if (stillExtrapolating || stillBlending) {
                allFinished = false
            }

            result.add(
                DrawnBus(
                    vehicle = bus.sample,
                    coordinate = coord,
                    bearing = bus.sample.bearing,
                    estimated = estimated,
                ),
            )
        }

        return BusAnimationFrame(list = result, finished = allFinished)
    }

    private fun extrapolateCoordinate(
        sample: VehicleSample,
        path: List<Coordinate>?,
        isLeavingStop: Boolean,
        totalAge: Double,
        limitSeconds: Double,
        estimate: Boolean,
    ): Triple<Coordinate, Boolean, Boolean> {
        val rawCoord = Coordinate(sample.latitude, sample.longitude)
        if (!estimate || path == null || path.size < 2 || !totalAge.isFinite()) {
            return Triple(rawCoord, false, false)
        }

        val speed = sample.speed ?: 0.0
        val cappedAge = totalAge.coerceIn(0.0, limitSeconds)
        return when {
            speed.isFinite() && speed >= StoppedBus.STANDING_SPEED -> {
                val dist = speed * cappedAge
                val pt = Geometry.point(path, dist)
                Triple(pt, dist > 1.0, totalAge < limitSeconds)
            }
            isLeavingStop -> {
                val dist = StoppedBus.creepDistance(cappedAge)
                val pt = Geometry.point(path, dist)
                Triple(pt, dist > 1.0, totalAge < limitSeconds)
            }
            else -> Triple(rawCoord, false, false)
        }
    }

    companion object {
        const val MAX_EXTRAPOLATION_SECONDS: Double = 50.0
        private const val MAX_EXTENDED_LIMIT_SECONDS: Double = 120.0
        private const val HEADROOM_SECONDS: Double = 25.0
        private const val BLEND_DURATION_SECONDS: Double = 2.0
        private const val MAX_BLEND_DISTANCE_METERS: Double = 800.0

        /**
         * Returns the maximum dead-reckoning horizon in seconds from the vehicle's report timestamp,
         * granting older arriving reports at least [HEADROOM_SECONDS] of forward motion up to 120s.
         */
        fun extrapolationLimit(reportAgeSeconds: Double): Double {
            if (!reportAgeSeconds.isFinite() || reportAgeSeconds <= 0.0) {
                return MAX_EXTRAPOLATION_SECONDS
            }
            return maxOf(
                MAX_EXTRAPOLATION_SECONDS,
                minOf(MAX_EXTENDED_LIMIT_SECONDS, reportAgeSeconds + HEADROOM_SECONDS),
            )
        }
    }
}
