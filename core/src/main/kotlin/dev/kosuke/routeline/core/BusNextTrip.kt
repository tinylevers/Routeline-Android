package dev.kosuke.routeline.core

import java.time.Instant

/** Next upcoming trip assigned to a bus in GTFS-Realtime trip updates. */
data class NextTrip(
    val tripId: String,
    val routeId: String,
    val headsign: String,
    val directionName: String,
    val firstStopId: String,
    val departure: Instant,
)

/** Matches a vehicle to its earliest upcoming assigned trip from realtime predictions. */
object BusNextTrip {
    private const val DEPARTURE_GRACE_SECONDS: Long = 120L

    /** Batch version indexing [predictions] by `vehicleId` once (`O(P + V)` instead of `O(V * P)`). */
    fun ofAll(
        vehicles: List<VehicleSample>,
        predictions: List<TripPrediction>,
        schedule: Schedule,
        now: Instant,
    ): Map<String, NextTrip> {
        if (vehicles.isEmpty() || predictions.isEmpty()) return emptyMap()
        val byVehicle = HashMap<String, MutableList<TripPrediction>>(predictions.size)
        for (p in predictions) {
            if (p.vehicleId.isNotEmpty()) {
                byVehicle.getOrPut(p.vehicleId) { mutableListOf() }.add(p)
            }
        }
        val result = HashMap<String, NextTrip>(vehicles.size)
        for (v in vehicles) {
            val list = byVehicle[v.vehicleId] ?: continue
            val next = of(v, list, schedule, now)
            if (next != null) {
                result[v.id] = next
            }
        }
        return result
    }

    fun of(
        vehicle: VehicleSample,
        predictions: List<TripPrediction>,
        schedule: Schedule,
        now: Instant,
    ): NextTrip? {
        if (vehicle.vehicleId.isEmpty()) return null
        val cutoff = safeMinusSeconds(now, DEPARTURE_GRACE_SECONDS)
        var earliest: NextTrip? = null

        for (prediction in predictions) {
            if (prediction.vehicleId != vehicle.vehicleId) continue
            if (prediction.tripId.isEmpty() || prediction.tripId == vehicle.tripId) continue
            if (isCancelledRelationship(prediction.scheduleRelationship)) continue
            val trip = schedule.trips[prediction.tripId] ?: continue

            val firstStop = prediction.stops.firstOrNull { !isSkippedStop(it) } ?: continue
            val time = firstStop.departure ?: firstStop.arrival ?: continue
            if (time.isBefore(cutoff)) continue

            val firstStopId = firstStop.stopId.ifEmpty {
                val tripStops = schedule.stopTimes[trip.id]
                val bySeq = firstStop.sequence?.let { seq ->
                    tripStops?.firstOrNull { it.sequence == seq }?.stopId
                }
                bySeq ?: tripStops?.firstOrNull()?.stopId ?: ""
            }
            val candidate = NextTrip(
                tripId = trip.id,
                routeId = trip.routeId,
                headsign = trip.headsign,
                directionName = trip.directionName,
                firstStopId = firstStopId,
                departure = time,
            )
            if (earliest == null ||
                candidate.departure.isBefore(earliest.departure) ||
                (candidate.departure == earliest.departure && candidate.tripId < earliest.tripId)
            ) {
                earliest = candidate
            }
        }
        return earliest
    }
}
