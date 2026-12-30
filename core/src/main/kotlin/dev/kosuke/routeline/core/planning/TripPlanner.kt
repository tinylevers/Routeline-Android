package dev.kosuke.routeline.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/** Parameters controlling walking limits, transfer slack, accessibility, and search bounds. */
data class PlanOptions(
    val maxWalkMeters: Double = 800.0,
    val transferWalkMeters: Double = 250.0,
    val stopAccessMeters: Double = 200.0,
    val walkSpeed: Double = 1.25,
    val walkDetourFactor: Double = 1.3,
    val minTransferSeconds: Double = 60.0,
    val maxRides: Int = 4,
    val accessibleOnly: Boolean = false,
    val searchWindowSeconds: Double = 4.0 * 3600.0,
    val maxJourneys: Int = 6,
)

/**
 * Round-based Connection Scan transit trip planner supporting walking access, inter-stop transfers,
 * accessibility filtering, and live GTFS-Realtime trip predictions.
 */
class TripPlanner(val schedule: Schedule) {
    private val stopList: List<Stop>
    private val stopIndex: Map<String, Int>
    private val grid: Map<Long, List<Int>>
    private val tripList: List<Trip>
    private val tripIndex: Map<String, Int>

    private var cachedTransferRadius: Double = Double.NaN
    private var cachedFootpaths: Array<List<Footpath>> = emptyArray()

    init {
        val sortedStops = schedule.stops.values
            .filter { it.latitude.isFinite() && it.longitude.isFinite() }
            .sortedBy { it.id }
        stopList = sortedStops
        val idxMap = HashMap<String, Int>(sortedStops.size)
        val cellBuckets = HashMap<Long, MutableList<Int>>()
        for (i in sortedStops.indices) {
            val s = sortedStops[i]
            idxMap[s.id] = i
            val key = cellKey(cellCoord(s.latitude), cellCoord(s.longitude))
            cellBuckets.getOrPut(key) { mutableListOf() }.add(i)
        }
        stopIndex = idxMap
        grid = cellBuckets

        val sortedTrips = schedule.trips.values.sortedBy { it.id }
        tripList = sortedTrips
        val tMap = HashMap<String, Int>(sortedTrips.size)
        for (i in sortedTrips.indices) {
            tMap[sortedTrips[i].id] = i
        }
        tripIndex = tMap
    }

    private data class StopAccess(
        val stopIdx: Int,
        val seconds: Double,
        val meters: Double,
    )

    private data class Footpath(
        val toStop: Int,
        val meters: Double,
    )

    private data class Connection(
        val tripIdx: Int,
        val tripInstanceKey: Long,
        val hopIndex: Int,
        val fromStop: Int,
        val toStop: Int,
        val departure: Double,
        val arrival: Double,
        val departInstant: Instant,
        val arriveInstant: Instant,
        val delay: Int?,
        val isLive: Boolean,
        /** The timetable lets riders on at [fromStop], and off at [toStop]. */
        val boards: Boolean,
        val alights: Boolean,
    )

    private class Boarded(
        val boardStop: Int,
        val boardConnIdx: Int,
        val boardHopIndex: Int,
        var lastHopIndex: Int,
        val boardLabel: Label,
    )

    private class Label(
        val stopIdx: Int,
        val arrival: Double,
        val arrivedByBus: Boolean,
        val previous: Label?,
        val boardConnIdx: Int,
        val alightConnIdx: Int,
        val walkMeters: Double,
    )

    /** Finds Pareto-optimal transit and walk journeys departing at or after [departAt]. */
    fun planDepartAt(
        from: PlanPoint,
        to: PlanPoint,
        departAt: Instant,
        options: PlanOptions = PlanOptions(),
        predictions: List<TripPrediction> = emptyList(),
        vehicles: List<VehicleSample> = emptyList(),
    ): List<Journey> {
        if (!validateInputs(from, to, options)) return emptyList()
        val safeWindow = options.searchWindowSeconds.coerceAtMost(MAX_SEARCH_WINDOW_SECONDS)
        val scan1Conns = buildConnections(
            searchStart = departAt,
            searchWindow = safeWindow,
            maxArrivalSeconds = null,
            options = options,
            predictions = predictions,
            vehicles = vehicles,
        )
        val firstScan = forwardScan(from, to, departAt, options, scan1Conns)
        val combined = ArrayList<Journey>(firstScan.size * 2)
        combined.addAll(firstScan)

        val latestBusDep = firstScan.asSequence()
            .filter { it.rides.isNotEmpty() }
            .maxOfOrNull { it.departure }
        if (latestBusDep != null) {
            val secondStart = maxOf(departAt, safePlusSeconds(latestBusDep, RESCAN_STEP_SECONDS))
            if (secondStart.isAfter(departAt)) {
                val scan2Conns = buildConnections(
                    searchStart = secondStart,
                    searchWindow = safeWindow,
                    maxArrivalSeconds = null,
                    options = options,
                    predictions = predictions,
                    vehicles = vehicles,
                )
                combined.addAll(forwardScan(from, to, secondStart, options, scan2Conns))
            }
        }

        return select(combined, options.maxJourneys)
    }

