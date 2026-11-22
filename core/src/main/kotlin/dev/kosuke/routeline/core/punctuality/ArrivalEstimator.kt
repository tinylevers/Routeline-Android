package dev.kosuke.routeline.core

import java.time.Duration
import java.time.Instant
import kotlin.math.abs
import kotlin.math.roundToLong

/** Timestamped GPS position sample used for retrospective stop-arrival estimation. */
data class PositionSample(
    val time: Instant,
    val coordinate: Coordinate,
)

/** Estimated actual stop arrival time paired with its scheduled timetable time. */
data class ArrivalObservation(
    val tripId: String,
    val serviceDate: ServiceDate,
    val stopId: String,
    val sequence: Int,
    val scheduled: Instant,
    val actual: Instant,
) {
    /** Observed delay in seconds (`actual - scheduled`; positive means late). */
    val delay: Double
        get() = secondsBetween(scheduled, actual)
}

/**
 * Reconstructs actual stop-arrival times from a trip's recorded GPS breadcrumbs
 * by projecting samples monotonically onto the trip's route shape.
 */
class ArrivalEstimator(val schedule: Schedule) {
    private val shapeCache = HashMap<String, ShapeIndex?>()

    private data class TrackPoint(
        val time: Instant,
        val along: Double,
    )

    /** Returns a cached [ShapeIndex] for [forTrip]'s `shapeId`, or `null` if unavailable. */
    fun shape(forTrip: Trip): ShapeIndex? {
        if (forTrip.shapeId.isEmpty()) return null
        synchronized(shapeCache) {
            if (shapeCache.containsKey(forTrip.shapeId)) {
                return shapeCache[forTrip.shapeId]
            }
            val coords = schedule.shapes[forTrip.shapeId]
            val built = if (coords != null && coords.size >= 2) ShapeIndex(coords) else null
            shapeCache[forTrip.shapeId] = built
            return built
        }
    }

    /** Estimates stop arrival observations for [tripId] on [serviceDate] from [samples]. */
    fun observations(
        tripId: String,
        serviceDate: ServiceDate,
        samples: List<PositionSample>,
    ): List<ArrivalObservation> {
        if (samples.size < 2) return emptyList()
        val validDate = ServiceDate.parseValid(serviceDate.value) ?: return emptyList()
        val trip = schedule.trips[tripId] ?: return emptyList()
        val stopTimes = schedule.stopTimes[tripId] ?: return emptyList()
        if (stopTimes.isEmpty()) return emptyList()
        val shapeIndex = shape(trip) ?: return emptyList()

        val sortedSamples = samples.sortedBy { it.time }
        val track = ArrayList<TrackPoint>(sortedSamples.size)
        var lastAlong = Double.NEGATIVE_INFINITY

        for (sample in sortedSamples) {
            val proj = shapeIndex.project(sample.coordinate) ?: continue
            if (proj.offset > MAX_OFFSET) continue
            if (proj.along < lastAlong - BACKWARDS_JUMP_TOLERANCE) continue

            val monotonicAlong = if (track.isEmpty()) proj.along else maxOf(track.last().along, proj.along)
            track.add(TrackPoint(time = sample.time, along = monotonicAlong))
            lastAlong = monotonicAlong
        }

        if (track.size < 2) return emptyList()

        val origin = validDate.timeOrigin(schedule.timeZone)
        val observations = ArrayList<ArrivalObservation>(stopTimes.size)
        var searchFrom = 0
        var lastStopSegment = 0

        for (st in stopTimes) {
            val stop = schedule.stops[st.stopId] ?: continue
            val stopProj = shapeIndex.project(
                Coordinate(stop.latitude, stop.longitude),
                first = lastStopSegment,
            ) ?: continue
            if (stopProj.offset > STOP_MAX_OFFSET) continue
            lastStopSegment = stopProj.segment

            val targetAlong = stopProj.along - ARRIVAL_TOLERANCE
            for (i in searchFrom until track.size - 1) {
                val a = track[i]
                val b = track[i + 1]
                if (a.along > targetAlong) break
                if (b.along < targetAlong) continue

                val gap = secondsBetween(a.time, b.time)
                if (gap.isFinite() && gap >= 0.0 && gap <= MAX_GAP_SECONDS) {
                    val span = b.along - a.along
                    val fraction = if (span <= 0.0) 0.0 else ((targetAlong - a.along) / span).coerceIn(0.0, 1.0)
                    val maxNanos = Duration.between(a.time, b.time).toNanos().coerceAtLeast(0L)
                    val offsetNanos = (fraction * maxNanos.toDouble()).roundToLong().coerceIn(0L, maxNanos)
                    val actual = a.time.plusNanos(offsetNanos)
                    val scheduled = origin.plusSeconds(st.arrival.toLong())
                    val delay = secondsBetween(scheduled, actual)
                    if (delay.isFinite() && abs(delay) <= MAX_ABS_DELAY_SECONDS) {
                        observations.add(
                            ArrivalObservation(
                                tripId = tripId,
                                serviceDate = serviceDate,
                                stopId = st.stopId,
                                sequence = st.sequence,
                                scheduled = scheduled,
                                actual = actual,
                            ),
                        )
                    }
                }
                searchFrom = i
                break
            }
        }

        return observations
    }

    companion object {
        const val MAX_OFFSET: Double = 80.0
        const val MAX_GAP_SECONDS: Double = 75.0
        const val ARRIVAL_TOLERANCE: Double = 12.0
        private const val BACKWARDS_JUMP_TOLERANCE: Double = 40.0
        private const val STOP_MAX_OFFSET: Double = 120.0
        private const val MAX_ABS_DELAY_SECONDS: Double = 3.0 * 3_600.0
    }
}
