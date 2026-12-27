package dev.kosuke.routeline.core

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MapCoverageTest {
    @Test
    fun theCityIsOnTheMapAndOtherPlacesAreNot() {
        assertTrue(MapCoverage.contains(Coordinate(43.0766, -89.4125)))
        assertTrue(MapCoverage.contains(Coordinate(42.93, -89.62)))
        assertFalse(MapCoverage.contains(Coordinate(41.8781, -87.6298)))
        assertFalse(MapCoverage.contains(Coordinate(43.0766, -89.63)))
        assertFalse(MapCoverage.contains(Coordinate(43.21, -89.4125)))
    }
}
