package dev.kosuke.routeline.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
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

object RouteBundler {
    const val MAX_PIECES_BUDGET: Int = 15_000

    private const val METERS_PER_DEGREE = 111_320.0
    private const val MIN_SCALE_X = 1e-6
    private const val MAX_DENSIFY_PIECES_PER_SEGMENT = 10_000
    private val PARALLEL = cos(30.0 * PI / 180)

    /** A point of the flat frame in metres. */
    internal data class Point(val x: Double, val y: Double)

    /** One step of a route's walk along the skeleton. */
    internal data class Piece(
        val from: Point,
        val to: Point,
        /** Skeleton line `shl 32` or segment; `null` for a short link between two skeleton lines. */
        val key: Long?,
        /** 1 along the skeleton line, -1 against it. */
        val sign: Double,
    )

    /** A place on the skeleton: on [segment] of skeleton line [line], [t] of the way along it. */
    private data class Position(val line: Int, val segment: Int, val t: Double)

    /** Lane of each route on a piece of skeleton, by route index. */
    private typealias Lanes = (Long) -> Map<Int, Double>

    /**
     * One line per route and, where routes share a street, a lane for each, side by side on one shared centre line.
     *
     * 1. Each route's shapes are merged: the longest is kept whole, and of the others only the parts more than
     *    [merge] metres away from what is kept (a one-way street used in one direction only, a branch). Spikes out
     *    to a stop and back are removed first, and so are the little detours to a stop (up to [jog] metres off the
     *    street): every route of a bundle would copy them.
     * 2. The lines are laid onto a shared skeleton, route by route: where a line runs within [snap] metres of
     *    skeleton that is already there, and roughly parallel to it, it follows that skeleton exactly; elsewhere
     *    its own points become new skeleton.
     * 3. Each piece of skeleton knows the routes that use it. Each gets a lane in the bundle's order, on the side
     *    measured against the skeleton's own direction, so that a route running the other way keeps its side.
     *    The bundle is centred on the street, or up to a lane and a half off it where that keeps the lines going
     *    straight on.
     * 4. Lanes are smoothed along each route between one corner and the next (no lane kept for less than
     *    [minRun] pieces); a change of lane is spread over [ramp] pieces of a straight stretch, or happens at once
     *    at a corner.
     *
     * A line beside its centre line turns every zig-zag into a spike as wide as its lane, so the little loops
     * that snapping leaves in a route's walk are taken out, and a line that does turn back is cut there.
     */
    fun overview(
        shapes: List<BundleInput>,
        step: Double = 10.0,
        merge: Double = 30.0,
        snap: Double = 18.0,
        jog: Double = 30.0,
        minRun: Int = 12,
        ramp: Int = 6,
    ): List<BundledLine> {
        if (!(step > 0.0 && merge > 0.0 && snap > 0.0)) return emptyList()
        val frame = frameOf(shapes) ?: return emptyList()
        val orderOfRoute = orderOfRoutes(shapes)
        val byRouteList = compareBy<String> { orderOfRoute[it] ?: Int.MAX_VALUE }.thenBy { it }

        // 1. One merged set of lines per route.
        val lines = mergedLines(shapes, { it.route }, byRouteList, frame, step, merge, jog)

        // 2. The shared skeleton, and each line as a walk along it.
        val skeleton = ArrayList<List<Point>>()
        val index = SegmentIndex(max(snap * 2, 40.0))
        val walks = lines.map { (route, points) -> route to walk(points, skeleton, index, snap) }

        // 3. Each route's pieces on the skeleton, then the order of routes wherever they run side by side.
        val routes = walks.map { it.first }
        val walked = walks.map { unlooped(piecesOf(it.second, skeleton)) }
        val frames = lineFrames(walked)
        val orientation: (Long) -> Double = { key -> frames[lineOf(key)] ?: 1.0 }
        val lanes = laneTable(walked, orientation)

        // 4. Lanes, smoothed, eased from one to the next, and cut into runs.
        val turns = walked.map { corners(it) }
        val shifts = centring(walked, turns, lanes, orientation)
        val result = ArrayList<BundledLine>()
        for ((routeIndex, pieces) in walked.withIndex()) {
            if (pieces.isEmpty()) continue
            val values = DoubleArray(pieces.size)
            val crowds = DoubleArray(pieces.size)
            for ((k, piece) in pieces.withIndex()) {
                val key = piece.key
                val lane = key?.let { lanes(it)[routeIndex] }
                // The lane is counted to the right of the frame of the street; along the route it is to the right
                // only when the route travels the way the frame points.
                values[k] = if (key != null && lane != null) {
                    (lane - (shifts[key] ?: 0.0)) * piece.sign * orientation(key)
                } else if (k > 0) {
                    values[k - 1]
                } else {
                    0.0
                }
                // How many routes share the street, for the thickness of the lines.
                crowds[k] = if (key != null) lanes(key).size.toDouble() else if (k > 0) crowds[k - 1] else 1.0
            }
            emitRoute(result, routes[routeIndex], pieces, values, crowds, turns[routeIndex], frame, minRun, ramp)
        }
        return result.filter { it.coordinates.size > 1 }
    }

    /** High-detail bundle profile tuned for close-in zoom levels. */
    fun detail(shapes: List<BundleInput>): List<BundledLine> =
        overview(shapes, merge = 16.0, snap = 13.0, jog = 18.0)

    /**
     * One line per route and direction, with the variants of a direction (other destinations along nearly the same
     * streets) merged into it: what is drawn when a route is looked at on its own.
     */
    fun directionLines(
        shapes: List<BundleInput>,
        step: Double = 10.0,
        merge: Double = 12.0,
    ): List<DirectionLine> {
        if (!(step > 0.0 && merge > 0.0)) return emptyList()
        val frame = frameOf(shapes) ?: return emptyList()
        val orderOfRoute = orderOfRoutes(shapes)
        val directionOfGroup = shapes.associate { "${it.route}|${it.direction}" to (it.route to it.direction) }
        val byRouteList = compareBy<String> {
            orderOfRoute[directionOfGroup.getValue(it).first] ?: Int.MAX_VALUE
        }.thenBy { it }
        return mergedLines(shapes, { "${it.route}|${it.direction}" }, byRouteList, frame, step, merge, jog = 0.0)
            .mapNotNull { (group, points) ->
                val (route, direction) = directionOfGroup.getValue(group)
                val coordinates = points.map(frame::coordinate)
                if (coordinates.size < 2) null else DirectionLine(route, direction, coordinates)
            }
    }