    /** Finds journeys arriving no later than [arriveBy], sorted latest-departure first. */
    fun planArriveBy(
        from: PlanPoint,
        to: PlanPoint,
        arriveBy: Instant,
        options: PlanOptions = PlanOptions(),
        predictions: List<TripPrediction> = emptyList(),
        vehicles: List<VehicleSample> = emptyList(),
        earliestStart: Instant = Instant.now(),
    ): List<Journey> {
        if (!validateInputs(from, to, options)) return emptyList()
        if (earliestStart.isAfter(arriveBy)) return emptyList()

        val safeWindow = options.searchWindowSeconds.coerceAtMost(MAX_SEARCH_WINDOW_SECONDS)
        val lookback = minOf(ARRIVE_BY_LOOKBACK_SECONDS, safeWindow)
        val initialCursor = maxOf(earliestStart, safePlusSecondsDouble(arriveBy, -lookback))
        if (initialCursor.isAfter(arriveBy)) return emptyList()

        val initialRemaining = secondsBetween(initialCursor, arriveBy)
        if (!initialRemaining.isFinite() || initialRemaining < 0.0) return emptyList()
        val allConns = buildConnections(
            searchStart = initialCursor,
            searchWindow = minOf(safeWindow, initialRemaining),
            maxArrivalSeconds = initialRemaining,
            options = options,
            predictions = predictions,
            vehicles = vehicles,
        )

        var cursor = initialCursor
        var startIdx = 0
        val collected = mutableListOf<Journey>()
        for (attempt in 0 until MAX_ARRIVE_BY_SCANS) {
            val remaining = secondsBetween(cursor, arriveBy)
            if (!remaining.isFinite() || remaining < 0.0) break

            val offset = secondsBetween(initialCursor, cursor)
            while (startIdx < allConns.size && allConns[startIdx].departInstant.isBefore(cursor)) {
                startIdx++
            }
            if (startIdx >= allConns.size) break

            val conns = if (offset == 0.0) {
                allConns
            } else {
                ArrayList<Connection>(allConns.size - startIdx).apply {
                    for (i in startIdx until allConns.size) {
                        val c = allConns[i]
                        val depSec = c.departure - offset
                        val arrSec = c.arrival - offset
                        if (depSec <= safeWindow && arrSec <= remaining) {
                            add(c.copy(departure = depSec, arrival = arrSec))
                        }
                    }
                }
            }
            if (conns.isEmpty()) break

            val found = forwardScan(from, to, cursor, options, conns, includeDirectWalk = false)
                .filter { !it.arrival.isAfter(arriveBy) }

            val inTimeBuses = found.filter { it.rides.isNotEmpty() }
            collected.addAll(inTimeBuses)
            if (inTimeBuses.isEmpty()) break

            val latestBusDep = inTimeBuses.maxOf { it.departure }
            val nextCursor = safePlusSeconds(latestBusDep, RESCAN_STEP_SECONDS)
            if (!nextCursor.isAfter(cursor) || nextCursor.isAfter(arriveBy)) break
            cursor = nextCursor
        }

        val directMeters = Geometry.distance(from.coordinate, to.coordinate)
        if (directMeters.isFinite() && directMeters <= options.maxWalkMeters) {
            val walkSeconds = directMeters * options.walkDetourFactor / options.walkSpeed
            if (walkSeconds.isFinite()) {
                val walkStart = safePlusSecondsDouble(arriveBy, -walkSeconds)
                if (!walkStart.isBefore(earliestStart)) {
                    collected.add(
                        Journey(
                            legs = listOf(
                                JourneyLeg.Walk(
                                    WalkLeg(
                                        from = from,
                                        to = to,
                                        start = walkStart,
                                        end = arriveBy,
                                        meters = normalizeZero(directMeters),
                                    ),
                                ),
                            ),
                        ),
                    )
                }
            }
        }

        val selected = select(collected, options.maxJourneys * 2)
        return selected
            .sortedWith(
                compareByDescending<Journey> { it.departure }
                    .thenByDescending { it.arrival }
                    .thenBy { it.transfers }
                    .thenBy { it.id },
            )
            .take(options.maxJourneys)
    }

