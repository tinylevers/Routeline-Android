package dev.kosuke.routeline.watch

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import dev.kosuke.routeline.MainActivity
import dev.kosuke.routeline.R
import dev.kosuke.routeline.core.CommuteWatch
import dev.kosuke.routeline.core.DeliveredNotice
import dev.kosuke.routeline.core.Schedule
import dev.kosuke.routeline.core.WatchEvent
import dev.kosuke.routeline.core.WatchKind
import dev.kosuke.routeline.core.WatchLedger
import dev.kosuke.routeline.core.WatchNotice
import dev.kosuke.routeline.core.WatchPlan
import dev.kosuke.routeline.support.KeyValueStore
import dev.kosuke.routeline.support.RouteColors
import dev.kosuke.routeline.support.SharedPrefsKeyValueStore
import dev.kosuke.routeline.support.Strings
import dev.kosuke.routeline.support.TimeText
import dev.kosuke.routeline.support.directionName
import dev.kosuke.routeline.support.localizedStrings
import dev.kosuke.routeline.support.prettyHeadsign
import java.time.Instant
import kotlin.math.abs
import kotlin.math.roundToInt

/** Title and body copy for a local watch or reminder notification. */
data class NotificationCopy(
    val title: String,
    val body: String,
)

/** Formats [WatchEvent] and [WatchNotice] notifications in the app's language. */
object WatchNotificationText {
    private const val MAX_ALERT_BODY_LENGTH = 160

    fun routeBadgeLabel(event: WatchEvent, routeName: String): String {
        val base = routeName.ifBlank { event.routeId }
        val pattern = event.patternNumber
        return if (!pattern.isNullOrBlank()) "$base$pattern" else base
    }

    fun routeBadgeLabel(notice: WatchNotice, routeName: String): String {
        val base = routeName.ifBlank { notice.routeId }
        val pattern = notice.patternNumber
        return if (pattern.isNotBlank()) "$base$pattern" else base
    }

    /** Formats a commute [WatchNotice]. */
    fun forNotice(
        strings: Strings,
        notice: WatchNotice,
        routeName: String,
        stopName: String,
        expectedClock: String,
        scheduledClock: String,
    ): NotificationCopy {
        val label = routeBadgeLabel(notice, routeName)
        val dest = notice.destination.prettyHeadsign()
        val atStop = stopName.trim().ifEmpty { notice.stopId }
        val minutes = maxOf(1, abs(notice.minutes))
        fun body(times: String): String = listOf(dest, times).filter { it.isNotEmpty() }.joinToString("\n")
        val moved = body(strings.get(R.string.notif_due_timetable, atStop, expectedClock, scheduledClock))
        return when (notice.kind) {
            WatchNotice.Kind.LATE -> NotificationCopy(
                title = strings.get(R.string.notif_late_title, label, minutes),
                body = moved,
            )
            WatchNotice.Kind.EARLY -> NotificationCopy(
                title = strings.get(R.string.notif_early_title, label, minutes),
                body = moved,
            )
            WatchNotice.Kind.CANCELLED -> NotificationCopy(
                title = strings.get(R.string.notif_cancelled_title, label),
                body = body(strings.get(R.string.notif_timetable, atStop, scheduledClock)),
            )
        }
    }

    fun forEvent(strings: Strings, event: WatchEvent, routeName: String): NotificationCopy {
        val safeRoute = routeName.ifBlank { event.routeId }
        return when (event.kind) {
            WatchKind.LATE, WatchKind.EARLY -> {
                val label = routeBadgeLabel(event, safeRoute)
                val minutes = maxOf(1, (event.seconds / 60.0).roundToInt())
                val late = event.kind == WatchKind.LATE
                val title = strings.get(
                    if (late) R.string.notif_late_title else R.string.notif_early_title,
                    label,
                    minutes,
                )

                val dest = event.destination.prettyHeadsign()
                val dir = strings.directionName(event.directionName)
                val busesText = if (event.buses > 1) strings.get(R.string.notif_event_buses, event.buses) else ""
                val meta = listOf(dir, busesText).filter { it.isNotEmpty() }.joinToString(" \u00B7 ")
                val body = listOf(dest, meta).filter { it.isNotEmpty() }.joinToString("\n")
                    .ifEmpty {
                        strings.get(
                            if (late) R.string.notif_event_body_late else R.string.notif_event_body_early,
                            label,
                            minutes,
                        )
                    }
                NotificationCopy(title = title, body = body)
            }
            WatchKind.ALERT -> {
                val title = event.headline.trim().ifEmpty { strings.get(R.string.notif_alert_title, safeRoute) }
                val rawDetail = event.detail.trim()
                val body = when {
                    rawDetail.isEmpty() -> strings.get(R.string.notif_alert_title, safeRoute)
                    rawDetail.length <= MAX_ALERT_BODY_LENGTH -> rawDetail
                    else -> rawDetail.take(MAX_ALERT_BODY_LENGTH - 1).trimEnd() + "\u2026"
                }
                NotificationCopy(title = title, body = body)
            }
        }
    }
}