    /**
     * Drops the points that lie within [tolerance] metres of the line between the points kept (Douglas-Peucker),
     * keeping both ends.
     */
    fun simplified(coordinates: List<Coordinate>, tolerance: Double): List<Coordinate> {
        if (coordinates.size <= 2 || !tolerance.isFinite() || tolerance < 0.0) return coordinates.toList()
        val clean = coordinates.filter(::isFiniteCoordinate)
        if (clean.size <= 2) return clean
        val frame = Frame(clean.first().latitude)
        val points = clean.map(frame::point)
        val keep = BooleanArray(points.size)
        keep[0] = true
        keep[points.lastIndex] = true
        val work = ArrayDeque<Pair<Int, Int>>()
        work.addLast(0 to points.lastIndex)
        while (work.isNotEmpty()) {
            val (first, last) = work.removeLast()
            if (last - first <= 1) continue
            var far = first
            var farthest = 0.0
            for (i in first + 1 until last) {
                val d = distanceToSegment(points[i], points[first], points[last])
                if (d > farthest) {
                    far = i
                    farthest = d
                }
            }
            if (farthest > tolerance) {
                keep[far] = true
                work.addLast(first to far)
                work.addLast(far to last)
            }
        }
        return clean.filterIndexed { i, _ -> keep[i] }
    }

    // region Skeleton

    /** [points] as positions on the skeleton, adding to it what is not there yet. */
    private fun walk(
        points: List<Point>,
        skeleton: MutableList<List<Point>>,
        index: SegmentIndex,
        snap: Double,
    ): List<Position> {
        var snapped: List<Position?> = points.indices.map { i ->
            nearestParallel(points[i], tangent(points, i), snap, skeleton, index)
        }
        // A point or two that does not snap between points that do is noise (a stop a little off the street), and a
        // point or two that snaps between points that do not is a crossing: neither changes what the line does.
        snapped = cleaned(snapped, points, skeleton, index, snap)

        val positions = ArrayList<Position>()
        var i = 0
        while (i < points.size) {
            val position = snapped[i]
            if (position != null) {
                positions.add(position)
                i++
                continue
            }
            var end = i
            while (end < points.size && snapped[end] == null) end++
            // A stretch on its own becomes skeleton, joined to the skeleton points before and after it.
            val piece = ArrayList<Point>()
            positions.lastOrNull()?.let { piece.add(location(it, skeleton)) }
            piece.addAll(points.subList(i, end))
            if (end < points.size) snapped[end]?.let { piece.add(location(it, skeleton)) }
            val id = skeleton.size
            skeleton.add(piece)
            index.insert(piece, id)
            val first = if (positions.isEmpty()) 0 else 1
            for (vertex in first until first + (end - i)) {
                positions.add(Position(id, min(vertex, piece.size - 2), if (vertex == piece.size - 1) 1.0 else 0.0))
            }
            i = end
        }
        return positions
    }

    private fun nearestParallel(
        point: Point,
        way: Point,
        radius: Double,
        skeleton: List<List<Point>>,
        index: SegmentIndex,
    ): Position? {
        var best: Position? = null
        var bestDistance = Double.POSITIVE_INFINITY
        for (hit in index.near(point, radius)) {
            val a = skeleton[hit.line][hit.segment]
            val b = skeleton[hit.line][hit.segment + 1]
            if (abs(dot(way, unit(a, b))) < PARALLEL) continue
            val t = projection(point, a, b)
            val d = distance(point, lerp(a, b, t))
            if (d < bestDistance) {
                best = Position(hit.line, hit.segment, t)
                bestDistance = d
            }
        }
        return best
    }

    /**
     * Short gaps in snapping are filled, and short snapped blips are dropped.
     *
     * A gap of up to 8 points (about 80 m) between two points on the same skeleton line is a bus bay or a loop into
     * a stop: the line simply follows the skeleton there. Other gaps of up to 3 points are filled from a little
     * farther away. A snapped blip of up to 3 points between unsnapped ones is a crossing street, not a shared one.
     */
    private fun cleaned(
        snapped: List<Position?>,
        points: List<Point>,
        skeleton: List<List<Point>>,
        index: SegmentIndex,
        snap: Double,
    ): List<Position?> {
        val result = snapped.toMutableList()
        var i = 0
        while (i < result.size) {
            val isSnapped = result[i] != null
            var end = i
            while (end < result.size && (result[end] != null) == isSnapped) end++
            val inside = i > 0 && end < result.size
            val before = if (inside) result[i - 1] else null
            val after = if (inside) result[end] else null
            if (inside && isSnapped && end - i <= 3) {
                for (k in i until end) result[k] = null
            } else if (!isSnapped && before != null && after != null && before.line == after.line && end - i <= 8) {
                val line = skeleton[before.line]
                for (k in i until end) {
                    var best: Position? = null
                    var bestDistance = Double.POSITIVE_INFINITY
                    for (segment in min(before.segment, after.segment)..max(before.segment, after.segment)) {
                        val t = projection(points[k], line[segment], line[segment + 1])
                        val d = distance(points[k], lerp(line[segment], line[segment + 1], t))
                        if (d < bestDistance) {
                            best = Position(before.line, segment, t)
                            bestDistance = d
                        }
                    }
                    if (bestDistance <= 50.0) result[k] = best
                }
            } else if (inside && !isSnapped && end - i <= 3) {
                for (k in i until end) {
                    nearestParallel(points[k], tangent(points, k), snap * 1.7, skeleton, index)?.let { result[k] = it }
                }
            }
            i = end
        }
        return result
    }

    private fun piecesOf(positions: List<Position>, skeleton: List<List<Point>>): List<Piece> {
        val pieces = ArrayList<Piece>()
        for (n in 1 until positions.size) {
            val p = positions[n - 1]
            val q = positions[n]
            if (p.line != q.line) {
                pieces.add(Piece(location(p, skeleton), location(q, skeleton), null, 1.0))
                continue
            }
            val line = skeleton[p.line]
            val forward = q.segment > p.segment || (q.segment == p.segment && q.t >= p.t)
            val stops = ArrayList<Pair<Point, Int>>()
            stops.add(location(p, skeleton) to p.segment)
            if (forward) {
                for (vertex in p.segment + 1..q.segment) stops.add(line[vertex] to vertex)
            } else {
                for (vertex in p.segment downTo q.segment + 1) stops.add(line[vertex] to vertex - 1)
            }
            stops.add(location(q, skeleton) to q.segment)
            for (s in 1 until stops.size) {
                val (from, segment) = stops[s - 1]
                val to = stops[s].first
                if (distance(from, to) <= 0.01) continue
                val key = (p.line.toLong() shl 32) or segment.toLong()
                pieces.add(Piece(from, to, key, if (forward) 1.0 else -1.0))
            }
        }
        return pieces
    }

