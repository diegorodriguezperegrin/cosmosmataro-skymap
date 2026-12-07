package com.google.android.stardroid.ephemeris

import com.google.android.stardroid.math.Vector3
import com.google.android.stardroid.math.julianCenturiesTT
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * ELP-2000/82 Lunar Theory (Full Meeus Ch. 47 periodic series: 60 L, 60 B, 60 R terms).
 * Calculates Geocentric Ecliptic Coordinates of the Moon referred to the Mean Equinox of Date.
 * Source: Jean Meeus, Astronomical Algorithms (2nd ed.), Chapter 47, Tables 47.A and 47.B.
 */
object ELP2000LunarTheory {

    private const val DEG_TO_RAD = PI / 180.0
    private const val AU_KM = 149597870.700

    private fun to2Pi(angleRad: Double): Double {
        var a = angleRad % (2.0 * PI)
        if (a < 0.0) a += 2.0 * PI
        return a
    }

    data class LunarEclipticSpherical(
        val longitudeDeg: Double,
        val latitudeDeg: Double,
        val distanceKm: Double
    )

    /**
     * Computes geocentric ecliptic spherical coordinates (lambda deg, beta deg, distance km)
     * referred to the Mean Equinox of Date for a given Julian Century in TT [t].
     */
    fun getGeocentricSphericalTT(t: Double): LunarEclipticSpherical {
        val t2 = t * t
        val t3 = t2 * t
        val t4 = t2 * t2

        // Fundamental arguments (degrees -> normalized radians)
        val lpDeg = 218.3164477 + 481267.88123421 * t - 0.0015786 * t2 +
            t3 / 538841.0 - t4 / 65194000.0
        val dDeg = 297.8501921 + 445267.1114034 * t - 0.0018819 * t2 +
            t3 / 545868.0 - t4 / 113065000.0
        val mDeg = 357.5291092 + 35999.0502909 * t - 0.0001536 * t2 +
            t3 / 24490000.0
        val mpDeg = 134.9633964 + 477198.8675055 * t + 0.0087414 * t2 +
            t3 / 69699.0 - t4 / 14712000.0
        val fDeg = 93.2720950 + 483202.0175273 * t - 0.0036539 * t2 -
            t3 / 3526000.0 + t4 / 863310000.0

        val lp = to2Pi(lpDeg * DEG_TO_RAD)
        val d = to2Pi(dDeg * DEG_TO_RAD)
        val m = to2Pi(mDeg * DEG_TO_RAD)
        val mp = to2Pi(mpDeg * DEG_TO_RAD)
        val f = to2Pi(fDeg * DEG_TO_RAD)

        // Additional arguments for planetary perturbations & Earth flattening
        val a1 = to2Pi((119.75 + 131.849 * t) * DEG_TO_RAD)
        val a2 = to2Pi((53.09 + 479264.290 * t) * DEG_TO_RAD)
        val a3 = to2Pi((313.45 + 481266.484 * t) * DEG_TO_RAD)

        // Eccentricity factor E
        val e = 1.0 - 0.002516 * t - 0.0000074 * t2
        val e2 = e * e

        var sigmaL = 0.0
        var sigmaR = 0.0
        for (i in LR_ARGS.indices) {
            val arg = LR_ARGS[i]
            val iD = arg[0]
            val iM = arg[1]
            val iMp = arg[2]
            val iF = arg[3]
            val theta = iD * d + iM * m + iMp * mp + iF * f
            val factor = when (kotlin.math.abs(iM)) {
                1 -> e
                2 -> e2
                else -> 1.0
            }
            val lCoeff = L_COEFFS[i]
            if (lCoeff != 0.0) {
                sigmaL += lCoeff * factor * sin(theta)
            }
            val rCoeff = R_COEFFS[i]
            if (rCoeff != 0.0) {
                sigmaR += rCoeff * factor * cos(theta)
            }
        }

        // Additive terms to Sigma L (millionths of degree)
        sigmaL += 3958.0 * sin(a1) +
            1962.0 * sin(lp - f) +
            318.0 * sin(a2)

        var sigmaB = 0.0
        for (i in B_ARGS.indices) {
            val arg = B_ARGS[i]
            val iD = arg[0]
            val iM = arg[1]
            val iMp = arg[2]
            val iF = arg[3]
            val theta = iD * d + iM * m + iMp * mp + iF * f
            val factor = when (kotlin.math.abs(iM)) {
                1 -> e
                2 -> e2
                else -> 1.0
            }
            sigmaB += B_COEFFS[i] * factor * sin(theta)
        }

        // Additive terms to Sigma B (millionths of degree)
        sigmaB += -2235.0 * sin(lp) +
            382.0 * sin(a3) +
            175.0 * sin(a1 - f) +
            175.0 * sin(a1 + f) +
            127.0 * sin(lp - mp) -
            115.0 * sin(lp + mp)

        val lambdaDeg = ((lpDeg + sigmaL / 1_000_000.0) % 360.0 + 360.0) % 360.0
        val betaDeg = sigmaB / 1_000_000.0
        val distanceKm = 385000.56 + sigmaR / 1000.0

        return LunarEclipticSpherical(
            longitudeDeg = lambdaDeg,
            latitudeDeg = betaDeg,
            distanceKm = distanceKm
        )
    }

