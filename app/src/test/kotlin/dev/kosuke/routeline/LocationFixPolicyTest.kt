package dev.kosuke.routeline

import dev.kosuke.routeline.support.LocationFixPolicy
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LocationFixPolicyTest {
    @Test
    fun oldCachedFixesAreNotTreatedAsTheCurrentPosition() {
        assertTrue(LocationFixPolicy.isRecent(0))
        assertTrue(LocationFixPolicy.isRecent(LocationFixPolicy.MAX_AGE_MS))
        assertFalse(LocationFixPolicy.isRecent(LocationFixPolicy.MAX_AGE_MS + 1))
        assertFalse(LocationFixPolicy.isRecent(3_600_000))
    }

    @Test
    fun muchNewerFixWinsAndMuchOlderFixLoses() {
        assertTrue(LocationFixPolicy.replaces(newerByMs = 30_000, newAccuracyM = 2_000f, oldAccuracyM = 5f))
        assertFalse(LocationFixPolicy.replaces(newerByMs = -30_000, newAccuracyM = 1f, oldAccuracyM = 500f))
    }

    @Test
    fun fixesFromTheSameMomentAreChosenByAccuracy() {
        assertTrue(LocationFixPolicy.replaces(newerByMs = 1_000, newAccuracyM = 30f, oldAccuracyM = 10f))
        assertFalse(LocationFixPolicy.replaces(newerByMs = 1_000, newAccuracyM = 500f, oldAccuracyM = 10f))
        assertTrue(LocationFixPolicy.replaces(newerByMs = -1_000, newAccuracyM = 5f, oldAccuracyM = 10f))
        assertFalse(LocationFixPolicy.replaces(newerByMs = -1_000, newAccuracyM = 50f, oldAccuracyM = 10f))
    }
}