    private fun validateInputs(from: PlanPoint, to: PlanPoint, options: PlanOptions): Boolean {
        if (options.maxJourneys <= 0) return false
        if (!isFiniteCoord(from.coordinate) || !isFiniteCoord(to.coordinate)) return false
        if (!options.walkSpeed.isFinite() || options.walkSpeed <= 0.0) return false
        if (!options.walkDetourFactor.isFinite() || options.walkDetourFactor <= 0.0) return false
        if (!options.searchWindowSeconds.isFinite() || options.searchWindowSeconds <= 0.0) return false
        if (!options.maxWalkMeters.isFinite()) return false
        if (!options.transferWalkMeters.isFinite()) return false
        if (!options.stopAccessMeters.isFinite()) return false
        if (!options.minTransferSeconds.isFinite()) return false
        return true
    }

    private fun forEachStopWithin(center: Coordinate, maxMeters: Double, body: (Int) -> Unit) {
        if (maxMeters < 0.0) return
        val cosLat = kotlin.math.cos(Math.toRadians(center.latitude)).coerceAtLeast(0.01)
        val latSpanLong = ceil(maxMeters / (CELL_DEGREES * MIN_LAT_METERS_PER_DEGREE)).toLong().coerceAtLeast(1L)
        val lonSpanLong = ceil(maxMeters / (CELL_DEGREES * MIN_LAT_METERS_PER_DEGREE * cosLat)).toLong().coerceAtLeast(1L)
        if (latSpanLong > 32L || lonSpanLong > 32L) {
            for (i in stopList.indices) body(i)
            return
        }
        val latSpan = latSpanLong.toInt()
        val lonSpan = lonSpanLong.toInt()
        val cx = cellCoord(center.latitude)
        val cy = cellCoord(center.longitude)
        for (dx in -latSpan..latSpan) {
            for (dy in -lonSpan..lonSpan) {
                val bucket = grid[cellKey(cx + dx, cy + dy)] ?: continue
                for (i in bucket) body(i)
            }
        }
    }

    private fun accessStops(point: PlanPoint, options: PlanOptions): List<StopAccess> {
        val chosenIdx = point.stopId?.let { stopIndex[it] }
        val result = mutableListOf<StopAccess>()
        if (chosenIdx != null) {
            result.add(StopAccess(chosenIdx, 0.0, 0.0))
            val radius = minOf(options.stopAccessMeters, options.maxWalkMeters)
            if (radius > 0.0) {
                forEachStopWithin(point.coordinate, radius) { i ->
                    if (i == chosenIdx) return@forEachStopWithin
                    val s = stopList[i]
                    val meters = Geometry.distance(point.coordinate, Coordinate(s.latitude, s.longitude))
                    if (meters.isFinite() && meters <= radius) {
                        val secs = meters * options.walkDetourFactor / options.walkSpeed
                        if (secs.isFinite()) {
                            result.add(StopAccess(i, secs, normalizeZero(meters)))
                        }
                    }
                }
            }
        } else if (options.maxWalkMeters >= 0.0) {
            forEachStopWithin(point.coordinate, options.maxWalkMeters) { i ->
                val s = stopList[i]
                val meters = Geometry.distance(point.coordinate, Coordinate(s.latitude, s.longitude))
                if (meters.isFinite() && meters <= options.maxWalkMeters) {
                    val secs = meters * options.walkDetourFactor / options.walkSpeed
                    if (secs.isFinite()) {
                        result.add(StopAccess(i, secs, normalizeZero(meters)))
                    }
                }
            }
        }
        result.sortWith(compareBy<StopAccess> { it.seconds }.thenBy { stopList[it.stopIdx].id })
        return if (result.size > MAX_ACCESS_STOPS) result.subList(0, MAX_ACCESS_STOPS) else result
    }

