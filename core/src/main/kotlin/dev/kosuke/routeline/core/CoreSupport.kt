package dev.kosuke.routeline.core

import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import java.time.Instant
import java.time.OffsetDateTime
import kotlin.math.roundToInt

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

internal fun secondsBetween(from: Instant, to: Instant): Double =
    (to.epochSecond - from.epochSecond).toDouble() +
        (to.nano - from.nano) / 1_000_000_000.0

internal fun Double.roundToIntClamped(): Int {
    if (!isFinite()) return 0
    return coerceIn(Int.MIN_VALUE.toDouble(), Int.MAX_VALUE.toDouble()).roundToInt()
}

internal fun isCancelledRelationship(relationship: String): Boolean =
    relationship.equals("CANCELED", ignoreCase = true) ||
        relationship.equals("CANCELLED", ignoreCase = true)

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