    /**
     * The walk without its little loops: where it comes back to within [close] metres of where it was after less
     * than [limit] metres. Snapping to the skeleton leaves such zig-zags at corners and stops. A spur the bus really
     * drives into and out of is longer than that and stays.
     */
    internal fun unlooped(pieces: List<Piece>, limit: Double = 150.0, close: Double = 4.0): List<Piece> {
        val result = ArrayList<Piece>(pieces.size)
        var i = 0
        while (i < pieces.size) {
            val start = pieces[i].from
            var travelled = 0.0
            var end = -1
            var j = i
            while (j < pieces.size) {
                travelled += distance(pieces[j].from, pieces[j].to)
                if (travelled > limit) break
                // Back where it began, having gone several times as far as it now is from there.
                val gap = distance(pieces[j].to, start)
                if (gap <= close && gap < 0.25 * travelled) end = j
                j++
            }
            if (end >= 0) {
                i = end + 1
                if (i < pieces.size && result.isNotEmpty()) {
                    result.add(pieces[i].copy(from = result.last().to))
                    i++
                }
            } else {
                result.add(pieces[i])
                i++
            }
        }
        return result
    }

    // endregion

    // region Lanes

    /**
     * Which way the lanes of each skeleton line are counted. Lines that continue each other (a route goes from one to
     * the next without turning sharply) share one frame, so the order of routes carries on unbroken along a street,
     * even where the street curves or is made of several lines. Sharp turns start a new frame.
     */
    private fun lineFrames(walked: List<List<Piece>>): Map<Int, Double> {
        val votes = HashMap<Int, HashMap<Int, Double>>()
        val straightEnough = cos(35.0 * PI / 180)
        for (pieces in walked) {
            var previousLine = -1
            var previousSign = 1.0
            var previousHeading = Point(0.0, 0.0)
            for (piece in pieces) {
                val key = piece.key ?: continue
                val line = lineOf(key)
                val heading = unit(piece.from, piece.to)
                if (previousLine >= 0 && previousLine != line && dot(previousHeading, heading) > straightEnough) {
                    // Same travel frame on both, so the frames differ by the product of signs.
                    val relation = previousSign * piece.sign
                    votes.getOrPut(previousLine) { HashMap() }.merge(line, relation, Double::plus)
                    votes.getOrPut(line) { HashMap() }.merge(previousLine, relation, Double::plus)
                }
                previousLine = line
                previousSign = piece.sign
                previousHeading = heading
            }
        }
        val frames = HashMap<Int, Double>()
        for (start in votes.keys.sorted()) {
            if (start in frames) continue
            frames[start] = 1.0
            val queue = arrayListOf(start)
            var head = 0
            while (head < queue.size) {
                val current = queue[head++]
                for ((neighbour, relation) in votes[current].orEmpty().entries.sortedBy { it.key }) {
                    if (neighbour in frames || relation == 0.0) continue
                    frames[neighbour] = frames.getValue(current) * (if (relation > 0) 1.0 else -1.0)
                    queue.add(neighbour)
                }
            }
        }
        return frames
    }

    /**
     * The lane of each route on every piece of skeleton, counted to the right of the line's frame.
     *
     * The order of routes in a bundle is decided per pair, once for each stretch the two run side by side: where they
     * part, the one that goes left is on the left and the one that goes right on the right; if they part the same
     * way, the same is looked at where they met; if there is nothing to tell, the route list decides. A stretch has
     * one answer from end to end, so two routes cross only where one of them joins or leaves. Stretches that ended up
     * in an order their neighbours do not share are then put back in step.
     */
    private fun laneTable(walked: List<List<Piece>>, orientation: (Long) -> Double): Lanes {
        val count = walked.size
        val firstIndex = walked.map { pieces ->
            val map = HashMap<Long, Int>()
            for ((i, piece) in pieces.withIndex()) piece.key?.let { map.putIfAbsent(it, i) }
            map
        }
        val decisions = pairDecisions(walked, firstIndex)

        val cache = HashMap<Long, Map<Int, Double>>()
        fun centred(order: List<Int>): Map<Int, Double> {
            val result = LinkedHashMap<Int, Double>()
            for ((rank, member) in order.withIndex()) result[member] = rank - (order.size - 1) / 2.0
            return result
        }
        val lanes: Lanes = { key ->
            cache.getOrPut(key) {
                val members = (0 until count).filter { key in firstIndex[it] }
                val frame = orientation(key)
                fun leftOf(p: Int, q: Int): Boolean {
                    if (p > q) return !leftOf(q, p)
                    val value = decisions[key]?.get(p.toLong() * count + q) ?: return true // the route list decides
                    val along = walked[p][firstIndex[p].getValue(key)].sign * frame // 1 when p runs the frame's way
                    return (value > 0) == (along > 0)
                }
                val score = members.associateWith { p -> members.count { it != p && leftOf(p, it) } }
                centred(members.sortedWith(compareByDescending<Int> { score.getValue(it) }.thenBy { it }))
            }
        }
        for ((key, order) in uncrossed(walked, lanes, orientation)) cache[key] = centred(order)
        return lanes
    }

    /** Skeleton piece to pair (`x * count + y`) to 1 when route x is on the left of route y. */
    private fun pairDecisions(
        walked: List<List<Piece>>,
        firstIndex: List<Map<Long, Int>>,
    ): Map<Long, Map<Long, Double>> {
        val count = walked.size
        val decisions = HashMap<Long, HashMap<Long, Double>>()
        for (x in 0 until count) {
            val px = walked[x]
            for (y in x + 1 until count) {
                val py = walked[y]
                var i = 0
                while (i < px.size) {
                    val key = px[i].key
                    val j0 = key?.let { firstIndex[y][it] }
                    if (j0 == null) {
                        i++
                        continue
                    }
                    val d = if (px[i].sign == py[j0].sign) 1 else -1
                    var last = i
                    while (last + 1 < px.size) {
                        val next = px[last + 1].key ?: break
                        val j = j0 + d * (last + 1 - i)
                        if (j < 0 || j >= py.size || py[j].key != next) break
                        last++
                    }
                    val jEnd = j0 + d * (last - i)
                    val left = decide(px, i, last, py, min(j0, jEnd), max(j0, jEnd), d)
                    if (left != null) {
                        for (t in i..last) {
                            px[t].key?.let { decisions.getOrPut(it) { HashMap() }[x.toLong() * count + y] = left }
                        }
                    }
                    i = last + 1
                }
            }
        }
        return decisions
    }