    /**
     * Computes geocentric ecliptic spherical coordinates for a UTC timestamp [date].
     */
    fun getGeocentricSpherical(date: Long): LunarEclipticSpherical {
        return getGeocentricSphericalTT(julianCenturiesTT(date))
    }

    /**
     * Returns Geocentric Ecliptic Rectangular Coordinates (X, Y, Z) in AU
     * referred to the Mean Equinox of Date.
     */
    fun getGeocentricCoordinates(date: Long): Vector3 {
        val sph = getGeocentricSpherical(date)
        val lambda = sph.longitudeDeg * DEG_TO_RAD
        val beta = sph.latitudeDeg * DEG_TO_RAD
        val deltaAU = sph.distanceKm / AU_KM

        val x = deltaAU * cos(beta) * cos(lambda)
        val y = deltaAU * cos(beta) * sin(lambda)
        val z = deltaAU * sin(beta)
        return Vector3(x.toFloat(), y.toFloat(), z.toFloat())
    }

    /**
     * Returns the geocentric distance to the Moon in kilometers (Meeus Ch. 47).
     */
    fun getGeocentricDistanceKm(date: Long): Double {
        return getGeocentricSpherical(date).distanceKm
    }

    // Table 47.A: Periodic terms for Longitude (Sigma l, 10^-6 deg, Sine)
    // and Distance (Sigma r, meters, Cosine). Format: {D, M, M', F}
    private val LR_ARGS = arrayOf(
        intArrayOf(0, 0, 1, 0),
        intArrayOf(2, 0, -1, 0),
        intArrayOf(2, 0, 0, 0),
        intArrayOf(0, 0, 2, 0),
        intArrayOf(0, 1, 0, 0),
        intArrayOf(0, 0, 0, 2),
        intArrayOf(2, 0, -2, 0),
        intArrayOf(2, -1, -1, 0),
        intArrayOf(2, 0, 1, 0),
        intArrayOf(2, -1, 0, 0),
        intArrayOf(0, 1, -1, 0),
        intArrayOf(1, 0, 0, 0),
        intArrayOf(0, 1, 1, 0),
        intArrayOf(2, 0, 0, -2),
        intArrayOf(0, 0, 1, 2),
        intArrayOf(0, 0, 1, -2),
        intArrayOf(4, 0, -1, 0),
        intArrayOf(0, 0, 3, 0),
        intArrayOf(4, 0, -2, 0),
        intArrayOf(2, 1, -1, 0),
        intArrayOf(2, 1, 0, 0),
        intArrayOf(1, 0, -1, 0),
        intArrayOf(1, 1, 0, 0),
        intArrayOf(2, -1, 1, 0),
        intArrayOf(2, 0, 2, 0),
        intArrayOf(4, 0, 0, 0),
        intArrayOf(2, 0, -3, 0),
        intArrayOf(0, 1, -2, 0),
        intArrayOf(2, 0, -1, 2),
        intArrayOf(2, -1, -2, 0),
        intArrayOf(1, 0, 1, 0),
        intArrayOf(2, -2, 0, 0),
        intArrayOf(0, 1, 2, 0),
        intArrayOf(0, 2, 0, 0),
        intArrayOf(2, -2, -1, 0),
        intArrayOf(2, 0, 1, -2),
        intArrayOf(2, 0, 0, 2),
        intArrayOf(4, -1, -1, 0),
        intArrayOf(0, 0, 2, 2),
        intArrayOf(3, 0, -1, 0),
        intArrayOf(2, 1, 1, 0),
        intArrayOf(4, -1, -2, 0),
        intArrayOf(0, 2, -1, 0),
        intArrayOf(2, 2, -1, 0),
        intArrayOf(2, 1, -2, 0),
        intArrayOf(2, -1, 0, -2),
        intArrayOf(4, 0, 1, 0),
        intArrayOf(0, 0, 4, 0),
        intArrayOf(4, -1, 0, 0),
        intArrayOf(1, 0, -2, 0),
        intArrayOf(2, 1, 0, -2),
        intArrayOf(0, 0, 2, -2),
        intArrayOf(1, 1, 1, 0),
        intArrayOf(3, 0, -2, 0),
        intArrayOf(4, 0, -3, 0),
        intArrayOf(2, -1, 2, 0),
        intArrayOf(0, 2, 1, 0),
        intArrayOf(1, 1, -1, 0),
        intArrayOf(2, 0, 3, 0),
        intArrayOf(2, 0, -1, -2)
    )

