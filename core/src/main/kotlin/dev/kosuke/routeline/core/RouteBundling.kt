package dev.kosuke.routeline.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.round
import kotlin.math.sqrt

/** Input route shape polyline passed to [RouteBundler]. */
class BundleInput(
    val route: String,
    val order: Int,
    val direction: Int,
    val shapeId: String,
    points: List<Coordinate>,
) {
    val points: List<Coordinate> = points.toList()

    operator fun component1(): String = route
    operator fun component2(): Int = order
    operator fun component3(): Int = direction
    operator fun component4(): String = shapeId
    operator fun component5(): List<Coordinate> = points

    fun copy(
        route: String = this.route,
        order: Int = this.order,
        direction: Int = this.direction,
        shapeId: String = this.shapeId,
        points: List<Coordinate> = this.points,
    ): BundleInput = BundleInput(route, order, direction, shapeId, points)

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is BundleInput) return false
        return route == other.route &&
            order == other.order &&
            direction == other.direction &&
            shapeId == other.shapeId &&
            points == other.points
    }

    override fun hashCode(): Int {
        var result = route.hashCode()
        result = 31 * result + order
        result = 31 * result + direction
        result = 31 * result + shapeId.hashCode()
        result = 31 * result + points.hashCode()
        return result
    }

    override fun toString(): String =
        "BundleInput(route=$route, order=$order, direction=$direction, shapeId=$shapeId, points=$points)"
}

/** Output map-ready route segment carrying lateral [lane] offset and corridor [crowd] count. */
class BundledLine(
    val route: String,
    lane: Double,
    crowd: Double,
    coordinates: List<Coordinate>,
) {
    val lane: Double = normalizeZero(lane)
    val crowd: Double = normalizeZero(crowd)
    val coordinates: List<Coordinate> = coordinates.toList()

    operator fun component1(): String = route
    operator fun component2(): Double = lane
    operator fun component3(): Double = crowd
    operator fun component4(): List<Coordinate> = coordinates

    fun copy(
        route: String = this.route,
        lane: Double = this.lane,
        crowd: Double = this.crowd,
        coordinates: List<Coordinate> = this.coordinates,
    ): BundledLine = BundledLine(route, lane, crowd, coordinates)

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is BundledLine) return false
        return route == other.route &&
            java.lang.Double.compare(lane, other.lane) == 0 &&
            java.lang.Double.compare(crowd, other.crowd) == 0 &&
            coordinates == other.coordinates
    }

    override fun hashCode(): Int {
        var result = route.hashCode()
        result = 31 * result + lane.hashCode()
        result = 31 * result + crowd.hashCode()
        result = 31 * result + coordinates.hashCode()
        return result
    }

    override fun toString(): String =
        "BundledLine(route=$route, lane=$lane, crowd=$crowd, coordinates=$coordinates)"
}

/** Merged direction-specific polyline produced by [RouteBundler.directionLines]. */
class DirectionLine(
    val route: String,
    val direction: Int,
    coordinates: List<Coordinate>,
) {
    val coordinates: List<Coordinate> = coordinates.toList()

    operator fun component1(): String = route
    operator fun component2(): Int = direction
    operator fun component3(): List<Coordinate> = coordinates

    fun copy(
        route: String = this.route,
        direction: Int = this.direction,
        coordinates: List<Coordinate> = this.coordinates,
    ): DirectionLine = DirectionLine(route, direction, coordinates)

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DirectionLine) return false
        return route == other.route &&
            direction == other.direction &&
            coordinates == other.coordinates
    }

    override fun hashCode(): Int {
        var result = route.hashCode()
        result = 31 * result + direction
        result = 31 * result + coordinates.hashCode()
        return result
    }

    override fun toString(): String =
        "DirectionLine(route=$route, direction=$direction, coordinates=$coordinates)"
}

/**
 * Bundles overlapping bus route shapes into shared corridor skeletons with conflict-free lateral
 * lane offsets, smoothed corridor crowding counts, and straight-stretch lane transitions.
 */
object RouteBundler {
    const val MAX_PIECES_BUDGET: Int = 15_000

    private const val METERS_PER_DEGREE = 111_320.0
    private const val MIN_SCALE_X = 1e-6
    private const val SPIKE_MAX_LENGTH = 150.0
    private const val SPIKE_SPAN_RATIO = 0.25
    private const val MIN_BRANCH_METERS = 60.0
    private const val DEDUPE_EPS = 1e-4
    private const val OUTPUT_DEDUPE_METERS = 0.01
    private const val MIN_PIECE_METERS = 0.01
    private const val PARALLEL_DEG = 30.0
    private const val ORIENTATION_DEG = 35.0
    private const val PARTING_TOLERANCE_DEG = 20.0
    private const val STRAIGHT_DEG = 20.0
    private const val MAX_BLIP_POINTS = 3
    private const val MAX_SAME_LINE_GAP_POINTS = 8
    private const val MAX_SAME_LINE_GAP_METERS = 50.0
    private const val MAX_OTHER_GAP_POINTS = 3
    private const val BACK_HEADING_METERS = 20.0
    private const val BRANCH_LOOK_METERS = 30.0
    private const val MIN_BRANCH_PROBE_METERS = 5.0
    private const val MAX_RAMP_PIECES = 40
    private const val MAX_RAMP_SEARCH_OFFSET = 30
    private const val SPLIT_PARTS = 4
    private const val MAX_DENSIFY_PIECES_PER_SEG = 10_000
    private const val MAX_DENSIFY_TOTAL_POINTS = 100_000

    private data class XY(val x: Double, val y: Double)

    private class Frame(
        val originLat: Double,
        val originLon: Double,
        val scaleX: Double,
        val scaleY: Double,
    ) {
        fun toXY(c: Coordinate): XY =
            XY((c.longitude - originLon) * scaleX, (c.latitude - originLat) * scaleY)

        fun fromXY(p: XY): Coordinate =
            Coordinate(originLat + p.y / scaleY, originLon + p.x / scaleX)

        companion object {
            fun fromCoordinates(coords: Sequence<Coordinate>, allowDegenerateX: Boolean): Frame? {
                var latSum = 0.0
                var lonSum = 0.0
                var count = 0
                for (c in coords) {
                    if (isFiniteCoord(c)) {
                        latSum += c.latitude
                        lonSum += c.longitude
                        count++
                    }
                }
                if (count == 0) return null
                val meanLat = latSum / count
                val meanLon = lonSum / count
                val scaleY = METERS_PER_DEGREE
                val rawScaleX = METERS_PER_DEGREE * cos(meanLat * PI / 180.0)
                if (!rawScaleX.isFinite()) return null
                if (abs(rawScaleX) < MIN_SCALE_X) {
                    if (!allowDegenerateX) return null
                    return Frame(meanLat, meanLon, 0.0, scaleY)
                }
                return Frame(meanLat, meanLon, rawScaleX, scaleY)
            }
        }
    }

    private data class Segment(
        val line: Int,
        val segment: Int,
        val a: XY,
        val b: XY,
        val ux: Double,
        val uy: Double,
        val hasUnit: Boolean,
    )

    private data class NearestHit(
        val line: Int,
        val segment: Int,
        val t: Double,
        val point: XY,
        val distance: Double,
    )