    /** The point [meters] along a walk, from the end of piece [index] going on or from its start going back. */
    private fun along(pieces: List<Piece>, index: Int, forward: Boolean, meters: Double): Point? {
        var remaining = meters
        var last = if (forward) pieces[index].to else pieces[index].from
        var k = if (forward) index + 1 else index - 1
        while (k >= 0 && k < pieces.size) {
            val a = if (forward) pieces[k].from else pieces[k].to
            val b = if (forward) pieces[k].to else pieces[k].from
            val length = distance(a, b)
            if (length >= remaining) return lerp(a, b, remaining / max(length, 1e-9))
            remaining -= length
            last = b
            k += if (forward) 1 else -1
        }
        return if (meters - remaining >= 10) last else null
    }

    private fun angle(from: Point, to: Point): Double = atan2(from.x * to.y - from.y * to.x, dot(from, to))

    /**
     * 1 when route x is on the left of route y (as seen along x's way) over the stretch `xFirst..xLast` of x against
     * `yFirst..yLast` of y (y's walk runs the same way as x's when [d] is 1, the opposite way when it is -1); `null`
     * when undecided.
     */
    private fun decide(
        px: List<Piece>,
        xFirst: Int,
        xLast: Int,
        py: List<Piece>,
        yFirst: Int,
        yLast: Int,
        d: Int,
    ): Double? {
        val tolerance = 20.0 * PI / 180
        // Where they part, going on.
        val endX = px[xLast].to
        val yEnd = if (d > 0) yLast else yFirst
        val backX = along(px, xLast, forward = false, meters = 20.0)
        val onX = along(px, xLast, forward = true, meters = 30.0)
        val onY = along(py, yEnd, forward = d > 0, meters = 30.0)
        if (backX != null && onX != null && onY != null) {
            val heading = unit(backX, endX)
            val ax = angle(heading, unit(endX, onX))
            val ay = angle(heading, unit(endX, onY))
            if (abs(ax - ay) > tolerance) return if (ax > ay) 1.0 else -1.0
        }
        // Where they met, looking back.
        val startX = px[xFirst].from
        val yStart = if (d > 0) yFirst else yLast
        val aheadX = along(px, xFirst, forward = true, meters = 20.0)
        val offX = along(px, xFirst, forward = false, meters = 30.0)
        val offY = along(py, yStart, forward = d < 0, meters = 30.0)
        if (aheadX != null && offX != null && offY != null) {
            val heading = unit(aheadX, startX) // pointing back, away from the stretch
            val ax = angle(heading, unit(startX, offX))
            val ay = angle(heading, unit(startX, offY))
            if (abs(ax - ay) > tolerance) return if (ax < ay) 1.0 else -1.0
        }
        return null
    }

    private class Meeting(val route: Int, val a: Piece, val b: Piece)

    private class Stretches(
        val meetings: List<Meeting>,
        /** Skeleton piece to the stretch it belongs to. */
        val root: Map<Long, Long>,
        /** Pieces of each stretch. */
        val size: Map<Long, Int>,
        /** Routes of each stretch. */
        val members: Map<Long, Int>,
    )

    /**
     * Two pieces a route passes one after the other, and the stretches of street: pieces with the very same lanes
     * that follow each other, so that they move together.
     */
    private fun stretches(
        walked: List<List<Piece>>,
        corners: List<Set<Int>>?,
        lanes: Lanes,
        orientation: (Long) -> Double,
    ): Stretches {
        val meetings = ArrayList<Meeting>()
        for ((route, pieces) in walked.withIndex()) {
            var previous = -1
            for ((i, piece) in pieces.withIndex()) {
                if (piece.key == null) continue
                if (previous >= 0 && pieces[previous].key != piece.key && i - previous <= 10 &&
                    (corners == null || (previous + 1..i).none { it in corners[route] })
                ) {
                    meetings.add(Meeting(route, pieces[previous], piece))
                }
                previous = i
            }
        }
        val parent = HashMap<Long, Long>()
        fun root(key: Long): Long {
            val up = parent[key]
            if (up == null || up == key) return key
            val top = root(up)
            parent[key] = top
            return top
        }
        for (meeting in meetings) {
            val ka = meeting.a.key!!
            val kb = meeting.b.key!!
            if (meeting.a.sign * orientation(ka) != meeting.b.sign * orientation(kb) || lanes(ka) != lanes(kb)) continue
            val a = root(ka)
            val b = root(kb)
            if (a != b) parent[max(a, b)] = min(a, b)
        }
        val roots = LinkedHashMap<Long, Long>()
        val size = HashMap<Long, Int>()
        val members = HashMap<Long, Int>()
        for (pieces in walked) {
            for (piece in pieces) {
                val key = piece.key ?: continue
                if (key in roots) continue
                val stretch = root(key)
                roots[key] = stretch
                size.merge(stretch, 1, Int::plus)
                members[stretch] = lanes(key).size
            }
        }
        return Stretches(meetings, roots, size, members)
    }

    private class Neighbour(val place: Map<Int, Int>, val mirrored: Boolean, val weight: Int)

