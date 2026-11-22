package dev.kosuke.routeline.core

import java.time.Instant
import kotlin.math.abs

/** Measured schedule deviation for a single active vehicle. */
data class BusDelay(
    val vehicleId: String,
    val seconds: Double,
    val headsign: String = "",
    val directionName: String = "",
)

/** Summary counts of active vehicles grouped by schedule adherence. */
data class FleetCounts(
    val total: Int = 0,
    val late: Int = 0,
    val onTime: Int = 0,
    val early: Int = 0,
)

/** Live fleet summary and delay breakdown for a single route. */
data class RouteStatus(
    val routeId: String,
    val buses: Int,
    val measured: Int,
    val averageDelay: Double?,
    val worstDelay: Double?,
    val lateBuses: Int,
    val earlyBuses: Int,
    val busDelays: List<BusDelay>,
) {
    val id: String get() = routeId

    val lateVehicleIds: List<String>
        get() = busDelays
            .filter { it.seconds.isFinite() && it.seconds > ServiceStatusBuilder.LATE_THRESHOLD }
            .map { it.vehicleId }

    val earlyVehicleIds: List<String>
        get() = busDelays
            .filter { it.seconds.isFinite() && it.seconds < ServiceStatusBuilder.EARLY_THRESHOLD }
            .map { it.vehicleId }
}

/** Scheduled trip currently in progress with no reporting live vehicle. */
data class SilentTrip(
    val tripId: String,
    val routeId: String,
    val headsign: String,
    val serviceDate: ServiceDate,
    val scheduledStart: Instant,
    val scheduledEnd: Instant,
) {
    val id: String get() = "$tripId@${serviceDate.value}"
}

/** Network-wide live service health snapshot. */
data class ServiceStatus(
    val routes: List<RouteStatus>,
    val cancelledTrips: List<TripPrediction>,
    val skippedStops: Int,
    val silentTrips: List<SilentTrip>,
    val busesOnRoad: Int,
)

/** Aggregates realtime vehicles and trip updates into a [ServiceStatus] snapshot. */
object ServiceStatusBuilder {
    const val LATE_THRESHOLD: Double = 300.0
    const val EARLY_THRESHOLD: Double = -120.0
    private const val NEXT_STOP_GRACE_SECONDS: Long = 60L
    private const val MAX_PLAUSIBLE_DELAY_SECONDS: Double = 3.0 * 3_600.0
    private const val SILENT_TRIP_INSET_SECONDS: Int = 120

    private class RouteAccumulator {
        var buses: Int = 0
        val busDelays = mutableListOf<BusDelay>()
    }