    private class SegmentIndex(rawCell: Double) {
        private val cell: Double = if (rawCell.isFinite() && rawCell > 1.0) rawCell else 1.0
        private val segments = ArrayList<Segment>()
        private val buckets = HashMap<Long, MutableList<Int>>()
        private val overflow = ArrayList<Int>()
        private var seenStamps = IntArray(64)
        private var stamp = 0

        private fun cellCoord(v: Double): Int =
            floor(v / cell).coerceIn(-1_000_000_000.0, 1_000_000_000.0).toInt()

        private fun key(cx: Int, cy: Int): Long =
            (cx.toLong() shl 32) or (cy.toLong() and 0xFFFF_FFFFL)

        fun insert(line: Int, segment: Int, a: XY, b: XY) {
            if (!isFiniteXY(a) || !isFiniteXY(b)) return
            val dx = b.x - a.x
            val dy = b.y - a.y
            val len = hypot(dx, dy)
            val hasUnit = len > 1e-9
            val ux = if (hasUnit) dx / len else 0.0
            val uy = if (hasUnit) dy / len else 0.0

            val idx = segments.size
            segments.add(Segment(line, segment, a, b, ux, uy, hasUnit))

            val minX = minOf(a.x, b.x)
            val maxX = maxOf(a.x, b.x)
            val minY = minOf(a.y, b.y)
            val maxY = maxOf(a.y, b.y)
            val cx0 = cellCoord(minX)
            val cx1 = cellCoord(maxX)
            val cy0 = cellCoord(minY)
            val cy1 = cellCoord(maxY)

            val spanX = cx1.toLong() - cx0.toLong() + 1L
            val spanY = cy1.toLong() - cy0.toLong() + 1L
            if (spanX <= 0L || spanY <= 0L || spanX > MAX_CELL_SPAN || spanY > MAX_CELL_SPAN || spanX * spanY > MAX_CELLS_PER_SEG) {
                overflow.add(idx)
                return
            }

            for (cx in cx0..cx1) {
                for (cy in cy0..cy1) {
                    buckets.getOrPut(key(cx, cy)) { mutableListOf() }.add(idx)
                }
            }
        }

        inline fun nearest(
            p: XY,
            within: Double,
            crossinline accept: (Segment) -> Boolean = { true },
        ): NearestHit? {
            if (!isFiniteXY(p) || !within.isFinite() || within < 0.0) return null
            val minCx = cellCoord(p.x - within)
            val maxCx = cellCoord(p.x + within)
            val minCy = cellCoord(p.y - within)
            val maxCy = cellCoord(p.y + within)
            val spanX = maxCx.toLong() - minCx.toLong() + 1L
            val spanY = maxCy.toLong() - minCy.toLong() + 1L

            val maxDistSq = within * within
            var bestDistSq = maxDistSq
            var bestSegIdx = -1
            var bestT = 0.0
            var bestX = 0.0
            var bestY = 0.0

            if (spanX > 0L && spanY > 0L && spanX <= MAX_QUERY_SPAN && spanY <= MAX_QUERY_SPAN) {
                val curStamp = nextStamp()
                for (cx in minCx..maxCx) {
                    for (cy in minCy..maxCy) {
                        val list = buckets[key(cx, cy)] ?: continue
                        for (k in list.indices) {
                            val segIdx = list[k]
                            if (seenStamps[segIdx] == curStamp) continue
                            seenStamps[segIdx] = curStamp
                            val seg = segments[segIdx]
                            if (!accept(seg)) continue
                            val abx = seg.b.x - seg.a.x
                            val aby = seg.b.y - seg.a.y
                            val lenSq = abx * abx + aby * aby
                            val t = if (lenSq <= 0.0) {
                                0.0
                            } else {
                                (((p.x - seg.a.x) * abx + (p.y - seg.a.y) * aby) / lenSq).coerceIn(0.0, 1.0)
                            }
                            val qx = seg.a.x + t * abx
                            val qy = seg.a.y + t * aby
                            val dx = qx - p.x
                            val dy = qy - p.y
                            val dSq = dx * dx + dy * dy
                            if (dSq <= bestDistSq) {
                                if (dSq < bestDistSq || bestSegIdx == -1) {
                                    bestDistSq = dSq
                                    bestSegIdx = segIdx
                                    bestT = t
                                    bestX = qx
                                    bestY = qy
                                }
                            }
                        }
                    }
                }
            } else {
                for (segIdx in segments.indices) {
                    val seg = segments[segIdx]
                    if (!accept(seg)) continue
                    val abx = seg.b.x - seg.a.x
                    val aby = seg.b.y - seg.a.y
                    val lenSq = abx * abx + aby * aby
                    val t = if (lenSq <= 0.0) {
                        0.0
                    } else {
                        (((p.x - seg.a.x) * abx + (p.y - seg.a.y) * aby) / lenSq).coerceIn(0.0, 1.0)
                    }
                    val qx = seg.a.x + t * abx
                    val qy = seg.a.y + t * aby
                    val dx = qx - p.x
                    val dy = qy - p.y
                    val dSq = dx * dx + dy * dy
                    if (dSq <= bestDistSq) {
                        if (dSq < bestDistSq || bestSegIdx == -1) {
                            bestDistSq = dSq
                            bestSegIdx = segIdx
                            bestT = t
                            bestX = qx
                            bestY = qy
                        }
                    }
                }
            }

            if (spanX <= MAX_QUERY_SPAN && spanY <= MAX_QUERY_SPAN) {
                for (k in overflow.indices) {
                    val segIdx = overflow[k]
                    val seg = segments[segIdx]
                    if (!accept(seg)) continue
                    val abx = seg.b.x - seg.a.x
                    val aby = seg.b.y - seg.a.y
                    val lenSq = abx * abx + aby * aby
                    val t = if (lenSq <= 0.0) {
                        0.0
                    } else {
                        (((p.x - seg.a.x) * abx + (p.y - seg.a.y) * aby) / lenSq).coerceIn(0.0, 1.0)
                    }
                    val qx = seg.a.x + t * abx
                    val qy = seg.a.y + t * aby
                    val dx = qx - p.x
                    val dy = qy - p.y
                    val dSq = dx * dx + dy * dy
                    if (dSq <= bestDistSq) {
                        if (dSq < bestDistSq || bestSegIdx == -1) {
                            bestDistSq = dSq
                            bestSegIdx = segIdx
                            bestT = t
                            bestX = qx
                            bestY = qy
                        }
                    }
                }
            }

            if (bestSegIdx == -1) return null
            val hitSeg = segments[bestSegIdx]
            return NearestHit(
                line = hitSeg.line,
                segment = hitSeg.segment,
                t = bestT,
                point = XY(bestX, bestY),
                distance = sqrt(bestDistSq),
            )
        }

        private fun nextStamp(): Int {
            if (seenStamps.size < segments.size) {
                seenStamps = IntArray(maxOf(segments.size * 2, 64))
                stamp = 0
            }
            stamp++
            if (stamp == Int.MAX_VALUE) {
                seenStamps.fill(0)
                stamp = 1
            }
            return stamp
        }

        private companion object {
            const val MAX_CELL_SPAN = 4_096L
            const val MAX_CELLS_PER_SEG = 16_384L
            const val MAX_QUERY_SPAN = 64L
        }
    }

    private data class MergedGroup(
        val key: String,
        val route: String,
        val direction: Int,
        val minOrder: Int,
        val lines: List<List<XY>>,
    )

    private data class Position(
        val line: Int,
        val segment: Int,
        val t: Double,
    )