    /**
     * The order of the routes on each piece of skeleton (from one side of its frame to the other), with neighbours
     * that cross swapped back wherever that leaves fewer crossings between a stretch of street and the ones next to it.
     */
    private fun uncrossed(
        walked: List<List<Piece>>,
        lanes: Lanes,
        orientation: (Long) -> Double,
    ): Map<Long, List<Int>> {
        val found = stretches(walked, null, lanes, orientation)
        val order = HashMap<Long, List<Int>>()
        for ((key, stretch) in found.root) {
            order.getOrPut(stretch) {
                lanes(key).entries.sortedWith(compareBy<Map.Entry<Int, Double>> { it.value }.thenBy { it.key })
                    .map { it.key }
            }
        }
        // The neighbours of a stretch, and whether the route that runs on to each sees both frames the same way round.
        val around = HashMap<Long, HashMap<Long, Double>>()
        for (meeting in found.meetings) {
            val ka = meeting.a.key!!
            val kb = meeting.b.key!!
            val a = found.root.getValue(ka)
            val b = found.root.getValue(kb)
            if (a == b) continue
            val way = meeting.a.sign * orientation(ka) * meeting.b.sign * orientation(kb)
            around.getOrPut(a) { HashMap() }.merge(b, way, Double::plus)
            around.getOrPut(b) { HashMap() }.merge(a, way, Double::plus)
        }
        val sequence = around.keys.sortedWith(compareBy<Long> { found.size[it] ?: 0 }.thenBy { it })
        for (pass in 0 until 10) {
            var changed = false
            for (stretch in sequence) {
                var list = order.getValue(stretch)
                if (list.size <= 1) continue
                // Each neighbour's order as places, and which way round it is seen; a long one counts for more.
                val neighbours = around.getValue(stretch).entries.sortedBy { it.key }.mapNotNull { (other, way) ->
                    val there = order[other]
                    if (way == 0.0 || there == null) {
                        null
                    } else {
                        val place = there.withIndex().associate { it.value to it.index }
                        Neighbour(place, way < 0, min(found.size[other] ?: 1, 20))
                    }
                }
                /** How much this order crosses over on the way to the neighbours. */
                fun crossings(candidate: List<Int>): Int {
                    var total = 0
                    for (neighbour in neighbours) {
                        val there = candidate.mapNotNull { neighbour.place[it] }
                        for (i in there.indices) {
                            for (j in i + 1 until there.size) {
                                if ((there[i] > there[j]) != neighbour.mirrored) total += neighbour.weight
                            }
                        }
                    }
                    return total
                }
                var best = crossings(list)
                // Move one route to another place while that uncrosses something.
                var moved = true
                while (moved && best > 0) {
                    moved = false
                    search@ for (i in list.indices) {
                        for (j in list.indices) {
                            if (j == i) continue
                            val trial = list.toMutableList()
                            val member = trial.removeAt(i)
                            trial.add(j, member)
                            val count = crossings(trial)
                            if (count < best) {
                                list = trial
                                best = count
                                moved = true
                                changed = true
                                break@search
                            }
                        }
                    }
                }
                order[stretch] = list
            }
            if (!changed) break
        }
        return found.root.mapValues { order.getValue(it.value) }
    }

    private class Edge(val own: Double, val ownHeading: Double, val other: Long, val lane: Double, val heading: Double)

    /**
     * How far each piece of skeleton's bundle sits off the middle of its street, in lanes, in the piece's own frame.
     * Centring a bundle afresh wherever a route joins or leaves would move every line half a lane, over and over, so
     * it may sit up to [drift] lanes to one side where that keeps the lines going straight on.
     */
    private fun centring(
        walked: List<List<Piece>>,
        corners: List<Set<Int>>,
        lanes: Lanes,
        orientation: (Long) -> Double,
        drift: Double = 1.5,
    ): Map<Long, Double> {
        // Where a route's line should not jump: from one piece to the next, unless it turns a corner there.
        val found = stretches(walked, corners, lanes, orientation)
        fun heading(piece: Piece): Double = piece.sign * orientation(piece.key!!)
        val edges = HashMap<Long, MutableList<Edge>>()
        for (meeting in found.meetings) {
            val ka = meeting.a.key!!
            val kb = meeting.b.key!!
            val a = found.root.getValue(ka)
            val b = found.root.getValue(kb)
            if (a == b) continue
            val la = lanes(ka)[meeting.route] ?: continue
            val lb = lanes(kb)[meeting.route] ?: continue
            edges.getOrPut(a) { ArrayList() }.add(Edge(la, heading(meeting.a), b, lb, heading(meeting.b)))
            edges.getOrPut(b) { ArrayList() }.add(Edge(lb, heading(meeting.b), a, la, heading(meeting.a)))
        }
        val shift = HashMap<Long, Double>()
        val order = edges.keys.sorted()
        for (pass in 0 until 30) {
            var changed = false
            for (stretch in order) {
                val count = found.members[stretch] ?: 1
                val limit = min(drift, (count - 1) / 2.0)
                // Sitting off the middle costs something, more for a long stretch of many routes: a kilometre of
                // street does not move over for the sake of one jog at its end.
                val weight = 0.1 * count * min((found.size[stretch] ?: 1) / 10.0, 10.0)
                val joined = edges.getValue(stretch)
                fun cost(value: Double): Double = joined.fold(abs(value) * weight) { sum, edge ->
                    sum + abs(
                        edge.ownHeading * (edge.own - value) -
                            edge.heading * (edge.lane - (shift[edge.other] ?: 0.0)),
                    )
                }
                val current = shift[stretch] ?: 0.0
                var best = current
                var bestCost = cost(current)
                var value = -floor(limit * 2) / 2
                while (value <= limit) {
                    val candidate = cost(value)
                    if (candidate < bestCost - 1e-9) {
                        best = value
                        bestCost = candidate
                    }
                    value += 0.5
                }
                if (best != current) {
                    shift[stretch] = best
                    changed = true
                }
            }
            if (!changed) break
        }
        return found.root.mapValues { shift[it.value] ?: 0.0 }
    }

    /**
     * Where a walk turns a corner (the index of the piece that starts after it): the heading over the [span] metres
     * before and after differ by more than 50 degrees. Of the places that see the same turn, the sharpest one.
     */
    internal fun corners(pieces: List<Piece>, span: Double = 30.0): Set<Int> {
        if (pieces.size <= 1) return emptySet()
        val travelled = DoubleArray(pieces.size + 1)
        for ((i, piece) in pieces.withIndex()) travelled[i + 1] = travelled[i] + distance(piece.from, piece.to)
        val points = listOf(pieces.first().from) + pieces.map { it.to }
        val sharp = ArrayList<Pair<Int, Double>>()
        var back = 0
        var ahead = 0
        for (k in 1 until pieces.size) {
            while (back + 1 < k && travelled[k] - travelled[back + 1] >= span) back++
            ahead = max(ahead, k + 1)
            while (ahead < pieces.size && travelled[ahead] - travelled[k] < span) ahead++
            val turn = acos(dot(unit(points[back], points[k]), unit(points[k], points[ahead])).coerceIn(-1.0, 1.0))
            if (turn > 50 * PI / 180) sharp.add(k to turn)
        }
        val chosen = ArrayList<Int>()
        for ((index, _) in sharp.sortedWith(compareByDescending<Pair<Int, Double>> { it.second }.thenBy { it.first })) {
            if (chosen.none { abs(travelled[it] - travelled[index]) < span * 1.5 }) chosen.add(index)
        }
        return chosen.toSet()
    }

    // endregion

    // region Smoothing and output