    private fun footpaths(maxMeters: Double): Array<List<Footpath>> {
        if (maxMeters <= 0.0) return Array(stopList.size) { emptyList() }
        synchronized(this) {
            if (cachedTransferRadius == maxMeters && cachedFootpaths.size == stopList.size) {
                return cachedFootpaths
            }
            val n = stopList.size
            val result = Array<List<Footpath>>(n) { emptyList() }
            val latCellMeters = CELL_DEGREES * MIN_LAT_METERS_PER_DEGREE
            val latSpanLong = ceil(maxMeters / latCellMeters).toLong().coerceAtLeast(1L)
            val maxLatSpan = latSpanLong.coerceAtMost(32L).toInt()

            for (i in 0 until n) {
                val a = stopList[i]
                val coordA = Coordinate(a.latitude, a.longitude)
                val list = mutableListOf<Footpath>()

                val extremeLat = (abs(a.latitude) + latSpanLong * CELL_DEGREES).coerceAtMost(90.0)
                val cosLat = kotlin.math.cos(Math.toRadians(extremeLat))
                val lonCellMeters = latCellMeters * cosLat
                val lonSpanLong = if (lonCellMeters > 1.0) {
                    ceil(maxMeters / lonCellMeters).toLong().coerceAtLeast(1L)
                } else {
                    Long.MAX_VALUE
                }
                val nearAntimeridian = abs(a.longitude) + (if (lonSpanLong <= 32L) lonSpanLong * CELL_DEGREES else 180.0) >= 179.9
                val useGrid = !nearAntimeridian &&
                    latSpanLong <= 32L &&
                    lonSpanLong <= 32L &&
                    (2L * latSpanLong + 1L) * (2L * lonSpanLong + 1L) < n.toLong()

                if (useGrid) {
                    val cx = cellCoord(a.latitude)
                    val cy = cellCoord(a.longitude)
                    val lonSpan = lonSpanLong.toInt()
                    for (dx in -maxLatSpan..maxLatSpan) {
                        for (dy in -lonSpan..lonSpan) {
                            val bucket = grid[cellKey(cx + dx, cy + dy)] ?: continue
                            for (j in bucket) {
                                if (j == i) continue
                                val b = stopList[j]
                                val meters = Geometry.distance(coordA, Coordinate(b.latitude, b.longitude))
                                if (meters.isFinite() && meters <= maxMeters) {
                                    list.add(Footpath(j, normalizeZero(meters)))
                                }
                            }
                        }
                    }
                } else {
                    for (j in 0 until n) {
                        if (j == i) continue
                        val b = stopList[j]
                        val meters = Geometry.distance(coordA, Coordinate(b.latitude, b.longitude))
                        if (meters.isFinite() && meters <= maxMeters) {
                            list.add(Footpath(j, normalizeZero(meters)))
                        }
                    }
                }
                if (list.size > 1) {
                    list.sortWith(compareBy<Footpath> { it.meters }.thenBy { stopList[it.toStop].id })
                }
                result[i] = list
            }
            cachedTransferRadius = maxMeters
            cachedFootpaths = result
            return result
        }
    }