    private data class WalkPiece(
        val key: Long,
        val from: XY,
        val to: XY,
        val sign: Double,
    )

    private data class Ramp(
        val start: Int,
        val length: Int,
        val deltaLane: Double,
        val deltaCrowd: Double,
    )

    private data class DrawnSegment(
        val from: XY,
        val to: XY,
        val lane: Double,
        val crowd: Double,
    )

    /** Bundles routes for map overview zoom levels. */
    fun overview(
        shapes: List<BundleInput>,
        step: Double = 10.0,
        merge: Double = 30.0,
        snap: Double = 18.0,
        minRun: Int = 12,
        ramp: Int = 6,
    ): List<BundledLine> {
        if (shapes.isEmpty()) return emptyList()
        if (!step.isFinite() || step <= 0.0) return emptyList()
        if (!merge.isFinite() || merge <= 0.0) return emptyList()
        if (!snap.isFinite() || snap <= 0.0) return emptyList()

        val frame = Frame.fromCoordinates(
            shapes.asSequence().flatMap { it.points.asSequence() },
            allowDegenerateX = false,
        ) ?: return emptyList()

        val groups = mergeLines(shapes, frame, byDirection = false, step = step, merge = merge)
        if (groups.isEmpty()) return emptyList()

        val safeMinRun = minRun.coerceAtLeast(1)
        val safeRamp = ramp.coerceAtLeast(1)

        // Stage 2: Shared skeleton & snapping
        val parallelCos = cos(PARALLEL_DEG * PI / 180.0)
        val skeleton = mutableListOf<List<XY>>()
        val skeletonIndex = SegmentIndex(maxOf(snap * 2.0, 40.0))
        val routeWalks = Array<List<List<Position>>>(groups.size) { emptyList() }

        for (rIdx in groups.indices) {
            val walks = ArrayList<List<Position>>(groups[rIdx].lines.size)
            for (line in groups[rIdx].lines) {
                val walk = snapToSkeleton(line, skeleton, skeletonIndex, snap, parallelCos)
                if (walk.size >= 2) {
                    walks.add(walk)
                }
            }
            routeWalks[rIdx] = walks
        }

        if (skeleton.isEmpty()) return emptyList()

        // Stage 3: Build pieces, propagate frame orientation, and decide pairwise lane ordering
        val routePieces = Array<List<List<WalkPiece>>>(groups.size) { emptyList() }
        val adj = Array(skeleton.size) { HashMap<Int, Double>() }
        val membersByKey = HashMap<Long, MutableSet<Int>>()

        for (rIdx in groups.indices) {
            val walksPieces = ArrayList<List<WalkPiece>>(routeWalks[rIdx].size)
            for (walk in routeWalks[rIdx]) {
                val pieces = buildWalkPieces(walk, skeleton)
                if (pieces.isEmpty()) continue
                walksPieces.add(pieces)
                for (p in pieces) {
                    membersByKey.getOrPut(p.key) { HashSet() }.add(rIdx)
                }
                for (i in 1 until pieces.size) {
                    val before = pieces[i - 1]
                    val cur = pieces[i]
                    val lA = lineOf(before.key)
                    val lB = lineOf(cur.key)
                    if (lA != lB) {
                        val uA = unit(before.from, before.to) ?: continue
                        val uB = unit(cur.from, cur.to) ?: continue
                        if (dot(uA, uB) > cos(ORIENTATION_DEG * PI / 180.0)) {
                            val vote = before.sign * cur.sign
                            adj[lA][lB] = (adj[lA][lB] ?: 0.0) + vote
                            adj[lB][lA] = (adj[lB][lA] ?: 0.0) + vote
                        }
                    }
                }
            }
            routePieces[rIdx] = walksPieces
        }

        val lineFrame = propagateLineFrames(skeleton.size, adj)

        val routeCount = groups.size
        val votes = HashMap<Long, HashMap<Long, Double>>()
        val candidatePairs = HashSet<Long>()
        for (members in membersByKey.values) {
            if (members.size < 2) continue
            val sorted = members.sorted()
            for (i in sorted.indices) {
                for (j in (i + 1) until sorted.size) {
                    candidatePairs.add(pairKey(sorted[i], sorted[j], routeCount))
                }
            }
        }

        val partTolRad = PARTING_TOLERANCE_DEG * PI / 180.0
        for (pKey in candidatePairs) {
            val x = (pKey / routeCount.toLong()).toInt()
            val y = (pKey % routeCount.toLong()).toInt()
            decidePairwise(
                x = x,
                y = y,
                routeCount = routeCount,
                xWalks = routePieces[x],
                yWalks = routePieces[y],
                lineFrame = lineFrame,
                partTolRad = partTolRad,
                votes = votes,
            )
        }

        val frameLanes = HashMap<Long, Map<Int, Double>>(membersByKey.size)
        val crowdByKey = HashMap<Long, Double>(membersByKey.size)
        for ((key, membersSet) in membersByKey) {
            val members = membersSet.sorted()
            val n = members.size
            crowdByKey[key] = n.toDouble()
            if (n == 1) {
                frameLanes[key] = mapOf(members[0] to 0.0)
                continue
            }
            val leftCounts = IntArray(n)
            val keyVotes = votes[key]
            if (keyVotes != null) {
                for (a in 0 until n) {
                    for (b in (a + 1) until n) {
                        val v = keyVotes[pairKey(members[a], members[b], routeCount)] ?: 0.0
                        if (v > 0.0) {
                            leftCounts[a]++
                        } else if (v < 0.0) {
                            leftCounts[b]++
                        }
                    }
                }
            }
            val orderedIndices = (0 until n).sortedWith(
                compareByDescending<Int> { leftCounts[it] }.thenBy { members[it] },
            )
            val map = HashMap<Int, Double>(n)
            for (rank in orderedIndices.indices) {
                val lane = normalizeZero(rank.toDouble() - (n - 1) / 2.0)
                map[members[orderedIndices[rank]]] = lane
            }
            frameLanes[key] = map
        }

        // Stage 4: Smoothing, straight-stretch ramping & piece merging
        val straightCos = cos(STRAIGHT_DEG * PI / 180.0)
        val output = mutableListOf<BundledLine>()

        for (rIdx in groups.indices) {
            val routeName = groups[rIdx].route
            for (pieces in routePieces[rIdx]) {
                val n = pieces.size
                if (n == 0) continue

                val rawLanes = DoubleArray(n)
                val rawCrowds = DoubleArray(n)
                for (i in 0 until n) {
                    val p = pieces[i]
                    val fLane = frameLanes[p.key]?.get(rIdx) ?: 0.0
                    val orient = lineFrame[lineOf(p.key)]
                    rawLanes[i] = normalizeZero(fLane * p.sign * orient)
                    rawCrowds[i] = crowdByKey[p.key] ?: 1.0
                }

                val target = stable(rawLanes, safeMinRun)
                val crowdTarget = stable(rawCrowds, safeMinRun)

                val headings = Array(n) { k -> unit(pieces[k].from, pieces[k].to) }
                val ramps = mutableListOf<Ramp>()
                for (i in 1 until n) {
                    val deltaLane = target[i] - target[i - 1]
                    val deltaCrowd = crowdTarget[i] - crowdTarget[i - 1]
                    if (deltaLane == 0.0 && deltaCrowd == 0.0) continue

                    val span = ceil(maxOf(abs(deltaLane), abs(deltaCrowd) / 2.0) * 4.0).toInt()
                    val length = minOf(MAX_RAMP_PIECES, maxOf(safeRamp, span)).coerceIn(1, n)
                    val rampStart = findStraightRampStart(i, length, n, headings, straightCos)
                    ramps.add(Ramp(rampStart, length, deltaLane, deltaCrowd))
                }

                val laneStart = DoubleArray(n) { target[0] }
                val laneEnd = DoubleArray(n) { target[0] }
                val crowdStart = DoubleArray(n) { crowdTarget[0] }
                val crowdEnd = DoubleArray(n) { crowdTarget[0] }

                for (rmp in ramps) {
                    val endIdx = rmp.start + rmp.length - 1
                    val w = rmp.length.toDouble()
                    for (k in rmp.start..endIdx) {
                        val f0 = (k - rmp.start).toDouble() / w
                        val f1 = (k - rmp.start + 1).toDouble() / w
                        laneStart[k] += rmp.deltaLane * f0
                        laneEnd[k] += rmp.deltaLane * f1
                        crowdStart[k] += rmp.deltaCrowd * f0
                        crowdEnd[k] += rmp.deltaCrowd * f1
                    }
                    for (k in (endIdx + 1) until n) {
                        laneStart[k] += rmp.deltaLane
                        laneEnd[k] += rmp.deltaLane
                        crowdStart[k] += rmp.deltaCrowd
                        crowdEnd[k] += rmp.deltaCrowd
                    }
                }

                val drawn = ArrayList<DrawnSegment>(n)
                for (k in 0 until n) {
                    val p = pieces[k]
                    val l0 = laneStart[k]
                    val l1 = laneEnd[k]
                    val c0 = crowdStart[k]
                    val c1 = crowdEnd[k]
                    val changing = l0 != l1 || c0 != c1
                    val split = if (changing) SPLIT_PARTS else 1
                    val dx = p.to.x - p.from.x
                    val dy = p.to.y - p.from.y
                    for (s in 0 until split) {
                        val f0 = s.toDouble() / split
                        val f1 = (s + 1).toDouble() / split
                        val fMid = 0.5 * (f0 + f1)
                        val p0 = if (s == 0) p.from else XY(p.from.x + f0 * dx, p.from.y + f0 * dy)
                        val p1 = if (s == split - 1) p.to else XY(p.from.x + f1 * dx, p.from.y + f1 * dy)
                        val qLane = normalizeZero(round((l0 + fMid * (l1 - l0)) * 8.0) / 8.0)
                        val qCrowd = normalizeZero(round(c0 + fMid * (c1 - c0)))
                        drawn.add(DrawnSegment(p0, p1, qLane, qCrowd))
                    }
                }

                emitMergedSegments(routeName, drawn, frame, output)
            }
        }

        return output
    }

