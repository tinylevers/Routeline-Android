package dev.kosuke.routeline.core

import java.time.Instant
import kotlin.math.floor

/** Predicted or scheduled departure of a single trip at a stop. */
data class Arrival(
    val tripId: String,
    val routeId: String,
    val headsign: String,
    val serviceDate: ServiceDate,
    val sequence: Int,
    val scheduled: Instant,
    val predicted: Instant?,
    val status: Status,
    val vehicle: VehicleSample?,
    val cancelled: Boolean,
    /** True when the trip updates say the bus will not stop here. Listed only where the board asks for it. */
    val skipped: Boolean = false,
) {
    /** Realtime availability status for this arrival. */
    enum class Status {
        LIVE,
        SCHEDULED,
    }

    /** Stable identifier combining trip, service date, and stop sequence. */
    val id: String get() = "$tripId@${serviceDate.value}#$sequence"

    /** Best-known departure time: [predicted] when [Status.LIVE], otherwise [scheduled]. */
    val expected: Instant get() = if (status == Status.LIVE) (predicted ?: scheduled) else scheduled

    /** Predicted schedule deviation in whole seconds when [Status.LIVE], else `null`. */
    val delay: Int?
        get() {
            if (status != Status.LIVE) return null
            val pred = predicted ?: return null
            return secondsBetween(scheduled, pred).roundToIntClamped()
        }

    /** Whole minutes until [expected] relative to [from], floored. */
    fun minutes(from: Instant): Int {
        val floored = floor(secondsBetween(from, expected) / 60.0)
        if (!floored.isFinite()) return 0
        return floored.coerceIn(Int.MIN_VALUE.toDouble(), Int.MAX_VALUE.toDouble()).toInt()
    }

    /**
     * True when a scheduled departure is past [Arrivals.DUE_GRACE_SECONDS] without a tracked
     * vehicle or cancellation, up to [Arrivals.UNCONFIRMED_GRACE_SECONDS] past its scheduled time.
     */
    fun isUnconfirmed(at: Instant): Boolean {
        if (status != Status.SCHEDULED || vehicle != null || cancelled) return false
        val dueCutoff = safeMinusSeconds(at, Arrivals.DUE_GRACE_SECONDS)
        val unconfirmedCutoff = safeMinusSeconds(at, Arrivals.UNCONFIRMED_GRACE_SECONDS)
        return scheduled.isBefore(dueCutoff) && !scheduled.isBefore(unconfirmedCutoff)
    }

    /** True once [expected] is more than [Arrivals.DUE_GRACE_SECONDS] in the past and not unconfirmed. */
    fun hasGone(at: Instant): Boolean =
        expected.isBefore(safeMinusSeconds(at, Arrivals.DUE_GRACE_SECONDS)) && !isUnconfirmed(at)
}

/** Scheduled and predicted ETA for one stop along a trip. */
data class TripStopEta(
    val sequence: Int,
    val stopId: String,
    val scheduled: Instant,
    val predicted: Instant?,
    val passed: Boolean,
    /** True when the trip updates say the bus will not stop here. */
    val skipped: Boolean = false,
) {
    val id: Int get() = sequence
    val expected: Instant get() = predicted ?: scheduled
}

/** Builds stop departure boards and per-trip stop ETA timelines. */
object Arrivals {
    const val DUE_GRACE_SECONDS: Long = 20L
    const val UNCONFIRMED_GRACE_SECONDS: Long = 20L * 60L
    private const val MIN_LOOKBACK_SECONDS: Long = 30L * 60L
    private const val MAX_SEARCH_SPAN_SECONDS: Long = 366L * 86_400L
    private const val MAX_PLAUSIBLE_DELAY_SECONDS: Double = 3.0 * 3_600.0

    private val arrivalOrder = compareBy<Arrival> { it.expected }
        .thenBy { it.scheduled }
        .thenBy { it.tripId }
        .thenBy { it.sequence }

