package dev.kosuke.routeline.watch

import android.content.Context
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.kosuke.routeline.R
import dev.kosuke.routeline.core.Journey
import dev.kosuke.routeline.plan.JourneySummaryFormatter
import dev.kosuke.routeline.support.TimeText
import dev.kosuke.routeline.support.localizedStrings
import java.time.Instant
import java.util.concurrent.TimeUnit

/**
 * One-shot [CoroutineWorker] displaying a local departure reminder notification
 * for a planned trip.
 */
class DepartureReminderWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val journeyId = inputData.getString(KEY_JOURNEY_ID).orEmpty()
        val title = inputData.getString(KEY_TITLE).orEmpty()
        val body = inputData.getString(KEY_BODY).orEmpty()
        if (journeyId.isBlank() || title.isBlank() || body.isBlank()) {
            return Result.failure()
        }
        WatchNotifier(applicationContext).notifyDepartureReminder(
            journeyId = journeyId,
            title = title,
            body = body,
        )
        return Result.success()
    }

    companion object {
        const val KEY_JOURNEY_ID = "journey_id"
        const val KEY_TITLE = "title"
        const val KEY_BODY = "body"
    }
}

/** Schedules and cancels [DepartureReminderWorker] requests keyed by journey ID. */
object DepartureReminderScheduler {
    private fun uniqueWorkName(journeyId: String): String =
        "routeline_reminder_${journeyId.hashCode()}"

    fun schedule(
        context: Context,
        journey: Journey,
        timeText: TimeText,
        routeName: (String) -> String,
        leadMinutes: Int,
        now: Instant = Instant.now(),
    ): Instant? {
        val delayMs = ReminderSchedulePolicy.fireDelayMillis(
            departure = journey.departure,
            leadMinutes = leadMinutes,
            now = now,
        ) ?: return null

        val localized = ContextCompat.getContextForLanguage(context.applicationContext)
        val title = localized.getString(R.string.reminder_notif_title, leadMinutes)
        val body = JourneySummaryFormatter.reminderText(
            journey,
            timeText,
            routeName,
            context.localizedStrings(),
        )

        val input = Data.Builder()
            .putString(DepartureReminderWorker.KEY_JOURNEY_ID, journey.id)
            .putString(DepartureReminderWorker.KEY_TITLE, title)
            .putString(DepartureReminderWorker.KEY_BODY, body)
            .build()

        val request = OneTimeWorkRequestBuilder<DepartureReminderWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .setInputData(input)
            .build()

        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            uniqueWorkName(journey.id),
            ExistingWorkPolicy.REPLACE,
            request,
        )
        return now.plusMillis(delayMs)
    }

    fun cancel(context: Context, journeyId: String) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(uniqueWorkName(journeyId))
    }
}