    /** Builds a full [ServiceStatus] summary at [now]. */
    fun build(
        schedule: Schedule,
        predictions: List<TripPrediction>,
        vehicles: List<VehicleSample>,
        now: Instant,
    ): ServiceStatus {
        val predictionsByTrip = HashMap<String, TripPrediction>(predictions.size)
        val cancelledTrips = mutableListOf<TripPrediction>()
        val cancelledTripIds = HashSet<String>()
        var skippedStops = 0

        for (prediction in predictions) {
            if (prediction.tripId.isNotEmpty()) {
                predictionsByTrip.putIfAbsent(prediction.tripId, prediction)
            }
            if (isCancelledRelationship(prediction.scheduleRelationship)) {
                cancelledTrips.add(prediction)
                if (prediction.tripId.isNotEmpty()) {
                    cancelledTripIds.add(prediction.tripId)
                }
            } else {
                skippedStops += prediction.stops.count { isSkippedStop(it) }
            }
        }

        val routeAcc = HashMap<String, RouteAccumulator>()
        val coveredTripIds = HashSet<String>(vehicles.size)

        for (vehicle in vehicles) {
            if (vehicle.tripId.isEmpty()) continue
            coveredTripIds.add(vehicle.tripId)

            val trip = schedule.trips[vehicle.tripId]
            val routeId = trip?.routeId ?: vehicle.routeId
            if (routeId.isEmpty()) continue

            val acc = routeAcc.getOrPut(routeId) { RouteAccumulator() }
            acc.buses++

            val prediction = predictionsByTrip[vehicle.tripId]
            val measuredDelay = if (prediction != null) {
                delay(vehicle, prediction, schedule, now)
            } else {
                null
            }
            if (measuredDelay != null && measuredDelay.isFinite()) {
                acc.busDelays.add(
                    BusDelay(
                        vehicleId = vehicle.id,
                        seconds = measuredDelay,
                        headsign = trip?.headsign ?: "",
                        directionName = trip?.directionName ?: "",
                    ),
                )
            }
        }

        fun sortOrder(routeId: String): Int =
            schedule.routes[routeId]?.sortOrder ?: Int.MAX_VALUE

        val routes = routeAcc.entries
            .map { (routeId, acc) ->
                val delays = acc.busDelays
                val average = if (delays.isEmpty()) null else delays.sumOf { it.seconds } / delays.size
                val worst = delays.maxOfOrNull { it.seconds }
                RouteStatus(
                    routeId = routeId,
                    buses = acc.buses,
                    measured = delays.size,
                    averageDelay = average,
                    worstDelay = worst,
                    lateBuses = delays.count { it.seconds > LATE_THRESHOLD },
                    earlyBuses = delays.count { it.seconds < EARLY_THRESHOLD },
                    busDelays = delays,
                )
            }
            .sortedWith(compareBy<RouteStatus> { sortOrder(it.routeId) }.thenBy { it.routeId })

        val silentTrips = schedule.scheduledTrips(now, inset = SILENT_TRIP_INSET_SECONDS)
            .mapNotNull { match ->
                if (match.trip.id in coveredTripIds || match.trip.id in cancelledTripIds) {
                    return@mapNotNull null
                }
                val times = schedule.stopTimes[match.trip.id] ?: return@mapNotNull null
                if (times.isEmpty()) return@mapNotNull null
                val origin = match.serviceDate.timeOrigin(schedule.timeZone)
                SilentTrip(
                    tripId = match.trip.id,
                    routeId = match.trip.routeId,
                    headsign = match.trip.headsign,
                    serviceDate = match.serviceDate,
                    scheduledStart = origin.plusSeconds(times.first().arrival.toLong()),
                    scheduledEnd = origin.plusSeconds(times.last().departure.toLong()),
                )
            }
            .sortedWith(
                compareBy<SilentTrip> { it.scheduledStart }
                    .thenBy { sortOrder(it.routeId) }
                    .thenBy { it.routeId }
                    .thenBy { it.tripId },
            )

        return ServiceStatus(
            routes = routes,
            cancelledTrips = cancelledTrips,
            skippedStops = skippedStops,
            silentTrips = silentTrips,
            busesOnRoad = routes.sumOf { it.buses },
        )
    }

    /**
     * Measures [vehicle]'s delay at its next predicted stop (`>= now - 60s`) against the
     * scheduled arrival on its active service date, returning `null` if unavailable or implausible.
     */
    fun delay(
        vehicle: VehicleSample,
        prediction: TripPrediction,
        schedule: Schedule,
        now: Instant,
    ): Double? {
        if (vehicle.tripId.isEmpty()) return null
        val serviceDate = schedule.serviceDate(vehicle.tripId, now) ?: return null
        val cutoff = safeMinusSeconds(now, NEXT_STOP_GRACE_SECONDS)

        for (stopPred in prediction.stops) {
            if (isSkippedStop(stopPred)) continue
            val predicted = stopPred.arrival ?: stopPred.departure ?: continue
            if (predicted.isBefore(cutoff)) continue
            val seq = stopPred.sequence ?: continue
            val scheduled = schedule.scheduledArrival(vehicle.tripId, seq, serviceDate) ?: continue
            val seconds = secondsBetween(scheduled, predicted)
            if (!seconds.isFinite()) return null
            return if (abs(seconds) < MAX_PLAUSIBLE_DELAY_SECONDS) seconds else null
        }
        return null
    }

    /** Counts active vehicles (optionally filtered by route, direction, and headsign) by delay bucket. */
    fun fleetCounts(
        schedule: Schedule,
        vehicles: List<VehicleSample>,
        vehicleDelays: Map<String, Double>,
        routeId: String? = null,
        directionId: Int? = null,
        headsign: String? = null,
    ): FleetCounts {
        var total = 0
        var late = 0
        var onTime = 0
        var early = 0

        for (vehicle in vehicles) {
            if (vehicle.tripId.isEmpty()) continue
            val trip = schedule.trips[vehicle.tripId]
            val resolvedRoute = trip?.routeId ?: vehicle.routeId
            if (routeId != null && resolvedRoute != routeId) continue
            val resolvedDir = trip?.directionId ?: vehicle.directionId
            if (directionId != null && resolvedDir != directionId) continue
            if (headsign != null && trip?.headsign != headsign) continue

            total++
            val d = vehicleDelays[vehicle.id]
            if (d != null && d.isFinite()) {
                when {
                    d > LATE_THRESHOLD -> late++
                    d < EARLY_THRESHOLD -> early++
                    else -> onTime++
                }
            }
        }

        return FleetCounts(total = total, late = late, onTime = onTime, early = early)
    }
}
