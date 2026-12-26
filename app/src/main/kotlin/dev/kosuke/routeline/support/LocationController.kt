package dev.kosuke.routeline.support

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.location.LocationListenerCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Decides which position fixes are worth showing. Pure so it can be unit tested. */
object LocationFixPolicy {
    /** A fix older than this says nothing about where the rider is now. */
    const val MAX_AGE_MS: Long = 2 * 60_000L
    private const val SUPERSEDED_AFTER_MS = 20_000L
    private const val ACCURACY_SLACK_M = 20f

    fun isRecent(ageMs: Long): Boolean = ageMs <= MAX_AGE_MS

    /**
     * Whether a fix taken [newerByMs] after the current one (negative when it is older) should replace it. A much
     * newer fix always does; fixes from about the same moment are chosen by accuracy.
     */
    fun replaces(newerByMs: Long, newAccuracyM: Float, oldAccuracyM: Float): Boolean = when {
        newerByMs > SUPERSEDED_AFTER_MS -> true
        newerByMs < -SUPERSEDED_AFTER_MS -> false
        newerByMs >= 0L -> newAccuracyM <= oldAccuracyM * 2f + ACCURACY_SLACK_M
        else -> newAccuracyM < oldAccuracyM
    }
}

/**
 * Position updates from the platform's own providers (no Google Play Services). Updates run only between [start] and
 * [stop], which the app calls as it comes to the front and leaves it.
 */
class LocationController(context: Context) {
    private val appContext = context.applicationContext
    private val manager = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager

    private val _fix = MutableStateFlow<Location?>(null)

    /** The best recent position, or `null` when none is known. */
    val fix: StateFlow<Location?> = _fix.asStateFlow()

    private var listening = false
    private val listener = LocationListenerCompat { location -> offer(location) }

    fun hasPermission(): Boolean = isGranted(Manifest.permission.ACCESS_FINE_LOCATION) ||
        isGranted(Manifest.permission.ACCESS_COARSE_LOCATION)

    /** False when location is switched off for the whole device. */
    fun isEnabled(): Boolean = manager != null && LocationManagerCompat.isLocationEnabled(manager)

    /** Does nothing without permission or when already running. */
    @SuppressLint("MissingPermission")
    fun start() {
        val manager = manager ?: return
        if (listening || !hasPermission()) return
        _fix.value?.let { if (!LocationFixPolicy.isRecent(ageMs(it))) _fix.value = null }

        val providers = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(LocationManager.FUSED_PROVIDER)
            add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
        }.filter { it in manager.allProviders }

        for (provider in providers) {
            try {
                manager.getLastKnownLocation(provider)
                    ?.takeIf { LocationFixPolicy.isRecent(ageMs(it)) }
                    ?.let(::offer)
                manager.requestLocationUpdates(
                    provider,
                    MIN_INTERVAL_MS,
                    MIN_DISTANCE_M,
                    listener,
                    Looper.getMainLooper(),
                )
                listening = true
            } catch (_: SecurityException) {
                // The GPS provider needs precise location; the others still work with approximate.
            } catch (_: IllegalArgumentException) {
                // The provider disappeared.
            }
        }
    }

    fun stop() {
        if (!listening) return
        manager?.removeUpdates(listener)
        listening = false
    }

    private fun offer(location: Location) {
        val current = _fix.value
        if (current == null ||
            LocationFixPolicy.replaces(
                newerByMs = (location.elapsedRealtimeNanos - current.elapsedRealtimeNanos) / 1_000_000L,
                newAccuracyM = location.accuracy,
                oldAccuracyM = current.accuracy,
            )
        ) {
            _fix.value = location
        }
    }

    private fun ageMs(location: Location): Long =
        (SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos) / 1_000_000L

    private fun isGranted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(appContext, permission) == PackageManager.PERMISSION_GRANTED

    private companion object {
        const val MIN_INTERVAL_MS = 3_000L
        const val MIN_DISTANCE_M = 5f
    }
}
