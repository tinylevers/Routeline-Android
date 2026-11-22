package dev.kosuke.routeline.core

import java.time.Instant

/** Maximum number of intermediate via stops recommended for multi-stop UI planning. */
const val MAX_VIA_STOPS: Int = 3

/** Intermediate waypoint with a minimum stay duration in seconds. */
data class ViaStop(
    val point: PlanPoint,
    val dwellSeconds: Double,
)

/**
 * Plans multi-leg journeys departing at or after [departAt] and visiting every stop in [via]
 * in sequence for at least its requested [ViaStop.dwellSeconds].
 */
fun TripPlanner.planViaDepartAt(
    from: PlanPoint,
    via: List<ViaStop>,
    to: PlanPoint,
    departAt: Instant,
    options: PlanOptions = PlanOptions(),
    predictions: List<TripPrediction> = emptyList(),
    vehicles: List<VehicleSample> = emptyList(),
): List<Journey> {
    if (via.any { !it.dwellSeconds.isFinite() }) return emptyList()
    val safeVia = via.map { it.copy(dwellSeconds = maxOf(0.0, it.dwellSeconds)) }
    val points = ArrayList<PlanPoint>(safeVia.size + 2).apply {
        add(from)
        for (stop in safeVia) add(stop.point)
        add(to)
    }

    val heads = planDepartAt(points[0], points[1], departAt, options, predictions, vehicles)
        .filter { it.rides.isNotEmpty() || safeVia.isEmpty() }
        .take(MAX_BRANCHES)
    if (heads.isEmpty()) return emptyList()

    val byId = LinkedHashMap<String, Journey>()
    for (head in heads) {
        val parts = ArrayList<Journey>(points.size - 1)
        parts.add(head)
        var failed = false
        for (i in 1 until points.size - 1) {
            val dwell = safeVia[i - 1].dwellSeconds
            val nextStart = safePlusSecondsDouble(parts.last().arrival, dwell)
            val candidates = planDepartAt(points[i], points[i + 1], nextStart, options, predictions, vehicles)
            val best = candidates.minWithOrNull(
                compareBy<Journey> { it.arrival }
                    .thenBy { it.transfers }
                    .thenBy { it.departure }
                    .thenBy { it.id },
            )
            if (best == null) {
                failed = true
                break
            }
            parts.add(best)
        }
        if (!failed) {
            val joined = joinViaParts(parts, safeVia)
            val existing = byId[joined.id]
            if (existing == null || joined.arrival.isBefore(existing.arrival)) {
                byId[joined.id] = joined
            }
        }
    }

    return byId.values.sortedWith(
        compareBy<Journey> { it.arrival }
            .thenBy { it.departure }
            .thenBy { it.transfers }
            .thenBy { it.id },
    )
}

/**
 * Plans multi-leg journeys arriving by [arriveBy] and visiting every stop in [via]
 * in sequence for at least its requested [ViaStop.dwellSeconds].
 */
fun TripPlanner.planViaArriveBy(
    from: PlanPoint,
    via: List<ViaStop>,
    to: PlanPoint,
    arriveBy: Instant,
    options: PlanOptions = PlanOptions(),
    predictions: List<TripPrediction> = emptyList(),
    vehicles: List<VehicleSample> = emptyList(),
    earliestStart: Instant = Instant.now(),
): List<Journey> {
    if (via.any { !it.dwellSeconds.isFinite() }) return emptyList()
    val safeVia = via.map { it.copy(dwellSeconds = maxOf(0.0, it.dwellSeconds)) }
    val points = ArrayList<PlanPoint>(safeVia.size + 2).apply {
        add(from)
        for (stop in safeVia) add(stop.point)
        add(to)
    }

    val tails = planArriveBy(
        from = points[points.size - 2],
        to = points.last(),
        arriveBy = arriveBy,
        options = options,
        predictions = predictions,
        vehicles = vehicles,
        earliestStart = earliestStart,
    )
        .filter { it.rides.isNotEmpty() || safeVia.isEmpty() }
        .take(MAX_BRANCHES)
    if (tails.isEmpty()) return emptyList()

    val byId = LinkedHashMap<String, Journey>()
    for (tail in tails) {
        val reversed = ArrayList<Journey>(points.size - 1)
        reversed.add(tail)
        var failed = false
        for (i in points.size - 3 downTo 0) {
            val dwell = safeVia[i].dwellSeconds
            val by = safePlusSecondsDouble(reversed.last().departure, -dwell)
            if (by.isBefore(earliestStart)) {
                failed = true
                break
            }
            val candidates = planArriveBy(
                from = points[i],
                to = points[i + 1],
                arriveBy = by,
                options = options,
                predictions = predictions,
                vehicles = vehicles,
                earliestStart = earliestStart,
            )
            val best = candidates.maxWithOrNull(
                compareBy<Journey> { it.departure }
                    .thenByDescending { it.transfers }
                    .thenBy { it.arrival }
                    .thenBy { it.id },
            )
            if (best == null) {
                failed = true
                break
            }
            reversed.add(best)
        }
        if (!failed) {
            val parts = reversed.asReversed()
            val joined = joinViaParts(parts, safeVia)
            val existing = byId[joined.id]
            if (existing == null || joined.departure.isAfter(existing.departure)) {
                byId[joined.id] = joined
            }
        }
    }

    return byId.values.sortedWith(
        compareBy<Journey> { it.departure }
            .thenBy { it.arrival }
            .thenBy { it.transfers }
            .thenBy { it.id },
    )
}

private const val MAX_BRANCHES = 4

private fun joinViaParts(parts: List<Journey>, via: List<ViaStop>): Journey {
    val allLegs = mutableListOf<JourneyLeg>()
    val stopovers = mutableListOf<Stopover>()
    for (index in parts.indices) {
        val part = parts[index]
        allLegs.addAll(part.legs)
        if (index < via.size && allLegs.isNotEmpty()) {
            val nextPart = parts[index + 1]
            stopovers.add(
                Stopover(
                    place = via[index].point,
                    arrive = part.arrival,
                    leave = nextPart.departure,
                    afterLeg = allLegs.size - 1,
                ),
            )
        }
    }
    return Journey(legs = allLegs, stopovers = stopovers)
}
