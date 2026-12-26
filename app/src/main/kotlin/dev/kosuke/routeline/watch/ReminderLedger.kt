package dev.kosuke.routeline.watch

import dev.kosuke.routeline.support.KeyValueStore
import java.time.Instant

/**
 * Remembers which trips have a departure reminder waiting, so their buttons stay correct after the app
 * is restarted. WorkManager owns the reminder itself; this is only what the screen needs to know.
 */
class ReminderLedger(private val store: KeyValueStore) {
    fun add(journeyId: String, fireAt: Instant) = write(read() + (journeyId to fireAt.toEpochMilli()))

    fun remove(journeyId: String) = write(read() - journeyId)

    /** Journeys whose reminder time is still ahead; the rest are forgotten. */
    fun pending(now: Instant): Set<String> {
        val all = read()
        val ahead = all.filterValues { it > now.toEpochMilli() }
        if (ahead.size != all.size) write(ahead)
        return ahead.keys
    }

    private fun read(): Map<String, Long> = store.getString(ENTRY).orEmpty()
        .lineSequence()
        .mapNotNull { line ->
            val fireAt = line.substringAfterLast('\t', "").toLongOrNull() ?: return@mapNotNull null
            line.substringBeforeLast('\t') to fireAt
        }
        .toMap()

    private fun write(entries: Map<String, Long>) {
        val text = entries.entries.joinToString("\n") { "${it.key}\t${it.value}" }
        store.putString(ENTRY, text.ifEmpty { null })
    }

    private companion object {
        const val ENTRY = "departure_reminders_v1"
    }
}