    /** High-detail bundle profile tuned for close-in zoom levels. */
    fun detail(shapes: List<BundleInput>): List<BundledLine> =
        overview(shapes, merge = 10.0, snap = 8.0)

    /** Deduplicates shape variants per `(route, direction)` without lateral lane offsetting. */
    fun directionLines(
        shapes: List<BundleInput>,
        step: Double = 10.0,
        merge: Double = 12.0,
    ): List<DirectionLine> {
        if (shapes.isEmpty()) return emptyList()
        if (!step.isFinite() || step <= 0.0) return emptyList()
        if (!merge.isFinite() || merge <= 0.0) return emptyList()

        val frame = Frame.fromCoordinates(
            shapes.asSequence().flatMap { it.points.asSequence() },
            allowDegenerateX = false,
        ) ?: return emptyList()

        val groups = mergeLines(shapes, frame, byDirection = true, step = step, merge = merge)
        val result = mutableListOf<DirectionLine>()
        for (group in groups) {
            for (line in group.lines) {
                val coords = toOutputCoordinates(line, frame)
                if (coords.size >= 2) {
                    result.add(DirectionLine(group.route, group.direction, coords))
                }
            }
        }
        return result
    }

    /** Iterative Douglas-Peucker polyline simplification in local equirectangular metres. */
    fun simplified(coordinates: List<Coordinate>, tolerance: Double): List<Coordinate> {
        if (coordinates.size <= 2 || !tolerance.isFinite() || tolerance < 0.0) {
            return coordinates.toList()
        }
        val clean = coordinates.filter { isFiniteCoord(it) }
        if (clean.size <= 2) return clean.toList()

        val frame = Frame.fromCoordinates(clean.asSequence(), allowDegenerateX = true)
            ?: return clean.toList()
        val pts = clean.map { frame.toXY(it) }
        val keep = BooleanArray(pts.size)
        keep[0] = true
        keep[pts.lastIndex] = true

        val stackStart = IntArray(pts.size)
        val stackEnd = IntArray(pts.size)
        var sp = 0
        stackStart[sp] = 0
        stackEnd[sp] = pts.lastIndex
        sp++

        val tolSq = tolerance * tolerance
        while (sp > 0) {
            sp--
            val start = stackStart[sp]
            val end = stackEnd[sp]
            if (end - start <= 1) continue

            val a = pts[start]
            val b = pts[end]
            val abx = b.x - a.x
            val aby = b.y - a.y
            val lenSq = abx * abx + aby * aby

            var bestIdx = -1
            var maxDistSq = tolSq
            for (i in (start + 1) until end) {
                val p = pts[i]
                val dSq = if (lenSq <= 0.0) {
                    val dx = p.x - a.x
                    val dy = p.y - a.y
                    dx * dx + dy * dy
                } else {
                    val t = (((p.x - a.x) * abx + (p.y - a.y) * aby) / lenSq).coerceIn(0.0, 1.0)
                    val qx = a.x + t * abx
                    val qy = a.y + t * aby
                    val dx = p.x - qx
                    val dy = p.y - qy
                    dx * dx + dy * dy
                }
                if (dSq > maxDistSq) {
                    maxDistSq = dSq
                    bestIdx = i
                }
            }
            if (bestIdx != -1) {
                keep[bestIdx] = true
                stackStart[sp] = start
                stackEnd[sp] = bestIdx
                sp++
                stackStart[sp] = bestIdx
                stackEnd[sp] = end
                sp++
            }
        }

        val out = ArrayList<Coordinate>(clean.size)
        for (i in clean.indices) {
            if (keep[i]) out.add(clean[i])
        }
        return out
    }

