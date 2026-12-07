package com.google.android.stardroid.math

import kotlin.math.floor
import kotlin.math.round

/**
 * Utilities for working with Dates and times in a platform-agnostic way.
 */

// Julian Date for Unix Epoch (1970-01-01 00:00:00 UTC)
const val JD_UNIX_EPOCH = 2440587.5

// Constants
const val MINUTES_PER_HOUR = 60.0
const val SECONDS_PER_MINUTE = 60.0
const val SECONDS_PER_HOUR = 3600.0
const val HOURS_TO_DEGREES = 360.0f / 24.0f

/**
 * Calculates the number of Julian Centuries from the epoch 2000.0
 * (equivalent to Julian Day 2451545.0).
 */
fun julianCenturies(timeInMillis: Long): Double {
    val jd = julianDay(timeInMillis)
    val delta = jd - 2451545.0
    return delta / 36525.0
}

/**
 * Calculates the number of Julian Centuries in Terrestrial Time (TT) from J2000.0
 * for ephemerides such as ELP-2000.
 */
fun julianCenturiesTT(timeInMillis: Long, deltaTSeconds: Double = 69.2): Double {
    val jdTT = julianDay(timeInMillis) + deltaTSeconds / 86400.0
    return (jdTT - 2451545.0) / 36525.0
}

/**
 * Calculates the Julian Day for a given timestamp (milliseconds since Unix Epoch).
 */
fun julianDay(timeInMillis: Long): Double {
    return JD_UNIX_EPOCH + timeInMillis / 86400000.0
}

/**
 * Calculates local mean sidereal time in degrees. 
 * Longitude is negative for western longitude values.
 */
fun meanSiderealTime(timeInMillis: Long, longitude: Float): Float {
    // First, calculate number of Julian days since J2000.0.
    val jd = julianDay(timeInMillis)
    val delta = jd - 2451545.0

    // Calculate the global and local sidereal times
    val gst = 280.461 + 360.98564737 * delta
    val lst = normalizeAngle(gst + longitude.toDouble())
    return lst.toFloat()
}

/**
 * Normalizes the angle to the range 0 <= value < 360.
 */
fun normalizeAngle(angleDegrees: Double): Double {
    return positiveMod(angleDegrees, 360.0)
}

/**
 * Normalizes the time to the range 0 <= value < 24.
 */
fun normalizeHours(time: Double): Double {
    return positiveMod(time, 24.0)
}

/**
 * Take a universal time between 0 and 24 and return a triple
 * [hours, minutes, seconds].
 *
 * @param universalTime Universal time - presumed to be between 0 and 24.
 * @return [hours, minutes, seconds]
 */
fun clockTimeFromHrs(universalTime: Double): IntArray {
    val hms = IntArray(3)
    val totalSeconds = ((round(universalTime * SECONDS_PER_HOUR).toLong() % 86400L) + 86400L) % 86400L
    hms[0] = (totalSeconds / 3600).toInt()
    hms[1] = ((totalSeconds % 3600) / 60).toInt()
    hms[2] = (totalSeconds % 60).toInt()
    return hms
}
