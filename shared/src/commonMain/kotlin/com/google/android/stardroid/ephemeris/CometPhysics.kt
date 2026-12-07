package com.google.android.stardroid.ephemeris

import com.google.android.stardroid.math.Vector3
import com.google.android.stardroid.math.DEGREES_TO_RADIANS_D
import kotlin.math.*

/**
 * Physics engine for calculating cometary positions.
 * Handles Elliptical, Parabolic, and Hyperbolic orbits.
 */
object CometPhysics {
    // Gravitational Constant * Mass of Sun
    // k = 0.01720209895 (Gaussian constant)
    // Mean Motion n (rad/day) or computed from q.
    private const val K_GAUSS_RAD = 0.01720209895

    /**
     * Calculates the Heliocentric Ecliptic Coordinates of a comet.
     *
     * @param perihelionDistanceAU (q) Perihelion distance in AU
     * @param eccentricity (e) Orbital eccentricity
     * @param inclinationDeg (i) Inclination in degrees
     * @param ascendingNodeDeg (Omega) Longitude of Ascending Node in degrees
     * @param argPerihelionDeg (w) Argument of Perihelion in degrees
     * @param timeOfPerihelion (Tp) Date of perihelion passage
     * @param targetDate Date to compute position for
     * @return Vector3 Position in Heliocentric Ecliptic Coordinates (AU)
     */
    fun getHeliocentricCoordinates(
        perihelionDistanceAU: Double,
        eccentricity: Double,
        inclinationDeg: Double,
        ascendingNodeDeg: Double,
        argPerihelionDeg: Double,
        timeOfPerihelion: Long,
        targetDate: Long
    ): Vector3 {
        // 1. Calculate time difference in days
        val daysSincePerihelion = (targetDate - timeOfPerihelion) / 86400000.0

        // 2. Solve for True Anomaly (v) and Radius (r)
        val (v, r) = solveOrbit(perihelionDistanceAU, eccentricity, daysSincePerihelion)

        // 3. Convert orbit plane coordinates to ecliptic coordinates
        // Using standard orbital elements transformation:
        // x = r * (cos(Omega) * cos(w+v) - sin(Omega) * sin(w+v) * cos(i))
        // y = r * (sin(Omega) * cos(w+v) + cos(Omega) * sin(w+v) * cos(i))
        // z = r * (sin(w+v) * sin(i))

        val iRad = inclinationDeg * DEGREES_TO_RADIANS_D
        val nodeRad = ascendingNodeDeg * DEGREES_TO_RADIANS_D
        val wRad = argPerihelionDeg * DEGREES_TO_RADIANS_D
        
        // Argument of Latitude u = w + v
        val u = wRad + v

        val cosU = cos(u)
        val sinU = sin(u)
        val cosNode = cos(nodeRad)
        val sinNode = sin(nodeRad)
        val cosI = cos(iRad)
        val sinI = sin(iRad)

        val x = r * (cosNode * cosU - sinNode * sinU * cosI)
        val y = r * (sinNode * cosU + cosNode * sinU * cosI)
        val z = r * (sinU * sinI)

        return Vector3(x.toFloat(), y.toFloat(), z.toFloat())
    }

    /**
     * Solves the orbital equation for a given time.
     * Returns Pair(True Anomaly in radians, Radius in AU).
     */
    private fun solveOrbit(q: Double, e: Double, dt: Double): Pair<Double, Double> {
        // Accuracy threshold
        val epsilon = 1.0e-8

        // Handle Parabolic Case (e approx 1.0)
        // Barker's Equation: M = n * dt = 1/2 * (tan(v/2) + 1/3 * tan(v/2)^3)
        if (abs(e - 1.0) < 1.0e-4) {
            val k = K_GAUSS_RAD
            val mp = k * dt * sqrt(1.0 / (2.0 * q.pow(3)))
            
            // Solve 3M = 3s + s^3 for s = tan(v/2)
            val w = 1.5 * mp
            val u = cbrt(abs(w) + sqrt(w * w + 1.0))
            val s = sign(w) * (u - 1.0 / u)
            
            val v = 2.0 * atan(s)
            val r = q * (1.0 + s * s)
            return Pair(v, r)
        }

        if (e < 1.0) {
            // Elliptical
            // Mean Motion n = k / a^1.5
            // a = q / (1 - e)
            val a = q / (1.0 - e)
            val n = K_GAUSS_RAD / a.pow(1.5)
            val m = n * dt // Mean Anomaly

            // Normalize m to (-PI, PI] for numerical stability
            var mNorm = m % (2.0 * PI)
            if (mNorm > PI) mNorm -= 2.0 * PI
            if (mNorm <= -PI) mNorm += 2.0 * PI
            if (mNorm == 0.0) return Pair(0.0, q)

            // Kepler's Equation: M = E - e * sin(E)
            var e0 = if (e > 0.8) {
                if (mNorm < 0.0) -PI else PI
            } else {
                mNorm
            }
            
            var e1 = 0.0
            var iter = 0
            do {
                val f = e0 - e * sin(e0) - mNorm
                val fPrime = 1.0 - e * cos(e0)
                e1 = e0 - f / fPrime
                val delta = abs(e1 - e0)
                e0 = e1
                iter++
            } while (delta > epsilon && iter < 100)

            // True Anomaly v using atan2 for full quadrant stability and avoiding tan(E/2) singularity
            // sin(v) = sqrt(1 - e^2) * sin(E) / (1 - e * cos(E))
            // cos(v) = (cos(E) - e) / (1 - e * cos(E))
            val sinV = sqrt(1.0 - e * e) * sin(e0)
            val cosV = cos(e0) - e
            val v = atan2(sinV, cosV)
            val r = a * (1.0 - e * cos(e0))
            return Pair(v, r)

        } else {
            // Hyperbolic (e > 1.0)
            val a = q / (1.0 - e) // Negative
            val absA = abs(a)
            val n = K_GAUSS_RAD / absA.pow(1.5)
            val m = n * dt // Mean Anomaly

            // Hyperbolic Kepler: M = e * sinh(H) - H
            var h0 = if (m == 0.0) 0.0 else sign(m) * ln(2.0 * abs(m) / e + 1.8)
            
            var h1 = 0.0
            var iter = 0
            do {
                val f = e * sinh(h0) - h0 - m
                val fPrime = e * cosh(h0) - 1.0
                h1 = h0 - f / fPrime
                val delta = abs(h1 - h0)
                h0 = h1
                iter++
            } while (delta > epsilon && iter < 100)

            // True Anomaly v
            val v = 2.0 * atan(sqrt((e + 1.0) / (e - 1.0)) * tanh(h0 / 2.0))
            val r = absA * (e * cosh(h0) - 1.0)
            return Pair(v, r)
        }
    }
}