    private fun mergeLines(
        shapes: List<BundleInput>,
        frame: Frame,
        byDirection: Boolean,
        step: Double,
        merge: Double,
    ): List<MergedGroup> {
        data class GroupAcc(
            val key: String,
            val route: String,
            val direction: Int,
            var minOrder: Int,
            val rawInputs: MutableList<BundleInput>,
        )

        val grouped = LinkedHashMap<String, GroupAcc>()
        for (input in shapes) {
            val gKey = if (byDirection) "${input.route}|${input.direction}" else input.route
            val acc = grouped[gKey]
            if (acc == null) {
                grouped[gKey] = GroupAcc(
                    key = gKey,
                    route = input.route,
                    direction = if (byDirection) input.direction else 0,
                    minOrder = input.order,
                    rawInputs = mutableListOf(input),
                )
            } else {
                if (input.order < acc.minOrder) acc.minOrder = input.order
                acc.rawInputs.add(input)
            }
        }

        val sortedGroups = grouped.values.sortedWith(
            compareBy<GroupAcc> { it.minOrder }.thenBy { it.key },
        )

        val result = ArrayList<MergedGroup>(sortedGroups.size)
        for (acc in sortedGroups) {
            val prepared = ArrayList<List<XY>>(acc.rawInputs.size)
            for (raw in acc.rawInputs) {
                val xy = ArrayList<XY>(raw.points.size)
                for (pt in raw.points) {
                    if (isFiniteCoord(pt)) {
                        xy.add(frame.toXY(pt))
                    }
                }
                if (xy.size < 2) continue
                val despiked = despike(xy)
                if (despiked.size < 2) continue
                val densified = densify(despiked, step)
                if (densified.size > 1) {
                    prepared.add(densified)
                }
            }
            if (prepared.isEmpty()) continue
            val sortedPrepared = prepared.sortedByDescending { round(polylineLength(it) * 1e4) }

            val kept = mutableListOf<List<XY>>()
            val keptIndex = SegmentIndex(maxOf(merge * 2.0, 1.0))

            val longest = sortedPrepared[0]
            kept.add(longest)
            insertPolyline(keptIndex, 0, longest)

            for (idx in 1 until sortedPrepared.size) {
                val line = sortedPrepared[idx]
                val covered = BooleanArray(line.size) { i ->
                    keptIndex.nearest(line[i], within = merge) != null
                }
                var i = 0
                while (i < line.size) {
                    if (covered[i]) {
                        i++
                        continue
                    }
                    val start = i
                    while (i < line.size && !covered[i]) i++
                    val end = i - 1

                    val from = maxOf(0, start - 1)
                    val to = minOf(line.lastIndex, end + 1)
                    val run = ArrayList<XY>(to - from + 3)

                    if (start > 0) {
                        val snapStart = keptIndex.nearest(line[from], within = merge)?.point
                        if (snapStart != null) {
                            run.add(snapStart)
                        }
                    }
                    for (k in from..to) {
                        appendDeduped(run, line[k], DEDUPE_EPS)
                    }
                    if (end < line.lastIndex) {
                        val snapEnd = keptIndex.nearest(line[to], within = merge)?.point
                        if (snapEnd != null) {
                            appendDeduped(run, snapEnd, DEDUPE_EPS)
                        }
                    }

                    if (run.size > 1 && polylineLength(run) >= MIN_BRANCH_METERS) {
                        val lineIdx = kept.size
                        kept.add(run)
                        insertPolyline(keptIndex, lineIdx, run)
                    }
                }
            }

            result.add(
                MergedGroup(
                    key = acc.key,
                    route = acc.route,
                    direction = acc.direction,
                    minOrder = acc.minOrder,
                    lines = kept,
                ),
            )
        }
        return result
    }

    private fun despike(points: List<XY>): List<XY> {
        var cur = dedupePoints(points, DEDUPE_EPS)
        if (cur.size <= 2) return cur
        var changed = true
        while (changed && cur.size > 2) {
            changed = false
            val next = ArrayList<XY>(cur.size)
            next.add(cur[0])
            for (i in 1 until cur.lastIndex) {
                val a = next.last()
                val b = cur[i]
                val c = cur[i + 1]
                val out = dist(a, b) + dist(b, c)
                if (out < SPIKE_MAX_LENGTH && dist(a, c) < SPIKE_SPAN_RATIO * out) {
                    changed = true
                } else {
                    appendDeduped(next, b, DEDUPE_EPS)
                }
            }
            appendDeduped(next, cur.last(), DEDUPE_EPS)
            cur = next
        }
        return cur
    }

    private fun densify(points: List<XY>, step: Double): List<XY> {
        if (points.size < 2) return points
        val out = ArrayList<XY>(points.size * 2)
        out.add(points[0])
        for (i in 1 until points.size) {
            val a = points[i - 1]
            val b = points[i]
            val d = dist(a, b)
            if (d > step && out.size < MAX_DENSIFY_TOTAL_POINTS) {
                val rawPieces = ceil(d / step)
                val remainingBudget = (MAX_DENSIFY_TOTAL_POINTS - out.size).coerceAtLeast(1)
                val pieces = minOf(
                    MAX_DENSIFY_PIECES_PER_SEG,
                    remainingBudget,
                    if (rawPieces.isFinite()) rawPieces.toInt().coerceAtLeast(1) else MAX_DENSIFY_PIECES_PER_SEG,
                )
                val dx = b.x - a.x
                val dy = b.y - a.y
                for (k in 1 until pieces) {
                    val t = k.toDouble() / pieces
                    out.add(XY(a.x + t * dx, a.y + t * dy))
                }
            }
            appendDeduped(out, b, DEDUPE_EPS)
        }
        return out
    }

    private fun snapToSkeleton(
        line: List<XY>,
        skeleton: MutableList<List<XY>>,
        skeletonIndex: SegmentIndex,
        snap: Double,
        parallelCos: Double,
    ): List<Position> {
        val n = line.size
        val tangents = Array<XY?>(n) { i ->
            when {
                n < 2 -> null
                i == 0 -> unit(line[0], line[1])
                i == n - 1 -> unit(line[n - 2], line[n - 1])
                else -> unit(line[i - 1], line[i + 1])
                    ?: unit(line[i], line[i + 1])
                    ?: unit(line[i - 1], line[i])
            }
        }

        val snapped = Array<NearestHit?>(n) { i ->
            val tan = tangents[i] ?: return@Array null
            skeletonIndex.nearest(line[i], within = snap) { seg ->
                seg.hasUnit && abs(tan.x * seg.ux + tan.y * seg.uy) >= parallelCos
            }
        }

        // Drop interior snapped blips <= 3 points
        run {
            var i = 0
            while (i < n) {
                if (snapped[i] == null) {
                    i++
                    continue
                }
                val start = i
                while (i < n && snapped[i] != null) i++
                val end = i - 1
                if (start > 0 && end < n - 1 && (end - start + 1) <= MAX_BLIP_POINTS) {
                    for (k in start..end) snapped[k] = null
                }
            }
        }

        // Fill interior unsnapped gaps <= 8 points between points on the same skeleton line
        run {
            var i = 0
            while (i < n) {
                if (snapped[i] != null) {
                    i++
                    continue
                }
                val start = i
                while (i < n && snapped[i] == null) i++
                val end = i - 1
                if (start > 0 && end < n - 1 && (end - start + 1) <= MAX_SAME_LINE_GAP_POINTS) {
                    val left = snapped[start - 1]!!
                    val right = snapped[end + 1]!!
                    if (left.line == right.line) {
                        val skLine = skeleton[left.line]
                        val minSeg = minOf(left.segment, right.segment).coerceIn(0, skLine.size - 2)
                        val maxSeg = maxOf(left.segment, right.segment).coerceIn(0, skLine.size - 2)
                        val fills = ArrayList<NearestHit>(end - start + 1)
                        var ok = true
                        for (k in start..end) {
                            val proj = projectOnLineRange(skLine, left.line, minSeg, maxSeg, line[k])
                            if (proj == null || proj.distance > MAX_SAME_LINE_GAP_METERS) {
                                ok = false
                                break
                            }
                            fills.add(proj)
                        }
                        if (ok) {
                            for (k in start..end) {
                                snapped[k] = fills[k - start]
                            }
                        }
                    }
                }
            }
        }

        // Fill other interior unsnapped gaps <= 3 points within snap * 1.7 and parallel
        run {
            val wideSnap = snap * 1.7
            var i = 0
            while (i < n) {
                if (snapped[i] != null) {
                    i++
                    continue
                }
                val start = i
                while (i < n && snapped[i] == null) i++
                val end = i - 1
                if (start > 0 && end < n - 1 && (end - start + 1) <= MAX_OTHER_GAP_POINTS) {
                    val fills = ArrayList<NearestHit>(end - start + 1)
                    var ok = true
                    for (k in start..end) {
                        val tan = tangents[k]
                        val hit = if (tan == null) {
                            null
                        } else {
                            skeletonIndex.nearest(line[k], within = wideSnap) { seg ->
                                seg.hasUnit && abs(tan.x * seg.ux + tan.y * seg.uy) >= parallelCos
                            }
                        }
                        if (hit == null) {
                            ok = false
                            break
                        }
                        fills.add(hit)
                    }
                    if (ok) {
                        for (k in start..end) {
                            snapped[k] = fills[k - start]
                        }
                    }
                }
            }
        }

        // Build walk, turning unsnapped runs into new skeleton polylines connected to adjacent snaps
        val walk = mutableListOf<Position>()
        var idx = 0
        while (idx < n) {
            if (snapped[idx] != null) {
                while (idx < n && snapped[idx] != null) {
                    val hit = snapped[idx]!!
                    walk.add(Position(hit.line, hit.segment, hit.t))
                    idx++
                }
            } else {
                val start = idx
                while (idx < n && snapped[idx] == null) idx++
                val end = idx - 1

                val poly = ArrayList<XY>((end - start + 3).coerceAtLeast(2))
                if (start > 0) {
                    poly.add(snapped[start - 1]!!.point)
                }
                for (k in start..end) {
                    appendDeduped(poly, line[k], DEDUPE_EPS)
                }
                if (end < n - 1) {
                    appendDeduped(poly, snapped[end + 1]!!.point, DEDUPE_EPS)
                }
                if (poly.size >= 2) {
                    val newLineIdx = skeleton.size
                    skeleton.add(poly)
                    insertPolyline(skeletonIndex, newLineIdx, poly)
                    for (seg in 0 until poly.size - 1) {
                        walk.add(Position(newLineIdx, seg, 0.0))
                    }
                    walk.add(Position(newLineIdx, poly.size - 2, 1.0))
                }
            }
        }
        return walk
    }

