package com.google.android.stardroid.photo

import com.google.android.stardroid.math.DEGREES_TO_RADIANS
import com.google.android.stardroid.math.RADIANS_TO_DEGREES
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Pure-Kotlin astrophotography and landscape photography calculators
 * (Spot Stars NPF/500, Star Trails, Hyperfocal/DoF, Field of View, ND Exposure).
 */
object PhotoCalculators {

    enum class SensorPreset(
        val label: String,
        val widthMm: Double,
        val heightMm: Double,
        val cropFactor: Double,
        val defaultMegapixels: Double
    ) {
        FULL_FRAME("Full Frame (36×24mm)", 36.0, 24.0, 1.0, 24.0),
        APSC_NIKON_SONY("APS-C (23.5×15.6mm)", 23.5, 15.6, 1.5, 24.0),
        APSC_CANON("APS-C Canon (22.3×14.9mm)", 22.3, 14.9, 1.6, 24.0),
        MICRO_FOUR_THIRDS("Micro 4/3 (17.3×13mm)", 17.3, 13.0, 2.0, 20.0),
        ONE_INCH("1\" (13.2×8.8mm)", 13.2, 8.8, 2.7, 20.0),
        SMARTPHONE("Smartphone (1/1.3\")", 9.6, 7.2, 3.6, 12.0);

        val diagonalMm: Double
            get() = sqrt(widthMm * widthMm + heightMm * heightMm)

        val circleOfConfusionMm: Double
            get() = diagonalMm / 1500.0
    }

    data class SpotStarsResult(
        val npfPinpointSeconds: Double,
        val npfSlightTrailSeconds: Double,
        val rule500Seconds: Double,
        val pixelPitchUm: Double
    )

    data class StarTrailsResult(
        val totalDurationSeconds: Double,
        val arcDegrees: Double,
        val frameCount: Int,
        val timelapseDurationSeconds30fps: Double
    )

    data class DofResult(
        val hyperfocalMeters: Double,
        val nearLimitMeters: Double,
        val farLimitMeters: Double, // Double.POSITIVE_INFINITY if infinite
        val totalDofMeters: Double
    )

    data class FovResult(
        val horizontalDeg: Double,
        val verticalDeg: Double,
        val diagonalDeg: Double
    )

    fun calculatePixelPitchUm(sensor: SensorPreset, megapixels: Double): Double {
        val safeMp = megapixels.coerceAtLeast(1.0)
        return sqrt((sensor.widthMm * sensor.heightMm) / safeMp)
    }

    /**
     * Computes Spot Stars exposure limits using the NPF rule (k=1 pinpoint, k=2 slight trail)
     * and the classic 500 rule.
     */
    fun calculateSpotStars(
        sensor: SensorPreset,
        megapixels: Double,
        focalLengthMm: Double,
        apertureFNumber: Double,
        declinationDeg: Double = 0.0
    ): SpotStarsResult {
        val f = focalLengthMm.coerceAtLeast(1.0)
        val n = apertureFNumber.coerceAtLeast(0.7)
        val p = calculatePixelPitchUm(sensor, megapixels)
        val cosDec = cos(declinationDeg.coerceIn(-89.0, 89.0) * DEGREES_TO_RADIANS).coerceAtLeast(0.05)

        val npfPinpoint = (16.9 * n + 0.10 * f + 13.7 * p) / (f * cosDec)
        val npfSlight = npfPinpoint * 2.0
        val rule500 = 500.0 / (f * sensor.cropFactor)

        return SpotStarsResult(
            npfPinpointSeconds = npfPinpoint,
            npfSlightTrailSeconds = npfSlight,
            rule500Seconds = rule500,
            pixelPitchUm = p
        )
    }

    /**
     * Computes Star Trails arc angle (sidereal day = 86164.09 s) and frame count.
     */
    fun calculateStarTrails(
        totalMinutes: Double,
        shutterSeconds: Double
    ): StarTrailsResult {
        val totalSec = (totalMinutes * 60.0).coerceAtLeast(1.0)
        val shutter = shutterSeconds.coerceAtLeast(0.1)
        val arcDeg = (totalSec / 86164.09) * 360.0
        val frames = (totalSec / shutter).toInt().coerceAtLeast(1)
        return StarTrailsResult(
            totalDurationSeconds = totalSec,
            arcDegrees = arcDeg,
            frameCount = frames,
            timelapseDurationSeconds30fps = frames / 30.0
        )
    }

    /**
     * Computes Hyperfocal distance and Depth of Field limits in meters.
     */
    fun calculateHyperfocalAndDof(
        sensor: SensorPreset,
        focalLengthMm: Double,
        apertureFNumber: Double,
        subjectDistanceMeters: Double
    ): DofResult {
        val f = focalLengthMm.coerceAtLeast(1.0)
        val n = apertureFNumber.coerceAtLeast(0.7)
        val coc = sensor.circleOfConfusionMm
        val dMm = (subjectDistanceMeters * 1000.0).coerceAtLeast(f + 1.0)

        val hyperfocalMm = (f * f) / (n * coc) + f
        val nearMm = (hyperfocalMm * dMm) / (hyperfocalMm + (dMm - f))
        val farMm = if (dMm >= hyperfocalMm) {
            Double.POSITIVE_INFINITY
        } else {
            (hyperfocalMm * dMm) / (hyperfocalMm - (dMm - f))
        }
        val totalDofM = if (farMm.isInfinite()) {
            Double.POSITIVE_INFINITY
        } else {
            (farMm - nearMm) / 1000.0
        }

        return DofResult(
            hyperfocalMeters = hyperfocalMm / 1000.0,
            nearLimitMeters = nearMm / 1000.0,
            farLimitMeters = if (farMm.isInfinite()) Double.POSITIVE_INFINITY else farMm / 1000.0,
            totalDofMeters = totalDofM
        )
    }

    /**
     * Computes horizontal, vertical, and diagonal Field of View in degrees.
     */
    fun calculateFov(sensor: SensorPreset, focalLengthMm: Double): FovResult {
        val f = focalLengthMm.coerceAtLeast(1.0)
        val hFov = 2.0 * atan(sensor.widthMm / (2.0 * f)) * RADIANS_TO_DEGREES
        val vFov = 2.0 * atan(sensor.heightMm / (2.0 * f)) * RADIANS_TO_DEGREES
        val dFov = 2.0 * atan(sensor.diagonalMm / (2.0 * f)) * RADIANS_TO_DEGREES
        return FovResult(
            horizontalDeg = hFov,
            verticalDeg = vFov,
            diagonalDeg = dFov
        )
    }

    /**
     * Computes equivalent exposure in seconds with an ND filter of [ndStops] stops.
     */
    fun calculateNdExposure(baseExposureSeconds: Double, ndStops: Double): Double {
        return baseExposureSeconds.coerceAtLeast(0.0001) * 2.0.pow(ndStops.coerceAtLeast(0.0))
    }
}