/** Pure-JVM scheduling helper enforcing the 5-second minimum lead guard. */
object ReminderSchedulePolicy {
    private const val MIN_DELAY_MILLIS = 5_000L

    fun fireDelayMillis(
        departure: Instant,
        leadMinutes: Int,
        now: Instant = Instant.now(),
    ): Long? {
        val fireAt = departure.minusSeconds(leadMinutes.coerceAtLeast(0).toLong() * 60L)
        val deltaSeconds = fireAt.epochSecond - now.epochSecond
        if (deltaSeconds < 0L) return null
        if (deltaSeconds > Long.MAX_VALUE / 2_000L) return Long.MAX_VALUE / 2L
        val delayMs = deltaSeconds * 1_000L + (fireAt.nano - now.nano) / 1_000_000L
        return if (delayMs <= MIN_DELAY_MILLIS) null else delayMs
    }
}

/** Manages notification channels, WatchLedger deduplication, and NotificationCompat posting. */
class WatchNotifier(
    context: Context,
    private val keyValueStore: KeyValueStore = SharedPrefsKeyValueStore(context),
) {
    private val appContext = context.applicationContext

    fun ensureChannels() {
        val localized = ContextCompat.getContextForLanguage(appContext)
        val manager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        val watchChannel = NotificationChannel(
            CHANNEL_WATCH,
            localized.getString(R.string.notif_channel_watch_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = localized.getString(R.string.notif_channel_watch_desc)
        }
        val reminderChannel = NotificationChannel(
            CHANNEL_REMINDERS,
            localized.getString(R.string.notif_channel_reminders_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = localized.getString(R.string.notif_channel_reminders_desc)
        }
        manager.createNotificationChannel(watchChannel)
        manager.createNotificationChannel(reminderChannel)
    }

    fun hasPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun notifyWatchEvents(
        events: List<WatchEvent>,
        routeNames: Map<String, String>,
        routeColors: Map<String, String>,
        now: Instant = Instant.now(),
    ): Int {
        if (events.isEmpty() || !hasPermission()) return 0
        ensureChannels()

        val fresh = synchronized(ledgerLock) {
            val ledger = loadLedger()
            val emitted = ledger.fresh(events, now)
            saveLedger(ledger)
            emitted
        }
        if (fresh.isEmpty()) return 0

        val manager = NotificationManagerCompat.from(appContext)
        var posted = 0
        for (event in fresh) {
            val routeName = routeNames[event.routeId] ?: event.routeId
            val copy = WatchNotificationText.forEvent(appContext.localizedStrings(), event, routeName)
            val fillHex = routeColors[event.routeId] ?: RouteColors.DEFAULT_HEX

            val builder = NotificationCompat.Builder(appContext, CHANNEL_WATCH)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(copy.title)
                .setContentText(copy.body.lineSequence().firstOrNull().orEmpty())
                .setStyle(NotificationCompat.BigTextStyle().bigText(copy.body))
                .setContentIntent(launchAppIntent())
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setGroup(ownGroup(event.id))

            if (event.kind == WatchKind.LATE || event.kind == WatchKind.EARLY) {
                val mins = maxOf(1, (event.seconds / 60.0).roundToInt())
                val signedMins = if (event.kind == WatchKind.LATE) mins else -mins
                val badge = NotificationBadgeRenderer.render(
                    routeLabel = WatchNotificationText.routeBadgeLabel(event, routeName),
                    fillHex = fillHex,
                    minutes = signedMins,
                )
                builder.setLargeIcon(badge)
            }

            try {
                manager.notify(event.id.hashCode(), builder.build())
                posted++
            } catch (_: SecurityException) {
                // Permission revoked at runtime.
            }
        }
        return posted
    }

    fun notifyDepartureReminder(
        journeyId: String,
        title: String,
        body: String,
    ) {
        if (!hasPermission()) return
        ensureChannels()

        val builder = NotificationCompat.Builder(appContext, CHANNEL_REMINDERS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(launchAppIntent())
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setGroup(ownGroup("reminder:$journeyId"))

        try {
            NotificationManagerCompat.from(appContext).notify(
                "reminder:$journeyId".hashCode(),
                builder.build(),
            )
        } catch (_: SecurityException) {
            // Permission revoked at runtime.
        }
    }

    /**
     * Every notice is a group to itself. Left ungrouped, Android files a new one with those already showing and
     * delivers it without a sound, a reminder to leave among them.
     */
    private fun ownGroup(id: String): String = "notice:$id"

    private fun launchAppIntent(): PendingIntent {
        val intent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            appContext,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /**
     * Applies [CommuteWatch.plan] to [notices]: removes recovered/passed notices, posts new ones
     * with alert/badge (up to [CommuteWatch.MOST_AT_ONCE]), and quietly updates changed notices in
     * place without re-alerting.
     */
    fun deliverCommuteNotices(
        notices: List<WatchNotice>,
        schedule: Schedule,
        routeNames: Map<String, String>,
        routeColors: Map<String, String>,
        timeText: TimeText,
        now: Instant = Instant.now(),
    ): WatchPlan {
        if (!hasPermission()) return WatchPlan()
        ensureChannels()

        val result = synchronized(ledgerLock) {
            val previous = loadDeliveredNotices()
            val computed = CommuteWatch.plan(notices = notices, delivered = previous, now = now)
            saveDeliveredNotices(computed.delivered)
            computed
        }

        val manager = NotificationManagerCompat.from(appContext)
        for (removedId in result.plan.remove) {
            manager.cancel(commuteNotificationId(removedId))
        }

        fun postNotice(notice: WatchNotice, quiet: Boolean) {
            val routeName = routeNames[notice.routeId] ?: notice.routeId
            val stopName = schedule.stops[notice.stopId]?.name ?: notice.stopId
            val expectedClock = timeText.clock(notice.expected)
            val scheduledClock = timeText.clock(notice.scheduled)
            val copy = WatchNotificationText.forNotice(
                strings = appContext.localizedStrings(),
                notice = notice,
                routeName = routeName,
                stopName = stopName,
                expectedClock = expectedClock,
                scheduledClock = scheduledClock,
            )
            val fillHex = routeColors[notice.routeId] ?: RouteColors.DEFAULT_HEX

            val builder = NotificationCompat.Builder(appContext, CHANNEL_WATCH)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(copy.title)
                .setContentText(copy.body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(copy.body))
                .setContentIntent(launchAppIntent())
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setSilent(quiet)
                .setPriority(if (quiet) NotificationCompat.PRIORITY_LOW else NotificationCompat.PRIORITY_DEFAULT)
                .setGroup(ownGroup(notice.id))

            if (notice.kind == WatchNotice.Kind.LATE || notice.kind == WatchNotice.Kind.EARLY) {
                val mins = maxOf(1, abs(notice.minutes))
                val signedMins = if (notice.kind == WatchNotice.Kind.LATE) mins else -mins
                val badge = NotificationBadgeRenderer.render(
                    routeLabel = WatchNotificationText.routeBadgeLabel(notice, routeName),
                    fillHex = fillHex,
                    minutes = signedMins,
                )
                builder.setLargeIcon(badge)
            }

            try {
                manager.notify(commuteNotificationId(notice.id), builder.build())
            } catch (_: SecurityException) {
                // Permission revoked at runtime.
            }
        }

        for (notice in result.plan.post) {
            postNotice(notice, quiet = false)
        }
        for (notice in result.plan.refresh) {
            postNotice(notice, quiet = true)
        }

        return result.plan
    }

    /** Cancels all active commute notifications and clears the persisted delivery record. */
    fun clearCommuteNotices() {
        val ids = synchronized(ledgerLock) {
            val previous = loadDeliveredNotices()
            if (previous.isEmpty()) return
            saveDeliveredNotices(emptyMap())
            previous.keys.toList()
        }
        val manager = NotificationManagerCompat.from(appContext)
        for (id in ids) {
            manager.cancel(commuteNotificationId(id))
        }
    }

    private fun commuteNotificationId(noticeId: String): Int = "commute:$noticeId".hashCode()

    private fun loadDeliveredNotices(): Map<String, DeliveredNotice> {
        val raw = keyValueStore.getString(DELIVERED_NOTICES_KEY) ?: return emptyMap()
        return try {
            CommuteWatch.decodeDeliveredJson(raw)
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private fun saveDeliveredNotices(delivered: Map<String, DeliveredNotice>) {
        keyValueStore.putString(DELIVERED_NOTICES_KEY, CommuteWatch.encodeDeliveredJson(delivered))
    }

    private fun loadLedger(): WatchLedger {
        val raw = keyValueStore.getString(LEDGER_KEY) ?: return WatchLedger()
        return try {
            WatchLedger.decodeJson(raw)
        } catch (_: Exception) {
            WatchLedger()
        }
    }

    private fun saveLedger(ledger: WatchLedger) {
        keyValueStore.putString(LEDGER_KEY, WatchLedger.encodeJson(ledger))
    }

    companion object {
        const val CHANNEL_WATCH: String = "routeline_watch"
        const val CHANNEL_REMINDERS: String = "routeline_reminders"
        private const val LEDGER_KEY = "watch_ledger_v1"
        private const val DELIVERED_NOTICES_KEY = "commute_watch_delivered_v1"
        private val ledgerLock = Any()
    }
}