    private val L_COEFFS = doubleArrayOf(
        6288774.0, 1274027.0, 658314.0, 213618.0, -185116.0, -114332.0,
        58793.0, 57066.0, 53322.0, 45758.0, -40923.0, -34720.0,
        -30383.0, 15327.0, -12528.0, 10980.0, 10675.0, 10034.0,
        8548.0, -7888.0, -6766.0, -5163.0, 4987.0, 4036.0,
        3994.0, 3861.0, 3665.0, -2689.0, -2602.0, 2390.0,
        -2348.0, 2236.0, -2120.0, -2069.0, 2048.0, -1773.0,
        -1595.0, 1215.0, -1110.0, -892.0, -810.0, 759.0,
        -713.0, -700.0, 691.0, 596.0, 549.0, 537.0,
        520.0, -487.0, -399.0, -381.0, 351.0, -340.0,
        330.0, 327.0, -323.0, 299.0, 294.0, 0.0
    )

    private val R_COEFFS = doubleArrayOf(
        -20905355.0, -3699111.0, -2955968.0, -569925.0, 48888.0, -3149.0,
        246158.0, -152138.0, -170733.0, -204586.0, -129620.0, 108743.0,
        104755.0, 10321.0, 0.0, 79661.0, -34782.0, -23210.0,
        -21636.0, 24208.0, 30824.0, -8379.0, -16675.0, -12831.0,
        -10445.0, -11650.0, 14403.0, -7003.0, 0.0, 10056.0,
        6322.0, -9884.0, 5751.0, 0.0, -4950.0, 4130.0,
        0.0, -3958.0, 0.0, 3258.0, 2616.0, -1897.0,
        -2117.0, 2354.0, 0.0, 0.0, -1423.0, -1117.0,
        -1571.0, -1739.0, 0.0, -4421.0, 0.0, 0.0,
        0.0, 0.0, 1165.0, 0.0, 0.0, 8752.0
    )

