package dev.kosuke.routeline.watch

import android.content.Context
import android.net.ConnectivityManager
import android.text.format.DateFormat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.kosuke.routeline.core.CommuteWatch
import dev.kosuke.routeline.core.DataKind
import dev.kosuke.routeline.core.RealtimeClient
import dev.kosuke.routeline.core.RealtimeFeed
import dev.kosuke.routeline.core.Schedule
import dev.kosuke.routeline.core.WatchEvaluator
import dev.kosuke.routeline.core.WatchKind
import dev.kosuke.routeline.core.WatchNotice
import dev.kosuke.routeline.support.DataMeter
import dev.kosuke.routeline.support.OkHttpTransport
import dev.kosuke.routeline.support.Preferences
import dev.kosuke.routeline.support.PreferencesStore
import dev.kosuke.routeline.support.RouteColors
import dev.kosuke.routeline.support.SharedPrefsKeyValueStore
import dev.kosuke.routeline.support.TimeText
import dev.kosuke.routeline.support.TimetableStorageLock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/**
 * Periodic [CoroutineWorker] that checks the rider's buses during their hours and posts local notifications through
 * [WatchNotifier]: late, early and cancelled buses, and alerts for their routes.
 */
class RouteWatchWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val kvStore = SharedPrefsKeyValueStore(applicationContext)
        val prefs = PreferencesStore(kvStore).values
        if (!prefs.watchEnabled || !prefs.hasActiveWatch) {
            return Result.success()
        }

        val kinds = buildSet {
            if (prefs.watchLate) add(WatchKind.LATE)
            if (prefs.watchEarly) add(WatchKind.EARLY)
            if (prefs.watchAlerts) add(WatchKind.ALERT)
        }
        val gtfsZip = File(applicationContext.filesDir, "mmt_gtfs.zip")
        val now = Instant.now()

        // Fast pre-check reading only agency.txt (~100 bytes) before loading the full 8 MB GTFS archive.
        val schedule = TimetableStorageLock.mutex.withLock {
            if (!gtfsZip.isFile || gtfsZip.length() == 0L) {
                return@withLock null
            }
            val zone = Schedule.readTimeZone(gtfsZip.toPath()) ?: ZoneId.of("America/Chicago")
            if (prefs.watchRules.none { it.enabled && it.isOpen(now, zone) }) {
                return@withLock null
            }
            try {
                Schedule.loadZip(gtfsZip.toPath())
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                return Result.failure()
            }
        } ?: return Result.success()

        val openRules = prefs.watchRules.filter { it.enabled && it.isOpen(now, schedule.timeZone) }
        if (openRules.isEmpty()) {
            return Result.success()
        }

        val dataMeter = DataMeter.shared(applicationContext)
        val cm = applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val isMetered = cm?.isActiveNetworkMetered ?: false
        val client = RealtimeClient(
            transport = OkHttpTransport(),
            onTransfer = { feed, bytes ->
                dataMeter.record(kind = DataKind.from(feed), bytes = bytes, metered = isMetered)
            },
        )

        val needAlerts = WatchKind.ALERT in kinds

        val (vehicles, predictions, alerts) = try {
            coroutineScope {
                val vehDef = async { client.fetch(RealtimeFeed.VEHICLES).vehicles }
                val tripDef = async { client.fetch(RealtimeFeed.TRIPS).predictions }
                val alertDef = if (needAlerts) async { client.fetch(RealtimeFeed.ALERTS).alerts } else null
                Triple(
                    vehDef.await(),
                    tripDef.await(),
                    alertDef?.await().orEmpty(),
                )
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            return if (runAttemptCount >= MAX_RETRY_ATTEMPTS) Result.failure() else Result.retry()
        }

        val orderedRoutes = schedule.routes.values.sortedWith(compareBy({ it.sortOrder }, { it.id }))
        val orderedRouteIds = orderedRoutes.map { it.id }
        val routeNames = schedule.routes.mapValues { it.value.shortName }
        val routeColors = schedule.routes.mapValues { (_, r) ->
            RouteColors.fillHex(r.id, r.colorHex, prefs.routePalette, orderedRouteIds)
        }
        val notifier = WatchNotifier(applicationContext, kvStore)

        val noticeKinds = buildSet {
            if (prefs.watchLate) add(WatchNotice.Kind.LATE)
            if (prefs.watchEarly) add(WatchNotice.Kind.EARLY)
            add(WatchNotice.Kind.CANCELLED)
        }
        val notices = CommuteWatch.notices(
            rules = openRules,
            schedule = schedule,
            predictions = predictions,
            vehicles = vehicles,
            now = now,
            lateAfter = prefs.watchLateMinutes * 60.0,
            earlyAfter = prefs.watchEarlyMinutes * 60.0,
            kinds = noticeKinds,
        )
        val timeText = TimeText(
            zoneId = schedule.timeZone,
            clockFormat = prefs.clockFormat,
            arrivalStyle = prefs.arrivalStyle,
            isSystem24Hour = DateFormat.is24HourFormat(applicationContext),
        )
        notifier.deliverCommuteNotices(
            notices = notices,
            schedule = schedule,
            routeNames = routeNames,
            routeColors = routeColors,
            timeText = timeText,
            now = now,
        )

        if (WatchKind.ALERT in kinds && alerts.isNotEmpty()) {
            val openRouteIds = buildSet {
                for (rule in openRules) {
                    if (rule.routeIds.isNotEmpty()) {
                        addAll(rule.routeIds)
                    } else {
                        schedule.visitsByStop[rule.stopId]?.forEach { visit ->
                            schedule.trips[visit.tripId]?.routeId?.let { add(it) }
                        }
                    }
                }
            }
            val alertEvents = WatchEvaluator.evaluate(
                status = null,
                alerts = alerts,
                now = now,
                routes = openRouteIds,
                kinds = setOf(WatchKind.ALERT),
            )
            if (alertEvents.isNotEmpty()) {
                notifier.notifyWatchEvents(
                    events = alertEvents,
                    routeNames = routeNames,
                    routeColors = routeColors,
                    now = now,
                )
            }
        }

        return Result.success()
    }

    private companion object {
        const val MAX_RETRY_ATTEMPTS = 3
    }
}

/** Coordinates scheduling and cancellation of [RouteWatchWorker] in [WorkManager]. */
object RouteWatchScheduler {
    const val WORK_NAME: String = "routeline_route_watch"

    fun sync(context: Context, prefs: Preferences) {
        val manager = WorkManager.getInstance(context.applicationContext)
        // Not tied to the three message switches: a cancelled bus is always told.
        if (!prefs.watchEnabled || !prefs.hasActiveWatch) {
            manager.cancelUniqueWork(WORK_NAME)
            return
        }

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = PeriodicWorkRequestBuilder<RouteWatchWorker>(15L, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build()
        manager.enqueueUniquePeriodicWork(
            WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }
}