    /**
     * Joins runs shorter than [minRun] to the longer of their neighbours, so that a lane never lasts only a few
     * metres. Runs in the middle of a line go first; a short run at an end is only joined when nothing else is left.
     */
    private fun stable(input: DoubleArray, minRun: Int): DoubleArray {
        val values = input.copyOf()
        for (pass in values.indices) {
            val starts = ArrayList<Int>()
            for (i in values.indices) if (i == 0 || values[i] != values[i - 1]) starts.add(i)
            if (starts.size <= 1) break
            fun length(run: Int): Int = (if (run + 1 < starts.size) starts[run + 1] else values.size) - starts[run]
            val short = starts.indices.filter { length(it) < minRun }
            val inside = short.filter { it > 0 && it < starts.size - 1 }
            val pick = inside.ifEmpty { short }.minByOrNull { length(it) } ?: break
            val before = if (pick > 0) length(pick - 1) else -1
            val after = if (pick < starts.size - 1) length(pick + 1) else -1
            val fill = if (before >= after) values[starts[pick - 1]] else values[starts[pick + 1]]
            values.fill(fill, starts[pick], starts[pick] + length(pick))
        }
        return values
    }

    private class Drawn(val from: Point, val to: Point, val lane: Double, val crowd: Double)

    /** Eases one route's lanes from one to the next and cuts its line into runs of one lane. */
    private fun emitRoute(
        result: MutableList<BundledLine>,
        route: String,
        pieces: List<Piece>,
        values: DoubleArray,
        crowds: DoubleArray,
        corners: Set<Int>,
        frame: Frame,
        minRun: Int,
        ramp: Int,
    ) {
        val cornerList = corners.sorted()
        val cuts = listOf(0) + cornerList + pieces.size
        // Smoothed between one corner and the next, so that a change of lane stays where the route turns. A stretch of
        // a few metres between two corners takes its neighbour's lane.
        fun smoothed(list: DoubleArray): DoubleArray {
            var out = DoubleArray(list.size)
            for (n in 1 until cuts.size) {
                val a = cuts[n - 1]
                val b = cuts[n]
                if (b > a) stable(list.copyOfRange(a, b), minRun).copyInto(out, a)
            }
            out = stable(out, 4)
            // No kinks beside a corner. A line of one piece bends round it unbroken, so the old value is carried round
            // and changes on the straight beyond; only a change of more than one lane is made at the corner itself.
            for (k in cornerList) {
                if (k >= out.size) continue
                val before = out[max(0, k - 9)]
                val after = out[min(out.size - 1, k + 8)]
                val step = abs(after - before) > 1.0
                for (i in max(0, k - 8) until min(out.size, k + 8)) out[i] = if (step && i >= k) after else before
            }
            return out
        }
        val target = smoothed(values)
        val crowdTarget = smoothed(crowds)

        // A change of lane is a slide, never a jump. Each change is spread over enough pieces for its size (at least
        // `ramp`, and about four pieces per lane), and the slide is put on the nearest straight stretch: near a turn
        // it would draw hooks, so it starts a little before or after the point where the bundle really changes. Each
        // piece then has a lane at its start and at its end, and is cut into small steps.
        val headings = pieces.map { unit(it.from, it.to) }
        val bend = cos(20.0 * PI / 180)
        fun straight(start: Int, count: Int): Boolean {
            val low = max(1, start - 1)
            val high = min(pieces.size - 1, start + count)
            for (k in low..high) if (dot(headings[k], headings[k - 1]) < bend) return false
            return true
        }
        val laneStart = target.copyOf()
        val laneEnd = target.copyOf()
        val crowdStart = crowdTarget.copyOf()
        val crowdEnd = crowdTarget.copyOf()
        val changes = (1 until pieces.size).filter {
            target[it] != target[it - 1] || crowdTarget[it] != crowdTarget[it - 1]
        }
        var floor = 0 // pieces before this belong to an earlier slide
        for ((n, c) in changes.withIndex()) {
            val a = target[c - 1]
            val b = target[c]
            val ca = crowdTarget[c - 1]
            val cb = crowdTarget[c]
            val ceiling = changes.getOrElse(n + 1) { pieces.size }
            // A change of lane is one of two things: a slide along a straight stretch clear of corners, or a step at
            // the corner, where the lines meet at an angle anyway. A big change belongs at the corner; a small one
            // slides, since a line of one piece bends round a corner unbroken.
            val near = cornerList.filter { it > floor && it < ceiling && abs(it - c) <= 12 }
                .minByOrNull { abs(it - c) }
            // A slide never runs round a corner: it stays on the stretch the change is on.
            val low = max(floor, cornerList.lastOrNull { it <= c } ?: 0)
            val high = min(ceiling, cornerList.firstOrNull { it > c } ?: pieces.size)
            val wanted = ceil(max(abs(b - a), abs(cb - ca) / 2) * 4).toInt()
            val length = min(min(40, max(ramp, wanted)), high - low)
            /** Where the slide can start, keeping [clear] pieces away from any corner. */
            fun place(clear: Int): Int? {
                if (length < 1) return null
                for (offset in 0..30) {
                    val candidates = if (offset == 0) listOf(c) else listOf(c - offset, c + offset)
                    for (start in candidates) {
                        if (start < low || start + length > high || !straight(start, length)) continue
                        if (clear <= 0 || cornerList.none { it >= start - clear && it <= start + length + clear }) {
                            return start
                        }
                    }
                }
                return null
            }
            var chosen = if (c in corners || (abs(b - a) > 1 && near != null)) null else place(clear = 4)
            if (chosen == null && near != null) {
                for (k in floor until ceiling) {
                    laneStart[k] = if (k < near) a else b
                    laneEnd[k] = laneStart[k]
                    crowdStart[k] = if (k < near) ca else cb
                    crowdEnd[k] = crowdStart[k]
                }
                floor = near
                continue
            }
            chosen = chosen ?: place(clear = 0)
            if (chosen == null) {
                floor = c // no straight stretch near: the change stays a step
                continue
            }
            for (k in floor until ceiling) {
                if (k < chosen) {
                    laneStart[k] = a
                    laneEnd[k] = a
                    crowdStart[k] = ca
                    crowdEnd[k] = ca
                } else if (k < chosen + length) {
                    val t0 = (k - chosen).toDouble() / length
                    val t1 = (k - chosen + 1).toDouble() / length
                    laneStart[k] = a + (b - a) * t0
                    laneEnd[k] = a + (b - a) * t1
                    crowdStart[k] = ca + (cb - ca) * t0
                    crowdEnd[k] = ca + (cb - ca) * t1
                } else {
                    laneStart[k] = b
                    laneEnd[k] = b
                    crowdStart[k] = cb
                    crowdEnd[k] = cb
                }
            }
            floor = chosen + length
        }

        val split = 2
        val drawn = ArrayList<Drawn>(pieces.size)
        for ((k, piece) in pieces.withIndex()) {
            if (laneStart[k] == laneEnd[k] && crowdStart[k] == crowdEnd[k]) {
                drawn.add(Drawn(piece.from, piece.to, laneStart[k], crowdStart[k]))
                continue
            }
            // A slide goes in steps of a quarter of a lane and one route, so that neighbouring small steps join into
            // one piece. Steps a few metres long would show as beads, each with its own round ends.
            for (part in 0 until split) {
                val from = lerp(piece.from, piece.to, part.toDouble() / split)
                val to = lerp(piece.from, piece.to, (part + 1).toDouble() / split)
                val t = (part + 0.5) / split
                val lane = roundHalfAway((laneStart[k] + (laneEnd[k] - laneStart[k]) * t) * 4) / 4
                drawn.add(Drawn(from, to, lane, roundHalfAway(crowdStart[k] + (crowdEnd[k] - crowdStart[k]) * t)))
            }
        }

        // A line beside the centre line that turns back on itself would be drawn with a spike there.
        fun turnsBack(position: Int): Boolean =
            drawn[position].lane != 0.0 &&
                dot(
                    unit(drawn[position - 1].from, drawn[position - 1].to),
                    unit(drawn[position].from, drawn[position].to),
                ) < -0.87

        var start = 0
        for (position in 1..drawn.size) {
            if (position == drawn.size || drawn[position].lane != drawn[start].lane ||
                drawn[position].crowd != drawn[start].crowd || turnsBack(position)
            ) {
                val points = ArrayList<Point>(position - start + 1)
                points.add(drawn[start].from)
                for (i in start until position) points.add(drawn[i].to)
                result.add(
                    BundledLine(
                        route,
                        normalizeZero(drawn[start].lane),
                        drawn[start].crowd,
                        dedupe(points).map(frame::coordinate),
                    ),
                )
                start = position
            }
        }
    }

