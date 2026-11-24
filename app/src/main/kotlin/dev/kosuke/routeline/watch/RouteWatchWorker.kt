package dev.kosuke.routeline.watch

import android.content.Context
import android.net.ConnectivityManager
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.kosuke.routeline.core.DataKind
import dev.kosuke.routeline.core.RealtimeClient
import dev.kosuke.routeline.core.RealtimeFeed
import dev.kosuke.routeline.core.Schedule
import dev.kosuke.routeline.core.ServiceStatusBuilder
import dev.kosuke.routeline.core.WatchEvaluator
import dev.kosuke.routeline.core.WatchKind
import dev.kosuke.routeline.support.DataMeter
import dev.kosuke.routeline.support.OkHttpTransport
import dev.kosuke.routeline.support.Preferences
import dev.kosuke.routeline.support.PreferencesStore
import dev.kosuke.routeline.support.RouteColors
import dev.kosuke.routeline.support.SharedPrefsKeyValueStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.io.File
import java.time.Instant
import java.util.concurrent.TimeUnit

/**
 * Periodic [CoroutineWorker] evaluating live delays and alerts for user-watched routes
 * and destinations, delivering local [WatchNotifier] alerts deduplicated via `WatchLedger`.
 */
class RouteWatchWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val kvStore = SharedPrefsKeyValueStore(applicationContext)
        val prefs = PreferencesStore(kvStore).values
        if (!prefs.watchEnabled || (prefs.watchedRoutes.isEmpty() && prefs.watchedLines.isEmpty())) {
            return Result.success()
        }

        val kinds = buildSet {
            if (prefs.watchLate) add(WatchKind.LATE)
            if (prefs.watchEarly) add(WatchKind.EARLY)
            if (prefs.watchAlerts) add(WatchKind.ALERT)
        }
        if (kinds.isEmpty()) return Result.success()

        val gtfsZip = File(applicationContext.filesDir, "mmt_gtfs.zip")
        if (!gtfsZip.isFile || gtfsZip.length() == 0L) {
            return Result.success()
        }
        val schedule = try {
            Schedule.loadZip(gtfsZip.toPath())
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            return Result.failure()
        }

        val dataMeter = DataMeter(kvStore)
        val cm = applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val isMetered = cm?.isActiveNetworkMetered ?: false
        val client = RealtimeClient(
            transport = OkHttpTransport(),
            onTransfer = { feed, bytes ->
                dataMeter.record(kind = DataKind.from(feed), bytes = bytes, metered = isMetered)
            },
        )

        val needVehiclesOrTrips = WatchKind.LATE in kinds || WatchKind.EARLY in kinds
        val needAlerts = WatchKind.ALERT in kinds

        val (vehicles, predictions, alerts) = try {
            coroutineScope {
                val vehDef = if (needVehiclesOrTrips) async { client.fetch(RealtimeFeed.VEHICLES).vehicles } else null
                val tripDef = if (needVehiclesOrTrips) async { client.fetch(RealtimeFeed.TRIPS).predictions } else null
                val alertDef = if (needAlerts) async { client.fetch(RealtimeFeed.ALERTS).alerts } else null
                Triple(
                    vehDef?.await().orEmpty(),
                    tripDef?.await().orEmpty(),
                    alertDef?.await().orEmpty(),
                )
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            return if (runAttemptCount >= MAX_RETRY_ATTEMPTS) Result.failure() else Result.retry()
        }

        val now = Instant.now()
        val status = if (needVehiclesOrTrips) {
            ServiceStatusBuilder.build(
                schedule = schedule,
                predictions = predictions,
                vehicles = vehicles,
                now = now,
            )
        } else {
            null
        }

        val events = WatchEvaluator.evaluate(
            status = status,
            alerts = alerts,
            now = now,
            routes = prefs.watchedRoutes,
            lines = prefs.watchedLines,
            kinds = kinds,
            lateAfter = prefs.watchLateMinutes * 60.0,
            earlyAfter = prefs.watchEarlyMinutes * 60.0,
        )

        if (events.isNotEmpty()) {
            val orderedRoutes = schedule.routes.values.sortedWith(compareBy({ it.sortOrder }, { it.id }))
            val routeNames = schedule.routes.mapValues { it.value.shortName }
            val routeColors = schedule.routes.mapValues {
                RouteColors.fillHex(it.value, prefs.routePalette, orderedRoutes)
            }
            WatchNotifier(applicationContext, kvStore).notifyWatchEvents(
                events = events,
                routeNames = routeNames,
                routeColors = routeColors,
                now = now,
            )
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
        val active = prefs.watchEnabled &&
            (prefs.watchedRoutes.isNotEmpty() || prefs.watchedLines.isNotEmpty()) &&
            (prefs.watchLate || prefs.watchEarly || prefs.watchAlerts)
        if (!active) {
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
