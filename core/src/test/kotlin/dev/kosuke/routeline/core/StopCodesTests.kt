package dev.kosuke.routeline.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class StopCodesTests {
    @Test
    fun findsCodesWrittenInDifferentWays() {
        assertEquals(listOf("7253", "7351"), StopCodes.find("From Aug 4, Stop 7253 and Stop 7351 will be closed"))
        assertEquals(listOf("7253", "7351"), StopCodes.find("Stop 7253 & Stop7351 closed"))
        assertEquals(listOf("0269"), StopCodes.find("Brooks St Stop #0269 closed"))
        assertEquals(listOf("1001", "1002", "1003"), StopCodes.find("Stops 1001, 1002 and 1003 are closed"))
    }

    @Test
    fun ignoresDatesAndYears() {
        assertTrue(StopCodes.find("Starting Monday, June 15, 2026 route S detours from Main St").isEmpty())
        assertEquals("0269", StopCodes.find("Stop 0269 Closed. Alternate stops on N Mills St, 2026").firstOrNull())
    }

    @Test
    fun repeatsAreDropped() {
        assertEquals(listOf("0269"), StopCodes.find("Stop 0269 Closed Stop #0269"))
    }
}
