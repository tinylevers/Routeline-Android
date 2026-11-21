package dev.kosuke.routeline.core

import com.google.transit.realtime.GtfsRealtime.FeedMessage

/**
 * Pure Kotlin/JVM domain entry point for Routeline.
 */
object RoutelineCore {
    const val APP_NAME: String = "Routeline"

    /**
     * Decodes a binary GTFS-Realtime [FeedMessage] payload.
     */
    fun decodeFeedMessage(bytes: ByteArray): FeedMessage = FeedMessage.parseFrom(bytes)
}
