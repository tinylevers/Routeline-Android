package dev.kosuke.routeline.core

/** The area the offline map covers: the box its tiles are cut to (see the README). Outside it there is only grey. */
object MapCoverage {
    private val latitudes = 42.93..43.20
    private val longitudes = -89.62..-89.20

    fun contains(coordinate: Coordinate): Boolean =
        coordinate.latitude in latitudes && coordinate.longitude in longitudes
}