    // endregion

    // region Shapes

    /**
     * Shapes of the same group merged into lines: the longest is kept whole, and of the others only the parts more
     * than [merge] metres away from what is kept (a one-way street used in one direction only, a branch). Spikes out
     * to a stop and back are removed first. A branch starts and ends on the kept line.
     */
    private fun mergedLines(
        shapes: List<BundleInput>,
        group: (BundleInput) -> String,
        ordered: Comparator<String>,
        frame: Frame,
        step: Double,
        merge: Double,
        jog: Double,
    ): List<Pair<String, List<Point>>> {
        val lines = ArrayList<Pair<String, List<Point>>>()
        val byGroup = shapes.groupBy(group)
        for (name in byGroup.keys.sortedWith(ordered)) {
            val candidates = byGroup.getValue(name)
                .map { shape -> despike(shape.points.filter(::isFiniteCoordinate).map(frame::point)) }
                .map { densify(it, step) }
                .map { if (jog > 0) straightened(it, width = jog, step = step) else it }
                .filter { it.size > 1 }
                .sortedByDescending { length(it) }
            val kept = SegmentIndex(merge * 2)
            /** The point of the kept lines nearest to [p], within [merge]: where a branch leaves the main line. */
            fun nearestOnKept(p: Point): Point? {
                var best: Point? = null
                var bestDistance = Double.POSITIVE_INFINITY
                for (hit in kept.near(p, merge)) {
                    val a = lines[hit.line].second[hit.segment]
                    val b = lines[hit.line].second[hit.segment + 1]
                    val on = lerp(a, b, projection(p, a, b))
                    val d = distance(p, on)
                    if (d < bestDistance) {
                        best = on
                        bestDistance = d
                    }
                }
                return best
            }
            for (points in candidates) {
                if (kept.isEmpty) {
                    kept.insert(points, lines.size)
                    lines.add(name to points)
                    continue
                }
                val covered = points.map { kept.near(it, merge).isNotEmpty() }
                var i = 0
                while (i < points.size) {
                    if (covered[i]) {
                        i++
                        continue
                    }
                    var end = i
                    while (end < points.size && !covered[end]) end++
                    // Its first and last points lie next to the kept line but up to `merge` away from it, so a short
                    // connector runs from the line to them. Without it the branch would stop short, and the route
                    // would seem to jump where its two directions part.
                    val run = points.subList(max(0, i - 1), min(points.size, end + 1)).toMutableList()
                    if (i > 0) nearestOnKept(points[i - 1])?.let { run.add(0, it) }
                    if (end < points.size) nearestOnKept(points[end])?.let { run.add(it) }
                    if (run.size > 1 && length(run) >= 60) {
                        kept.insert(run, lines.size)
                        lines.add(name to run)
                    }
                    i = end
                }
            }
        }
        return lines
    }

    /** Removes short excursions that go out and come back, such as a shape that steps aside to a stop. */
    private fun despike(input: List<Point>): List<Point> {
        val points = ArrayList<Point>(input.size)
        for (point in input) if (points.lastOrNull() != point) points.add(point)
        var changed = true
        while (changed && points.size > 2) {
            changed = false
            var i = 1
            while (i < points.size - 1) {
                val out = distance(points[i - 1], points[i]) + distance(points[i], points[i + 1])
                if (out < 150 && distance(points[i - 1], points[i + 1]) < 0.25 * out) {
                    points.removeAt(i)
                    changed = true
                } else {
                    i++
                }
            }
        }
        return points
    }

