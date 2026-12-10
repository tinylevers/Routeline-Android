package dev.kosuke.routeline.support

import android.content.Context
import dev.kosuke.routeline.core.DataKind
import dev.kosuke.routeline.core.DataUsage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Persists and exposes cumulative network [DataUsage] across app sessions using [KeyValueStore].
 */
class DataMeter(
    private val store: KeyValueStore,
) {
    private var current: DataUsage = load()
    private val _flow = MutableStateFlow(snapshot(current))
    val flow: StateFlow<DataUsage> = _flow.asStateFlow()

    val usage: DataUsage
        get() = _flow.value

    @Synchronized
    fun record(kind: DataKind, bytes: Long, metered: Boolean) {
        if (bytes <= 0L) return
        current.add(kind = kind, bytes = bytes, metered = metered)
        val snap = snapshot(current)
        _flow.value = snap
        store.putString(METER_KEY, DataUsage.encodeJson(snap))
    }

    fun record(kind: DataKind, bytes: Int, metered: Boolean) {
        if (bytes > 0) record(kind = kind, bytes = bytes.toLong(), metered = metered)
    }

    @Synchronized
    fun reset() {
        current = DataUsage()
        val snap = snapshot(current)
        _flow.value = snap
        store.putString(METER_KEY, DataUsage.encodeJson(snap))
    }

    private fun load(): DataUsage {
        val raw = store.getString(METER_KEY) ?: return DataUsage()
        return try {
            DataUsage.decodeJson(raw)
        } catch (_: Exception) {
            DataUsage()
        }
    }

    private fun snapshot(source: DataUsage): DataUsage =
        DataUsage(since = source.since, wifi = source.wifi, mobile = source.mobile)

    companion object {
        private const val METER_KEY = "data_usage_v1"

        @Volatile
        private var sharedInstance: DataMeter? = null

        /** Returns the process-wide shared [DataMeter] so UI polling and background workers never clobber each other. */
        fun shared(context: Context): DataMeter =
            sharedInstance ?: synchronized(this) {
                sharedInstance ?: DataMeter(SharedPrefsKeyValueStore(context.applicationContext)).also {
                    sharedInstance = it
                }
            }
    }
}