    private fun buildConnections(
        searchStart: Instant,
        searchWindow: Double,
        maxArrivalSeconds: Double?,
        options: PlanOptions,
        predictions: List<TripPrediction>,
        vehicles: List<VehicleSample>,
    ): List<Connection> {
        val tz = schedule.timeZone
        if (schedule.calendars.isEmpty() && schedule.calendarExceptions.isEmpty()) {
            return emptyList()
        }
        val windowEnd = safePlusSecondsDouble(searchStart, searchWindow)
        if (windowEnd.isBefore(MIN_GTFS_INSTANT) || searchStart.isAfter(MAX_GTFS_INSTANT)) {
            return emptyList()
        }
        val clampedStart = maxOf(searchStart, MIN_GTFS_INSTANT)
        val clampedEnd = minOf(windowEnd, MAX_GTFS_INSTANT)
        val firstDate = ServiceDate.from(clampedStart, tz).adding(-1, tz)
        val lastDate = ServiceDate.latest(clampedEnd, tz)

        val predictionsByTrip = HashMap<String, MutableList<TripPrediction>>(predictions.size)
        for (p in predictions) {
            if (p.tripId.isNotEmpty()) {
                predictionsByTrip.getOrPut(p.tripId) { mutableListOf() }.add(p)
            }
        }
        val vehiclesByTrip = HashMap<String, MutableList<VehicleSample>>(vehicles.size)
        for (v in vehicles) {
            if (v.tripId.isNotEmpty()) {
                vehiclesByTrip.getOrPut(v.tripId) { mutableListOf() }.add(v)
            }
        }

        val connections = mutableListOf<Connection>()
        var date = firstDate
        var dateIdx = 0
        while (date <= lastDate) {
            val dateStr = date.value.toString()
            val activeServices = schedule.activeServiceIds(date)
            if (activeServices.isNotEmpty()) {
                val origin = date.timeOrigin(tz)
                for (tIdx in tripList.indices) {
                    val trip = tripList[tIdx]
                    if (trip.serviceId !in activeServices) continue
                    if (options.accessibleOnly && trip.wheelchairAccessible == 2) continue
                    val times = schedule.stopTimes[trip.id] ?: continue
                    if (times.size < 2) continue

                    val prediction = predictionsByTrip[trip.id]?.firstOrNull { p ->
                        p.startDate.isEmpty() || p.startDate == dateStr
                    }
                    if (prediction != null && isCancelledRelationship(prediction.scheduleRelationship)) continue

                    val delayAt = HashMap<Int, Int>()
                    val skippedSequences = HashSet<Int>()
                    if (prediction != null) {
                        var lastDelay: Int? = null
                        for (st in times) {
                            val stopPred = findStopPrediction(prediction, st.sequence, st.stopId)
                            if (stopPred != null && isSkippedStop(stopPred)) {
                                skippedSequences.add(st.sequence)
                                continue
                            }
                            if (stopPred != null) {
                                val predTime = stopPred.departure ?: stopPred.arrival
                                val computed: Int? = when {
                                    predTime != null -> {
                                        val schedSec = if (stopPred.departure != null) {
                                            st.departure.toLong()
                                        } else {
                                            st.arrival.toLong()
                                        }
                                        val schedTime = origin.plusSeconds(schedSec)
                                        val diff = secondsBetween(schedTime, predTime)
                                        if (diff.isFinite() && abs(diff) < MAX_PLAUSIBLE_DELAY_SECONDS) {
                                            diff.roundToIntClamped()
                                        } else {
                                            null
                                        }
                                    }
                                    stopPred.departureDelay != null -> stopPred.departureDelay
                                    stopPred.arrivalDelay != null -> stopPred.arrivalDelay
                                    else -> null
                                }
                                if (computed != null && abs(computed.toLong()) < MAX_PLAUSIBLE_DELAY_SECONDS.toLong()) {
                                    delayAt[st.sequence] = computed
                                    lastDelay = computed
                                    continue
                                }
                            }
                            if (lastDelay != null) {
                                delayAt[st.sequence] = lastDelay
                            }
                        }
                        if (delayAt.isEmpty() &&
                            prediction.delay != null &&
                            abs(prediction.delay.toLong()) < MAX_PLAUSIBLE_DELAY_SECONDS.toLong()
                        ) {
                            for (st in times) {
                                if (st.sequence !in skippedSequences) {
                                    delayAt[st.sequence] = prediction.delay
                                }
                            }
                        }
                    }
                    val hasMatchingVehicle = vehiclesByTrip[trip.id]?.any { v ->
                        v.startDate.isEmpty() || v.startDate == dateStr
                    } == true
                    val isLive = delayAt.isNotEmpty() && hasMatchingVehicle
                    val instanceKey = (tIdx.toLong() shl 32) or (dateIdx.toLong() and 0xFFFF_FFFFL)

                    val activeTimes = if (skippedSequences.isEmpty()) {
                        times
                    } else {
                        times.filter { it.sequence !in skippedSequences }
                    }
                    if (activeTimes.size < 2) continue

                    var prevArrInstant: Instant? = null
                    for (k in 0 until activeTimes.size - 1) {
                        val depSt = activeTimes[k]
                        val arrSt = activeTimes[k + 1]
                        val fromIdx = stopIndex[depSt.stopId] ?: continue
                        val toIdx = stopIndex[arrSt.stopId] ?: continue

                        val depDelay = delayAt[depSt.sequence] ?: 0
                        val arrDelay = delayAt[arrSt.sequence] ?: depDelay
                        var depInstant = origin.plusSeconds(depSt.departure.toLong() + depDelay.toLong())
                        if (prevArrInstant != null && depInstant.isBefore(prevArrInstant)) {
                            depInstant = prevArrInstant
                        }
                        var arrInstant = origin.plusSeconds(arrSt.arrival.toLong() + arrDelay.toLong())
                        if (arrInstant.isBefore(depInstant)) {
                            arrInstant = depInstant
                        }
                        prevArrInstant = arrInstant

                        val depSec = secondsBetween(searchStart, depInstant)
                        if (!depSec.isFinite() || depSec < 0.0 || depSec > searchWindow) continue
                        val arrSec = secondsBetween(searchStart, arrInstant)
                        if (!arrSec.isFinite()) continue
                        if (maxArrivalSeconds != null && arrSec > maxArrivalSeconds) continue

                        connections.add(
                            Connection(
                                tripIdx = tIdx,
                                tripInstanceKey = instanceKey,
                                hopIndex = k,
                                fromStop = fromIdx,
                                toStop = toIdx,
                                departure = depSec,
                                arrival = arrSec,
                                departInstant = depInstant,
                                arriveInstant = arrInstant,
                                delay = delayAt[depSt.sequence],
                                isLive = isLive,
                                boards = depSt.boards,
                                alights = arrSt.alights,
                            ),
                        )
                    }
                }
            }
            date = date.adding(1, tz)
            dateIdx++
        }

        connections.sortWith(
            compareBy<Connection> { it.departure }
                .thenBy { it.arrival }
                .thenBy { it.tripInstanceKey }
                .thenBy { it.hopIndex },
        )
        return connections
    }