    /**
     * Straightens the little detours a shape makes to a stop and back: where it leaves a straight course, never more
     * than [width] metres off it, and is back on the same course within [length] metres. A corner, a curve and a
     * route that moves over to another street keep their shape. [points] are about [step] metres apart.
     */
    private fun straightened(points: List<Point>, width: Double, step: Double, length: Double = 220.0): List<Point> {
        val lead = max(1, roundHalfAway(30 / step).toInt())
        val span = roundHalfAway(length / step).toInt()
        if (points.size <= lead * 2 + 2) return points
        val course = cos(10.0 * PI / 180)
        val same = cos(6.0 * PI / 180)
        val result = ArrayList<Point>(points.subList(0, lead))
        var i = lead
        while (i < points.size - lead) {
            val before = unit(points[i - lead], points[i])
            var end = -1
            var j = min(points.size - 1 - lead, i + span)
            while (j > i + 1) {
                val chord = unit(points[i], points[j])
                val after = unit(points[j], points[j + lead])
                // The same course before and after: on a bend the two differ, and cutting it short would make it a
                // polygon. And back on it: not still out on the detour, or over on another street.
                val aside = abs(before.x * (points[j].y - points[i].y) - before.y * (points[j].x - points[i].x))
                if (aside <= 8 && dot(before, after) >= same && dot(before, chord) >= course &&
                    dot(after, chord) >= course
                ) {
                    var off = 0.0
                    for (k in i + 1 until j) off = max(off, distanceToSegment(points[k], points[i], points[j]))
                    if (off > 3 && off <= width) {
                        end = j
                        break
                    }
                }
                j--
            }
            result.add(points[i])
            if (end >= 0) {
                val straight = densify(listOf(points[i], points[end]), step)
                result.addAll(straight.subList(1, straight.size - 1))
                i = end
            } else {
                i++
            }
        }
        result.addAll(points.subList(i, points.size))
        return result
    }

    private fun densify(points: List<Point>, step: Double): List<Point> {
        val first = points.firstOrNull() ?: return emptyList()
        val result = arrayListOf(first)
        for (n in 1 until points.size) {
            val a = points[n - 1]
            val b = points[n]
            val parts = ceil(distance(a, b) / step).toInt().coerceIn(1, MAX_DENSIFY_PIECES_PER_SEGMENT)
            for (part in 1..parts) result.add(lerp(a, b, part.toDouble() / parts))
        }
        return result
    }

    // endregion

    // region Geometry in metres

    /** A flat frame in metres around the area's mean latitude, good enough for a city. */
    private class Frame(latitude: Double) {
        private val scaleX = max(METERS_PER_DEGREE * cos(latitude * PI / 180), MIN_SCALE_X)

        fun point(c: Coordinate): Point = Point(c.longitude * scaleX, c.latitude * METERS_PER_DEGREE)

        fun coordinate(p: Point): Coordinate = Coordinate(p.y / METERS_PER_DEGREE, p.x / scaleX)
    }

    private fun frameOf(shapes: List<BundleInput>): Frame? {
        var sum = 0.0
        var count = 0
        for (shape in shapes) {
            for (point in shape.points) {
                if (!isFiniteCoordinate(point)) continue
                sum += point.latitude
                count++
            }
        }
        return if (count == 0) null else Frame(sum / count)
    }

    private fun orderOfRoutes(shapes: List<BundleInput>): Map<String, Int> {
        val order = HashMap<String, Int>()
        for (shape in shapes) order.merge(shape.route, shape.order, ::minOf)
        return order
    }

    private fun isFiniteCoordinate(c: Coordinate): Boolean = c.latitude.isFinite() && c.longitude.isFinite()

    private fun lineOf(key: Long): Int = (key ushr 32).toInt()

    private fun location(position: Position, skeleton: List<List<Point>>): Point = lerp(
        skeleton[position.line][position.segment],
        skeleton[position.line][position.segment + 1],
        position.t,
    )

    /** The direction of a line at point [i], from its neighbours. */
    private fun tangent(points: List<Point>, i: Int): Point =
        unit(points[max(0, i - 1)], points[min(points.size - 1, i + 1)])

    private fun lerp(a: Point, b: Point, t: Double): Point = Point(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)

    private fun distance(a: Point, b: Point): Double = sqrt((a.x - b.x) * (a.x - b.x) + (a.y - b.y) * (a.y - b.y))

    private fun dot(a: Point, b: Point): Double = a.x * b.x + a.y * b.y

    private fun unit(a: Point, b: Point): Point {
        val d = distance(a, b)
        return if (d > 0) Point((b.x - a.x) / d, (b.y - a.y) / d) else Point(0.0, 0.0)
    }

    private fun length(points: List<Point>): Double {
        var total = 0.0
        for (i in 1 until points.size) total += distance(points[i - 1], points[i])
        return total
    }

    /** Where [p] falls on the segment from [a] to [b], 0 to 1. */
    private fun projection(p: Point, a: Point, b: Point): Double {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val lengthSquared = dx * dx + dy * dy
        if (lengthSquared <= 0) return 0.0
        return max(0.0, min(1.0, ((p.x - a.x) * dx + (p.y - a.y) * dy) / lengthSquared))
    }

    private fun distanceToSegment(p: Point, a: Point, b: Point): Double {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val t = projection(p, a, b)
        return distance(p, Point(a.x + t * dx, a.y + t * dy))
    }

    private fun roundHalfAway(value: Double): Double = if (value >= 0) floor(value + 0.5) else -floor(-value + 0.5)

    private fun dedupe(points: List<Point>): List<Point> {
        val result = ArrayList<Point>(points.size)
        for (point in points) if (result.isEmpty() || distance(result.last(), point) > 0.01) result.add(point)
        return result
    }

    private class Item(val line: Int, val segment: Int, val a: Point, val b: Point)

    /** Segments of lines in a grid, to find the ones near a point quickly. */
    private class SegmentIndex(private val cell: Double) {
        private val cells = HashMap<Long, ArrayList<Item>>()

        val isEmpty: Boolean get() = cells.isEmpty()

        private fun key(x: Int, y: Int): Long = (x.toLong() shl 32) or (y.toLong() and 0xFFFF_FFFFL)

        fun insert(points: List<Point>, line: Int) {
            for (segment in 0 until points.size - 1) {
                val item = Item(line, segment, points[segment], points[segment + 1])
                val x0 = floor(min(item.a.x, item.b.x) / cell).toInt()
                val x1 = floor(max(item.a.x, item.b.x) / cell).toInt()
                val y0 = floor(min(item.a.y, item.b.y) / cell).toInt()
                val y1 = floor(max(item.a.y, item.b.y) / cell).toInt()
                for (x in x0..x1) for (y in y0..y1) cells.getOrPut(key(x, y)) { ArrayList() }.add(item)
            }
        }

        /** Segments within [radius] of [p] ([radius] must not exceed the cell size). */
        fun near(p: Point, radius: Double): List<Item> {
            val cx = floor(p.x / cell).toInt()
            val cy = floor(p.y / cell).toInt()
            val found = ArrayList<Item>()
            for (x in cx - 1..cx + 1) {
                for (y in cy - 1..cy + 1) {
                    val items = cells[key(x, y)] ?: continue
                    for (item in items) if (distanceToSegment(p, item.a, item.b) <= radius) found.add(item)
                }
            }
            return found
        }
    }

    // endregion
}
