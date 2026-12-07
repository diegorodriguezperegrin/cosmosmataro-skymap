package com.google.android.stardroid.ephemeris

import com.google.android.stardroid.math.DEGREES_TO_RADIANS_D
import com.google.android.stardroid.math.LatLong
import com.google.android.stardroid.math.RADIANS_TO_DEGREES_D
import com.google.android.stardroid.math.RaDec
import com.google.android.stardroid.math.Vector3
import com.google.android.stardroid.math.convertToEquatorialCoordinates
import com.google.android.stardroid.math.convertToEquatorialCoordinatesOfDate
import com.google.android.stardroid.math.getDecOfUnitGeocentricVector
import com.google.android.stardroid.math.getPrecessionMatrix
import com.google.android.stardroid.math.getRaOfUnitGeocentricVector
import com.google.android.stardroid.math.meanSiderealTime
import com.google.android.stardroid.math.normalizeAngle
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-Kotlin ephemeris calculator for PhotoPills-style Sun, Moon, Twilight,
 * and Galactic Center planning.
 */
object EphemerisCalculator {

    // Sagittarius A* (Galactic Center) J2000 coordinates
    const val GALACTIC_CENTER_RA_DEG = 266.4168f
    const val GALACTIC_CENTER_DEC_DEG = -29.0078f

    private const val MILLIS_PER_MINUTE = 60_000L
    private const val MILLIS_PER_HOUR = 3_600_000L
    private const val MILLIS_PER_DAY = 86_400_000L
    private const val EARTH_RADIUS_KM = 6378.137

    data class HorizontalCoords(
        val azimuthDeg: Double,
        val altitudeDeg: Double
    )

    enum class MoonPhase {
        NEW_MOON,
        WAXING_CRESCENT,
        FIRST_QUARTER,
        WAXING_GIBBOUS,
        FULL_MOON,
        WANING_GIBBOUS,
        LAST_QUARTER,
        WANING_CRESCENT
    }

    data class SunEphemeris(
        val current: HorizontalCoords,
        val sunriseMillis: Long?,
        val sunsetMillis: Long?,
        val transitMillis: Long?,
        val transitAltitudeDeg: Double,
        val civilDawnMillis: Long?,
        val civilDuskMillis: Long?,
        val nauticalDawnMillis: Long?,
        val nauticalDuskMillis: Long?,
        val astronomicalDawnMillis: Long?,
        val astronomicalDuskMillis: Long?,
        val goldenHourMorningStartMillis: Long?,
        val goldenHourMorningEndMillis: Long?,
        val goldenHourEveningStartMillis: Long?,
        val goldenHourEveningEndMillis: Long?,
        val blueHourMorningStartMillis: Long?,
        val blueHourMorningEndMillis: Long?,
        val blueHourEveningStartMillis: Long?,
        val blueHourEveningEndMillis: Long?
    )

    /**
     * @property phaseAngleDeg Geocentric elongation in degrees (0° = New Moon, 180° = Full Moon).
     */
    data class MoonEphemeris(
        val current: HorizontalCoords,
        val moonriseMillis: Long?,
        val moonsetMillis: Long?,
        val transitMillis: Long?,
        val transitAltitudeDeg: Double,
        val illuminationPercent: Double,
        val phaseAngleDeg: Double,
        val isWaxing: Boolean,
        val phase: MoonPhase
    )

    data class GalacticCenterEphemeris(
        val current: HorizontalCoords,
        val riseMillis: Long?,
        val setMillis: Long?,
        val transitMillis: Long?,
        val transitAltitudeDeg: Double
    )

    data class DayEphemerisSummary(
        val timestampMillis: Long,
        val sun: SunEphemeris,
        val moon: MoonEphemeris,
        val galacticCenter: GalacticCenterEphemeris
    )

    /**
     * Returns the Sun's geocentric equatorial coordinates referred to **J2000.0**.
     */
    fun getSunRaDec(timeMillis: Long): RaDec {
        val earthHelio = SolarSystemBody.Earth.getHeliocentricCoordinates(timeMillis)
        val sunEcliptic = Vector3(-earthHelio.x, -earthHelio.y, -earthHelio.z)
        val sunEq = convertToEquatorialCoordinates(sunEcliptic)
        val norm = normalizeVector(sunEq)
        val ra = normalizeAngle(getRaOfUnitGeocentricVector(norm).toDouble()).toFloat()
        val dec = getDecOfUnitGeocentricVector(norm)
        return RaDec(ra, dec)
    }