    private fun forwardScan(
        from: PlanPoint,
        to: PlanPoint,
        searchStart: Instant,
        options: PlanOptions,
        connections: List<Connection>,
        includeDirectWalk: Boolean = true,
    ): List<Journey> {
        val nStops = stopList.size
        val results = mutableListOf<Journey>()

        var bestTotal = Double.POSITIVE_INFINITY
        if (includeDirectWalk) {
            val directMeters = Geometry.distance(from.coordinate, to.coordinate)
            if (directMeters.isFinite() && directMeters <= options.maxWalkMeters) {
                val walkSecs = directMeters * options.walkDetourFactor / options.walkSpeed
                if (walkSecs.isFinite()) {
                    bestTotal = walkSecs
                    results.add(
                        Journey(
                            legs = listOf(
                                JourneyLeg.Walk(
                                    WalkLeg(
                                        from = from,
                                        to = to,
                                        start = searchStart,
                                        end = safePlusSecondsDouble(searchStart, walkSecs),
                                        meters = normalizeZero(directMeters),
                                    ),
                                ),
                            ),
                        ),
                    )
                }
            }
        }

        val effectiveMaxRides = options.maxRides.coerceAtLeast(0)
        if (effectiveMaxRides == 0 || nStops == 0 || connections.isEmpty()) {
            return results
        }

        val startAccess = accessStops(from, options)
        val endAccess = accessStops(to, options)
        if (startAccess.isEmpty() || endAccess.isEmpty()) {
            return results
        }

        val usable = BooleanArray(nStops) { s ->
            !options.accessibleOnly || stopList[s].wheelchairBoarding != 2
        }
        val minTransfer = options.minTransferSeconds.coerceAtLeast(0.0)
        val paths = footpaths(options.transferWalkMeters)

        var prev = Array<Label?>(nStops) { null }
        for (acc in startAccess) {
            val existing = prev[acc.stopIdx]
            if (existing == null || acc.seconds < existing.arrival) {
                prev[acc.stopIdx] = Label(
                    stopIdx = acc.stopIdx,
                    arrival = acc.seconds,
                    arrivedByBus = false,
                    previous = null,
                    boardConnIdx = -1,
                    alightConnIdx = -1,
                    walkMeters = acc.meters,
                )
            }
        }

        for (round in 1..effectiveMaxRides) {
            val curr = prev.copyOf()
            val boarded = HashMap<Long, Boarded>()
            val improvedStops = HashSet<Int>()

            for (cIdx in connections.indices) {
                val c = connections[cIdx]
                if (c.departure > bestTotal) break
                var board = boarded[c.tripInstanceKey]
                val canExtend = if (board == null) {
                    val prevLabel = prev[c.fromStop]
                    if (prevLabel != null && usable[c.fromStop] && c.boards) {
                        val needed = if (prevLabel.arrivedByBus) {
                            prevLabel.arrival + minTransfer
                        } else {
                            prevLabel.arrival
                        }
                        if (needed <= c.departure) {
                            board = Boarded(c.fromStop, cIdx, c.hopIndex, c.hopIndex, prevLabel)
                            boarded[c.tripInstanceKey] = board
                            true
                        } else {
                            false
                        }
                    } else {
                        false
                    }
                } else if (c.hopIndex > board.lastHopIndex) {
                    board.lastHopIndex = c.hopIndex
                    true
                } else {
                    false
                }
                if (canExtend && board != null && usable[c.toStop] && c.alights) {
                    val existing = curr[c.toStop]
                    if (existing == null || c.arrival < existing.arrival) {
                        curr[c.toStop] = Label(
                            stopIdx = c.toStop,
                            arrival = c.arrival,
                            arrivedByBus = true,
                            previous = board.boardLabel,
                            boardConnIdx = board.boardConnIdx,
                            alightConnIdx = cIdx,
                            walkMeters = 0.0,
                        )
                        improvedStops.add(c.toStop)
                    }
                }
            }

            if (improvedStops.isEmpty()) break

            val relaxedFrom = improvedStops.toList()
            for (s in relaxedFrom) {
                val label = curr[s] ?: continue
                for (fp in paths[s]) {
                    if (!usable[fp.toStop]) continue
                    val walkSecs = fp.meters * options.walkDetourFactor / options.walkSpeed
                    if (!walkSecs.isFinite()) continue
                    val arr = label.arrival + walkSecs
                    val existing = curr[fp.toStop]
                    if (existing == null || arr < existing.arrival) {
                        curr[fp.toStop] = Label(
                            stopIdx = fp.toStop,
                            arrival = arr,
                            arrivedByBus = false,
                            previous = label,
                            boardConnIdx = -1,
                            alightConnIdx = -1,
                            walkMeters = fp.meters,
                        )
                    }
                }
            }

            var bestEndAccess: StopAccess? = null
            var bestEndLabel: Label? = null
            var bestRoundTotal = Double.POSITIVE_INFINITY
            for (acc in endAccess) {
                if (!usable[acc.stopIdx]) continue
                val label = curr[acc.stopIdx] ?: continue
                if (label.previous == null && label.boardConnIdx == -1) continue
                val total = label.arrival + acc.seconds
                if (total < bestRoundTotal) {
                    bestRoundTotal = total
                    bestEndAccess = acc
                    bestEndLabel = label
                }
            }

            if (bestEndAccess != null && bestEndLabel != null && bestRoundTotal < bestTotal - 1.0) {
                bestTotal = bestRoundTotal
                reconstructJourney(from, to, bestEndLabel, bestEndAccess, searchStart, options, connections)
                    ?.let(results::add)
            }

            prev = curr
        }

        return results
    }

