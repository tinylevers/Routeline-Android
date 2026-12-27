package dev.kosuke.routeline.watch

import dev.kosuke.routeline.support.KeyValueStore
import java.time.Instant

/** A departure reminder that is waiting to fire, with the words it will show. */
data class DepartureReminder(val journeyId: String, val fireAt: Instant, val title: String, val body: String)

/**
 * The departure reminders that are waiting. It keeps the trips' buttons correct after the app is
 * restarted, and lets the alarms be set again after the phone is, which clears them.
 */
class ReminderLedger(private val store: KeyValueStore) {
    fun add(reminder: DepartureReminder) =
        write(read().filterNot { it.journeyId == reminder.journeyId } + reminder)

    fun remove(journeyId: String) = write(read().filterNot { it.journeyId == journeyId })

    fun find(journeyId: String): DepartureReminder? = read().firstOrNull { it.journeyId == journeyId }

    /** Reminders whose time is still ahead; the rest are forgotten. */
    fun pending(now: Instant): List<DepartureReminder> {
        val all = read()
        val ahead = all.filter { it.fireAt.isAfter(now) }
        if (ahead.size != all.size) write(ahead)
        return ahead
    }

    private fun read(): List<DepartureReminder> = store.getString(ENTRY).orEmpty()
        .lineSequence()
        .mapNotNull { line ->
            val fields = line.split('\t')
            val fireAt = fields.getOrNull(1)?.toLongOrNull()
            if (fields.size != 4 || fireAt == null) return@mapNotNull null
            DepartureReminder(unescape(fields[0]), Instant.ofEpochMilli(fireAt), unescape(fields[2]), unescape(fields[3]))
        }
        .toList()

    private fun write(reminders: List<DepartureReminder>) {
        val text = reminders.joinToString("\n") {
            listOf(escape(it.journeyId), it.fireAt.toEpochMilli().toString(), escape(it.title), escape(it.body))
                .joinToString("\t")
        }
        store.putString(ENTRY, text.ifEmpty { null })
    }

    // One reminder is one line of tab-separated fields, so neither character can appear inside a field.
    private fun escape(text: String): String = text.replace("\\", "\\\\").replace("\n", "\\n").replace("\t", "\\t")

    private fun unescape(text: String): String = ESCAPED.replace(text) {
        when (val c = it.groupValues[1]) {
            "n" -> "\n"
            "t" -> "\t"
            else -> c
        }
    }

    private companion object {
        const val ENTRY = "departure_reminders_v2"
        val ESCAPED = Regex("""\\(.)""")
    }
}
