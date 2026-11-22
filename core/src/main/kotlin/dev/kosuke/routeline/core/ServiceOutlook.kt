package dev.kosuke.routeline.core

import java.time.Instant

/** Today's span and upcoming start outlook for a route (or route + direction). */
data class ServiceOutlook(
    val today: Today,
    val nextStart: Instant?,
    val onRoadNow: Boolean,
) {
    /** Whether service runs on the current local calendar day. */
    sealed class Today {
        data class Runs(
            val first: Instant,
            val last: Instant,
            val trips: Int,
        ) : Today()

        data object None : Today()
    }

    val isInfrequent: Boolean
        get() = today is Today.Runs && today.trips <= INFREQUENT_TRIP_LIMIT

    private companion object {
        const val INFREQUENT_TRIP_LIMIT = 6
    }
}

/** Computes today's service span, current on-road state, and next scheduled departure. */
fun Schedule.outlook(
    routeId: String,
    directionId: Int?,
    at: Instant,
    daysAhead: Int = 7,
): ServiceOutlook {
    val matchingTrips = trips.values.filter {
        it.routeId == routeId && (directionId == null || it.directionId == directionId)
    }
    if (matchingTrips.isEmpty()) {
        return ServiceOutlook(today = ServiceOutlook.Today.None, nextStart = null, onRoadNow = false)
    }

    val todayDate = ServiceDate.from(at, timeZone)
    var onRoadNow = false
    var nextStart: Instant? = null
    val todayStarts = mutableListOf<Instant>()

    fun scanDate(date: ServiceDate, collectToday: Boolean) {
        val activeServices = activeServiceIds(date)
        if (activeServices.isEmpty()) return
        val origin = date.timeOrigin(timeZone)

        for (trip in matchingTrips) {
            if (trip.serviceId !in activeServices) continue
            val times = stopTimes[trip.id] ?: continue
            if (times.isEmpty()) continue
            val start = origin.plusSeconds(times.first().arrival.toLong())
            val end = origin.plusSeconds(times.last().departure.toLong())

            if (collectToday) {
                todayStarts.add(start)
            }
            if (!at.isBefore(start) && !at.isAfter(end)) {
                onRoadNow = true
            }
            if (start.isAfter(at) && (nextStart == null || start.isBefore(nextStart))) {
                nextStart = start
            }
        }
    }

    scanDate(todayDate.adding(-1, timeZone), collectToday = false)
    scanDate(todayDate, collectToday = true)

    val horizon = daysAhead.coerceIn(1, 3_660)
    var offset = 1
    while (offset <= horizon && nextStart == null) {
        scanDate(todayDate.adding(offset, timeZone), collectToday = false)
        offset++
    }

    val today = if (todayStarts.isEmpty()) {
        ServiceOutlook.Today.None
    } else {
        ServiceOutlook.Today.Runs(
            first = todayStarts.min(),
            last = todayStarts.max(),
            trips = todayStarts.size,
        )
    }

    return ServiceOutlook(
        today = today,
        nextStart = nextStart,
        onRoadNow = onRoadNow,
    )
}
