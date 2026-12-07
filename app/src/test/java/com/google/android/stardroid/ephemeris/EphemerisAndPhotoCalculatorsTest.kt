package com.google.android.stardroid.ephemeris

import com.google.android.stardroid.math.LatLong
import com.google.android.stardroid.photo.PhotoCalculators
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class EphemerisAndPhotoCalculatorsTest {

    @Test
    fun sunAndMoonEphemeris_mataroEquinox_computesRiseSetAndTwilights() {
        // Mataró, Spain (41.5381° N, 2.4445° E) on 2026-06-21
        val location = LatLong(41.5381f, 2.4445f)
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            set(2026, Calendar.JUNE, 21, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val noonMillis = cal.timeInMillis
        cal.set(Calendar.HOUR_OF_DAY, 0)
        val dayStartMillis = cal.timeInMillis

        val summary = EphemerisCalculator.calculateDaySummary(noonMillis, dayStartMillis, location)

        assertNotNull(summary.sun.sunriseMillis)
        assertNotNull(summary.sun.sunsetMillis)
        assertNotNull(summary.sun.civilDawnMillis)
        assertNotNull(summary.sun.civilDuskMillis)
        assertTrue(summary.sun.sunriseMillis!! < summary.sun.sunsetMillis!!)
        assertTrue(summary.sun.transitAltitudeDeg > 70.0) // Summer solstice ~ 72 deg at 41.5N
        assertTrue(summary.moon.illuminationPercent in 0.0..100.0)
        assertNotNull(summary.galacticCenter.transitMillis)
    }

    @Test
    fun spotStars_fullFrame24mmF28_computesExpectedNpfAnd500() {
        val res = PhotoCalculators.calculateSpotStars(
            sensor = PhotoCalculators.SensorPreset.FULL_FRAME,
            megapixels = 24.0,
            focalLengthMm = 24.0,
            apertureFNumber = 2.8,
            declinationDeg = 0.0
        )
        // Pixel pitch for 36x24 @ 24MP = sqrt(864 / 24) = 6.0 um
        assertEquals(6.0, res.pixelPitchUm, 0.01)
        // 500 / 24 = 20.83 s
        assertEquals(20.83, res.rule500Seconds, 0.1)
        // NPF = (16.9*2.8 + 0.10*24 + 13.7*6.0) / 24 = (47.32 + 2.4 + 82.2) / 24 = 5.497 s
        assertEquals(5.5, res.npfPinpointSeconds, 0.1)
        assertEquals(11.0, res.npfSlightTrailSeconds, 0.2)
    }

    @Test
    fun fovAndHyperfocal_fullFrame24mmF28_computesExpectedValues() {
        val fov = PhotoCalculators.calculateFov(PhotoCalculators.SensorPreset.FULL_FRAME, 24.0)
        assertEquals(73.74, fov.horizontalDeg, 0.2)
        assertEquals(53.13, fov.verticalDeg, 0.2)

        val dof = PhotoCalculators.calculateHyperfocalAndDof(
            sensor = PhotoCalculators.SensorPreset.FULL_FRAME,
            focalLengthMm = 24.0,
            apertureFNumber = 2.8,
            subjectDistanceMeters = 10.0
        )
        assertTrue(dof.hyperfocalMeters in 6.5..7.5)
        assertTrue(dof.farLimitMeters.isInfinite())
    }

    @Test
    fun ndFilterAndStarTrails_computeExpectedValues() {
        val nd = PhotoCalculators.calculateNdExposure(0.01, 10.0) // 10 stops = 1024x
        assertEquals(10.24, nd, 0.01)

        val trails = PhotoCalculators.calculateStarTrails(totalMinutes = 60.0, shutterSeconds = 10.0)
        assertEquals(360, trails.frameCount)
        assertEquals(15.04, trails.arcDegrees, 0.1)
    }
}
