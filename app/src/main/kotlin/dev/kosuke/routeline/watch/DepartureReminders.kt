package dev.kosuke.routeline.watch

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.content.ContextCompat
import dev.kosuke.routeline.R
import dev.kosuke.routeline.core.Journey
import dev.kosuke.routeline.plan.JourneySummaryFormatter
import dev.kosuke.routeline.support.SharedPrefsKeyValueStore
import dev.kosuke.routeline.support.TimeText
import dev.kosuke.routeline.support.localizedStrings
import java.time.Instant

/**
 * Departure reminders for planned trips. They are alarms rather than background work because Android
 * holds background work back while the phone lies idle, which would deliver "time to leave" late.
 */
object DepartureReminderScheduler {
    fun schedule(
        context: Context,
        journey: Journey,
        timeText: TimeText,
        routeName: (String) -> String,
        leadMinutes: Int,
        now: Instant = Instant.now(),
    ): DepartureReminder? {
        val delayMs = ReminderSchedulePolicy.fireDelayMillis(
            departure = journey.departure,
            leadMinutes = leadMinutes,
            now = now,
        ) ?: return null

        val localized = ContextCompat.getContextForLanguage(context.applicationContext)
        val reminder = DepartureReminder(
            journeyId = journey.id,
            fireAt = now.plusMillis(delayMs),
            title = localized.getString(R.string.reminder_notif_title, leadMinutes),
            body = JourneySummaryFormatter.reminderText(journey, timeText, routeName, context.localizedStrings()),
        )
        setAlarm(context, reminder)
        return reminder
    }

    fun setAlarm(context: Context, reminder: DepartureReminder) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val intent = pendingIntent(context, reminder.journeyId)
        val at = reminder.fireAt.toEpochMilli()
        // Exact alarms are allowed by the manifest; the person can still take that away on Android 12.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
        }
    }

    fun cancel(context: Context, journeyId: String) {
        context.getSystemService(AlarmManager::class.java)?.cancel(pendingIntent(context, journeyId))
    }

    private fun pendingIntent(context: Context, journeyId: String): PendingIntent {
        val intent = Intent(context, DepartureReminderReceiver::class.java)
            .setAction(DepartureReminderReceiver.ACTION_REMIND)
            // The data tells one trip's alarm from another's.
            .setData(Uri.fromParts("reminder", journeyId, null))
        return PendingIntent.getBroadcast(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}

/** Shows a reminder when its alarm goes off, and sets the alarms again after a restart or an update. */
class DepartureReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val ledger = ReminderLedger(SharedPrefsKeyValueStore(context))
        when (intent.action) {
            ACTION_REMIND -> {
                val reminder = ledger.find(intent.data?.schemeSpecificPart.orEmpty()) ?: return
                WatchNotifier(context).notifyDepartureReminder(
                    journeyId = reminder.journeyId,
                    title = reminder.title,
                    body = reminder.body,
                )
                ledger.remove(reminder.journeyId)
            }
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED ->
                ledger.pending(Instant.now()).forEach { DepartureReminderScheduler.setAlarm(context, it) }
        }
    }

    companion object {
        const val ACTION_REMIND = "dev.kosuke.routeline.REMIND"
    }
}
