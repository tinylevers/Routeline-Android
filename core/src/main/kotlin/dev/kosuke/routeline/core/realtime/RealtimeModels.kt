package dev.kosuke.routeline.core

import java.time.Instant

/** Decoded GTFS-Realtime vehicle position sample. */
data class VehicleSample(
    val entityId: String,
    val vehicleId: String,
    val label: String,
    val tripId: String,
    val routeId: String,
    val directionId: Int?,
    val startDate: String,
    val latitude: Double,
    val longitude: Double,
    val bearing: Double?,
    val speed: Double?,
    val timestamp: Instant?,
    val currentStopSequence: Int?,
    val stopId: String,
) {
    /** Stable vehicle identifier falling back to [entityId] when `vehicle.id` is empty. */
    val id: String get() = vehicleId.ifEmpty { entityId }
}

/** Predicted arrival/departure update for a single stop on a trip. */
data class StopPrediction(
    val sequence: Int?,
    val stopId: String,
    val arrival: Instant?,
    val departure: Instant?,
    val arrivalDelay: Int?,
    val departureDelay: Int?,
    val scheduleRelationship: String = "",
    val skipped: Boolean,
) {
    /** Positional compatibility constructor matching `(stopId, sequence, arrival, departure, arrivalDelay, departureDelay, skipped)`. */
    constructor(
        stopId: String,
        sequence: Int?,
        arrival: Instant?,
        departure: Instant?,
        arrivalDelay: Int?,
        departureDelay: Int?,
        skipped: Boolean,
    ) : this(
        sequence = sequence,
        stopId = stopId,
        arrival = arrival,
        departure = departure,
        arrivalDelay = arrivalDelay,
        departureDelay = departureDelay,
        scheduleRelationship = "",
        skipped = skipped,
    )
}

/** Decoded GTFS-Realtime trip update containing per-stop predictions. */
data class TripPrediction(
    val entityId: String,
    val tripId: String,
    val routeId: String,
    val directionId: Int?,
    val startDate: String,
    val startTime: String = "",
    val scheduleRelationship: String,
    val vehicleId: String,
    val timestamp: Instant?,
    val delay: Int? = null,
    val stops: List<StopPrediction>,
)

/** True when the trip does not run: cancelled, or taken out altogether. */
val TripPrediction.isCancelled: Boolean get() = isCancelledRelationship(scheduleRelationship)

/** Inclusive active time range for a [ServiceAlert]. */
data class AlertPeriod(
    val start: Instant? = null,
    val end: Instant? = null,
) {
    operator fun contains(moment: Instant): Boolean {
        if (start != null && moment.isBefore(start)) return false
        if (end != null && moment.isAfter(end)) return false
        return true
    }
}

/** Decoded GTFS-Realtime service alert. */
data class ServiceAlert(
    val entityId: String,
    val header: String,
    val detail: String,
    val cause: String = "",
    val effect: String,
    val url: String?,
    val activePeriods: List<AlertPeriod>,
    val routeIds: List<String>,
    val stopIds: List<String>,
) {
    /** Stable entity identifier matching [entityId]. */
    val id: String get() = entityId

    /** Alias for [activePeriods] retained for compatibility. */
    val periods: List<AlertPeriod> get() = activePeriods

    /** True if no periods are specified or [at] falls inside at least one period. */
    fun isActive(at: Instant): Boolean =
        activePeriods.isEmpty() || activePeriods.any { at in it }

    /** True if not currently active and at least one valid period starts strictly after [at]. */
    fun isUpcoming(at: Instant): Boolean =
        !isActive(at) && activePeriods.any { period ->
            val start = period.start ?: return@any false
            start.isAfter(at) && (period.end == null || !period.end.isBefore(start))
        }
}

/** Complete decoded snapshot of a GTFS-Realtime feed response. */
data class RealtimeSnapshot(
    val feedTimestamp: Instant?,
    val serverDate: Instant? = null,
    val vehicles: List<VehicleSample>,
    val predictions: List<TripPrediction>,
    val alerts: List<ServiceAlert>,
)