    private fun reconstructJourney(
        from: PlanPoint,
        to: PlanPoint,
        endLabel: Label,
        endAccess: StopAccess,
        searchStart: Instant,
        options: PlanOptions,
        connections: List<Connection>,
    ): Journey? {
        val chain = mutableListOf<Label>()
        var cursor: Label? = endLabel
        while (cursor != null) {
            chain.add(cursor)
            cursor = cursor.previous
        }
        chain.reverse()
        if (chain.isEmpty()) return null

        val legs = mutableListOf<JourneyLeg>()
        var firstRideDepart: Instant? = null
        var firstRideStop: PlanPoint? = null
        var leadWalkLabel: Label? = null

        for (label in chain) {
            if (label.previous == null) {
                if (label.walkMeters > 0.0) {
                    leadWalkLabel = label
                }
            } else if (label.arrivedByBus) {
                val boardConn = connections[label.boardConnIdx]
                val alightConn = connections[label.alightConnIdx]
                val trip = tripList[boardConn.tripIdx]
                val fromStop = stopList[boardConn.fromStop]
                val toStop = stopList[alightConn.toStop]
                val fromPoint = PlanPoint(
                    name = fromStop.name,
                    coordinate = Coordinate(fromStop.latitude, fromStop.longitude),
                    stopId = fromStop.id,
                )
                val toPoint = PlanPoint(
                    name = toStop.name,
                    coordinate = Coordinate(toStop.latitude, toStop.longitude),
                    stopId = toStop.id,
                )
                if (firstRideDepart == null) {
                    firstRideDepart = boardConn.departInstant
                    firstRideStop = fromPoint
                }
                legs.add(
                    JourneyLeg.Ride(
                        RideLeg(
                            tripId = trip.id,
                            routeId = trip.routeId,
                            headsign = trip.headsign,
                            fromStop = fromPoint,
                            toStop = toPoint,
                            depart = boardConn.departInstant,
                            arrive = alightConn.arriveInstant,
                            stopCount = alightConn.hopIndex - boardConn.hopIndex + 1,
                            delay = boardConn.delay ?: alightConn.delay,
                            isLive = boardConn.isLive,
                        ),
                    ),
                )
            } else {
                val prevStop = stopList[label.previous.stopIdx]
                val currStop = stopList[label.stopIdx]
                val startTime = safePlusSecondsDouble(searchStart, label.previous.arrival)
                val endTime = safePlusSecondsDouble(searchStart, label.arrival)
                legs.add(
                    JourneyLeg.Walk(
                        WalkLeg(
                            from = PlanPoint(
                                name = prevStop.name,
                                coordinate = Coordinate(prevStop.latitude, prevStop.longitude),
                                stopId = prevStop.id,
                            ),
                            to = PlanPoint(
                                name = currStop.name,
                                coordinate = Coordinate(currStop.latitude, currStop.longitude),
                                stopId = currStop.id,
                            ),
                            start = startTime,
                            end = endTime,
                            meters = normalizeZero(label.walkMeters),
                        ),
                    ),
                )
            }
        }

        if (leadWalkLabel != null) {
            val walkSecs = leadWalkLabel.walkMeters * options.walkDetourFactor / options.walkSpeed
            val walkEnd = firstRideDepart ?: safePlusSecondsDouble(searchStart, leadWalkLabel.arrival)
            val walkStart = safePlusSecondsDouble(walkEnd, -walkSecs)
            val stopObj = stopList[leadWalkLabel.stopIdx]
            val targetPoint = firstRideStop ?: PlanPoint(
                name = stopObj.name,
                coordinate = Coordinate(stopObj.latitude, stopObj.longitude),
                stopId = stopObj.id,
            )
            legs.add(
                0,
                JourneyLeg.Walk(
                    WalkLeg(
                        from = from,
                        to = targetPoint,
                        start = walkStart,
                        end = walkEnd,
                        meters = normalizeZero(leadWalkLabel.walkMeters),
                    ),
                ),
            )
        }

        if (endAccess.meters > 0.0) {
            val endStop = stopList[endAccess.stopIdx]
            val walkStart = legs.lastOrNull()?.end ?: safePlusSecondsDouble(searchStart, endLabel.arrival)
            val walkEnd = safePlusSecondsDouble(walkStart, endAccess.seconds)
            legs.add(
                JourneyLeg.Walk(
                    WalkLeg(
                        from = PlanPoint(
                            name = endStop.name,
                            coordinate = Coordinate(endStop.latitude, endStop.longitude),
                            stopId = endStop.id,
                        ),
                        to = to,
                        start = walkStart,
                        end = walkEnd,
                        meters = normalizeZero(endAccess.meters),
                    ),
                ),
            )
        }

        if (legs.isEmpty()) return null
        return Journey(legs = legs)
    }

