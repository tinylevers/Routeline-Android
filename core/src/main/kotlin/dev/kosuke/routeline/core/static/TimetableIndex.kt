package dev.kosuke.routeline.core

import java.io.IOException
import java.nio.file.Path
import java.time.ZoneId
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/**
 * Lightweight index of a GTFS timetable's dates and `(tripId, routeId)` pairs, cheap enough to load for every
 * timetable stored on the device and match against live buses.
 */
class TimetableIndex(
    val feedVersion: String,
    val start: ServiceDate?,
    val end: ServiceDate?,
    trips: List<Pair<String, String>>,
) {
    private val tripKeys: Set<String> = trips.mapTo(HashSet(trips.size)) { (trip, route) -> key(trip, route) }

    val tripCount: Int get() = tripKeys.size

    /** True if the timetable defines [tripId] on [routeId]. */
    fun contains(tripId: String, routeId: String): Boolean = key(tripId, routeId) in tripKeys

    companion object {
        /** The same trip ID can belong to another route in a new timetable, so a trip counts only with its route. */
        private fun key(tripId: String, routeId: String): String = "$tripId\u001F$routeId"

        /** Loads a [TimetableIndex] from a GTFS ZIP archive by reading only `feed_info.txt` and `trips.txt`. */
        fun loadZip(path: Path): TimetableIndex {
            val zip = try {
                ZipFile(path.toFile())
            } catch (e: IOException) {
                throw ScheduleException.UnreadableArchive(path, e)
            }

            return zip.use { archive ->
                val entries = indexZipEntries(archive)

                fun readEntry(name: String): ByteArray? {
                    val entry = entries[name] ?: return null
                    return try {
                        archive.getInputStream(entry).use { it.readBytes() }
                    } catch (e: IOException) {
                        throw ScheduleException.UnreadableArchive(path, e)
                    }
                }

                var version = ""
                var start: ServiceDate? = null
                var end: ServiceDate? = null
                readEntry("feed_info.txt")?.let { bytes ->
                    val info = CSVFile(bytes)
                    val versionCol = info.header["feed_version"]
                    val startCol = info.header["feed_start_date"]
                    val endCol = info.header["feed_end_date"]
                    var seenRow = false
                    info.forEachRow { row ->
                        if (seenRow) return@forEachRow
                        seenRow = true
                        version = row.string(versionCol).trim()
                        start = ServiceDate.parseValid(row.int(startCol))
                        end = ServiceDate.parseValid(row.int(endCol))
                    }
                }

                val tripsBytes = readEntry("trips.txt") ?: throw ScheduleException.MissingFile("trips.txt")
                val tripsFile = CSVFile(tripsBytes)
                val tripCol = tripsFile.header["trip_id"]
                val routeCol = tripsFile.header["route_id"]
                val trips = mutableListOf<Pair<String, String>>()
                tripsFile.forEachRow { row ->
                    val tripId = row.string(tripCol).trim()
                    if (tripId.isEmpty()) return@forEachRow
                    trips.add(tripId to row.string(routeCol).trim())
                }

                TimetableIndex(
                    feedVersion = version,
                    start = start,
                    end = end,
                    trips = trips,
                )
            }
        }

        private fun indexZipEntries(zip: ZipFile): Map<String, ZipEntry> {
            val map = HashMap<String, ZipEntry>()
            val enumeration = zip.entries()
            while (enumeration.hasMoreElements()) {
                val entry = enumeration.nextElement()
                if (entry.isDirectory || entry.name.startsWith("__MACOSX/")) continue
                val baseName = entry.name.substringAfterLast('/')
                if (entry.name == baseName || baseName !in map) {
                    map[baseName] = entry
                }
            }
            return map
        }
    }
}

/** How many of the live buses reporting a trip belong to a timetable. */
data class LinkRate(
    val matched: Int,
    val total: Int,
) {
    val share: Double get() = if (total == 0) 0.0 else matched.toDouble() / total.toDouble()
}

object LinkHealth {
    /** Fewer buses than this say nothing: late at night, or an offline feed. */
    const val FEWEST_BUSES: Int = 5

    /** Below this share of matched buses, the live fleet belongs to a different timetable. */
    const val HEALTHY_SHARE: Double = 0.6

    /** A timetable matching at least this share of live buses is the one they belong to. */
    const val FIT_SHARE: Double = 0.7

    fun rate(buses: List<Pair<String, String>>, index: TimetableIndex): LinkRate =
        LinkRate(
            matched = buses.count { (tripId, routeId) -> index.contains(tripId, routeId) },
            total = buses.size,
        )

    sealed interface Verdict {
        /** Too few live buses to tell. */
        data object Unknown : Verdict

        data object Healthy : Verdict

        /**
         * Live buses do not belong to the timetable in use. [better] is the index in `others` of a timetable that
         * matches them, or `null` if none stored does.
         */
        data class Mismatch(val better: Int?) : Verdict
    }

    fun verdict(active: LinkRate, others: List<LinkRate>): Verdict {
        if (active.total < FEWEST_BUSES) return Verdict.Unknown
        if (active.share >= HEALTHY_SHARE) return Verdict.Healthy
        var bestIdx: Int? = null
        var bestShare = Double.NEGATIVE_INFINITY
        for ((idx, candidate) in others.withIndex()) {
            if (candidate.total >= FEWEST_BUSES && candidate.share >= FIT_SHARE && candidate.share > bestShare) {
                bestShare = candidate.share
                bestIdx = idx
            }
        }
        return Verdict.Mismatch(better = bestIdx)
    }
}

/**
 * Decides when a staged next timetable takes over automatically. Live buses decide rather than the calendar alone,
 * because the agency's live feed switches to new trip IDs on its own schedule.
 */
object TimetableSwitch {
    fun shouldAdopt(
        nextStart: ServiceDate?,
        nextRate: LinkRate,
        activeEnd: ServiceDate?,
        activeRate: LinkRate,
        today: ServiceDate,
        zoneId: ZoneId,
    ): Boolean {
        if (nextStart != null && today < nextStart) return false
        val expired = activeEnd != null && activeEnd < today
        // The live buses now belong to the new timetable.
        if (nextRate.total >= LinkHealth.FEWEST_BUSES &&
            nextRate.share >= LinkHealth.FIT_SHARE &&
            nextRate.share >= activeRate.share
        ) {
            return true
        }
        // The old timetable expired and there are too few live buses to contradict switching.
        if (expired && activeRate.total < LinkHealth.FEWEST_BUSES && nextRate.total < LinkHealth.FEWEST_BUSES) {
            return true
        }
        // Two days past its end date, the old timetable is not coming back.
        if (activeEnd != null && expired && days(from = activeEnd, to = today, zoneId = zoneId) >= 2) {
            return true
        }
        return false
    }

    fun days(from: ServiceDate, to: ServiceDate, zoneId: ZoneId): Int =
        (secondsBetween(from.midnight(zoneId), to.midnight(zoneId)) / 86_400.0).roundToIntClamped()
}