    // Table 47.B: Periodic terms for Latitude (Sigma b, 10^-6 deg, Sine). Format: {D, M, M', F}
    private val B_ARGS = arrayOf(
        intArrayOf(0, 0, 0, 1),
        intArrayOf(0, 0, 1, 1),
        intArrayOf(0, 0, 1, -1),
        intArrayOf(2, 0, 0, -1),
        intArrayOf(2, 0, -1, 1),
        intArrayOf(2, 0, -1, -1),
        intArrayOf(2, 0, 0, 1),
        intArrayOf(0, 0, 2, 1),
        intArrayOf(2, 0, 1, -1),
        intArrayOf(0, 0, 2, -1),
        intArrayOf(2, -1, 0, -1),
        intArrayOf(2, 0, -2, -1),
        intArrayOf(2, 0, 1, 1),
        intArrayOf(2, 1, 0, -1),
        intArrayOf(2, -1, -1, 1),
        intArrayOf(2, -1, 0, 1),
        intArrayOf(2, -1, -1, -1),
        intArrayOf(0, 1, -1, -1),
        intArrayOf(4, 0, -1, -1),
        intArrayOf(0, 1, 0, 1),
        intArrayOf(0, 0, 0, 3),
        intArrayOf(0, 1, -1, 1),
        intArrayOf(1, 0, 0, 1),
        intArrayOf(0, 1, 1, 1),
        intArrayOf(0, 1, 1, -1),
        intArrayOf(0, 1, 0, -1),
        intArrayOf(1, 0, 0, -1),
        intArrayOf(0, 0, 3, 1),
        intArrayOf(4, 0, 0, -1),
        intArrayOf(4, 0, -1, 1),
        intArrayOf(0, 0, 1, -3),
        intArrayOf(4, 0, -2, 1),
        intArrayOf(2, 0, 0, -3),
        intArrayOf(2, 0, 2, -1),
        intArrayOf(2, -1, 1, -1),
        intArrayOf(2, 0, -2, 1),
        intArrayOf(0, 0, 3, -1),
        intArrayOf(2, 0, 2, 1),
        intArrayOf(2, 0, -3, -1),
        intArrayOf(2, 1, -1, 1),
        intArrayOf(2, 1, 0, 1),
        intArrayOf(4, 0, 0, 1),
        intArrayOf(2, -1, 1, 1),
        intArrayOf(2, -2, 0, -1),
        intArrayOf(0, 0, 1, 3),
        intArrayOf(2, 1, 1, -1),
        intArrayOf(1, 1, 0, -1),
        intArrayOf(1, 1, 0, 1),
        intArrayOf(0, 1, -2, -1),
        intArrayOf(2, 1, -1, -1),
        intArrayOf(1, 0, 1, 1),
        intArrayOf(2, -1, -2, -1),
        intArrayOf(0, 1, 2, 1),
        intArrayOf(4, 0, -2, -1),
        intArrayOf(4, -1, -1, -1),
        intArrayOf(1, 0, 1, -1),
        intArrayOf(4, 0, 1, -1),
        intArrayOf(1, 0, -1, -1),
        intArrayOf(4, -1, 0, -1),
        intArrayOf(2, -2, 0, 1)
    )

    private val B_COEFFS = doubleArrayOf(
        5128122.0, 280602.0, 277693.0, 173237.0, 55413.0, 46271.0,
        32573.0, 17198.0, 9266.0, 8822.0, 8216.0, 4324.0,
        4200.0, -3359.0, 2463.0, 2211.0, 2065.0, -1870.0,
        1828.0, -1794.0, -1749.0, -1565.0, -1491.0, -1475.0,
        -1410.0, -1344.0, -1335.0, 1107.0, 1021.0, 833.0,
        777.0, 671.0, 607.0, 596.0, 491.0, -451.0,
        439.0, 422.0, 421.0, -366.0, -351.0, 331.0,
        315.0, 302.0, -283.0, -229.0, 223.0, 223.0,
        -220.0, -220.0, -185.0, 181.0, -177.0, 176.0,
        166.0, -164.0, 132.0, -119.0, 115.0, 107.0
    )
}