    private fun select(journeys: List<Journey>, limit: Int): List<Journey> {
        if (journeys.isEmpty() || limit <= 0) return emptyList()

        val bestByPattern = LinkedHashMap<String, Journey>(journeys.size)
        for (j in journeys) {
            val key = if (j.rides.isEmpty()) {
                "WALK"
            } else {
                j.rides.joinToString(">") { "${it.tripId}@${it.fromStop.stopId ?: ""}" }
            }
            val existing = bestByPattern[key]
            if (existing == null ||
                j.arrival.isBefore(existing.arrival) ||
                (j.arrival == existing.arrival && j.departure.isAfter(existing.departure))
            ) {
                bestByPattern[key] = j
            }
        }

        val candidates = bestByPattern.values.toList()
        val nonDominated = ArrayList<Journey>(candidates.size)
        for (i in candidates.indices) {
            val b = candidates[i]
            var dominated = false
            for (j in candidates.indices) {
                if (i == j) continue
                val a = candidates[j]
                val noWorse = !a.arrival.isAfter(b.arrival) &&
                    !a.departure.isBefore(b.departure) &&
                    a.transfers <= b.transfers
                val strictlyBetter = a.arrival.isBefore(b.arrival) ||
                    a.departure.isAfter(b.departure) ||
                    a.transfers < b.transfers
                if (noWorse && strictlyBetter) {
                    dominated = true
                    break
                }
            }
            if (!dominated) {
                nonDominated.add(b)
            }
        }

        nonDominated.sortWith(
            compareBy<Journey> { it.departure }
                .thenBy { it.arrival }
                .thenBy { it.transfers }
                .thenBy { it.id },
        )
        return if (nonDominated.size > limit) nonDominated.subList(0, limit) else nonDominated
    }

    private fun findStopPrediction(
        prediction: TripPrediction,
        sequence: Int,
        stopId: String,
    ): StopPrediction? =
        prediction.stops.firstOrNull { it.sequence == sequence }
            ?: prediction.stops.firstOrNull { it.sequence == null && it.stopId == stopId }

    private companion object {
        const val CELL_DEGREES = 0.003
        const val MIN_LAT_METERS_PER_DEGREE = 110_000.0
        const val MAX_ACCESS_STOPS = 30
        const val MAX_PLAUSIBLE_DELAY_SECONDS = 3 * 3_600
        const val MAX_SEARCH_WINDOW_SECONDS = 366.0 * 86_400.0
        const val RESCAN_STEP_SECONDS = 30L
        const val ARRIVE_BY_LOOKBACK_SECONDS = 2.0 * 3_600.0
        const val MAX_ARRIVE_BY_SCANS = 40
        val MIN_GTFS_INSTANT: Instant = LocalDate.of(1000, 1, 2).atStartOfDay(ZoneOffset.UTC).toInstant()
        val MAX_GTFS_INSTANT: Instant = LocalDate.of(9999, 12, 30).atStartOfDay(ZoneOffset.UTC).toInstant()

        fun isFiniteCoord(coord: Coordinate): Boolean =
            coord.latitude.isFinite() && coord.longitude.isFinite()

        fun cellCoord(deg: Double): Int =
            floor(deg / CELL_DEGREES).coerceIn(-1_000_000_000.0, 1_000_000_000.0).toInt()

        fun cellKey(cx: Int, cy: Int): Long =
            (cx.toLong() shl 32) or (cy.toLong() and 0xFFFF_FFFFL)
    }
}
