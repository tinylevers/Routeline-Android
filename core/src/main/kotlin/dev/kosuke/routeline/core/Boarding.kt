package dev.kosuke.routeline.core

/*
 * Where a rider can get on. Some stops are only for getting off: every bus ends its trip there, or the
 * timetable says that nobody is picked up.
 */

/** Whether this visit is one a rider can get on at. */
fun Schedule.canBoard(visit: StopVisit): Boolean =
    visit.boards && stopTimes[visit.tripId]?.lastOrNull()?.sequence != visit.sequence

/** True when buses call at the stop but nobody can ever get on there. */
fun Schedule.isDropOffOnly(stopId: String): Boolean {
    val visits = visitsByStop[stopId]
    return !visits.isNullOrEmpty() && visits.none { canBoard(it) }
}

/** A stop to get on at instead of another one. */
data class BoardingStop(
    val stop: Stop,
    val meters: Double,
    /** The routes of the stop asked about that can be boarded here. */
    val routeIds: List<String>,
)

/**
 * Where to get on instead of [stopId]: the stops within [withinMeters] where one of its routes picks riders
 * up, nearest first.
 */
fun Schedule.boardingStops(near: String, withinMeters: Double = 300.0, limit: Int = 3): List<BoardingStop> {
    val here = stops[near] ?: return emptyList()
    val wanted = visitsByStop[near].orEmpty().mapNotNullTo(HashSet()) { trips[it.tripId]?.routeId }
    val origin = Coordinate(here.latitude, here.longitude)
    val byDistance = stops.values
        .filter { it.id != near }
        .map { it to Geometry.distance(origin, Coordinate(it.latitude, it.longitude)) }
        .filter { (_, meters) -> meters <= withinMeters }
        .sortedWith(compareBy<Pair<Stop, Double>> { it.second }.thenBy { it.first.id })
    val found = ArrayList<BoardingStop>()
    for ((stop, meters) in byDistance) {
        if (found.size >= limit) break
        val routeIds = LinkedHashSet<String>()
        for (visit in visitsByStop[stop.id].orEmpty()) {
            val routeId = trips[visit.tripId]?.routeId ?: continue
            if (routeId in wanted && routeId !in routeIds && canBoard(visit)) routeIds.add(routeId)
        }
        if (routeIds.isEmpty()) continue
        val ordered = routeIds.sortedWith(compareBy<String> { routes[it]?.sortOrder ?: Int.MAX_VALUE }.thenBy { it })
        found.add(BoardingStop(stop, meters, ordered))
    }
    return found
}
