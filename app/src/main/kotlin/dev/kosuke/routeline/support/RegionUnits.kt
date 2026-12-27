package dev.kosuke.routeline.support

import android.content.res.Resources

/** The units of the phone's region, which the language chosen for the app does not change. */
object RegionUnits {
    private val IMPERIAL_REGIONS = setOf("US", "LR", "MM")

    val imperial: Boolean
        get() = Resources.getSystem().configuration.locales[0].country in IMPERIAL_REGIONS
}
