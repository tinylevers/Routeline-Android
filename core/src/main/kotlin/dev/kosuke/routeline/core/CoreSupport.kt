package dev.kosuke.routeline.core

import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import java.time.Instant
import java.time.OffsetDateTime
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.roundToLong

internal fun safePlusSeconds(instant: Instant, seconds: Long): Instant {
    if (seconds == 0L) return instant
    val epoch = instant.epochSecond
    return when {
        seconds > 0L -> {
            val headroom = Instant.MAX.epochSecond - epoch
            if (seconds >= headroom) Instant.MAX else instant.plusSeconds(seconds)
        }
        else -> {
            val headroom = Instant.MIN.epochSecond - epoch
            if (seconds <= headroom) Instant.MIN else instant.plusSeconds(seconds)
        }
    }
}

internal fun safeMinusSeconds(instant: Instant, seconds: Long): Instant =
    if (seconds == Long.MIN_VALUE) Instant.MAX else safePlusSeconds(instant, -seconds)

internal fun safePlusSecondsDouble(instant: Instant, seconds: Double): Instant {
    if (seconds.isNaN()) return instant
    if (seconds == Double.POSITIVE_INFINITY) return Instant.MAX
    if (seconds == Double.NEGATIVE_INFINITY) return Instant.MIN
    if (seconds == 0.0) return instant

    val maxHeadroom = (Instant.MAX.epochSecond - instant.epochSecond).toDouble() +
        (Instant.MAX.nano - instant.nano) / 1_000_000_000.0
    if (seconds >= maxHeadroom) return Instant.MAX
    val minHeadroom = (Instant.MIN.epochSecond - instant.epochSecond).toDouble() +
        (Instant.MIN.nano - instant.nano) / 1_000_000_000.0
    if (seconds <= minHeadroom) return Instant.MIN

    val floored = floor(seconds)
    var whole = floored.toLong()
    var nanos = ((seconds - floored) * 1_000_000_000.0).roundToLong()
    if (nanos >= 1_000_000_000L) {
        whole += 1L
        nanos -= 1_000_000_000L
    } else if (nanos < 0L) {
        nanos = 0L
    }
    val shifted = safePlusSeconds(instant, whole)
    if (nanos == 0L) return shifted
    return if (shifted.epochSecond == Instant.MAX.epochSecond && shifted.nano + nanos > Instant.MAX.nano) {
        Instant.MAX
    } else {
        shifted.plusNanos(nanos)
    }
}

internal fun normalizeZero(value: Double): Double = if (value == 0.0) 0.0 else value

internal fun secondsBetween(from: Instant, to: Instant): Double =
    (to.epochSecond - from.epochSecond).toDouble() +
        (to.nano - from.nano) / 1_000_000_000.0

internal fun Double.roundToIntClamped(): Int {
    if (!isFinite()) return 0
    return coerceIn(Int.MIN_VALUE.toDouble(), Int.MAX_VALUE.toDouble()).roundToInt()
}

/** The trip does not run: cancelled, or taken out altogether. */
internal fun isCancelledRelationship(relationship: String): Boolean =
    relationship.equals("CANCELED", ignoreCase = true) ||
        relationship.equals("CANCELLED", ignoreCase = true) ||
        relationship.equals("DELETED", ignoreCase = true)

internal fun isSkippedStop(stop: StopPrediction): Boolean =
    stop.skipped || stop.scheduleRelationship.equals("SKIPPED", ignoreCase = true)

internal object IsoInstantSerializer : KSerializer<Instant> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("java.time.Instant", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: Instant) {
        encoder.encodeString(value.toString())
    }

    override fun deserialize(decoder: Decoder): Instant {
        val raw = decoder.decodeString().trim()
        return try {
            Instant.parse(raw)
        } catch (_: Exception) {
            OffsetDateTime.parse(raw).toInstant()
        }
    }
}
