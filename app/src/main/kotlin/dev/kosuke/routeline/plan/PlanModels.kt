package dev.kosuke.routeline.plan

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.os.Build
import dev.kosuke.routeline.R
import dev.kosuke.routeline.core.Coordinate
import dev.kosuke.routeline.core.Journey
import dev.kosuke.routeline.core.JourneyLeg
import dev.kosuke.routeline.core.PlanPoint
import dev.kosuke.routeline.support.JourneySort
import dev.kosuke.routeline.support.Strings
import dev.kosuke.routeline.support.TimeText
import dev.kosuke.routeline.support.duration
import dev.kosuke.routeline.support.prettyHeadsign
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.math.abs

/** Origin or destination selection in the trip planner. */
sealed class PlaceChoice {
    data object MyLocation : PlaceChoice()
    data class Point(val point: PlanPoint) : PlaceChoice()

    fun displayName(myLocationLabel: String = "My Location"): String = when (this) {
        is MyLocation -> myLocationLabel
        is Point -> point.name
    }
}

/** Intermediate waypoint with stay duration in minutes for multi-stop trip planning. */
data class PlanVia(
    val id: String = UUID.randomUUID().toString(),
    val place: PlaceChoice? = null,
    val dwellMinutes: Int = 10,
) {
    companion object {
        val DWELL_CHOICES: List<Int> = listOf(5, 10, 15, 30, 60, 120)
    }
}

/** Selected time anchor mode for trip planning searches. */
enum class PlanTimeMode {
    LEAVE_NOW,
    DEPART_AT,
    ARRIVE_BY,
}

/** Distinction badges awarded when a journey stands out among multiple options. */
enum class JourneyHighlight {
    FASTEST,
    FEWEST_TRANSFERS,
    LEAST_WALKING,
}

/** Sorts planned journeys and awards [JourneyHighlight] badges across >= 2 distinct options. */
object PlanOrdering {
    fun sorted(journeys: List<Journey>, sort: JourneySort): List<Journey> {
        val comparator = when (sort) {
            JourneySort.DEPARTURE -> compareBy<Journey> { it.departure }
                .thenBy { it.arrival }
                .thenBy { it.transfers }
                .thenBy { it.id }
            JourneySort.ARRIVAL -> compareBy<Journey> { it.arrival }
                .thenBy { it.departure }
                .thenBy { it.transfers }
                .thenBy { it.id }
            JourneySort.FEWEST_TRANSFERS -> compareBy<Journey> { it.transfers }
                .thenBy { it.arrival }
                .thenBy { it.walkingMeters }
                .thenBy { it.id }
            JourneySort.LEAST_WALKING -> compareBy<Journey> { it.walkingMeters }
                .thenBy { it.arrival }
                .thenBy { it.transfers }
                .thenBy { it.id }
        }
        return journeys.sortedWith(comparator)
    }

    fun highlights(journeys: List<Journey>): Map<String, List<JourneyHighlight>> {
        if (journeys.size < 2) return emptyMap()

        val result = LinkedHashMap<String, MutableList<JourneyHighlight>>()
        fun mark(journeyId: String, badge: JourneyHighlight) {
            result.getOrPut(journeyId) { mutableListOf() }.add(badge)
        }

        val minDuration = journeys.minOf { it.durationSeconds }
        val maxDuration = journeys.maxOf { it.durationSeconds }
        if (maxDuration - minDuration > 1.0) {
            for (j in journeys) {
                if (abs(j.durationSeconds - minDuration) <= 1.0) {
                    mark(j.id, JourneyHighlight.FASTEST)
                }
            }
        }

        val minTransfers = journeys.minOf { it.transfers }
        val maxTransfers = journeys.maxOf { it.transfers }
        if (maxTransfers > minTransfers) {
            for (j in journeys) {
                if (j.transfers == minTransfers) {
                    mark(j.id, JourneyHighlight.FEWEST_TRANSFERS)
                }
            }
        }

        val minWalk = journeys.minOf { it.walkingMeters }
        val maxWalk = journeys.maxOf { it.walkingMeters }
        if (maxWalk - minWalk > 1.0) {
            for (j in journeys) {
                if (abs(j.walkingMeters - minWalk) <= 1.0) {
                    mark(j.id, JourneyHighlight.LEAST_WALKING)
                }
            }
        }

        return result
    }
}