    private fun buildWalkPieces(walk: List<Position>, skeleton: List<List<XY>>): List<WalkPiece> {
        if (walk.size < 2) return emptyList()
        val raw = mutableListOf<WalkPiece>()
        for (i in 1 until walk.size) {
            val posA = walk[i - 1]
            val posB = walk[i]
            val xyA = positionToXY(posA, skeleton)
            val xyB = positionToXY(posB, skeleton)
            if (dist(xyA, xyB) <= MIN_PIECE_METERS) continue

            if (posA.line == posB.line) {
                val lineIdx = posA.line
                val maxSeg = skeleton[lineIdx].size - 2
                val uA = posA.segment + posA.t
                val uB = posB.segment + posB.t
                if (abs(uB - uA) < 1e-9) {
                    val seg = posA.segment.coerceIn(0, maxSeg)
                    raw.add(WalkPiece(pieceKey(lineIdx, seg), xyA, xyB, 1.0))
                } else if (uB > uA) {
                    val firstSeg = floor(uA).toInt().coerceIn(0, maxSeg)
                    val lastSeg = (ceil(uB).toInt() - 1).coerceIn(firstSeg, maxSeg)
                    for (seg in firstSeg..lastSeg) {
                        val t0 = maxOf(0.0, uA - seg).coerceIn(0.0, 1.0)
                        val t1 = minOf(1.0, uB - seg).coerceIn(0.0, 1.0)
                        val p0 = segmentPoint(skeleton[lineIdx], seg, t0)
                        val p1 = segmentPoint(skeleton[lineIdx], seg, t1)
                        if (dist(p0, p1) > MIN_PIECE_METERS) {
                            raw.add(WalkPiece(pieceKey(lineIdx, seg), p0, p1, 1.0))
                        }
                    }
                } else {
                    val firstSeg = (ceil(uA).toInt() - 1).coerceIn(0, maxSeg)
                    val lastSeg = floor(uB).toInt().coerceIn(0, firstSeg)
                    for (seg in firstSeg downTo lastSeg) {
                        val t0 = minOf(1.0, uA - seg).coerceIn(0.0, 1.0)
                        val t1 = maxOf(0.0, uB - seg).coerceIn(0.0, 1.0)
                        val p0 = segmentPoint(skeleton[lineIdx], seg, t0)
                        val p1 = segmentPoint(skeleton[lineIdx], seg, t1)
                        if (dist(p0, p1) > MIN_PIECE_METERS) {
                            raw.add(WalkPiece(pieceKey(lineIdx, seg), p0, p1, -1.0))
                        }
                    }
                }
            } else {
                val skLine = skeleton[posB.line]
                val seg = posB.segment.coerceIn(0, skLine.size - 2)
                val segUnit = unit(skLine[seg], skLine[seg + 1])
                val moveUnit = unit(xyA, xyB)
                val sign = if (segUnit != null && moveUnit != null && dot(segUnit, moveUnit) < 0.0) {
                    -1.0
                } else {
                    1.0
                }
                raw.add(WalkPiece(pieceKey(posB.line, seg), xyA, xyB, sign))
            }
        }

        if (raw.size <= 1) return raw
        val merged = ArrayList<WalkPiece>(raw.size)
        merged.add(raw[0])
        for (i in 1 until raw.size) {
            val prev = merged.last()
            val cur = raw[i]
            if (prev.key == cur.key && prev.sign == cur.sign && dist(prev.to, cur.from) <= MIN_PIECE_METERS) {
                merged[merged.lastIndex] = WalkPiece(prev.key, prev.from, cur.to, prev.sign)
            } else {
                merged.add(cur)
            }
        }
        return merged
    }

    private fun propagateLineFrames(lineCount: Int, adj: Array<HashMap<Int, Double>>): DoubleArray {
        val frame = DoubleArray(lineCount)
        val queue = IntArray(lineCount)
        for (root in 0 until lineCount) {
            if (frame[root] != 0.0) continue
            frame[root] = 1.0
            var head = 0
            var tail = 0
            queue[tail++] = root
            while (head < tail) {
                val cur = queue[head++]
                val curOrient = frame[cur]
                for ((next, voteSum) in adj[cur]) {
                    if (frame[next] != 0.0 || voteSum == 0.0) continue
                    val rel = if (voteSum > 0.0) 1.0 else -1.0
                    frame[next] = curOrient * rel
                    queue[tail++] = next
                }
            }
        }
        return frame
    }

