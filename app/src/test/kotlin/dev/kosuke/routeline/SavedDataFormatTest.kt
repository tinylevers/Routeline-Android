package dev.kosuke.routeline

import dev.kosuke.routeline.core.DataKind
import dev.kosuke.routeline.core.DataUsage
import dev.kosuke.routeline.core.PredictionRefresh
import dev.kosuke.routeline.map.FocusStyle
import dev.kosuke.routeline.support.AppLanguage
import dev.kosuke.routeline.support.AppearanceMode
import dev.kosuke.routeline.support.JourneySort
import dev.kosuke.routeline.support.PlaceKind
import dev.kosuke.routeline.support.Preferences
import dev.kosuke.routeline.support.PreferencesStore
import dev.kosuke.routeline.support.WalkSpeed
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Instant

/**
 * The files in `resources/ios` were written by the iOS app's own encoder. Android has to read them without losing anything
 * and write the same keys and values back.
 */
class SavedDataFormatTest {
    private fun fixture(name: String): String =
        checkNotNull(javaClass.getResource("/ios/$name")) { "missing fixture $name" }.readText()

    /** Numbers are compared by value: one app writes `1` and the other `1.0` for the same setting. */
    private fun normalized(element: JsonElement): Any? = when (element) {
        is JsonObject -> element.mapValues { normalized(it.value) }
        is JsonArray -> element.map(::normalized)
        is JsonPrimitive -> if (element.isString) element.content else element.doubleOrNull ?: element.content
    }

    private fun assertSameJson(expected: String, actual: String) {
        assertEquals(
            normalized(PreferencesStore.json.parseToJsonElement(expected)),
            normalized(PreferencesStore.json.parseToJsonElement(actual)),
        )
    }

    private fun encode(preferences: Preferences): String =
        PreferencesStore.json.encodeToString(Preferences.serializer(), preferences)

    @Test
    fun readsEverySettingTheIosAppWrote() {
        val preferences = PreferencesStore.decode(fixture("preferences.v1.json"))

        assertEquals(AppLanguage.JAPANESE, preferences.language)
        assertEquals(AppearanceMode.DARK, preferences.appearanceMode)
        assertEquals(FocusStyle.DIM, preferences.focusStyle)
        assertEquals(PredictionRefresh.EVERY_30_SECONDS, preferences.predictionsOnWiFi)
        assertEquals(PredictionRefresh.EVERY_FIVE_MINUTES, preferences.predictionsOnMobile)
        assertEquals(WalkSpeed.FAST, preferences.walkSpeed)
        assertEquals(JourneySort.FEWEST_TRANSFERS, preferences.journeySort)
        assertEquals(listOf("10081", "0100"), preferences.favoriteStops)
        assertEquals(listOf("B", "A"), preferences.favoriteRoutes)

        val place = preferences.savedPlaces.single()
        assertEquals(PlaceKind.HOME, place.kind)
        val trip = preferences.savedTrips.single()
        assertEquals("10081", trip.to.place?.stopId)
        assertEquals(15, trip.vias.single().dwellMinutes)
        assertEquals(Instant.ofEpochSecond(1_798_200_000), trip.date)
        assertEquals(Instant.ofEpochMilli(1_798_100_000_500), preferences.recentTrips.single().date)

        val rule = preferences.watchRules.single()
        assertEquals("10081", rule.stopId)
        assertEquals(listOf("A", "B"), rule.routeIds)
    }

    @Test
    fun writesBackExactlyWhatItRead() {
        val original = fixture("preferences.v1.json")
        assertSameJson(original, encode(PreferencesStore.decode(original)))
    }

    @Test
    fun startsWithTheSameDefaultsAsTheIosApp() {
        assertSameJson(fixture("preferences-defaults.v1.json"), encode(Preferences()))
    }

    @Test
    fun oneUnreadableValueDoesNotResetTheOthers() {
        val preferences = PreferencesStore.decode(
            """{"appearance":"sepia","maxTransfers":"two","walkSpeed":"slow","favoriteStops":["0100"],"unknown":1}""",
        )

        assertEquals(AppearanceMode.SYSTEM, preferences.appearanceMode)
        assertEquals(3, preferences.maxTransfers)
        assertEquals(WalkSpeed.SLOW, preferences.walkSpeed)
        assertEquals(listOf("0100"), preferences.favoriteStops)
    }

    @Test
    fun somethingThatIsNotSettingsGivesTheDefaults() {
        assertEquals(Preferences(), PreferencesStore.decode("not json"))
        assertEquals(Preferences(), PreferencesStore.decode("[1,2]"))
    }

    @Test
    fun readsAndWritesTheDataMeterAsTheIosApp() {
        val original = fixture("dataUsage.v1.json")
        val usage = DataUsage.decodeJson(original)

        assertEquals(Instant.ofEpochSecond(1_798_000_000), usage.since)
        assertEquals(7_000L, usage.bytes(DataKind.POSITIONS, metered = false))
        assertEquals(160_000L, usage.bytes(DataKind.PREDICTIONS, metered = true))
        assertSameJson(original, DataUsage.encodeJson(usage))
    }
}
