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
import dev.kosuke.routeline.core.WatchEvent
import dev.kosuke.routeline.core.WatchKind
import dev.kosuke.routeline.core.WatchLedger
import dev.kosuke.routeline.support.KeyValueStore
import dev.kosuke.routeline.support.RouteColors
import dev.kosuke.routeline.support.SharedPrefsKeyValueStore
import dev.kosuke.routeline.support.prettyHeadsign
import java.time.Instant
import kotlin.math.roundToInt

/** Title and body copy for a local watch or reminder notification. */
data class NotificationCopy(
    val title: String,
    val body: String,
)

/** Pure-JVM formatting for [WatchEvent] notifications. */
object WatchNotificationText {
    private const val MAX_ALERT_BODY_LENGTH = 160

    fun routeBadgeLabel(event: WatchEvent, routeName: String): String {
        val base = routeName.ifBlank { event.routeId }
        val pattern = event.patternNumber
        return if (!pattern.isNullOrBlank()) "$base$pattern" else base
    }

    fun forEvent(event: WatchEvent, routeName: String): NotificationCopy {
        val safeRoute = routeName.ifBlank { event.routeId }
        return when (event.kind) {
            WatchKind.LATE, WatchKind.EARLY -> {
                val label = routeBadgeLabel(event, safeRoute)
                val mins = maxOf(1, (event.seconds / 60.0).roundToInt())
                val statusWord = if (event.kind == WatchKind.LATE) "late" else "early"
                val title = "$label \u00B7 $mins min $statusWord"

                val dest = event.destination.prettyHeadsign()
                val dir = event.directionName.trim()
                val busesText = if (event.buses > 1) "${event.buses} buses" else ""
                val meta = listOf(dir, busesText).filter { it.isNotEmpty() }.joinToString(" \u00B7 ")
                val body = listOf(dest, meta).filter { it.isNotEmpty() }.joinToString("\n")
                    .ifEmpty { "Route $label is $mins min $statusWord" }
                NotificationCopy(title = title, body = body)
            }
            WatchKind.ALERT -> {
                val title = event.headline.trim().ifEmpty { "Route $safeRoute alert" }
                val rawDetail = event.detail.trim()
                val body = when {
                    rawDetail.isEmpty() -> "Service alert affecting Route $safeRoute"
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

        val ledger = loadLedger()
        val fresh = ledger.fresh(events, now)
        saveLedger(ledger)
        if (fresh.isEmpty()) return 0

        val manager = NotificationManagerCompat.from(appContext)
        var posted = 0
        for (event in fresh) {
            val routeName = routeNames[event.routeId] ?: event.routeId
            val copy = WatchNotificationText.forEvent(event, routeName)
            val fillHex = routeColors[event.routeId] ?: RouteColors.DEFAULT_HEX

            val builder = NotificationCompat.Builder(appContext, CHANNEL_WATCH)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(copy.title)
                .setContentText(copy.body.lineSequence().firstOrNull().orEmpty())
                .setStyle(NotificationCompat.BigTextStyle().bigText(copy.body))
                .setContentIntent(launchAppIntent())
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)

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
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(launchAppIntent())
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)

        try {
            NotificationManagerCompat.from(appContext).notify(
                "reminder:$journeyId".hashCode(),
                builder.build(),
            )
        } catch (_: SecurityException) {
            // Permission revoked at runtime.
        }
    }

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
    }
}