/** Formats shareable step-by-step itineraries and departure reminder notification copy. */
object JourneySummaryFormatter {
    fun lines(
        journey: Journey,
        from: String,
        to: String,
        timeText: TimeText,
        routeName: (String) -> String,
        strings: Strings,
        stopName: (PlanPoint) -> String = { it.name },
        imperialUnits: Boolean = false,
    ): List<String> {
        val output = mutableListOf<String>()
        val headerRange = timeText.clockRange(journey.departure, journey.arrival)
        val totalDuration = strings.duration(journey.durationSeconds)
        output.add("$from \u2192 $to \u00B7 $headerRange ($totalDuration)")

        val stopoversByLeg = journey.stopovers.groupBy { it.afterLeg }
        for (index in journey.legs.indices) {
            when (val leg = journey.legs[index]) {
                is JourneyLeg.Walk -> {
                    val walk = leg.leg
                    val dist = TimeText.distance(walk.meters, imperialUnits)
                    val dur = strings.duration(
                        (walk.end.epochSecond - walk.start.epochSecond).toDouble().coerceAtLeast(60.0),
                    )
                    output.add(strings.get(R.string.share_walk, dist, dur, stopName(walk.to)))
                }
                is JourneyLeg.Ride -> {
                    val ride = leg.leg
                    val rName = routeName(ride.routeId).ifBlank { ride.routeId }
                    val headsign = ride.headsign.prettyHeadsign()
                    val depTime = timeText.clock(ride.depart)
                    val arrTime = timeText.clock(ride.arrive)
                    val from = stopName(ride.fromStop)
                    val to = stopName(ride.toStop)
                    output.add(
                        if (headsign.isBlank()) {
                            strings.get(R.string.share_ride, rName, from, depTime, to, arrTime)
                        } else {
                            strings.get(R.string.share_ride_to, rName, headsign, from, depTime, to, arrTime)
                        },
                    )
                }
            }

            val stays = stopoversByLeg[index].orEmpty()
            for (stay in stays) {
                val stayDur = strings.duration(stay.durationSeconds)
                output.add(
                    strings.get(
                        R.string.share_stopover,
                        stopName(stay.place),
                        timeText.clockRange(stay.arrive, stay.leave),
                        stayDur,
                    ),
                )
            }
        }

        return output
    }

    fun reminderText(
        journey: Journey,
        timeText: TimeText,
        routeName: (String) -> String,
        strings: Strings,
    ): String {
        val firstRide = journey.rides.firstOrNull()
        if (firstRide != null) {
            val rName = routeName(firstRide.routeId).ifBlank { firstRide.routeId }
            val dest = firstRide.headsign.prettyHeadsign()
            val stop = firstRide.fromStop.name
            val time = timeText.clock(firstRide.depart)
            return if (dest.isBlank()) {
                strings.get(R.string.reminder_departs, rName, stop, time)
            } else {
                strings.get(R.string.reminder_departs_to, rName, dest, stop, time)
            }
        }
        val lastWalk = journey.legs.lastOrNull() as? JourneyLeg.Walk
        val targetName = lastWalk?.leg?.to?.name ?: strings.get(R.string.reminder_destination)
        return strings.get(R.string.reminder_leave_for, targetName, timeText.clock(journey.departure))
    }
}

/** Geographic bounding box around Greater Madison, WI for filtering Android Geocoder results. */
object MadisonGeocoderBounds {
    const val MIN_LAT: Double = 42.85
    const val MAX_LAT: Double = 43.30
    const val MIN_LON: Double = -89.70
    const val MAX_LON: Double = -89.10

