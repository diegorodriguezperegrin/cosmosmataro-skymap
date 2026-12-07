package com.google.android.stardroid.ephemeris

import com.google.android.stardroid.math.LatLong
import com.google.android.stardroid.math.RADIANS_TO_DEGREES_D
import com.google.android.stardroid.math.RaDec
import com.google.android.stardroid.math.clockTimeFromHrs
import com.google.android.stardroid.math.convertToEquatorialCoordinates
import com.google.android.stardroid.math.getDecOfUnitGeocentricVector
import com.google.android.stardroid.math.getRaOfUnitGeocentricVector
import com.google.android.stardroid.math.normalizeAngle
import com.google.android.stardroid.space.Moon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.Date
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.sqrt

class EphemerisVerificationTest {

    private fun utcMillis(year: Int, month: Int, day: Int, hour: Int = 12): Long {
        return Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            set(year, month, day, hour, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    @Test
    fun cometPhysics_parabolicEllipticalHyperbolic_areStableAndAccurate() {
        val tp = utcMillis(2026, Calendar.JANUARY, 1, 0)

        // 1. Parabolic: e = 1.0, q = 1.0, s = 1 => nu = 90 deg, r = 2.0 AU
        // Barker's equation: mp = k * dt / sqrt(2 * q^3) = s + s^3 / 3 = 4/3 for s = 1
        val k = 0.01720209895
        val dtForS1 = (4.0 / 3.0) / (k / sqrt(2.0))
        val targetParabolic = tp + (dtForS1 * 86400000.0).toLong()
        val pVec = CometPhysics.getHeliocentricCoordinates(
            perihelionDistanceAU = 1.0,
            eccentricity = 1.0,
            inclinationDeg = 0.0,
            ascendingNodeDeg = 0.0,
            argPerihelionDeg = 0.0,
            timeOfPerihelion = tp,
            targetDate = targetParabolic
        )
        val rParabolic = sqrt(pVec.x * pVec.x + pVec.y * pVec.y + pVec.z * pVec.z)
        assertEquals(2.0, rParabolic.toDouble(), 1e-3)
        assertEquals(0.0, pVec.x.toDouble(), 1e-3)
        assertEquals(2.0, pVec.y.toDouble(), 1e-3)

        // 2. Elliptical: e = 0.967 (Halley-like)
        val eAtPeri = CometPhysics.getHeliocentricCoordinates(0.586, 0.967, 162.3, 58.4, 111.3, tp, tp)
        val rPeri = sqrt(eAtPeri.x * eAtPeri.x + eAtPeri.y * eAtPeri.y + eAtPeri.z * eAtPeri.z)
        assertEquals(0.586, rPeri.toDouble(), 1e-3)

        val eLater = CometPhysics.getHeliocentricCoordinates(0.586, 0.967, 162.3, 58.4, 111.3, tp, tp + 365L * 86400000L)
        assertFalse(eLater.x.isNaN() || eLater.y.isNaN() || eLater.z.isNaN())
        assertTrue(eLater.length > 0.586f)

        // 3. Hyperbolic: e = 1.5 with very large dt (no sinh/cosh overflow)
        val hFar = CometPhysics.getHeliocentricCoordinates(
            perihelionDistanceAU = 1.2,
            eccentricity = 1.5,
            inclinationDeg = 45.0,
            ascendingNodeDeg = 100.0,
            argPerihelionDeg = 200.0,
            timeOfPerihelion = tp,
            targetDate = tp + 50_000L * 86400000L
        )
        assertFalse(hFar.x.isNaN() || hFar.y.isNaN() || hFar.z.isNaN())
        assertFalse(hFar.x.isInfinite() || hFar.y.isInfinite() || hFar.z.isInfinite())
        assertTrue(hFar.length > 1.2f)
    }

    @Test
    fun elp2000LunarTheory_j2000And2026_validLatitudeAndDistance() {
        val j2000 = utcMillis(2000, Calendar.JANUARY, 1, 12)
        val epoch2026 = utcMillis(2026, Calendar.DECEMBER, 5, 12)

        for (t in listOf(j2000, epoch2026)) {
            val moonEcl = ELP2000LunarTheory.getGeocentricCoordinates(t)
            val distKm = ELP2000LunarTheory.getGeocentricDistanceKm(t)
            assertTrue("Distance out of range: $distKm", distKm in 356_000.0..407_000.0)

            val r = sqrt((moonEcl.x * moonEcl.x + moonEcl.y * moonEcl.y + moonEcl.z * moonEcl.z).toDouble())
            val betaDeg = asin((moonEcl.z / r).coerceIn(-1.0, 1.0)) * RADIANS_TO_DEGREES_D
            assertTrue("Lunar ecliptic latitude out of range: $betaDeg", kotlin.math.abs(betaDeg) <= 5.4)

            val moonRaDec = EphemerisCalculator.getMoonRaDec(t)
            assertFalse(moonRaDec.ra.isNaN() || moonRaDec.dec.isNaN())
        }
    }

    @Test
    fun elp2000LunarTheory_meeusExample47a_matchesReferenceWithinArcseconds() {
        // Jean Meeus, Astronomical Algorithms (2nd ed.), Example 47.a: 1992 April 12, 0h TD (JDE 2448724.5)
        val t = (2448724.5 - 2451545.0) / 36525.0
        val sph = ELP2000LunarTheory.getGeocentricSphericalTT(t)
        assertEquals(133.162655, sph.longitudeDeg, 0.0005)
        assertEquals(-3.229126, sph.latitudeDeg, 0.0005)
        assertEquals(368409.7, sph.distanceKm, 0.2)

        // Topocentric Moon at Mataro produces valid finite horizontal coordinates
        val epoch2026 = utcMillis(2026, Calendar.DECEMBER, 7, 18)
        val mataro = LatLong(41.5381f, 2.4445f)
        val moonHoriz = EphemerisCalculator.getMoonHorizontal(epoch2026, mataro)
        assertFalse(moonHoriz.azimuthDeg.isNaN() || moonHoriz.altitudeDeg.isNaN())
        assertTrue(moonHoriz.azimuthDeg in 0.0..360.0)
        assertTrue(moonHoriz.altitudeDeg in -90.0..90.0)
    }

    @Test
    fun solarSystemBody_j2000And2026_sunMercuryMarsJupiter() {
        val j2000 = utcMillis(2000, Calendar.JANUARY, 1, 12)
        val epoch2026 = utcMillis(2026, Calendar.DECEMBER, 5, 12)

        // Sun at J2000: RA ~ 281.28 deg, Dec ~ -23.02 deg (JPL Horizons)
        val sunJ2000 = EphemerisCalculator.getSunRaDec(j2000)
        assertEquals(281.28, sunJ2000.ra.toDouble(), 0.05)
        assertEquals(-23.02, sunJ2000.dec.toDouble(), 0.05)

        val sun2026 = EphemerisCalculator.getSunRaDec(epoch2026)
        assertFalse(sun2026.ra.isNaN() || sun2026.dec.isNaN())

        // Planets heliocentric distances & geocentric RA/Dec sanity checks
        val ranges = mapOf(
            SolarSystemBody.Mercury to 0.30..0.48,
            SolarSystemBody.Mars to 1.37..1.68,
            SolarSystemBody.Jupiter to 4.94..5.47
        )
        for (t in listOf(j2000, epoch2026)) {
            val earth = SolarSystemBody.Earth.getHeliocentricCoordinates(t)
            for ((body, range) in ranges) {
                val helio = body.getHeliocentricCoordinates(t)
                assertTrue("$body distance ${helio.length} out of $range", helio.length.toDouble() in range)
                val geoEq = convertToEquatorialCoordinates(helio - earth)
                val len = geoEq.length
                val norm = geoEq * (1f / len)
                val ra = normalizeAngle(getRaOfUnitGeocentricVector(norm).toDouble())
                val dec = getDecOfUnitGeocentricVector(norm)
                assertTrue(ra in 0.0..360.0)
                assertTrue(dec in -90f..90f)
            }
        }
    }

    @Test
    fun ephemerisAndMath_polesAndSignEdgeCases_noNanOrOverflow() {
        val t = utcMillis(2026, Calendar.DECEMBER, 5, 12)
        val target = RaDec(180f, 30f)

        for (lat in listOf(90f, -90f)) {
            val horiz = EphemerisCalculator.raDecToHorizontal(target, t, LatLong(lat, 0f))
            assertFalse(horiz.azimuthDeg.isNaN() || horiz.altitudeDeg.isNaN())
            assertTrue(horiz.azimuthDeg in 0.0..360.0)
            assertTrue(horiz.altitudeDeg in -90.0..90.0)
        }

        // Negative DMS and -0f
        assertEquals(-29.007778f, RaDec.decDegreesFromDMS(-29f, 0f, 28f), 1e-4f)
        assertEquals(-0.5f, RaDec.decDegreesFromDMS(-0.0f, 30f, 0f), 1e-5f)

        // clockTimeFromHrs rollover
        val hms = clockTimeFromHrs(23.999999)
        assertEquals(0, hms[0])
        assertEquals(0, hms[1])
        assertEquals(0, hms[2])
    }

    @Test
    fun plannerMath_geodesicTileAndTerrainElevation_areAccurate() {
        val mataro = LatLong(41.5381f, 2.4445f)
        val dest = PlannerMath.destinationPoint(mataro, bearingDeg = 90.0, distanceMeters = 10_000.0)
        val back = PlannerMath.distanceAndBearing(mataro, dest)
        assertEquals(10_000.0, back.distanceMeters, 15.0)
        assertEquals(90.0, back.bearingDeg, 0.2)

        val tile = PlannerMath.latLonToTilePixel(41.5381, 2.4445, 11)
        assertEquals(11, tile.z)
        assertTrue(tile.x in 0..2047 && tile.y in 0..2047)
        assertTrue(tile.pixelX in 0..255 && tile.pixelY in 0..255)

        // Terrarium encoding: 32768 -> 0 m (R=128, G=0, B=0)
        assertEquals(0.0, PlannerMath.decodeTerrariumElevationMeters(128, 0, 0), 1e-4)
        // 1000 m higher -> 33768 -> 131*256 + 232
        assertEquals(1000.0, PlannerMath.decodeTerrariumElevationMeters(131, 232, 0), 1e-4)

        val ang = PlannerMath.apparentElevationAngleDeg(observerElevM = 0.0, targetElevM = 1000.0, distanceM = 10_000.0)
        assertTrue("Expected ~5.7 deg, got $ang", ang in 5.5..5.8)
    }

    @Test
    fun atmosphericRefractionAndAngularRadii_behavePhysically() {
        // Horizon refraction at -0.567 deg is ~ +0.57 deg (bringing apparent alt near 0)
        val horiz = EphemerisCalculator.HorizontalCoords(azimuthDeg = 90.0, altitudeDeg = -0.567)
        assertEquals(0.0, horiz.apparentAltitudeDeg, 0.03)
        assertEquals(0.28, EphemerisCalculator.atmosphericRefractionDeg(2.0), 0.05)
        assertEquals(0.017, EphemerisCalculator.atmosphericRefractionDeg(45.0), 0.005)
        assertEquals(0.0, EphemerisCalculator.atmosphericRefractionDeg(90.0), 1e-6)
        assertEquals(0.0, EphemerisCalculator.atmosphericRefractionDeg(-5.0), 1e-6)

        // Moon angular semi-diameter varies across its orbit (~0.245° to ~0.280°)
        val t1 = utcMillis(2026, Calendar.DECEMBER, 5, 12)
        val t2 = utcMillis(2026, Calendar.DECEMBER, 19, 12)
        val mataro = LatLong(41.5381f, 2.4445f)
        val r1 = EphemerisCalculator.getMoonAngularRadiusDeg(t1, mataro)
        val r2 = EphemerisCalculator.getMoonAngularRadiusDeg(t2, mataro)
        assertTrue("Moon angular radius out of range: $r1", r1 in 0.24..0.285)
        assertTrue("Moon angular radius out of range: $r2", r2 in 0.24..0.285)
        assertTrue("Moon angular radius should vary over 14 days", abs(r1 - r2) > 0.005)

        // Sun angular semi-diameter: perihelion (Jan) > aphelion (Jul)
        val jan = utcMillis(2026, Calendar.JANUARY, 4, 12)
        val jul = utcMillis(2026, Calendar.JULY, 5, 12)
        val sunJan = EphemerisCalculator.getSunAngularRadiusDeg(jan)
        val sunJul = EphemerisCalculator.getSunAngularRadiusDeg(jul)
        assertTrue("Sun Jan radius out of range: $sunJan", sunJan in 0.268..0.273)
        assertTrue("Sun Jul radius out of range: $sunJul", sunJul in 0.260..0.265)
        assertTrue("Sun must appear larger in Jan than Jul", sunJan > sunJul)
    }

    @Test
    fun moonRaDecJ2000_matchesMoonSpaceObjectAndDiffersFromOfDateByPrecession() {
        val t = utcMillis(2026, Calendar.DECEMBER, 7, 18)
        val mataro = LatLong(41.5381f, 2.4445f)

        val moonJ2000Geo = EphemerisCalculator.getMoonRaDecJ2000(t, null)
        val moonOfDateGeo = EphemerisCalculator.getMoonRaDec(t)
        // ~27 years from J2000 produces ~0.3°–0.4° RA precession difference
        var dRa = abs(moonJ2000Geo.ra - moonOfDateGeo.ra).toDouble()
        if (dRa > 180.0) dRa = 360.0 - dRa
        assertTrue("Expected ~0.3-0.45 deg precession in RA, got $dRa", dRa in 0.20..0.55)

        val moonTopo = EphemerisCalculator.getMoonRaDecJ2000(t, mataro)
        val moonSpaceObj = Moon().getRaDec(Date(t), mataro)
        assertEquals(moonTopo.ra, moonSpaceObj.ra, 1e-4f)
        assertEquals(moonTopo.dec, moonSpaceObj.dec, 1e-4f)
    }
}
