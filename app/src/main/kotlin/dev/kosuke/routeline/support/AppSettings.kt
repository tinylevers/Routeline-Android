package dev.kosuke.routeline.support

import android.content.Context

/**
 * Convenience container grouping [PreferencesStore] and [DataMeter] backed by a shared
 * [KeyValueStore].
 */
class AppSettings(
    val keyValueStore: KeyValueStore,
    val preferencesStore: PreferencesStore = PreferencesStore(keyValueStore),
    val dataMeter: DataMeter = DataMeter(keyValueStore),
) {
    constructor(context: Context) : this(SharedPrefsKeyValueStore(context))

    val preferences: Preferences
        get() = preferencesStore.values
}
