package com.google.android.stardroid.ephemeris

import com.google.android.stardroid.math.DEGREES_TO_RADIANS_D
import com.google.android.stardroid.math.LatLong
import com.google.android.stardroid.math.RADIANS_TO_DEGREES_D
import com.google.android.stardroid.math.normalizeAngle
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Geodesic, Web-Mercator tile, and terrain horizon math for the 2D PhotoPills-style Planner.
 */
object PlannerMath {

    private const val EARTH_RADIUS_M = 6_378_137.0
    // Standard atmospheric refraction factor (effective Earth radius = 7/6 * R)
    private const val EFFECTIVE_EARTH_RADIUS_M = EARTH_RADIUS_M * (7.0 / 6.0)

    data class GeodesicResult(
        val distanceMeters: Double,
        val bearingDeg: Double
    )

    data class TileCoord(
        val z: Int,
        val x: Int,
        val y: Int,
        val pixelX: Int,
        val pixelY: Int
    )

    data class HorizonProfilePoint(
        val distanceMeters: Double,
        val elevationMeters: Double,
        val apparentAngleDeg: Double
    )

    /**
     * Computes destination point given start [origin], [bearingDeg] (0=N, 90=E), and [distanceMeters].
     */
    fun destinationPoint(origin: LatLong, bearingDeg: Double, distanceMeters: Double): LatLong {
        val lat1 = origin.latitude * DEGREES_TO_RADIANS_D
        val lon1 = origin.longitude * DEGREES_TO_RADIANS_D
        val brng = bearingDeg * DEGREES_TO_RADIANS_D
        val dR = distanceMeters / EARTH_RADIUS_M

        val sinLat2 = sin(lat1) * cos(dR) + cos(lat1) * sin(dR) * cos(brng)
        val lat2 = asin(sinLat2.coerceIn(-1.0, 1.0))
        val lon2 = lon1 + atan2(
            sin(brng) * sin(dR) * cos(lat1),
            cos(dR) - sin(lat1) * sin(lat2)
        )
        return LatLong(
            (lat2 * RADIANS_TO_DEGREES_D).toFloat(),
            (normalizeAngle(lon2 * RADIANS_TO_DEGREES_D + 180.0) - 180.0).toFloat()
        )
    }

    /**
     * Computes Haversine distance (meters) and initial bearing (degrees, 0=N, 90=E) from [from] to [to].
     */
    fun distanceAndBearing(from: LatLong, to: LatLong): GeodesicResult {
        val lat1 = from.latitude * DEGREES_TO_RADIANS_D
        val lon1 = from.longitude * DEGREES_TO_RADIANS_D
        val lat2 = to.latitude * DEGREES_TO_RADIANS_D
        val lon2 = to.longitude * DEGREES_TO_RADIANS_D

        val dLat = lat2 - lat1
        val dLon = lon2 - lon1
        val a = sin(dLat / 2.0).pow(2) + cos(lat1) * cos(lat2) * sin(dLon / 2.0).pow(2)
        val c = 2.0 * atan2(sqrt(a), sqrt((1.0 - a).coerceAtLeast(0.0)))
        val dist = EARTH_RADIUS_M * c

        val y = sin(dLon) * cos(lat2)
        val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(dLon)
        val bearing = normalizeAngle(atan2(y, x) * RADIANS_TO_DEGREES_D)

        return GeodesicResult(distanceMeters = dist, bearingDeg = bearing)
    }

    /**
     * Converts [lat], [lon] to Web Mercator XYZ tile and 256x256 pixel coordinates at zoom [z].
     */
    fun latLonToTilePixel(lat: Double, lon: Double, z: Int): TileCoord {
        val n = (1 shl z).toDouble()
        val xFloat = ((lon + 180.0) / 360.0) * n
        val latRad = lat.coerceIn(-85.0511, 85.0511) * DEGREES_TO_RADIANS_D
        val yFloat = (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0 * n

        val tileX = xFloat.toInt().coerceIn(0, (1 shl z) - 1)
        val tileY = yFloat.toInt().coerceIn(0, (1 shl z) - 1)
        val px = ((xFloat - tileX) * 256.0).toInt().coerceIn(0, 255)
        val py = ((yFloat - tileY) * 256.0).toInt().coerceIn(0, 255)
        return TileCoord(z, tileX, tileY, px, py)
    }

    /**
     * Decodes Mapzen/AWS Terrarium RGB pixel values into elevation in meters.
     */
    fun decodeTerrariumElevationMeters(r: Int, g: Int, b: Int): Double {
        return (r * 256.0 + g + b / 256.0) - 32768.0
    }

    /**
     * Computes apparent elevation angle (degrees) from observer at [observerElevM]
     * to a terrain point at [targetElevM] and [distanceM], accounting for Earth curvature
     * and standard atmospheric refraction.
     */
    fun apparentElevationAngleDeg(
        observerElevM: Double,
        targetElevM: Double,
        distanceM: Double
    ): Double {
        if (distanceM <= 1.0) return 0.0
        val curvatureAndRefractionDrop = (distanceM * distanceM) / (2.0 * EFFECTIVE_EARTH_RADIUS_M)
        val effectiveDeltaH = (targetElevM - observerElevM) - curvatureAndRefractionDrop
        return atan2(effectiveDeltaH, distanceM) * RADIANS_TO_DEGREES_D
    }
}
