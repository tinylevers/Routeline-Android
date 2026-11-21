package dev.kosuke.routeline.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class PublishLagTests {
    @Test
    fun startsAtFourSeconds() {
        assertEquals(4.0, PublishLag().estimate)
    }

    @Test
    fun followsTheSmallestRecentAge() {
        val lag = PublishLag()
        for (age in listOf(9.2, 8.1, 10.4, 8.6)) {
            lag.note(age)
        }
        assertEquals(8.1, lag.estimate)
    }

    @Test
    fun forgetsOldFeeds() {
        val lag = PublishLag()
        lag.note(5.0)
        repeat(10) { lag.note(9.0) }
        assertEquals(9.0, lag.estimate)
    }

    @Test
    fun ignoresAgesThatCannotBeRight() {
        val lag = PublishLag()
        lag.note(-3.0)
        lag.note(60.0)
        lag.note(400.0)
        lag.note(Double.NaN)
        lag.note(Double.POSITIVE_INFINITY)
        assertEquals(4.0, lag.estimate)
    }

    @Test
    fun staysWithinLimits() {
        val low = PublishLag()
        low.note(0.4)
        assertEquals(2.5, low.estimate)

        val high = PublishLag()
        high.note(50.0)
        assertEquals(20.0, high.estimate)
    }
}
