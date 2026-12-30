package dev.kosuke.routeline.core

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/** Errors thrown while loading a static GTFS feed from disk or ZIP archive. */
sealed class ScheduleException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class MissingFile(val fileName: String) : ScheduleException("Missing required GTFS file: $fileName")
    class UnreadableArchive(val path: Path, cause: Throwable? = null) :
        ScheduleException("Unreadable GTFS archive: $path", cause)
}

/** A scheduled trip paired with the [ServiceDate] on which that trip instance operates. */
data class ScheduledTripMatch(
    val trip: Trip,
    val serviceDate: ServiceDate,
)

/**
 * In-memory index over a static GTFS schedule.
 */
class Schedule(
    val timeZone: ZoneId,
    val feedVersion: String,
    val feedStart: ServiceDate?,
    val feedEnd: ServiceDate?,
    val routes: Map<String, Route>,
    val stops: Map<String, Stop>,
    val trips: Map<String, Trip>,
    val stopTimes: Map<String, List<StopTime>>,
    val shapes: Map<String, List<Coordinate>>,
    val calendars: Map<String, ServiceCalendar>,
    val calendarExceptions: Map<String, Map<ServiceDate, Int>>,
    val visitsByStop: Map<String, List<StopVisit>>,
) {
    constructor(
        feedVersion: String,
        feedStart: ServiceDate?,
        feedEnd: ServiceDate?,
        timeZone: ZoneId,
        routes: Map<String, Route>,
        stops: Map<String, Stop>,
        trips: Map<String, Trip>,
        shapes: Map<String, List<Coordinate>>,
        stopTimesByStop: Map<String, List<StopVisit>>,
        stopTimesByTrip: Map<String, List<StopTime>>,
        services: Map<String, ServiceCalendar>,
        exceptions: Map<String, Map<ServiceDate, Int>>,
    ) : this(
        timeZone = timeZone,
        feedVersion = feedVersion,
        feedStart = feedStart,
        feedEnd = feedEnd,
        routes = routes,
        stops = stops,
        trips = trips,
        stopTimes = stopTimesByTrip,
        shapes = shapes,
        calendars = services,
        calendarExceptions = exceptions,
        visitsByStop = stopTimesByStop,
    )

    private val lookbackDays: Int
    private val activeServicesCache = ConcurrentHashMap<ServiceDate, Set<String>>()

    init {
        var maxSec = 0
        for (list in stopTimes.values) {
            val last = list.lastOrNull() ?: continue
            val endSec = maxOf(last.arrival, last.departure)
            if (endSec > maxSec) maxSec = endSec
        }
        lookbackDays = maxOf(1, (maxSec / 86_400) + 1)
    }

    /** Returns all `service_id` values running on [on] after applying calendar exceptions. */
    fun activeServiceIds(on: ServiceDate): Set<String> =
        activeServicesCache.computeIfAbsent(on) { date ->
            val weekday = date.weekdayIndex(timeZone)
            val active = HashSet<String>()
            for ((serviceId, cal) in calendars) {
                if (date.value >= cal.startDate && date.value <= cal.endDate && cal.weekdays[weekday]) {
                    active.add(serviceId)
                }
            }
            for ((serviceId, dates) in calendarExceptions) {
                when (dates[date]) {
                    EXCEPTION_ADDED -> active.add(serviceId)
                    EXCEPTION_REMOVED -> active.remove(serviceId)
                }
            }
            active
        }

    /** Returns all scheduled trips active at [at], optionally inset by [inset] seconds at each end. */
    fun scheduledTrips(at: Instant, inset: Int = 0): List<ScheduledTripMatch> {
        val latest = ServiceDate.latest(at, timeZone)
        val matches = mutableListOf<ScheduledTripMatch>()
        val insetLong = inset.toLong()

        for (offset in 0..lookbackDays) {
            val serviceDate = latest.adding(-offset, timeZone)
            val activeServices = activeServiceIds(serviceDate)
            if (activeServices.isEmpty()) continue
            val origin = serviceDate.timeOrigin(timeZone)

            for (trip in trips.values) {
                if (trip.serviceId !in activeServices) continue
                val times = stopTimes[trip.id] ?: continue
                if (times.isEmpty()) continue
                val startInstant = origin.plusSeconds(times.first().arrival.toLong() + insetLong)
                val endInstant = origin.plusSeconds(times.last().departure.toLong() - insetLong)
                if (endInstant.isBefore(startInstant)) continue
                if (!at.isBefore(startInstant) && !at.isAfter(endInstant)) {
                    matches.add(ScheduledTripMatch(trip, serviceDate))
                }
            }
        }
        return matches
    }

    /**
     * Returns scheduled departures from [fromStopId] within `[from, until]`, sorted chronologically by
     * departure [Instant]. Visits where nobody can get on are left out: a trip's last stop, and those the
     * timetable marks as taking no riders.
     */
    fun scheduledDepartures(fromStopId: String, from: Instant, until: Instant): List<ScheduledDeparture> {
        if (until.isBefore(from)) return emptyList()
        val visits = visitsByStop[fromStopId] ?: return emptyList()
        if (visits.isEmpty()) return emptyList()

        val firstDate = ServiceDate.from(from, timeZone).adding(-lookbackDays, timeZone)
        val lastDate = ServiceDate.latest(until, timeZone)
        val departures = mutableListOf<ScheduledDeparture>()

        var date = firstDate
        while (date <= lastDate) {
            val activeServices = activeServiceIds(date)
            if (activeServices.isNotEmpty()) {
                val origin = date.timeOrigin(timeZone)
                val minSec = Duration.between(origin, from).seconds - 1L
                val maxSec = Duration.between(origin, until).seconds + 1L

                for (visit in visits) {
                    if (visit.departure.toLong() > maxSec) break
                    if (visit.departure.toLong() < minSec) continue
                    val trip = trips[visit.tripId] ?: continue
                    if (trip.serviceId !in activeServices) continue
                    if (!canBoard(visit)) continue

                    val depInstant = origin.plusSeconds(visit.departure.toLong())
                    if (!depInstant.isBefore(from) && !depInstant.isAfter(until)) {
                        departures.add(
                            ScheduledDeparture(
                                tripId = trip.id,
                                routeId = trip.routeId,
                                headsign = trip.headsign,
                                directionId = trip.directionId,
                                serviceDate = date,
                                sequence = visit.sequence,
                                time = depInstant,
                            ),
                        )
                    }
                }
            }
            date = date.adding(1, timeZone)
        }

        departures.sortWith(
            compareBy<ScheduledDeparture> { it.time }
                .thenBy { it.tripId }
                .thenBy { it.sequence },
        )
        return departures
    }

    /** Resolves the most plausible active [ServiceDate] for [ofTripId] near [near]. */
    fun serviceDate(ofTripId: String, near: Instant): ServiceDate? {
        val trip = trips[ofTripId] ?: return null
        val times = stopTimes[ofTripId] ?: return null
        if (times.isEmpty()) return null

        val firstSec = times.first().arrival.toLong()
        val lastSec = times.last().departure.toLong()
        val latest = ServiceDate.latest(near, timeZone)

        var bestDate: ServiceDate? = null
        var bestDistanceMillis = Long.MAX_VALUE

        for (offset in -1..lookbackDays + 1) {
            val candidate = latest.adding(-offset, timeZone)
            if (trip.serviceId !in activeServiceIds(candidate)) continue
            val origin = candidate.timeOrigin(timeZone)
            val start = origin.plusSeconds(firstSec)
            val end = origin.plusSeconds(lastSec)

            val distMillis = when {
                near.isBefore(start) -> Duration.between(near, start).toMillis()
                near.isAfter(end) -> Duration.between(end, near).toMillis()
                else -> 0L
            }
            if (distMillis < bestDistanceMillis) {
                bestDistanceMillis = distMillis
                bestDate = candidate
                if (distMillis == 0L) break
            }
        }
        return bestDate
    }

    /** Returns the scheduled arrival [Instant] for [tripId] at stop [sequence] on [on]. */
    fun scheduledArrival(tripId: String, sequence: Int, on: ServiceDate): Instant? {
        val times = stopTimes[tripId] ?: return null
        val index = times.binarySearchBy(sequence) { it.sequence }
        if (index < 0) return null
        return on.timeOrigin(timeZone).plusSeconds(times[index].arrival.toLong())
    }

    companion object {
        private const val EXCEPTION_ADDED = 1
        private const val EXCEPTION_REMOVED = 2
        private val DEFAULT_ZONE: ZoneId = ZoneId.of("America/Chicago")
        private val REQUIRED_FILES = listOf(
            "agency.txt",
            "routes.txt",
            "stops.txt",
            "trips.txt",
            "stop_times.txt",
        )

        /**
         * Reads only `agency.txt` from [path] to obtain the agency [ZoneId] without loading the
         * full static GTFS archive into memory.
         */
        fun readTimeZone(path: Path): ZoneId? {
            return try {
                ZipFile(path.toFile()).use { archive ->
                    val entry = indexZipEntries(archive)["agency.txt"] ?: return null
                    val bytes = archive.getInputStream(entry).use { it.readBytes() }
                    val csv = CSVFile(bytes)
                    val tzCol = csv.header["agency_timezone"] ?: return null
                    var resolved: ZoneId? = null
                    csv.forEachRow { row ->
                        if (resolved != null) return@forEachRow
                        val name = row.string(tzCol).trim()
                        if (name.isNotEmpty()) {
                            resolved = try {
                                ZoneId.of(name)
                            } catch (_: Exception) {
                                null
                            }
                        }
                    }
                    resolved
                }
            } catch (_: Exception) {
                null
            }
        }

        /**
         * Validates that [path] is a readable ZIP archive containing all required non-empty GTFS
         * files without allocating a full in-memory [Schedule].
         */
        fun validateZip(path: Path): Boolean {
            return try {
                ZipFile(path.toFile()).use { archive ->
                    val entries = indexZipEntries(archive)
                    REQUIRED_FILES.all { req ->
                        val entry = entries[req] ?: return@all false
                        archive.getInputStream(entry).use { it.read() != -1 }
                    }
                }
            } catch (_: Exception) {
                false
            }
        }

        /** Loads a static GTFS archive using [java.util.zip.ZipFile]. */
        fun loadZip(path: Path): Schedule {
            val zip = try {
                ZipFile(path.toFile())
            } catch (e: IOException) {
                throw ScheduleException.UnreadableArchive(path, e)
            }

            return zip.use { archive ->
                val entries = indexZipEntries(archive)
                for (required in REQUIRED_FILES) {
                    if (required !in entries) {
                        throw ScheduleException.MissingFile(required)
                    }
                }
                loadFromSource { name ->
                    val entry = entries[name] ?: return@loadFromSource null
                    try {
                        archive.getInputStream(entry).use { it.readBytes() }
                    } catch (e: IOException) {
                        throw ScheduleException.UnreadableArchive(path, e)
                    }
                }
            }
        }

        /** Loads a static GTFS feed from an unpacked directory [path]. */
        fun loadDirectory(path: Path): Schedule {
            if (!Files.isDirectory(path)) {
                throw ScheduleException.UnreadableArchive(path)
            }
            for (required in REQUIRED_FILES) {
                if (!Files.isRegularFile(path.resolve(required))) {
                    throw ScheduleException.MissingFile(required)
                }
            }
            return loadFromSource { name ->
                val file = path.resolve(name)
                if (!Files.isRegularFile(file)) null else Files.readAllBytes(file)
            }
        }

        private fun indexZipEntries(zip: ZipFile): Map<String, ZipEntry> {
            val map = HashMap<String, ZipEntry>()
            val enumeration = zip.entries()
            while (enumeration.hasMoreElements()) {
                val entry = enumeration.nextElement()
                if (entry.isDirectory || entry.name.startsWith("__MACOSX/")) continue
                val baseName = entry.name.substringAfterLast('/')
                // Exact root-level entry always takes precedence over nested files.
                if (entry.name == baseName || baseName !in map) {
                    map[baseName] = entry
                }
            }
            return map
        }

        private fun loadFromSource(readFile: (String) -> ByteArray?): Schedule {
            val timeZone = parseAgencyZone(readFile("agency.txt"))
            val feedInfo = parseFeedInfo(readFile("feed_info.txt"))
            val routes = parseRoutes(readFile("routes.txt"))
            val stops = parseStops(readFile("stops.txt"))
            val trips = parseTrips(readFile("trips.txt"))
            val (stopTimes, visitsByStop) = parseStopTimes(readFile("stop_times.txt"), stops, trips)
            // A stop no trip calls at (a station's own entry, an entrance, a stop out of use) has nothing to
            // show: left out, so that the map and the search only offer places a bus comes to.
            val usedStops = stops.filterKeys { it in visitsByStop }
            val shapes = parseShapes(readFile("shapes.txt"))
            val calendars = parseCalendars(readFile("calendar.txt"))
            val calendarExceptions = parseCalendarExceptions(readFile("calendar_dates.txt"))

            return Schedule(
                timeZone = timeZone,
                feedVersion = feedInfo.version,
                feedStart = feedInfo.start,
                feedEnd = feedInfo.end,
                routes = routes,
                stops = usedStops,
                trips = trips,
                stopTimes = stopTimes,
                shapes = shapes,
                calendars = calendars,
                calendarExceptions = calendarExceptions,
                visitsByStop = visitsByStop,
            )
        }

        private fun parseAgencyZone(bytes: ByteArray?): ZoneId {
            if (bytes == null) return DEFAULT_ZONE
            val csv = CSVFile(bytes)
            val tzCol = csv.header["agency_timezone"] ?: return DEFAULT_ZONE
            var resolved: ZoneId? = null
            csv.forEachRow { row ->
                if (resolved != null) return@forEachRow
                val raw = row.string(tzCol).trim()
                if (raw.isNotEmpty()) {
                    resolved = try {
                        ZoneId.of(raw)
                    } catch (_: Exception) {
                        null
                    }
                }
            }
            return resolved ?: DEFAULT_ZONE
        }

        private data class FeedInfo(
            val version: String,
            val start: ServiceDate?,
            val end: ServiceDate?,
        )

        private fun parseFeedInfo(bytes: ByteArray?): FeedInfo {
            if (bytes == null) return FeedInfo("", null, null)
            val csv = CSVFile(bytes)
            val verCol = csv.header["feed_version"]
            val startCol = csv.header["feed_start_date"]
            val endCol = csv.header["feed_end_date"]
            var info: FeedInfo? = null
            csv.forEachRow { row ->
                if (info != null) return@forEachRow
                info = FeedInfo(
                    version = row.string(verCol).trim(),
                    start = ServiceDate.parseValid(row.int(startCol)),
                    end = ServiceDate.parseValid(row.int(endCol)),
                )
            }
            return info ?: FeedInfo("", null, null)
        }

        private fun parseRoutes(bytes: ByteArray?): Map<String, Route> {
            if (bytes == null) return emptyMap()
            val csv = CSVFile(bytes)
            val idCol = csv.header["route_id"]
            val shortCol = csv.header["route_short_name"]
            val longCol = csv.header["route_long_name"]
            val colorCol = csv.header["route_color"]
            val textColorCol = csv.header["route_text_color"]
            val sortOrderCol = csv.header["route_sort_order"]

            val routes = LinkedHashMap<String, Route>()
            csv.forEachRow { row ->
                val id = row.string(idCol).trim()
                if (id.isEmpty()) return@forEachRow
                routes[id] = Route(
                    id = id,
                    shortName = row.string(shortCol).trim().ifEmpty { id },
                    longName = row.string(longCol).trim(),
                    colorHex = row.string(colorCol).trim().ifEmpty { "5A6B7B" },
                    textColorHex = row.string(textColorCol).trim().ifEmpty { "FFFFFF" },
                    sortOrder = row.int(sortOrderCol) ?: Int.MAX_VALUE,
                )
            }
            return routes
        }

        private fun parseStops(bytes: ByteArray?): Map<String, Stop> {
            if (bytes == null) return emptyMap()
            val csv = CSVFile(bytes)
            val idCol = csv.header["stop_id"]
            val codeCol = csv.header["stop_code"]
            val nameCol = csv.header["stop_name"]
            val latCol = csv.header["stop_lat"]
            val lonCol = csv.header["stop_lon"]
            val facingCol = csv.header["cardinal_direction"]
            val wheelchairCol = csv.header["wheelchair_boarding"]

            val stops = LinkedHashMap<String, Stop>()
            csv.forEachRow { row ->
                val id = row.string(idCol).trim()
                if (id.isEmpty()) return@forEachRow
                val lat = row.double(latCol) ?: return@forEachRow
                val lon = row.double(lonCol) ?: return@forEachRow
                stops[id] = Stop(
                    id = id,
                    code = row.string(codeCol).trim(),
                    name = row.string(nameCol).trim(),
                    latitude = lat,
                    longitude = lon,
                    facing = row.int(facingCol),
                    wheelchairBoarding = row.int(wheelchairCol) ?: 0,
                )
            }
            return stops
        }

        private fun parseTrips(bytes: ByteArray?): Map<String, Trip> {
            if (bytes == null) return emptyMap()
            val csv = CSVFile(bytes)
            val idCol = csv.header["trip_id"]
            val routeCol = csv.header["route_id"]
            val serviceCol = csv.header["service_id"]
            val headsignCol = csv.header["trip_headsign"]
            val dirNameCol = csv.header["trip_direction_name"]
            val dirIdCol = csv.header["direction_id"]
            val shapeCol = csv.header["shape_id"]
            val blockCol = csv.header["block_id"]
            val wheelchairCol = csv.header["wheelchair_accessible"]

            val pool = HashMap<String, String>()
            fun intern(s: String): String = if (s.isEmpty()) "" else pool.getOrPut(s) { s }

            val trips = LinkedHashMap<String, Trip>()
            csv.forEachRow { row ->
                val id = row.string(idCol).trim()
                if (id.isEmpty()) return@forEachRow
                trips[id] = Trip(
                    id = id,
                    routeId = intern(row.string(routeCol).trim()),
                    serviceId = intern(row.string(serviceCol).trim()),
                    headsign = intern(row.string(headsignCol).trim()),
                    directionName = intern(row.string(dirNameCol).trim()),
                    directionId = row.int(dirIdCol) ?: 0,
                    shapeId = intern(row.string(shapeCol).trim()),
                    blockId = intern(row.string(blockCol).trim()),
                    wheelchairAccessible = row.int(wheelchairCol) ?: 0,
                )
            }
            return trips
        }

        private fun parseStopTimes(
            bytes: ByteArray?,
            stops: Map<String, Stop>,
            trips: Map<String, Trip>,
        ): Pair<Map<String, List<StopTime>>, Map<String, List<StopVisit>>> {
            if (bytes == null) return emptyMap<String, List<StopTime>>() to emptyMap()
            val csv = CSVFile(bytes)
            val tripCol = csv.header["trip_id"]
            val arrCol = csv.header["arrival_time"]
            val depCol = csv.header["departure_time"]
            val stopCol = csv.header["stop_id"]
            val seqCol = csv.header["stop_sequence"]
            val pickupCol = csv.header["pickup_type"]
            val dropOffCol = csv.header["drop_off_type"]

            val byTrip = HashMap<String, MutableList<StopTime>>(trips.size.coerceAtLeast(16))
            val byStop = HashMap<String, MutableList<StopVisit>>(stops.size.coerceAtLeast(16))

            csv.forEachRow { row ->
                val rawTripId = row.string(tripCol).trim()
                if (rawTripId.isEmpty()) return@forEachRow
                val rawStopId = row.string(stopCol).trim()
                if (rawStopId.isEmpty()) return@forEachRow
                val sequence = row.int(seqCol) ?: return@forEachRow

                val arr = parseGTFSTime(row.string(arrCol))
                val dep = parseGTFSTime(row.string(depCol))
                val arrival = arr ?: dep ?: return@forEachRow
                val departure = dep ?: arrival

                val tripId = trips[rawTripId]?.id ?: rawTripId
                val stopId = stops[rawStopId]?.id ?: rawStopId

                // 1 means "not here"; 2 and 3 (ask the operator or the driver) still let a rider on or off.
                val boards = row.int(pickupCol) != 1
                val alights = row.int(dropOffCol) != 1
                byTrip.getOrPut(tripId) { ArrayList() }
                    .add(StopTime(stopId, sequence, arrival, departure, boards = boards, alights = alights))
                byStop.getOrPut(stopId) { ArrayList() }
                    .add(StopVisit(tripId, sequence, arrival, departure, boards = boards))
            }

            for (list in byTrip.values) {
                if (list.size > 1) list.sortBy { it.sequence }
            }
            val visitOrder = compareBy<StopVisit> { it.departure }
                .thenBy { it.arrival }
                .thenBy { it.tripId }
                .thenBy { it.sequence }
            for (list in byStop.values) {
                if (list.size > 1) list.sortWith(visitOrder)
            }

            return byTrip to byStop
        }

        private class ShapePoint(
            val sequence: Int,
            val latitude: Double,
            val longitude: Double,
        )

        private fun parseShapes(bytes: ByteArray?): Map<String, List<Coordinate>> {
            if (bytes == null) return emptyMap()
            val csv = CSVFile(bytes)
            val idCol = csv.header["shape_id"]
            val latCol = csv.header["shape_pt_lat"]
            val lonCol = csv.header["shape_pt_lon"]
            val seqCol = csv.header["shape_pt_sequence"]

            val raw = HashMap<String, MutableList<ShapePoint>>()
            csv.forEachRow { row ->
                val id = row.string(idCol).trim()
                if (id.isEmpty()) return@forEachRow
                val lat = row.double(latCol) ?: return@forEachRow
                val lon = row.double(lonCol) ?: return@forEachRow
                val seq = row.int(seqCol) ?: return@forEachRow
                raw.getOrPut(id) { mutableListOf() }.add(ShapePoint(seq, lat, lon))
            }

            val shapes = HashMap<String, List<Coordinate>>(raw.size)
            for ((id, points) in raw) {
                if (points.size > 1) points.sortBy { it.sequence }
                shapes[id] = points.map { Coordinate(it.latitude, it.longitude) }
            }
            return shapes
        }

        private fun parseCalendars(bytes: ByteArray?): Map<String, ServiceCalendar> {
            if (bytes == null) return emptyMap()
            val csv = CSVFile(bytes)
            val idCol = csv.header["service_id"]
            val monCol = csv.header["monday"]
            val tueCol = csv.header["tuesday"]
            val wedCol = csv.header["wednesday"]
            val thuCol = csv.header["thursday"]
            val friCol = csv.header["friday"]
            val satCol = csv.header["saturday"]
            val sunCol = csv.header["sunday"]
            val startCol = csv.header["start_date"]
            val endCol = csv.header["end_date"]

            val calendars = LinkedHashMap<String, ServiceCalendar>()
            csv.forEachRow { row ->
                val id = row.string(idCol).trim()
                if (id.isEmpty()) return@forEachRow
                val weekdays = listOf(
                    row.int(monCol) == 1,
                    row.int(tueCol) == 1,
                    row.int(wedCol) == 1,
                    row.int(thuCol) == 1,
                    row.int(friCol) == 1,
                    row.int(satCol) == 1,
                    row.int(sunCol) == 1,
                )
                calendars[id] = ServiceCalendar(
                    weekdays = weekdays,
                    startDate = row.int(startCol) ?: 0,
                    endDate = row.int(endCol) ?: 99_999_999,
                )
            }
            return calendars
        }

        private fun parseCalendarExceptions(bytes: ByteArray?): Map<String, Map<ServiceDate, Int>> {
            if (bytes == null) return emptyMap()
            val csv = CSVFile(bytes)
            val idCol = csv.header["service_id"]
            val dateCol = csv.header["date"]
            val typeCol = csv.header["exception_type"]

            val exceptions = HashMap<String, MutableMap<ServiceDate, Int>>()
            csv.forEachRow { row ->
                val id = row.string(idCol).trim()
                if (id.isEmpty()) return@forEachRow
                val date = ServiceDate.parseValid(row.int(dateCol)) ?: return@forEachRow
                val type = row.int(typeCol) ?: return@forEachRow
                exceptions.getOrPut(id) { HashMap() }[date] = type
            }
            return exceptions
        }
    }
}