    /**
     * Returns the Moon's geocentric equatorial coordinates referred to the **Mean Equinox of Date**.
     */
    fun getMoonRaDec(timeMillis: Long): RaDec {
        val moonEcliptic = ELP2000LunarTheory.getGeocentricCoordinates(timeMillis)
        val moonEq = convertToEquatorialCoordinatesOfDate(moonEcliptic, timeMillis)
        val norm = normalizeVector(moonEq)
        val ra = normalizeAngle(getRaOfUnitGeocentricVector(norm).toDouble()).toFloat()
        val dec = getDecOfUnitGeocentricVector(norm)
        return RaDec(ra, dec)
    }

    /**
     * Returns the Galactic Center (Sagittarius A*) coordinates referred to **J2000.0**.
     */
    fun getGalacticCenterRaDec(): RaDec {
        return RaDec(GALACTIC_CENTER_RA_DEG, GALACTIC_CENTER_DEC_DEG)
    }

    /**
     * Converts equatorial coordinates (referred to the Mean Equinox of Date) to horizontal coordinates.
     */
    fun raDecToHorizontal(raDec: RaDec, timeMillis: Long, location: LatLong): HorizontalCoords {
        val lstDeg = meanSiderealTime(timeMillis, location.longitude).toDouble()
        val haRad = (lstDeg - raDec.ra.toDouble()) * DEGREES_TO_RADIANS_D
        val latRad = location.latitude.toDouble() * DEGREES_TO_RADIANS_D
        val decRad = raDec.dec.toDouble() * DEGREES_TO_RADIANS_D

        val sinAlt = (sin(decRad) * sin(latRad) + cos(decRad) * cos(latRad) * cos(haRad))
            .coerceIn(-1.0, 1.0)
        val altRad = asin(sinAlt)

        val sinAz = -cos(decRad) * sin(haRad)
        val cosAz = sin(decRad) * cos(latRad) - cos(decRad) * sin(latRad) * cos(haRad)
        val azDeg = normalizeAngle(atan2(sinAz, cosAz) * RADIANS_TO_DEGREES_D)

        return HorizontalCoords(
            azimuthDeg = azDeg,
            altitudeDeg = altRad * RADIANS_TO_DEGREES_D
        )
    }

    private fun precessJ2000ToDate(raDecJ2000: RaDec, timeMillis: Long): RaDec {
        val vJ2000 = raDecToUnitVector(raDecJ2000)
        val vDate = normalizeVector(getPrecessionMatrix(timeMillis) * vJ2000)
        val ra = normalizeAngle(getRaOfUnitGeocentricVector(vDate).toDouble()).toFloat()
        val dec = getDecOfUnitGeocentricVector(vDate)
        return RaDec(ra, dec)
    }

    fun getSunHorizontal(timeMillis: Long, location: LatLong): HorizontalCoords {
        return raDecToHorizontal(precessJ2000ToDate(getSunRaDec(timeMillis), timeMillis), timeMillis, location)
    }

    /**
     * Returns topocentric horizontal coordinates for the Moon using spherical parallax
     * ($\arcsin(\sin\pi \cos h_{\text{geo}})$, < 1' residual omitting oblateness/2nd-order terms).
     */
    fun getMoonHorizontal(timeMillis: Long, location: LatLong): HorizontalCoords {
        val geo = raDecToHorizontal(getMoonRaDec(timeMillis), timeMillis, location)
        val distKm = ELP2000LunarTheory.getGeocentricDistanceKm(timeMillis)
        val sinPi = EARTH_RADIUS_KM / distKm
        val altGeoRad = geo.altitudeDeg * DEGREES_TO_RADIANS_D
        val parallaxRad = asin((sinPi * cos(altGeoRad)).coerceIn(-1.0, 1.0))
        return HorizontalCoords(
            azimuthDeg = geo.azimuthDeg,
            altitudeDeg = geo.altitudeDeg - parallaxRad * RADIANS_TO_DEGREES_D
        )
    }

    fun getGalacticCenterHorizontal(timeMillis: Long, location: LatLong): HorizontalCoords {
        return raDecToHorizontal(precessJ2000ToDate(getGalacticCenterRaDec(), timeMillis), timeMillis, location)
    }