    fun isWithinMadison(lat: Double, lon: Double): Boolean =
        lat.isFinite() && lon.isFinite() && lat in MIN_LAT..MAX_LAT && lon in MIN_LON..MAX_LON
}

/**
 * Named-place search using standard Android [Geocoder] bounded to Madison, WI
 * (zero Google Play Services dependencies).
 */
class MadisonPlaceGeocoder(context: Context) {
    private val appContext = context.applicationContext

    suspend fun search(query: String, maxResults: Int = 8): List<PlanPoint> {
        val trimmed = query.trim()
        if (trimmed.length < 2 || !Geocoder.isPresent()) return emptyList()

        val addresses = try {
            val geocoder = Geocoder(appContext, Locale.getDefault())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                withTimeoutOrNull(GEOCODER_TIMEOUT_MS) {
                    suspendCancellableCoroutine<List<Address>> { cont ->
                        geocoder.getFromLocationName(
                            trimmed,
                            maxResults,
                            MadisonGeocoderBounds.MIN_LAT,
                            MadisonGeocoderBounds.MIN_LON,
                            MadisonGeocoderBounds.MAX_LAT,
                            MadisonGeocoderBounds.MAX_LON,
                            object : Geocoder.GeocodeListener {
                                override fun onGeocode(addresses: MutableList<Address>) {
                                    if (cont.isActive) {
                                        cont.resume(addresses)
                                    }
                                }

                                override fun onError(errorMessage: String?) {
                                    if (cont.isActive) {
                                        cont.resume(emptyList())
                                    }
                                }
                            },
                        )
                    }
                }.orEmpty()
            } else {
                withTimeoutOrNull(GEOCODER_TIMEOUT_MS) {
                    withContext(Dispatchers.IO) {
                        @Suppress("DEPRECATION")
                        geocoder.getFromLocationName(
                            trimmed,
                            maxResults,
                            MadisonGeocoderBounds.MIN_LAT,
                            MadisonGeocoderBounds.MIN_LON,
                            MadisonGeocoderBounds.MAX_LAT,
                            MadisonGeocoderBounds.MAX_LON,
                        ).orEmpty()
                    }
                }.orEmpty()
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            emptyList()
        }

        val seen = HashSet<String>()
        val points = ArrayList<PlanPoint>(addresses.size)
        for (address in addresses) {
            if (!address.hasLatitude() || !address.hasLongitude()) continue
            val lat = address.latitude
            val lon = address.longitude
            if (!MadisonGeocoderBounds.isWithinMadison(lat, lon)) continue
            val label = formatAddressName(address)
            if (label.isBlank()) continue
            val dedupKey = "${label.lowercase(Locale.US)}:${(lat * 1_000).toInt()},${(lon * 1_000).toInt()}"
            if (seen.add(dedupKey)) {
                points.add(
                    PlanPoint(
                        name = label,
                        coordinate = Coordinate(lat, lon),
                        stopId = null,
                    ),
                )
            }
        }
        return points
    }

    private fun formatAddressName(address: Address): String {
        val feature = address.featureName?.trim().orEmpty()
        val thoroughfare = address.thoroughfare?.trim().orEmpty()
        val locality = address.locality?.trim().orEmpty()
        val firstLine = address.getAddressLine(0)?.trim().orEmpty()

        val primary = when {
            feature.isNotEmpty() && thoroughfare.isNotEmpty() && feature != thoroughfare -> {
                if (feature.all { it.isDigit() }) "$feature $thoroughfare" else "$feature ($thoroughfare)"
            }
            thoroughfare.isNotEmpty() -> thoroughfare
            feature.isNotEmpty() -> feature
            else -> firstLine
        }
        return if (locality.isNotEmpty() && !primary.contains(locality, ignoreCase = true)) {
            "$primary, $locality"
        } else {
            primary
        }
    }

    private companion object {
        const val GEOCODER_TIMEOUT_MS = 8_000L
    }
}
