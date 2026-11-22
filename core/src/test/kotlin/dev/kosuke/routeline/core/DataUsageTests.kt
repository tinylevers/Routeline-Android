package dev.kosuke.routeline.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Instant

class DataUsageTests {
    @Test
    fun automaticIsAMinuteForUrgentAndTwoOtherwise() {
        assertEquals(55.0, PollingPolicy.predictionIntervalSeconds(PredictionRefresh.AUTOMATIC, urgent = true, slowdown = 1.0, watching = false))
        assertEquals(115.0, PollingPolicy.predictionIntervalSeconds(PredictionRefresh.AUTOMATIC, urgent = false, slowdown = 1.0, watching = false))
    }

    @Test
    fun automaticWaitsLongerOnMobileDataAndDataSaver() {
        assertEquals(1.0, PollingPolicy.slowdown(savingMobileData = false, isMetered = true, isDataSaver = true))
        assertEquals(1.0, PollingPolicy.slowdown(savingMobileData = true, isMetered = false, isDataSaver = false))
        assertEquals(2.0, PollingPolicy.slowdown(savingMobileData = true, isMetered = true, isDataSaver = false))
        assertEquals(4.0, PollingPolicy.slowdown(savingMobileData = true, isMetered = true, isDataSaver = true))

        assertEquals(115.0, PollingPolicy.predictionIntervalSeconds(PredictionRefresh.AUTOMATIC, urgent = true, slowdown = 2.0, watching = false))
        assertEquals(235.0, PollingPolicy.predictionIntervalSeconds(PredictionRefresh.AUTOMATIC, urgent = true, slowdown = 4.0, watching = false))
    }

    @Test
    fun aChosenGapIsKeptWhateverIsOnScreen() {
        assertEquals(25.0, PollingPolicy.predictionIntervalSeconds(PredictionRefresh.EVERY_30_SECONDS, urgent = false, slowdown = 4.0, watching = false))
        assertEquals(295.0, PollingPolicy.predictionIntervalSeconds(PredictionRefresh.EVERY_FIVE_MINUTES, urgent = true, slowdown = 1.0, watching = true))
    }

    @Test
    fun manualFetchesNothingByItselfExceptForWatchedRoutes() {
        assertEquals(Double.POSITIVE_INFINITY, PollingPolicy.predictionIntervalSeconds(PredictionRefresh.MANUAL, urgent = true, slowdown = 1.0, watching = false))
        assertEquals(295.0, PollingPolicy.predictionIntervalSeconds(PredictionRefresh.MANUAL, urgent = true, slowdown = 1.0, watching = true))
    }

    @Test
    fun liveVehiclePositionsAreNeverThrottledByMobileDataSaving() {
        assertEquals(8.0, PollingPolicy.vehicleIntervalSeconds(userIntervalSeconds = 0, publishLagEstimate = 8.0))
        assertEquals(30.0, PollingPolicy.vehicleIntervalSeconds(userIntervalSeconds = 30, publishLagEstimate = 8.0))
        assertEquals(60.0, PollingPolicy.vehicleIntervalSeconds(userIntervalSeconds = 60, publishLagEstimate = 8.0))
    }

    @Test
    fun theMeterCountsByKindAndConnectionAndIgnoresNonPositive() {
        val usage = DataUsage(since = Instant.ofEpochSecond(0))
        usage.add(DataKind.from(RealtimeFeed.VEHICLES), bytes = 7_000, metered = false)
        usage.add(DataKind.POSITIONS, bytes = 7_000, metered = true)
        usage.add(DataKind.from(RealtimeFeed.TRIPS), bytes = 160_000, metered = false)
        usage.add(DataKind.TIMETABLE, bytes = 0, metered = true)
        usage.add(DataKind.ALERTS, bytes = -50, metered = true)

        assertEquals(7_000L, usage.bytes(DataKind.POSITIONS, metered = true))
        assertEquals(14_000L, usage.bytes(DataKind.POSITIONS))
        assertEquals(0L, usage.bytes(DataKind.PREDICTIONS, metered = true))
        assertEquals(167_000L, usage.bytes(metered = false))
        assertEquals(7_000L, usage.bytes(metered = true))
    }

    @Test
    fun theMeterSurvivesJsonRoundTrip() {
        val usage = DataUsage(since = Instant.ofEpochSecond(1_000))
        usage.add(DataKind.from(RealtimeFeed.ALERTS), bytes = 1_300, metered = true)
        val back = DataUsage.decodeJson(DataUsage.encodeJson(usage))
        assertEquals(usage, back)
        assertEquals(1_300L, back.bytes(DataKind.ALERTS, metered = true))
    }
}
