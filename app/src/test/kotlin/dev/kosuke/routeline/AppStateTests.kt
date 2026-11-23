package dev.kosuke.routeline

import dev.kosuke.routeline.core.DataKind
import dev.kosuke.routeline.core.PollingPolicy
import dev.kosuke.routeline.core.PredictionRefresh
import dev.kosuke.routeline.support.DataMeter
import dev.kosuke.routeline.support.InMemoryKeyValueStore
import dev.kosuke.routeline.support.Preferences
import dev.kosuke.routeline.support.PreferencesStore
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AppStateTests {
    @Test
    fun dataMeterPersistsAcrossReloadsAndResets() {
        val store = InMemoryKeyValueStore()
        val first = DataMeter(store)
        first.record(DataKind.POSITIONS, bytes = 7_000L, metered = true)
        first.record(DataKind.PREDICTIONS, bytes = 160_000L, metered = false)

        val reloaded = DataMeter(store)
        assertEquals(7_000L, reloaded.usage.bytes(DataKind.POSITIONS, metered = true))
        assertEquals(160_000L, reloaded.usage.bytes(DataKind.PREDICTIONS, metered = false))
        assertEquals(167_000L, reloaded.usage.totalBytes())

        reloaded.reset()
        assertEquals(0L, DataMeter(store).usage.totalBytes())
    }

    @Test
    fun preferencesStoreSanitizesBoundsAndPersistsFavorites() {
        val store = InMemoryKeyValueStore()
        val prefsStore = PreferencesStore(store)
        assertFalse(prefsStore.isFavorite("s1"))
        prefsStore.toggleFavorite("s1")
        assertTrue(prefsStore.isFavorite("s1"))

        val reloaded = PreferencesStore(store)
        assertTrue(reloaded.isFavorite("s1"))
        reloaded.update { it.copy(routeLineWidth = 99.0, focusFade = -5.0, updateInterval = 15) }
        val sanitized = PreferencesStore(store).values
        assertEquals(1.6, sanitized.routeLineWidth)
        assertEquals(0.02, sanitized.focusFade)
        assertEquals(0, sanitized.updateInterval)
    }

    @Test
    fun saveMobileDataThrottlesPredictionsOnlyAndNeverVehiclePositions() {
        val wifiSlowdown = PollingPolicy.slowdown(savingMobileData = true, isMetered = false, isDataSaver = false)
        val mobileSlowdown = PollingPolicy.slowdown(savingMobileData = true, isMetered = true, isDataSaver = false)
        val dataSaverSlowdown = PollingPolicy.slowdown(savingMobileData = true, isMetered = true, isDataSaver = true)
        assertEquals(1.0, wifiSlowdown)
        assertEquals(2.0, mobileSlowdown)
        assertEquals(4.0, dataSaverSlowdown)

        assertEquals(
            55.0,
            PollingPolicy.predictionIntervalSeconds(PredictionRefresh.AUTOMATIC, urgent = true, slowdown = wifiSlowdown, watching = false),
        )
        assertEquals(
            115.0,
            PollingPolicy.predictionIntervalSeconds(PredictionRefresh.AUTOMATIC, urgent = true, slowdown = mobileSlowdown, watching = false),
        )
        assertEquals(
            235.0,
            PollingPolicy.predictionIntervalSeconds(PredictionRefresh.AUTOMATIC, urgent = true, slowdown = dataSaverSlowdown, watching = false),
        )

        // Vehicle positions follow the feed regardless of mobile data saver.
        val prefs = Preferences(saveMobileData = true, updateInterval = 0)
        assertEquals(4.5, PollingPolicy.vehicleIntervalSeconds(prefs.updateInterval, publishLagEstimate = 4.5))
    }
}
