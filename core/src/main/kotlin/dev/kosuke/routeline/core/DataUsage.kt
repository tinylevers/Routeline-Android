package dev.kosuke.routeline.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Instant

/** Network transfer categories tracked by [DataUsage]. */
@Serializable
enum class DataKind(val wireName: String) {
    @SerialName("positions")
    POSITIONS("positions"),

    @SerialName("predictions")
    PREDICTIONS("predictions"),

    @SerialName("alerts")
    ALERTS("alerts"),

    @SerialName("timetable")
    TIMETABLE("timetable");

    companion object {
        fun from(feed: RealtimeFeed): DataKind = when (feed) {
            RealtimeFeed.VEHICLES -> POSITIONS
            RealtimeFeed.TRIPS -> PREDICTIONS
            RealtimeFeed.ALERTS -> ALERTS
        }
    }
}

/** User preference controlling trip-update and alert polling cadence. */
@Serializable
enum class PredictionRefresh(val wireName: String, val seconds: Double?) {
    @SerialName("automatic")
    AUTOMATIC("automatic", null),

    @SerialName("every30Seconds")
    EVERY_30_SECONDS("every30Seconds", 30.0),

    @SerialName("everyMinute")
    EVERY_MINUTE("everyMinute", 60.0),

    @SerialName("everyTwoMinutes")
    EVERY_TWO_MINUTES("everyTwoMinutes", 120.0),

    @SerialName("everyFiveMinutes")
    EVERY_FIVE_MINUTES("everyFiveMinutes", 300.0),

    @SerialName("manual")
    MANUAL("manual", null),
}

/** Computes polling intervals for realtime feeds respecting data-saver settings. */
object PollingPolicy {
    private const val TIMER_LEAD_SECONDS = 5.0
    private const val AUTOMATIC_URGENT_SECONDS = 60.0
    private const val AUTOMATIC_IDLE_SECONDS = 120.0
    private const val MANUAL_WATCH_INTERVAL_SECONDS = 295.0
    private const val DEFAULT_PREDICTION_SECONDS = 60.0
    private const val DEFAULT_PUBLISH_LAG_SECONDS = 4.0
    private const val MIN_PUBLISH_LAG_SECONDS = 2.5
    private const val MAX_PUBLISH_LAG_SECONDS = 20.0

    fun slowdown(
        savingMobileData: Boolean,
        isMetered: Boolean,
        isDataSaver: Boolean = false,
    ): Double {
        if (!savingMobileData || !isMetered) return 1.0
        return if (isDataSaver) 4.0 else 2.0
    }

    fun predictionIntervalSeconds(
        choice: PredictionRefresh,
        urgent: Boolean,
        slowdown: Double,
        watching: Boolean,
    ): Double = when (choice) {
        PredictionRefresh.AUTOMATIC -> {
            val safeSlowdown = if (slowdown.isFinite()) slowdown.coerceAtLeast(1.0) else 1.0
            val base = if (urgent) AUTOMATIC_URGENT_SECONDS else AUTOMATIC_IDLE_SECONDS
            base * safeSlowdown - TIMER_LEAD_SECONDS
        }
        PredictionRefresh.MANUAL -> {
            if (watching) MANUAL_WATCH_INTERVAL_SECONDS else Double.POSITIVE_INFINITY
        }
        else -> (choice.seconds ?: DEFAULT_PREDICTION_SECONDS) - TIMER_LEAD_SECONDS
    }

    /**
     * Live vehicle positions are never throttled by mobile data saving: automatic mode (`<= 0`)
     * follows the estimated server publish lag clamped to `[2.5, 20.0]`.
     */
    fun vehicleIntervalSeconds(userIntervalSeconds: Int, publishLagEstimate: Double): Double {
        if (userIntervalSeconds <= 0) {
            return if (publishLagEstimate.isFinite()) {
                publishLagEstimate.coerceIn(MIN_PUBLISH_LAG_SECONDS, MAX_PUBLISH_LAG_SECONDS)
            } else {
                DEFAULT_PUBLISH_LAG_SECONDS
            }
        }
        return userIntervalSeconds.toDouble()
    }
}

/** Accumulates transferred byte counts split by [DataKind] and metered vs Wi-Fi connections. */
class DataUsage(
    val since: Instant = Instant.now(),
    wifi: Map<String, Long> = emptyMap(),
    mobile: Map<String, Long> = emptyMap(),
) {
    private val wifiBytes: MutableMap<String, Long> =
        wifi.filterValues { it > 0L }.toMutableMap()
    private val mobileBytes: MutableMap<String, Long> =
        mobile.filterValues { it > 0L }.toMutableMap()

    val wifi: Map<String, Long>
        get() = wifiBytes.toMap()

    val mobile: Map<String, Long>
        get() = mobileBytes.toMap()

    /** Records [bytes] transferred for [kind], ignoring non-positive sizes. */
    fun add(kind: DataKind, bytes: Long, metered: Boolean) {
        if (bytes <= 0L) return
        val target = if (metered) mobileBytes else wifiBytes
        val current = target[kind.wireName] ?: 0L
        target[kind.wireName] = safeAddLong(current, bytes)
    }

    /** Records [bytes] transferred for [kind], ignoring non-positive sizes. */
    fun add(kind: DataKind, bytes: Int, metered: Boolean) {
        if (bytes > 0) add(kind, bytes.toLong(), metered)
    }

    fun bytes(kind: DataKind, metered: Boolean): Long =
        (if (metered) mobileBytes else wifiBytes)[kind.wireName] ?: 0L

    fun bytes(metered: Boolean): Long =
        (if (metered) mobileBytes else wifiBytes).values.fold(0L, ::safeAddLong)

    fun bytes(kind: DataKind): Long =
        safeAddLong(wifiBytes[kind.wireName] ?: 0L, mobileBytes[kind.wireName] ?: 0L)

    fun totalBytes(): Long =
        safeAddLong(bytes(metered = false), bytes(metered = true))

    private fun safeAddLong(a: Long, b: Long): Long =
        if (a > 0L && Long.MAX_VALUE - a < b) Long.MAX_VALUE else a + b

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DataUsage) return false
        return since == other.since &&
            wifiBytes == other.wifiBytes &&
            mobileBytes == other.mobileBytes
    }

    override fun hashCode(): Int {
        var result = since.hashCode()
        result = 31 * result + wifiBytes.hashCode()
        result = 31 * result + mobileBytes.hashCode()
        return result
    }

    @Serializable
    private data class Payload(
        @Serializable(with = ReferenceDateSerializer::class)
        val since: Instant,
        val wifi: Map<String, Long> = emptyMap(),
        val mobile: Map<String, Long> = emptyMap(),
    )

    companion object {
        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        fun encodeJson(usage: DataUsage): String =
            json.encodeToString(
                Payload.serializer(),
                Payload(since = usage.since, wifi = usage.wifi, mobile = usage.mobile),
            )

        fun decodeJson(raw: String): DataUsage {
            val payload = json.decodeFromString(Payload.serializer(), raw)
            return DataUsage(since = payload.since, wifi = payload.wifi, mobile = payload.mobile)
        }
    }
}
