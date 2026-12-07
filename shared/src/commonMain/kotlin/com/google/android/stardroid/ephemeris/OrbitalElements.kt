// Copyright 2008 Google Inc.
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
// http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.
package com.google.android.stardroid.ephemeris


import com.google.android.stardroid.math.mod2pi
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt


/**
 * This class wraps the six parameters which define the path an object takes as
 * it orbits the sun.
 *
 * The equations come from JPL's Solar System Dynamics site:
 * http://ssd.jpl.nasa.gov/?planet_pos
 *
 * The original source for the calculations is based on the approximations described in:
 * Van Flandern T. C., Pulkkinen, K. F. (1979): "Low-Precision Formulae for
 * Planetary Positions", 1979, Astrophysical Journal Supplement Series, Vol. 41,
 * pp. 391-411.
 *
 *
 * @author Kevin Serafini
 * @author Brent Bryan
 */
data class OrbitalElements(
    val distance: Float, // Mean distance (AU)
    val eccentricity: Float, // Eccentricity of orbit
    val inclination: Float, // Inclination of orbit (AngleUtils.RADIANS)
    val ascendingNode: Float, // Longitude of ascending node (AngleUtils.RADIANS)
    val perihelion: Float, // Longitude of perihelion (AngleUtils.RADIANS)
    val meanLongitude: Float // Mean longitude (AngleUtils.RADIANS)
) {
    val anomaly: Float
        get() = calculateTrueAnomaly(meanLongitude - perihelion, eccentricity)

    private val TAG = "OrbitalElements"

    // calculation error

    // compute the true anomaly from mean anomaly using iteration
    // m - mean anomaly in radians
    // e - orbit eccentricity
    // Return value is in radians.
    private fun calculateTrueAnomaly(m: Float, e: Float): Float {
        val eD = e.toDouble()
        val twoPi = 2.0 * PI
        var mNorm = m.toDouble() % twoPi
        if (mNorm > PI) mNorm -= twoPi
        if (mNorm <= -PI) mNorm += twoPi

        // initial approximation of eccentric anomaly in Double
        var e0 = mNorm + eD * sin(mNorm) * (1.0 + eD * cos(mNorm))
        var e1: Double

        var counter = 0
        do {
            e1 = e0
            e0 = e1 - (e1 - eD * sin(e1) - mNorm) / (1.0 - eD * cos(e1))
            if (counter++ > 100) {
                println("$TAG: Failed to converge! Exiting.")
                break
            }
        } while (abs(e0 - e1) > EPSILON_D)

        // convert eccentric anomaly to true anomaly without tan(e0/2) singularity
        val v = atan2(sqrt(1.0 - eD * eD) * sin(e0), cos(e0) - eD)
        return mod2pi(v.toFloat())
    }
}

private const val EPSILON_D = 1.0e-10
