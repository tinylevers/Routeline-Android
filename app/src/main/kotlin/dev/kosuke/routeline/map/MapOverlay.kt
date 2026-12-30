package dev.kosuke.routeline.map

import dev.kosuke.routeline.core.BundleInput
import dev.kosuke.routeline.core.BundledLine
import dev.kosuke.routeline.core.Coordinate
import dev.kosuke.routeline.core.Route
import dev.kosuke.routeline.core.RouteBundler
import dev.kosuke.routeline.core.RouteNetwork
import dev.kosuke.routeline.core.Schedule
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Serializable precomputed map geometry and network topology cache for instant startup.
 */
@Serializable
data class MapOverlayData(
    val version: Int = CURRENT_VERSION,
    val feedVersion: String,
    val routes: List<RouteInfo>,
    val lines: List<Line>,
    val overview: List<Line> = emptyList(),
    val detail: List<Line> = emptyList(),
    val patternLines: List<PatternLine> = emptyList(),
    val stops: List<StopInfo>,
    val network: RouteNetwork,
) {
    @Serializable
    data class RouteInfo(
        val id: String,
        val shortName: String,
        val longName: String,
        val colorHex: String,
        val textColorHex: String,
        val sortOrder: Int,
    )

    @Serializable
    data class Line(
        val routeId: String,
        val directionId: Int,
        val lane: Double = 0.0,
        val crowd: Double = 1.0,
        val latitudes: List<Double>,
        val longitudes: List<Double>,
    ) {
        val coordinates: List<Coordinate>
            get() {
                val n = minOf(latitudes.size, longitudes.size)
                return List(n) { i -> Coordinate(latitudes[i], longitudes[i]) }
            }
    }

    @Serializable
    data class PatternLine(
        val routeId: String,
        val directionId: Int,
        val headsign: String,
        val latitudes: List<Double>,
        val longitudes: List<Double>,
    ) {
        val coordinates: List<Coordinate>
            get() {
                val n = minOf(latitudes.size, longitudes.size)
                return List(n) { i -> Coordinate(latitudes[i], longitudes[i]) }
            }
    }

    @Serializable
    data class StopInfo(
        val id: String,
        val name: String,
        val code: String,
        val latitude: Double,
        val longitude: Double,
        val facing: Int? = null,
        val wheelchairBoarding: Int = 0,
    )

    fun encodeJson(): String = json.encodeToString(serializer(), this)

    companion object {
        const val CURRENT_VERSION: Int = 14

        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        fun decodeJson(raw: String): MapOverlayData =
            json.decodeFromString(serializer(), raw)

        @OptIn(ExperimentalSerializationApi::class)
        internal fun encodeToStream(data: MapOverlayData, stream: OutputStream) {
            json.encodeToStream(serializer(), data, stream)
        }

        @OptIn(ExperimentalSerializationApi::class)
        internal fun decodeFromStream(stream: InputStream): MapOverlayData =
            json.decodeFromStream(serializer(), stream)

        private fun simplifyBundledLine(bl: BundledLine): Line? {
            val simplified = RouteBundler.simplified(bl.coordinates, tolerance = 1.0)
            if (simplified.size < 2) return null
            return Line(
                routeId = bl.route,
                directionId = -1,
                lane = bl.lane,
                crowd = bl.crowd,
                latitudes = simplified.map { it.latitude },
                longitudes = simplified.map { it.longitude },
            )
        }

        private data class ShapeKey(
            val routeId: String,
            val directionId: Int,
            val shapeId: String,
        )

        private data class PatternShapeKey(
            val routeId: String,
            val directionId: Int,
            val headsign: String,
            val shapeId: String,
        )

        fun fromSchedule(
            schedule: Schedule,
            network: RouteNetwork = RouteNetwork.from(schedule),
        ): MapOverlayData {
            val orderedRoutes = schedule.routes.values
                .sortedWith(compareBy<Route> { it.sortOrder }.thenBy { it.id })
                .map {
                    RouteInfo(
                        id = it.id,
                        shortName = it.shortName,
                        longName = it.longName,
                        colorHex = it.colorHex,
                        textColorHex = it.textColorHex,
                        sortOrder = it.sortOrder,
                    )
                }

            val stops = schedule.stops.values
                .sortedBy { it.id }
                .map {
                    StopInfo(
                        id = it.id,
                        name = it.name,
                        code = it.code,
                        latitude = it.latitude,
                        longitude = it.longitude,
                        facing = it.facing,
                        wheelchairBoarding = it.wheelchairBoarding,
                    )
                }

            val seenShapes = LinkedHashSet<ShapeKey>()
            val bundleInputs = mutableListOf<BundleInput>()
            val seenPatternShapes = LinkedHashSet<PatternShapeKey>()

            for (trip in schedule.trips.values) {
                if (trip.routeId.isEmpty() || trip.shapeId.isEmpty()) continue
                val pts = schedule.shapes[trip.shapeId] ?: continue
                if (pts.size < 2) continue

                val key = ShapeKey(trip.routeId, trip.directionId, trip.shapeId)
                if (seenShapes.add(key)) {
                    val order = schedule.routes[trip.routeId]?.sortOrder ?: Int.MAX_VALUE
                    bundleInputs.add(
                        BundleInput(
                            route = trip.routeId,
                            order = order,
                            direction = trip.directionId,
                            shapeId = trip.shapeId,
                            points = pts,
                        ),
                    )
                }

                if (trip.headsign.isNotBlank()) {
                    seenPatternShapes.add(
                        PatternShapeKey(
                            routeId = trip.routeId,
                            directionId = trip.directionId,
                            headsign = trip.headsign,
                            shapeId = trip.shapeId,
                        ),
                    )
                }
            }

            val directionLines = RouteBundler.directionLines(bundleInputs).mapNotNull { dl ->
                val simplified = RouteBundler.simplified(dl.coordinates, tolerance = 1.0)
                if (simplified.size < 2) {
                    null
                } else {
                    Line(
                        routeId = dl.route,
                        directionId = dl.direction,
                        latitudes = simplified.map { it.latitude },
                        longitudes = simplified.map { it.longitude },
                    )
                }
            }

            val overviewLines = RouteBundler.overview(bundleInputs).mapNotNull(::simplifyBundledLine)

            val detailLines = RouteBundler.detail(bundleInputs).mapNotNull(::simplifyBundledLine)

            val patternLines = mutableListOf<PatternLine>()
            val multiPatternGroups = seenPatternShapes.groupBy { it.routeId to it.directionId }
            for ((routeDir, groupKeys) in multiPatternGroups) {
                val (routeId, dirId) = routeDir
                if (network.patternsOf(routeId, dirId).size < 2) continue
                val byHeadsign = groupKeys.groupBy { it.headsign }
                for ((headsign, keys) in byHeadsign) {
                    val inputs = keys.mapNotNull { k ->
                        val pts = schedule.shapes[k.shapeId] ?: return@mapNotNull null
                        BundleInput(
                            route = routeId,
                            order = schedule.routes[routeId]?.sortOrder ?: Int.MAX_VALUE,
                            direction = dirId,
                            shapeId = k.shapeId,
                            points = pts,
                        )
                    }
                    for (dl in RouteBundler.directionLines(inputs)) {
                        val simp = RouteBundler.simplified(dl.coordinates, tolerance = 1.0)
                        if (simp.size >= 2) {
                            patternLines.add(
                                PatternLine(
                                    routeId = routeId,
                                    directionId = dirId,
                                    headsign = headsign,
                                    latitudes = simp.map { it.latitude },
                                    longitudes = simp.map { it.longitude },
                                ),
                            )
                        }
                    }
                }
            }

            return MapOverlayData(
                version = CURRENT_VERSION,
                feedVersion = schedule.feedVersion,
                routes = orderedRoutes,
                lines = directionLines,
                overview = overviewLines,
                detail = detailLines,
                patternLines = patternLines,
                stops = stops,
                network = network,
            )
        }
    }
}

