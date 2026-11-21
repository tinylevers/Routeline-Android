package dev.kosuke.routeline.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Summary of a single route + direction in the transit network. */
@Serializable
data class RouteVariant(
    val route: String,
    val direction: Int,
    val directionName: String,
    val headsigns: List<String>,
    val trips: Int,
)

/** Distinct destination headsign pattern along a route and direction. */
@Serializable
data class RoutePattern(
    val route: String,
    val direction: Int,
    val headsign: String,
    val trips: Int,
    val stops: List<String>,
    val first: String = "",
    val last: String = "",
) {
    /** Stable identifier for UI list keys. */
    val id: String get() = "$route|$direction|$headsign"

    /** Leading ASCII digit prefix before the first `-` in [headsign], or `null` if absent. */
    val number: String?
        get() {
            val dash = headsign.indexOf('-')
            if (dash <= 0) return null
            val prefix = headsign.substring(0, dash)
            return if (prefix.all { it in '0'..'9' }) prefix else null
        }

    /** Destination label with any numeric pattern prefix stripped. */
    val destination: String
        get() {
            val num = number ?: return headsign
            return headsign.substring(num.length + 1)
        }

    companion object {
        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        fun decodeJson(raw: String): RoutePattern =
            json.decodeFromString(serializer(), raw)
    }
}

/** Precomputed topology index of routes, directions, headsign patterns, and served stops. */
@Serializable
data class RouteNetwork(
    val routesByStop: Map<String, List<String>>,
    val variants: List<RouteVariant>,
    val stopsByDirection: Map<String, Set<String>>,
    val patterns: List<RoutePattern> = emptyList(),
) {
    fun variantsOf(route: String): List<RouteVariant> =
        variants.filter { it.route == route }

    fun patternsOf(route: String, direction: Int? = null): List<RoutePattern> =
        patterns.filter { it.route == route && (direction == null || it.direction == direction) }

    fun stops(route: String, direction: Int?): Set<String> {
        if (direction != null) {
            return stopsByDirection[key(route, direction)].orEmpty()
        }
        val prefix = "$route|"
        val union = LinkedHashSet<String>()
        for ((k, stopIds) in stopsByDirection) {
            if (k.startsWith(prefix) && k.substring(prefix.length).toIntOrNull() != null) {
                union.addAll(stopIds)
            }
        }
        return union
    }

    companion object {
        private const val MAX_VARIANT_HEADSIGNS = 4

        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        fun key(route: String, direction: Int): String = "$route|$direction"

        fun encodeJson(network: RouteNetwork): String =
            json.encodeToString(serializer(), network)

        fun decodeJson(raw: String): RouteNetwork =
            json.decodeFromString(serializer(), raw)

        private data class VariantKey(val route: String, val direction: Int)
        private data class PatternKey(val route: String, val direction: Int, val headsign: String)

        private class VariantAccumulator {
            var trips: Int = 0
            val directionNames = HashMap<String, Int>()
            val headsigns = HashMap<String, Int>()
            val stops = HashSet<String>()
        }

        private class PatternAccumulator {
            var trips: Int = 0
            val stops = HashSet<String>()
            val firstCounts = HashMap<String, Int>()
            val lastCounts = HashMap<String, Int>()
        }

        fun from(schedule: Schedule): RouteNetwork {
            val stopRoutes = HashMap<String, HashSet<String>>()
            val variantAcc = HashMap<VariantKey, VariantAccumulator>()
            val patternAcc = HashMap<PatternKey, PatternAccumulator>()

            for (trip in schedule.trips.values) {
                val tripStops = schedule.stopTimes[trip.id].orEmpty()

                val vKey = VariantKey(trip.routeId, trip.directionId)
                val v = variantAcc.getOrPut(vKey) { VariantAccumulator() }
                v.trips++
                if (trip.directionName.isNotBlank()) {
                    v.directionNames[trip.directionName] = (v.directionNames[trip.directionName] ?: 0) + 1
                }
                if (trip.headsign.isNotBlank()) {
                    v.headsigns[trip.headsign] = (v.headsigns[trip.headsign] ?: 0) + 1
                }

                val pKey = PatternKey(trip.routeId, trip.directionId, trip.headsign)
                val p = patternAcc.getOrPut(pKey) { PatternAccumulator() }
                p.trips++

                for (st in tripStops) {
                    stopRoutes.getOrPut(st.stopId) { HashSet() }.add(trip.routeId)
                    v.stops.add(st.stopId)
                    p.stops.add(st.stopId)
                }

                if (tripStops.isNotEmpty()) {
                    val firstId = tripStops.first().stopId
                    val lastId = tripStops.last().stopId
                    p.firstCounts[firstId] = (p.firstCounts[firstId] ?: 0) + 1
                    p.lastCounts[lastId] = (p.lastCounts[lastId] ?: 0) + 1
                }
            }

            fun sortOrder(routeId: String): Int =
                schedule.routes[routeId]?.sortOrder ?: Int.MAX_VALUE

            val routesByStop = LinkedHashMap<String, List<String>>(stopRoutes.size)
            for ((stopId, routeIds) in stopRoutes) {
                routesByStop[stopId] = routeIds.sortedWith(
                    compareBy<String> { sortOrder(it) }.thenBy { it },
                )
            }

            val stopsByDirection = LinkedHashMap<String, Set<String>>(variantAcc.size)
            val variants = variantAcc.entries
                .map { (vKey, acc) ->
                    stopsByDirection[key(vKey.route, vKey.direction)] = acc.stops.sorted().toCollection(LinkedHashSet())
                    RouteVariant(
                        route = vKey.route,
                        direction = vKey.direction,
                        directionName = mostFrequent(acc.directionNames),
                        headsigns = sortedByFrequency(acc.headsigns).take(MAX_VARIANT_HEADSIGNS),
                        trips = acc.trips,
                    )
                }
                .sortedWith(
                    compareBy<RouteVariant> { sortOrder(it.route) }
                        .thenBy { it.route }
                        .thenBy { it.direction },
                )

            val patterns = patternAcc.entries
                .map { (pKey, acc) ->
                    RoutePattern(
                        route = pKey.route,
                        direction = pKey.direction,
                        headsign = pKey.headsign,
                        trips = acc.trips,
                        stops = acc.stops.sorted(),
                        first = mostFrequent(acc.firstCounts),
                        last = mostFrequent(acc.lastCounts),
                    )
                }
                .sortedWith(
                    compareBy<RoutePattern> { sortOrder(it.route) }
                        .thenBy { it.route }
                        .thenBy { it.direction }
                        .thenByDescending { it.trips }
                        .thenBy { it.headsign },
                )

            return RouteNetwork(
                routesByStop = routesByStop,
                variants = variants,
                stopsByDirection = stopsByDirection,
                patterns = patterns,
            )
        }

        private fun sortedByFrequency(counts: Map<String, Int>): List<String> =
            counts.entries
                .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
                .map { it.key }

        private fun mostFrequent(counts: Map<String, Int>): String =
            counts.entries
                .minWithOrNull(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
                ?.key ?: ""
    }
}