    private fun decidePairwise(
        x: Int,
        y: Int,
        routeCount: Int,
        xWalks: List<List<WalkPiece>>,
        yWalks: List<List<WalkPiece>>,
        lineFrame: DoubleArray,
        partTolRad: Double,
        votes: HashMap<Long, HashMap<Long, Double>>,
    ) {
        val pKey = pairKey(x, y, routeCount)
        for (xWalk in xWalks) {
            for (yWalk in yWalks) {
                val yIndicesByKey = HashMap<Long, MutableList<Int>>(yWalk.size)
                for (j in yWalk.indices) {
                    yIndicesByKey.getOrPut(yWalk[j].key) { mutableListOf() }.add(j)
                }

                var i = 0
                while (i < xWalk.size) {
                    if (xWalk[i].key !in yIndicesByKey) {
                        i++
                        continue
                    }
                    val start = i
                    while (i < xWalk.size && xWalk[i].key in yIndicesByKey) i++
                    val end = i - 1

                    var decidedVote = 0.0

                    // Try 30m ahead past where they part
                    val xEnd = xWalk[end]
                    val yEndCandidates = yIndicesByKey[xEnd.key].orEmpty()
                    val uBack = headingBack(xWalk, end, BACK_HEADING_METERS)
                    val vxAhead = headingAhead(xWalk, end + 1, BRANCH_LOOK_METERS)
                    if (uBack != null && vxAhead != null) {
                        for (jEnd in yEndCandidates) {
                            val sameDir = sameDirection(xEnd, yWalk[jEnd])
                            val vyAhead = if (sameDir) {
                                headingAhead(yWalk, jEnd + 1, BRANCH_LOOK_METERS)
                            } else {
                                headingReversedBack(yWalk, jEnd - 1, BRANCH_LOOK_METERS)
                            }
                            if (vyAhead != null) {
                                val ax = atan2(cross(uBack, vxAhead), dot(uBack, vxAhead))
                                val ay = atan2(cross(uBack, vyAhead), dot(uBack, vyAhead))
                                val diff = ax - ay
                                if (abs(diff) > partTolRad) {
                                    val side = if (diff > 0.0) 1.0 else -1.0
                                    decidedVote = side * xEnd.sign * lineFrame[lineOf(xEnd.key)]
                                    break
                                }
                            }
                        }
                    }

                    // Fallback: 30m back where they met
                    if (decidedVote == 0.0) {
                        val xStart = xWalk[start]
                        val yStartCandidates = yIndicesByKey[xStart.key].orEmpty()
                        val uAhead = headingAhead(xWalk, start, BACK_HEADING_METERS)
                        val bxApproach = headingBack(xWalk, start - 1, BRANCH_LOOK_METERS)
                        if (uAhead != null && bxApproach != null) {
                            for (jStart in yStartCandidates) {
                                val sameDir = sameDirection(xStart, yWalk[jStart])
                                val byApproach = if (sameDir) {
                                    headingBack(yWalk, jStart - 1, BRANCH_LOOK_METERS)
                                } else {
                                    headingReversedAhead(yWalk, jStart + 1, BRANCH_LOOK_METERS)
                                }
                                if (byApproach != null) {
                                    val ax = atan2(cross(uAhead, bxApproach), dot(uAhead, bxApproach))
                                    val ay = atan2(cross(uAhead, byApproach), dot(uAhead, byApproach))
                                    val diff = ax - ay
                                    if (abs(diff) > partTolRad) {
                                        val side = if (diff < 0.0) 1.0 else -1.0
                                        decidedVote = side * xStart.sign * lineFrame[lineOf(xStart.key)]
                                        break
                                    }
                                }
                            }
                        }
                    }

                    if (decidedVote != 0.0) {
                        for (k in start..end) {
                            votes.getOrPut(xWalk[k].key) { HashMap() }[pKey] = decidedVote
                        }
                    }
                }
            }
        }
    }

    private fun headingAhead(pieces: List<WalkPiece>, startIdx: Int, targetMeters: Double): XY? {
        if (startIdx !in pieces.indices) return null
        val origin = pieces[startIdx].from
        var walked = 0.0
        var endPt = origin
        for (k in startIdx until pieces.size) {
            val p = pieces[k]
            val segLen = dist(p.from, p.to)
            if (walked + segLen >= targetMeters && segLen > 0.0) {
                val t = (targetMeters - walked) / segLen
                endPt = XY(p.from.x + t * (p.to.x - p.from.x), p.from.y + t * (p.to.y - p.from.y))
                walked = targetMeters
                break
            }
            walked += segLen
            endPt = p.to
        }
        return if (walked >= MIN_BRANCH_PROBE_METERS) unit(origin, endPt) else null
    }

    private fun headingBack(pieces: List<WalkPiece>, endIdx: Int, targetMeters: Double): XY? {
        if (endIdx !in pieces.indices) return null
        val dest = pieces[endIdx].to
        var walked = 0.0
        var startPt = dest
        for (k in endIdx downTo 0) {
            val p = pieces[k]
            val segLen = dist(p.from, p.to)
            if (walked + segLen >= targetMeters && segLen > 0.0) {
                val t = 1.0 - (targetMeters - walked) / segLen
                startPt = XY(p.from.x + t * (p.to.x - p.from.x), p.from.y + t * (p.to.y - p.from.y))
                walked = targetMeters
                break
            }
            walked += segLen
            startPt = p.from
        }
        return if (walked >= MIN_BRANCH_PROBE_METERS) unit(startPt, dest) else null
    }

    private fun headingReversedBack(pieces: List<WalkPiece>, endIdx: Int, targetMeters: Double): XY? {
        if (endIdx !in pieces.indices) return null
        val origin = pieces[endIdx].to
        var walked = 0.0
        var endPt = origin
        for (k in endIdx downTo 0) {
            val p = pieces[k]
            val segLen = dist(p.from, p.to)
            if (walked + segLen >= targetMeters && segLen > 0.0) {
                val t = 1.0 - (targetMeters - walked) / segLen
                endPt = XY(p.from.x + t * (p.to.x - p.from.x), p.from.y + t * (p.to.y - p.from.y))
                walked = targetMeters
                break
            }
            walked += segLen
            endPt = p.from
        }
        return if (walked >= MIN_BRANCH_PROBE_METERS) unit(origin, endPt) else null
    }

    private fun headingReversedAhead(pieces: List<WalkPiece>, startIdx: Int, targetMeters: Double): XY? {
        if (startIdx !in pieces.indices) return null
        val dest = pieces[startIdx].from
        var walked = 0.0
        var startPt = dest
        for (k in startIdx until pieces.size) {
            val p = pieces[k]
            val segLen = dist(p.from, p.to)
            if (walked + segLen >= targetMeters && segLen > 0.0) {
                val t = (targetMeters - walked) / segLen
                startPt = XY(p.from.x + t * (p.to.x - p.from.x), p.from.y + t * (p.to.y - p.from.y))
                walked = targetMeters
                break
            }
            walked += segLen
            startPt = p.to
        }
        return if (walked >= MIN_BRANCH_PROBE_METERS) unit(startPt, dest) else null
    }

    private fun sameDirection(a: WalkPiece, b: WalkPiece): Boolean {
        val ua = unit(a.from, a.to) ?: return a.sign == b.sign
        val ub = unit(b.from, b.to) ?: return a.sign == b.sign
        return dot(ua, ub) >= 0.0
    }

