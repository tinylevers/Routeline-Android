package dev.kosuke.routeline

import dev.kosuke.routeline.support.InMemoryKeyValueStore
import dev.kosuke.routeline.watch.ReminderLedger
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Instant

class ReminderLedgerTest {
    private val now = Instant.ofEpochSecond(1_800_000_000L)

    @Test
    fun pendingRemindersSurviveARestartAndFiredOnesAreForgotten() {
        val store = InMemoryKeyValueStore()
        val first = ReminderLedger(store)
        first.add("trip-a@s1>trip-b@s2|1800000600", now.plusSeconds(300))
        first.add("trip-c@s3|1800000100", now.plusSeconds(30))
        first.add("removed|1", now.plusSeconds(900))
        first.remove("removed|1")

        val restarted = ReminderLedger(store)
        assertEquals(
            setOf("trip-a@s1>trip-b@s2|1800000600", "trip-c@s3|1800000100"),
            restarted.pending(now),
        )
        assertEquals(setOf("trip-a@s1>trip-b@s2|1800000600"), restarted.pending(now.plusSeconds(60)))
        assertEquals(emptySet<String>(), restarted.pending(now.plusSeconds(301)))
    }
}