/**
 * Indexed runtime view over [MapOverlayData] used by map layers and UI sheets.
 */
class MapOverlay(
    val data: MapOverlayData,
) {
    val orderedRoutes: List<MapOverlayData.RouteInfo> =
        data.routes.sortedWith(compareBy<MapOverlayData.RouteInfo> { it.sortOrder }.thenBy { it.id })

    val orderedRouteIds: List<String> = orderedRoutes.map { it.id }

    val routes: Map<String, MapOverlayData.RouteInfo> =
        orderedRoutes.associateBy { it.id }

    val stops: Map<String, MapOverlayData.StopInfo> =
        data.stops.associateBy { it.id }

    val network: RouteNetwork
        get() = data.network

    val identity: String
        get() = "${data.version}:${data.feedVersion}:${data.routes.size}:${data.stops.size}:${data.lines.size}"

    val isOutdated: Boolean
        get() = data.version != MapOverlayData.CURRENT_VERSION

    /**
     * Returns all polyline coordinates for [route] (optionally filtered by [direction] and [headsign]).
     */
    fun coordinates(
        route: String,
        direction: Int? = null,
        headsign: String? = null,
    ): List<Coordinate> {
        if (headsign != null) {
            val patternMatches = data.patternLines.filter {
                it.routeId == route &&
                    (direction == null || it.directionId == direction) &&
                    it.headsign == headsign
            }
            if (patternMatches.isNotEmpty()) {
                return patternMatches.flatMap { it.coordinates }
            }
        }
        return data.lines
            .filter { it.routeId == route && (direction == null || it.directionId == direction) }
            .flatMap { it.coordinates }
    }

    /**
     * Returns individual polylines for [route] (optionally filtered by [direction] and [headsign]).
     */
    fun polylines(
        route: String,
        direction: Int? = null,
        headsign: String? = null,
    ): List<List<Coordinate>> {
        if (headsign != null) {
            val patternMatches = data.patternLines.filter {
                it.routeId == route &&
                    (direction == null || it.directionId == direction) &&
                    it.headsign == headsign
            }
            if (patternMatches.isNotEmpty()) {
                return patternMatches.map { it.coordinates }.filter { it.size >= 2 }
            }
        }
        return data.lines
            .filter { it.routeId == route && (direction == null || it.directionId == direction) }
            .map { it.coordinates }
            .filter { it.size >= 2 }
    }
}

/**
 * Gzipped disk cache for [MapOverlayData] so the map renders routes and stops immediately at launch.
 */
class OverlayStore(
    private val filesDir: File,
) {
    private val cacheFile: File
        get() = File(filesDir, "map_overlay_v${MapOverlayData.CURRENT_VERSION}.json.gz")

    fun load(): MapOverlay? {
        val file = cacheFile
        if (!file.isFile) return null
        return try {
            val data = GZIPInputStream(file.inputStream().buffered()).buffered().use { stream ->
                MapOverlayData.decodeFromStream(stream)
            }
            val overlay = MapOverlay(data)
            if (overlay.isOutdated) null else overlay
        } catch (_: Exception) {
            null
        }
    }

    fun save(data: MapOverlayData) {
        try {
            filesDir.mkdirs()
            val tmp = File(filesDir, "${cacheFile.name}.tmp")
            GZIPOutputStream(tmp.outputStream().buffered()).buffered().use { stream ->
                MapOverlayData.encodeToStream(data, stream)
            }
            if (!tmp.renameTo(cacheFile)) {
                tmp.copyTo(cacheFile, overwrite = true)
                tmp.delete()
            }
        } catch (_: Exception) {
            // Non-fatal cache write failure.
        }
    }
}
