package dev.kosuke.routeline.core

import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import java.time.Instant

/**
 * A moment written the way the iOS app writes a `Date` in its saved data: seconds, with a fraction, since
 * 1 January 2001 00:00 UTC. Data saved by either app then reads the same in the other.
 */
object ReferenceDateSerializer : KSerializer<Instant> {
    /** 1 January 2001 00:00 UTC in Unix seconds. */
    private const val REFERENCE_EPOCH_SECONDS = 978_307_200L
    private const val NANOS_PER_SECOND = 1_000_000_000.0

    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("dev.kosuke.routeline.ReferenceDate", PrimitiveKind.DOUBLE)

    override fun serialize(encoder: Encoder, value: Instant) {
        encoder.encodeDouble(value.epochSecond - REFERENCE_EPOCH_SECONDS + value.nano / NANOS_PER_SECOND)
    }

    override fun deserialize(decoder: Decoder): Instant {
        val seconds = decoder.decodeDouble()
        val whole = kotlin.math.floor(seconds)
        return Instant.ofEpochSecond(whole.toLong() + REFERENCE_EPOCH_SECONDS, ((seconds - whole) * NANOS_PER_SECOND).toLong())
    }
}