    /**
     * Computes Moon geocentric elongation (0° = New, 180° = Full) and illumination percentage.
     */
    fun getMoonIllumination(timeMillis: Long): Triple<Double, Double, Boolean> {
        val sunVec = raDecToUnitVector(precessJ2000ToDate(getSunRaDec(timeMillis), timeMillis))
        val moonVec = raDecToUnitVector(getMoonRaDec(timeMillis))
        val dot = (sunVec.x * moonVec.x + sunVec.y * moonVec.y + sunVec.z * moonVec.z)
            .toDouble()
            .coerceIn(-1.0, 1.0)
        // Geocentric elongation psi (~ phase angle for Moon at ~1 AU from Sun)
        val elongationDeg = acos(dot) * RADIANS_TO_DEGREES_D
        val illumPercent = ((1.0 - dot) / 2.0) * 100.0

        // Check waxing vs waning 1 hour later
        val laterSun = raDecToUnitVector(precessJ2000ToDate(getSunRaDec(timeMillis + MILLIS_PER_HOUR), timeMillis + MILLIS_PER_HOUR))
        val laterMoon = raDecToUnitVector(getMoonRaDec(timeMillis + MILLIS_PER_HOUR))
        val laterDot = (laterSun.x * laterMoon.x + laterSun.y * laterMoon.y + laterSun.z * laterMoon.z)
            .toDouble()
            .coerceIn(-1.0, 1.0)
        val laterElongDeg = acos(laterDot) * RADIANS_TO_DEGREES_D
        val isWaxing = laterElongDeg >= elongationDeg

        return Triple(illumPercent, elongationDeg, isWaxing)
    }

    fun classifyMoonPhase(elongationDeg: Double, isWaxing: Boolean): MoonPhase {
        return when {
            elongationDeg < 11.25 -> MoonPhase.NEW_MOON
            elongationDeg > 168.75 -> MoonPhase.FULL_MOON
            elongationDeg < 78.75 -> if (isWaxing) MoonPhase.WAXING_CRESCENT else MoonPhase.WANING_CRESCENT
            elongationDeg <= 101.25 -> if (isWaxing) MoonPhase.FIRST_QUARTER else MoonPhase.LAST_QUARTER
            else -> if (isWaxing) MoonPhase.WAXING_GIBBOUS else MoonPhase.WANING_GIBBOUS
        }
    }

    /**
     * Computes a full ephemeris summary for the local day starting at [dayStartMillis].
     */
    fun calculateDaySummary(
        timestampMillis: Long,
        dayStartMillis: Long,
        location: LatLong
    ): DayEphemerisSummary {
        val sunAlt: (Long) -> Double = { t -> getSunHorizontal(t, location).altitudeDeg }
        val moonAlt: (Long) -> Double = { t -> getMoonHorizontal(t, location).altitudeDeg }
        val gcAlt: (Long) -> Double = { t -> getGalacticCenterHorizontal(t, location).altitudeDeg }

        // Standard solar horizon = -0.833 deg (refraction + solar radius)
        val (sunrise, sunset) = findRiseAndSet(dayStartMillis, -0.833, sunAlt)
        val (civilDawn, civilDusk) = findRiseAndSet(dayStartMillis, -6.0, sunAlt)
        val (nautDawn, nautDusk) = findRiseAndSet(dayStartMillis, -12.0, sunAlt)
        val (astroDawn, astroDusk) = findRiseAndSet(dayStartMillis, -18.0, sunAlt)
        // Golden hour: -4 deg to +6 deg; Blue hour: -6 deg to -4 deg
        val (goldenMornStart, goldenEveEnd) = findRiseAndSet(dayStartMillis, -4.0, sunAlt)
        val (goldenMornEnd, goldenEveStart) = findRiseAndSet(dayStartMillis, 6.0, sunAlt)
        val (sunTransit, sunTransitAlt) = findTransit(dayStartMillis, sunAlt)

        // Topocentric Moon horizon = -0.833 deg (semi-diameter + refraction)
        val (moonrise, moonset) = findRiseAndSet(dayStartMillis, -0.833, moonAlt)
        val (moonTransit, moonTransitAlt) = findTransit(dayStartMillis, moonAlt)
        val (illumPct, elongDeg, isWaxing) = getMoonIllumination(timestampMillis)

        // Galactic center (point source, standard refraction = -0.567 deg)
        val (gcRise, gcSet) = findRiseAndSet(dayStartMillis, -0.567, gcAlt)
        val (gcTransit, gcTransitAlt) = findTransit(dayStartMillis, gcAlt)

        return DayEphemerisSummary(
            timestampMillis = timestampMillis,
            sun = SunEphemeris(
                current = getSunHorizontal(timestampMillis, location),
                sunriseMillis = sunrise,
                sunsetMillis = sunset,
                transitMillis = sunTransit,
                transitAltitudeDeg = sunTransitAlt,
                civilDawnMillis = civilDawn,
                civilDuskMillis = civilDusk,
                nauticalDawnMillis = nautDawn,
                nauticalDuskMillis = nautDusk,
                astronomicalDawnMillis = astroDawn,
                astronomicalDuskMillis = astroDusk,
                goldenHourMorningStartMillis = goldenMornStart,
                goldenHourMorningEndMillis = goldenMornEnd,
                goldenHourEveningStartMillis = goldenEveStart,
                goldenHourEveningEndMillis = goldenEveEnd,
                blueHourMorningStartMillis = civilDawn,
                blueHourMorningEndMillis = goldenMornStart,
                blueHourEveningStartMillis = goldenEveEnd,
                blueHourEveningEndMillis = civilDusk
            ),
            moon = MoonEphemeris(
                current = getMoonHorizontal(timestampMillis, location),
                moonriseMillis = moonrise,
                moonsetMillis = moonset,
                transitMillis = moonTransit,
                transitAltitudeDeg = moonTransitAlt,
                illuminationPercent = illumPct,
                phaseAngleDeg = elongDeg,
                isWaxing = isWaxing,
                phase = classifyMoonPhase(elongDeg, isWaxing)
            ),
            galacticCenter = GalacticCenterEphemeris(
                current = getGalacticCenterHorizontal(timestampMillis, location),
                riseMillis = gcRise,
                setMillis = gcSet,
                transitMillis = gcTransit,
                transitAltitudeDeg = gcTransitAlt
            )
        )
    }

