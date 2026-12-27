package dev.kosuke.routeline

import dev.kosuke.routeline.support.InMemoryKeyValueStore
import dev.kosuke.routeline.watch.DepartureReminder
import dev.kosuke.routeline.watch.ReminderLedger
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Instant

class ReminderLedgerTest {
    private val now = Instant.ofEpochSecond(1_800_000_000L)

    private fun reminder(id: String, inSeconds: Long, body: String = "Route A at 8:00") =
        DepartureReminder(id, now.plusSeconds(inSeconds), "Leave in 5 min", body)

    @Test
    fun pendingRemindersSurviveARestartAndFiredOnesAreForgotten() {
        val store = InMemoryKeyValueStore()
        val first = ReminderLedger(store)
        val later = reminder("trip-a@s1>trip-b@s2|1800000600", 300)
        val sooner = reminder("trip-c@s3|1800000100", 30)
        first.add(later)
        first.add(sooner)
        first.add(reminder("removed|1", 900))
        first.remove("removed|1")

        val restarted = ReminderLedger(store)
        assertEquals(listOf(later, sooner), restarted.pending(now))
        assertEquals(listOf(later), restarted.pending(now.plusSeconds(60)))
        assertEquals(emptyList<DepartureReminder>(), restarted.pending(now.plusSeconds(301)))
    }

    @Test
    fun theWordsSurviveWithTheirLineBreaksAndASecondReminderReplacesTheFirst() {
        val store = InMemoryKeyValueStore()
        val ledger = ReminderLedger(store)
        ledger.add(reminder("trip", 300, "old"))
        val words = reminder("trip", 600, "Walk to A\\B\n08:00\tRoute A \\n")
        ledger.add(words)

        assertEquals(words, ReminderLedger(store).find("trip"))
        assertEquals(listOf(words), ReminderLedger(store).pending(now))
        assertNull(ledger.find("another"))
    }
}