    /**
     * Computes departures at [stopId] around [now], combining static schedule times with
     * live vehicle tracking and stop predictions. Earlier departures within [earlierSeconds]
     * are preserved without counting against [limit]. A bus that will not stop here is left
     * out unless [includingSkipped] asks for it.
     */
    fun upcoming(
        schedule: Schedule,
        stopId: String,
        now: Instant,
        windowSeconds: Long = 3L * 3600L,
        predictions: List<TripPrediction>,
        vehicles: List<VehicleSample>,
        limit: Int = 40,
        earlierSeconds: Long = 0L,
        includingSkipped: Boolean = false,
    ): List<Arrival> {
        val safeEarlier = earlierSeconds.coerceIn(0L, MAX_SEARCH_SPAN_SECONDS)
        val safeWindow = windowSeconds.coerceIn(0L, MAX_SEARCH_SPAN_SECONDS)
        val safeLimit = limit.coerceAtLeast(0)

        val lookback = maxOf(safeEarlier, MIN_LOOKBACK_SECONDS)
        val searchFrom = safeMinusSeconds(now, lookback)
        val searchUntil = safePlusSeconds(now, safeWindow)
        val dropGoneBefore = safeMinusSeconds(now, safeEarlier)

        val departures = schedule.scheduledDepartures(stopId, searchFrom, searchUntil)
        if (departures.isEmpty()) return emptyList()

        val predictionsByTrip = HashMap<String, MutableList<TripPrediction>>(predictions.size)
        for (prediction in predictions) {
            if (prediction.tripId.isNotEmpty()) {
                predictionsByTrip.getOrPut(prediction.tripId) { mutableListOf() }.add(prediction)
            }
        }

        val vehiclesByTrip = HashMap<String, MutableList<VehicleSample>>(vehicles.size)
        for (vehicle in vehicles) {
            if (vehicle.tripId.isNotEmpty()) {
                vehiclesByTrip.getOrPut(vehicle.tripId) { mutableListOf() }.add(vehicle)
            }
        }

        val collected = ArrayList<Arrival>(departures.size)
        for (dep in departures) {
            val depDateStr = dep.serviceDate.value.toString()
            val prediction = predictionsByTrip[dep.tripId]?.firstOrNull { p ->
                if (p.startDate.isNotEmpty()) {
                    p.startDate == depDateStr
                } else {
                    val sp = findStopPrediction(p, dep.sequence, stopId)
                    val predTime = sp?.departure ?: sp?.arrival
                    if (predTime != null) {
                        kotlin.math.abs(secondsBetween(dep.time, predTime)) < MAX_PLAUSIBLE_DELAY_SECONDS
                    } else {
                        schedule.serviceDate(dep.tripId, now) == dep.serviceDate
                    }
                }
            }
            val cancelled = prediction != null && isCancelledRelationship(prediction.scheduleRelationship)
            val stopPred = findStopPrediction(prediction, dep.sequence, stopId)
            val skipped = stopPred != null && isSkippedStop(stopPred)
            if (skipped && !includingSkipped) continue

            val vehicle = vehiclesByTrip[dep.tripId]?.firstOrNull { v ->
                if (v.startDate.isNotEmpty()) {
                    v.startDate == depDateStr
                } else {
                    schedule.serviceDate(dep.tripId, now) == dep.serviceDate
                }
            }
            // A bus that will not stop has no arrival here to predict: the row keeps the timetable's time.
            val predicted = if (skipped) null else stopPred?.departure ?: stopPred?.arrival
            val status = if (vehicle != null && predicted != null) {
                Arrival.Status.LIVE
            } else {
                Arrival.Status.SCHEDULED
            }

            val arrival = Arrival(
                tripId = dep.tripId,
                routeId = dep.routeId,
                headsign = dep.headsign,
                serviceDate = dep.serviceDate,
                sequence = dep.sequence,
                scheduled = dep.time,
                predicted = predicted,
                status = status,
                vehicle = vehicle,
                cancelled = cancelled,
                skipped = skipped,
            )

            if (arrival.hasGone(now) && arrival.expected.isBefore(dropGoneBefore)) {
                continue
            }
            collected.add(arrival)
        }

        collected.sortWith(arrivalOrder)
        val (gone, upcoming) = collected.partition { it.hasGone(now) }
        return (gone + upcoming.take(safeLimit)).sortedWith(arrivalOrder)
    }

    /**
     * Returns every stop along [tripId] with its ETA, whether it has been passed, and whether the bus will skip it.
     */
    fun tripStops(
        schedule: Schedule,
        tripId: String,
        now: Instant,
        prediction: TripPrediction?,
        currentSequence: Int? = null,
        serviceDate: ServiceDate? = null,
    ): List<TripStopEta> {
        val stopTimes = schedule.stopTimes[tripId] ?: return emptyList()
        if (stopTimes.isEmpty()) return emptyList()
        val resolvedDate = if (serviceDate != null) {
            ServiceDate.parseValid(serviceDate.value) ?: return emptyList()
        } else {
            schedule.serviceDate(tripId, now) ?: return emptyList()
        }
        val origin = resolvedDate.timeOrigin(schedule.timeZone)

        val result = ArrayList<TripStopEta>(stopTimes.size)
        for (st in stopTimes) {
            val stopPred = findStopPrediction(prediction, st.sequence, st.stopId)
            val skipped = stopPred != null && isSkippedStop(stopPred)

            val scheduled = origin.plusSeconds(st.arrival.toLong())
            val predicted = if (skipped) null else stopPred?.arrival ?: stopPred?.departure
            val expected = predicted ?: scheduled
            val passed = if (currentSequence != null) {
                st.sequence < currentSequence
            } else {
                expected.isBefore(now)
            }
            result.add(
                TripStopEta(
                    sequence = st.sequence,
                    stopId = st.stopId,
                    scheduled = scheduled,
                    predicted = predicted,
                    passed = passed,
                    skipped = skipped,
                ),
            )
        }
        return result
    }

    /** Returns only the stops the bus will still call at, as of [now]. */
    fun remainingStops(
        schedule: Schedule,
        tripId: String,
        now: Instant,
        prediction: TripPrediction?,
    ): List<TripStopEta> =
        tripStops(schedule = schedule, tripId = tripId, now = now, prediction = prediction)
            .filter { !it.passed && !it.skipped }

    private fun findStopPrediction(
        prediction: TripPrediction?,
        sequence: Int,
        stopId: String,
    ): StopPrediction? {
        if (prediction == null) return null
        return prediction.stops.firstOrNull { it.sequence == sequence }
            ?: prediction.stops.firstOrNull { it.sequence == null && it.stopId == stopId }
    }
}