    private fun stable(input: DoubleArray, minRun: Int): DoubleArray {
        val result = input.copyOf()
        val n = result.size
        if (n <= 1 || minRun <= 1) return result

        data class Run(val start: Int, val end: Int, val value: Double) {
            val length: Int get() = end - start + 1
        }

        while (true) {
            val runs = mutableListOf<Run>()
            var i = 0
            while (i < n) {
                val start = i
                val v = result[i]
                while (i < n && result[i] == v) i++
                runs.add(Run(start, i - 1, v))
            }
            if (runs.size <= 1) break

            var targetIdx = -1
            var bestLen = Int.MAX_VALUE
            for (r in 1 until runs.size - 1) {
                val len = runs[r].length
                if (len < minRun && len < bestLen) {
                    bestLen = len
                    targetIdx = r
                }
            }
            if (targetIdx == -1) {
                for (r in intArrayOf(0, runs.size - 1)) {
                    val len = runs[r].length
                    if (len < minRun && len < bestLen) {
                        bestLen = len
                        targetIdx = r
                    }
                }
            }
            if (targetIdx == -1) break

            val run = runs[targetIdx]
            val fillValue = when (targetIdx) {
                0 -> runs[1].value
                runs.size - 1 -> runs[runs.size - 2].value
                else -> {
                    val left = runs[targetIdx - 1]
                    val right = runs[targetIdx + 1]
                    if (left.length >= right.length) left.value else right.value
                }
            }
            for (k in run.start..run.end) {
                result[k] = fillValue
            }
        }
        return result
    }

    private fun findStraightRampStart(
        transitionIdx: Int,
        length: Int,
        n: Int,
        headings: Array<XY?>,
        straightCos: Double,
    ): Int {
        val maxStart = (n - length).coerceAtLeast(0)
        val half = length / 2

        fun isStraight(start: Int): Boolean {
            val firstCheck = maxOf(1, start)
            val lastCheck = minOf(n - 1, start + length - 1)
            for (k in firstCheck..lastCheck) {
                val prev = headings[k - 1] ?: return false
                val cur = headings[k] ?: return false
                if (dot(cur, prev) < straightCos) return false
            }
            return true
        }

        for (offset in 0..MAX_RAMP_SEARCH_OFFSET) {
            val sPlus = (transitionIdx + offset - half).coerceIn(0, maxStart)
            if (isStraight(sPlus)) return sPlus
            if (offset > 0) {
                val sMinus = (transitionIdx - offset - half).coerceIn(0, maxStart)
                if (isStraight(sMinus)) return sMinus
            }
        }
        return (transitionIdx - half).coerceIn(0, maxStart)
    }

    private fun emitMergedSegments(
        route: String,
        segments: List<DrawnSegment>,
        frame: Frame,
        out: MutableList<BundledLine>,
    ) {
        if (segments.isEmpty()) return
        var curLane = segments[0].lane
        var curCrowd = segments[0].crowd
        var pts = ArrayList<XY>()
        pts.add(segments[0].from)
        appendDeduped(pts, segments[0].to, OUTPUT_DEDUPE_METERS)

        for (i in 1 until segments.size) {
            val seg = segments[i]
            if (seg.lane == curLane && seg.crowd == curCrowd) {
                appendDeduped(pts, seg.to, OUTPUT_DEDUPE_METERS)
            } else {
                val anchor = if (pts.size >= 2) {
                    val coords = pts.map { frame.fromXY(it) }
                    out.add(BundledLine(route, curLane, curCrowd, coords))
                    pts.last()
                } else {
                    pts.first()
                }
                curLane = seg.lane
                curCrowd = seg.crowd
                pts = ArrayList()
                pts.add(anchor)
                appendDeduped(pts, seg.to, OUTPUT_DEDUPE_METERS)
            }
        }

        if (pts.size >= 2) {
            out.add(BundledLine(route, curLane, curCrowd, pts.map { frame.fromXY(it) }))
        }
    }

    private fun toOutputCoordinates(points: List<XY>, frame: Frame): List<Coordinate> {
        val deduped = dedupePoints(points, OUTPUT_DEDUPE_METERS)
        return if (deduped.size >= 2) deduped.map { frame.fromXY(it) } else emptyList()
    }

    private fun insertPolyline(index: SegmentIndex, lineIdx: Int, pts: List<XY>) {
        for (s in 0 until pts.size - 1) {
            index.insert(lineIdx, s, pts[s], pts[s + 1])
        }
    }

    private fun projectOnLineRange(
        skLine: List<XY>,
        lineIdx: Int,
        minSeg: Int,
        maxSeg: Int,
        p: XY,
    ): NearestHit? {
        var bestDistSq = Double.MAX_VALUE
        var bestSeg = minSeg
        var bestT = 0.0
        var bestX = 0.0
        var bestY = 0.0
        for (s in minSeg..maxSeg) {
            val a = skLine[s]
            val b = skLine[s + 1]
            val abx = b.x - a.x
            val aby = b.y - a.y
            val lenSq = abx * abx + aby * aby
            val t = if (lenSq <= 0.0) {
                0.0
            } else {
                (((p.x - a.x) * abx + (p.y - a.y) * aby) / lenSq).coerceIn(0.0, 1.0)
            }
            val qx = a.x + t * abx
            val qy = a.y + t * aby
            val dx = qx - p.x
            val dy = qy - p.y
            val dSq = dx * dx + dy * dy
            if (dSq < bestDistSq) {
                bestDistSq = dSq
                bestSeg = s
                bestT = t
                bestX = qx
                bestY = qy
            }
        }
        if (bestDistSq == Double.MAX_VALUE) return null
        return NearestHit(lineIdx, bestSeg, bestT, XY(bestX, bestY), sqrt(bestDistSq))
    }

    private fun positionToXY(pos: Position, skeleton: List<List<XY>>): XY {
        val line = skeleton[pos.line]
        val seg = pos.segment.coerceIn(0, line.size - 2)
        return segmentPoint(line, seg, pos.t)
    }

    private fun segmentPoint(line: List<XY>, seg: Int, t: Double): XY {
        val a = line[seg]
        val b = line[seg + 1]
        return XY(a.x + t * (b.x - a.x), a.y + t * (b.y - a.y))
    }

    private fun dedupePoints(points: List<XY>, minMeters: Double): List<XY> {
        if (points.isEmpty()) return emptyList()
        val out = ArrayList<XY>(points.size)
        out.add(points[0])
        for (i in 1 until points.size) {
            appendDeduped(out, points[i], minMeters)
        }
        return out
    }

    private fun appendDeduped(out: MutableList<XY>, p: XY, minMeters: Double) {
        if (out.isEmpty() || dist(out.last(), p) > minMeters) {
            out.add(p)
        }
    }

    private fun polylineLength(points: List<XY>): Double {
        var total = 0.0
        for (i in 1 until points.size) {
            total += dist(points[i - 1], points[i])
        }
        return total
    }

    private fun dist(a: XY, b: XY): Double = hypot(b.x - a.x, b.y - a.y)

    private fun unit(a: XY, b: XY): XY? {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val len = hypot(dx, dy)
        return if (len <= 1e-9 || !len.isFinite()) null else XY(dx / len, dy / len)
    }

    private fun dot(a: XY, b: XY): Double = a.x * b.x + a.y * b.y

    private fun cross(a: XY, b: XY): Double = a.x * b.y - a.y * b.x

    private fun pieceKey(line: Int, segment: Int): Long =
        (line.toLong() shl 32) or (segment.toLong() and 0xFFFF_FFFFL)

    private fun lineOf(key: Long): Int = (key ushr 32).toInt()

    private fun pairKey(x: Int, y: Int, count: Int): Long = x.toLong() * count.toLong() + y.toLong()

    private fun isFiniteCoord(coord: Coordinate): Boolean =
        coord.latitude.isFinite() && coord.longitude.isFinite()

    private fun isFiniteXY(p: XY): Boolean = p.x.isFinite() && p.y.isFinite()
}