    private fun findRiseAndSet(
        dayStartMillis: Long,
        targetAltDeg: Double,
        altFn: (Long) -> Double
    ): Pair<Long?, Long?> {
        val step = 10 * MILLIS_PER_MINUTE
        var rise: Long? = null
        var set: Long? = null

        var tPrev = dayStartMillis
        var altPrev = altFn(tPrev) - targetAltDeg

        var t = dayStartMillis + step
        val dayEnd = dayStartMillis + MILLIS_PER_DAY
        while (t <= dayEnd) {
            val altCurr = altFn(t) - targetAltDeg
            if (altPrev <= 0.0 && altCurr > 0.0 && rise == null) {
                rise = bisectCrossing(tPrev, t, targetAltDeg, rising = true, altFn = altFn)
            } else if (altPrev >= 0.0 && altCurr < 0.0 && set == null) {
                set = bisectCrossing(tPrev, t, targetAltDeg, rising = false, altFn = altFn)
            }
            tPrev = t
            altPrev = altCurr
            t += step
        }
        return Pair(rise, set)
    }

    private fun bisectCrossing(
        tLowInit: Long,
        tHighInit: Long,
        targetAltDeg: Double,
        rising: Boolean,
        altFn: (Long) -> Double
    ): Long {
        var lo = tLowInit
        var hi = tHighInit
        for (i in 0 until 12) {
            val mid = (lo + hi) / 2L
            val diff = altFn(mid) - targetAltDeg
            if ((rising && diff < 0.0) || (!rising && diff > 0.0)) {
                lo = mid
            } else {
                hi = mid
            }
        }
        return (lo + hi) / 2L
    }

    private fun findTransit(dayStartMillis: Long, altFn: (Long) -> Double): Pair<Long?, Double> {
        val step = 15 * MILLIS_PER_MINUTE
        var bestT = dayStartMillis
        var bestAlt = -90.0
        var t = dayStartMillis
        val dayEnd = dayStartMillis + MILLIS_PER_DAY
        while (t <= dayEnd) {
            val alt = altFn(t)
            if (alt > bestAlt) {
                bestAlt = alt
                bestT = t
            }
            t += step
        }
        // If maximum falls at an interval boundary with no local peak, return null for transitMillis
        if (bestT == dayStartMillis || bestT >= dayEnd) {
            return Pair(null, bestAlt)
        }
        // Refine around bestT +/- 15 min
        var lo = (bestT - step).coerceAtLeast(dayStartMillis)
        var hi = (bestT + step).coerceAtMost(dayEnd)
        for (i in 0 until 10) {
            val m1 = lo + (hi - lo) / 3L
            val m2 = hi - (hi - lo) / 3L
            if (altFn(m1) < altFn(m2)) {
                lo = m1
            } else {
                hi = m2
            }
        }
        val finalT = (lo + hi) / 2L
        return Pair(finalT, altFn(finalT))
    }

    private fun normalizeVector(v: Vector3): Vector3 {
        val len = sqrt(v.x * v.x + v.y * v.y + v.z * v.z)
        return if (len > 1e-6f) Vector3(v.x / len, v.y / len, v.z / len) else Vector3(1f, 0f, 0f)
    }

    private fun raDecToUnitVector(raDec: RaDec): Vector3 {
        val raRad = raDec.ra * DEGREES_TO_RADIANS_D
        val decRad = raDec.dec * DEGREES_TO_RADIANS_D
        return Vector3(
            (cos(raRad) * cos(decRad)).toFloat(),
            (sin(raRad) * cos(decRad)).toFloat(),
            sin(decRad).toFloat()
        )
    }
}
