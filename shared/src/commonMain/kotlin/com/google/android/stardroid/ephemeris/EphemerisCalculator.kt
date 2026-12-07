package com.google.android.stardroid.ephemeris

import com.google.android.stardroid.math.DEGREES_TO_RADIANS_D
import com.google.android.stardroid.math.LatLong
import com.google.android.stardroid.math.RADIANS_TO_DEGREES_D
import com.google.android.stardroid.math.RaDec
import com.google.android.stardroid.math.Vector3
import com.google.android.stardroid.math.convertToEquatorialCoordinates
import com.google.android.stardroid.math.getDecOfUnitGeocentricVector
import com.google.android.stardroid.math.getPrecessionMatrix
import com.google.android.stardroid.math.getRaOfUnitGeocentricVector
import com.google.android.stardroid.math.julianCenturiesTT
import com.google.android.stardroid.math.meanSiderealTime
import com.google.android.stardroid.math.normalizeAngle
import com.google.android.stardroid.math.precessDateToJ2000
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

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
    private const val WGS84_A_KM = 6378.137
    private const val WGS84_FLATTENING = 1.0 / 298.257223563
    private const val WGS84_B_OVER_A = 1.0 - WGS84_FLATTENING
    private const val MOON_RADIUS_KM = 1737.4
    private const val SUN_RADIUS_AU = 0.00465047

    /**
     * Standard atmospheric refraction correction in degrees (Saemundsson, Meeus Eq. 16.4,
     * P = 1010 hPa, T = 10°C) added to a true geometric altitude [geomAltDeg] to obtain
     * apparent altitude. Smoothly fades to 0 below -1° to keep below-horizon curves continuous.
     */
    fun atmosphericRefractionDeg(geomAltDeg: Double): Double {
        if (geomAltDeg >= 89.9 || geomAltDeg <= -3.0) return 0.0
        val h = geomAltDeg.coerceAtLeast(-1.0)
        val argRad = (h + 10.3 / (h + 5.11)) * DEGREES_TO_RADIANS_D
        val rDeg = (1.02 / tan(argRad)).coerceAtLeast(0.0) / 60.0
        return if (geomAltDeg >= -1.0) {
            rDeg
        } else {
            rDeg * ((geomAltDeg + 3.0) / 2.0)
        }
    }

    data class HorizontalCoords(
        val azimuthDeg: Double,
        val altitudeDeg: Double
    ) {
        /** Apparent altitude in degrees including standard atmospheric refraction. */
        val apparentAltitudeDeg: Double
            get() = altitudeDeg + atmosphericRefractionDeg(altitudeDeg)
    }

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
     * Computes nutation in longitude (deltaPsiDeg), nutation in obliquity (deltaEpsDeg),
     * and true obliquity of the ecliptic (trueEpsDeg) in degrees (Meeus Ch. 22).
     */
    private fun nutationAndTrueObliquity(timeMillis: Long): Triple<Double, Double, Double> {
        val t = julianCenturiesTT(timeMillis)
        val t2 = t * t
        val t3 = t2 * t
        val omega = (125.04452 - 1934.136261 * t + 0.0020708 * t2 + t3 / 450000.0) * DEGREES_TO_RADIANS_D
        val sunL = (280.4665 + 36000.7698 * t) * DEGREES_TO_RADIANS_D
        val moonL = (218.3165 + 481267.8813 * t) * DEGREES_TO_RADIANS_D

        val deltaPsiArcsec = -17.20 * sin(omega) - 1.32 * sin(2.0 * sunL) -
            0.23 * sin(2.0 * moonL) + 0.21 * sin(2.0 * omega)
        val deltaEpsArcsec = 9.20 * cos(omega) + 0.57 * cos(2.0 * sunL) +
            0.10 * cos(2.0 * moonL) - 0.09 * cos(2.0 * omega)

        val meanEpsDeg = 23.43929111 - (46.8150 * t + 0.00059 * t2 - 0.001813 * t3) / 3600.0
        val deltaPsiDeg = deltaPsiArcsec / 3600.0
        val deltaEpsDeg = deltaEpsArcsec / 3600.0
        return Triple(deltaPsiDeg, deltaEpsDeg, meanEpsDeg + deltaEpsDeg)
    }

    /**
     * Returns the Moon's apparent geocentric equatorial rectangular vector in km (Double precision)
     * referred to the True Equinox of Date, along with the equation of the equinoxes in degrees.
     */
    private fun getMoonApparentGeocentricKmAndEqEq(timeMillis: Long): Pair<DoubleArray, Double> {
        val sph = ELP2000LunarTheory.getGeocentricSpherical(timeMillis)
        val (deltaPsiDeg, _, trueEpsDeg) = nutationAndTrueObliquity(timeMillis)

        val lambdaRad = (sph.longitudeDeg + deltaPsiDeg) * DEGREES_TO_RADIANS_D
        val betaRad = sph.latitudeDeg * DEGREES_TO_RADIANS_D
        val epsRad = trueEpsDeg * DEGREES_TO_RADIANS_D

        val cosBeta = cos(betaRad)
        val xEcl = sph.distanceKm * cosBeta * cos(lambdaRad)
        val yEcl = sph.distanceKm * cosBeta * sin(lambdaRad)
        val zEcl = sph.distanceKm * sin(betaRad)

        val cosEps = cos(epsRad)
        val sinEps = sin(epsRad)
        val xEq = xEcl
        val yEq = yEcl * cosEps - zEcl * sinEps
        val zEq = yEcl * sinEps + zEcl * cosEps

        val eqEqDeg = deltaPsiDeg * cosEps
        return Pair(doubleArrayOf(xEq, yEq, zEq), eqEqDeg)
    }

    /**
     * Returns the Moon's apparent geocentric equatorial coordinates referred to the True Equinox of Date.
     */
    fun getMoonRaDec(timeMillis: Long): RaDec {
        val (vec, _) = getMoonApparentGeocentricKmAndEqEq(timeMillis)
        val raDeg = normalizeAngle(atan2(vec[1], vec[0]) * RADIANS_TO_DEGREES_D)
        val r = sqrt(vec[0] * vec[0] + vec[1] * vec[1] + vec[2] * vec[2])
        val decDeg = asin((vec[2] / r).coerceIn(-1.0, 1.0)) * RADIANS_TO_DEGREES_D
        return RaDec(raDeg.toFloat(), decDeg.toFloat())
    }

    /**
     * Computes WGS84 observer geocentric position vector in km in the equatorial frame
     * for local sidereal angle [thetaRad] and geodetic latitude [phiRad].
     */
    private fun observerGeocentricKm(thetaRad: Double, phiRad: Double): DoubleArray {
        val u = kotlin.math.atan(WGS84_B_OVER_A * tan(phiRad))
        val rhoSinPhiP = WGS84_B_OVER_A * sin(u)
        val rhoCosPhiP = cos(u)
        return doubleArrayOf(
            WGS84_A_KM * rhoCosPhiP * cos(thetaRad),
            WGS84_A_KM * rhoCosPhiP * sin(thetaRad),
            WGS84_A_KM * rhoSinPhiP
        )
    }

    /**
     * Returns the Moon's topocentric (or geocentric if [location] is null) equatorial coordinates
     * precessed to **J2000.0**, matching the star catalog frame used by the 3D sky renderer.
     */
    fun getMoonRaDecJ2000(timeMillis: Long, location: LatLong? = null): RaDec {
        val sph = ELP2000LunarTheory.getGeocentricSpherical(timeMillis)
        val t = julianCenturiesTT(timeMillis)
        val t2 = t * t
        val t3 = t2 * t
        val meanEpsRad = (23.43929111 - (46.8150 * t + 0.00059 * t2 - 0.001813 * t3) / 3600.0) * DEGREES_TO_RADIANS_D

        val lambdaRad = sph.longitudeDeg * DEGREES_TO_RADIANS_D
        val betaRad = sph.latitudeDeg * DEGREES_TO_RADIANS_D
        val cosBeta = cos(betaRad)
        val xEcl = sph.distanceKm * cosBeta * cos(lambdaRad)
        val yEcl = sph.distanceKm * cosBeta * sin(lambdaRad)
        val zEcl = sph.distanceKm * sin(betaRad)

        val cosEps = cos(meanEpsRad)
        val sinEps = sin(meanEpsRad)
        var xEq = xEcl
        var yEq = yEcl * cosEps - zEcl * sinEps
        var zEq = yEcl * sinEps + zEcl * cosEps

        if (location != null) {
            val thetaRad = meanSiderealTime(timeMillis, location.longitude).toDouble() * DEGREES_TO_RADIANS_D
            val phiRad = location.latitude.toDouble() * DEGREES_TO_RADIANS_D
            val obs = observerGeocentricKm(thetaRad, phiRad)
            xEq -= obs[0]
            yEq -= obs[1]
            zEq -= obs[2]
        }

        val r = sqrt(xEq * xEq + yEq * yEq + zEq * zEq)
        val unitOfDate = Vector3((xEq / r).toFloat(), (yEq / r).toFloat(), (zEq / r).toFloat())
        val unitJ2000 = normalizeVector(precessDateToJ2000(unitOfDate, timeMillis))
        val raDeg = normalizeAngle(getRaOfUnitGeocentricVector(unitJ2000).toDouble()).toFloat()
        val decDeg = getDecOfUnitGeocentricVector(unitJ2000)
        return RaDec(raDeg, decDeg)
    }

    /**
     * Returns the Moon's true angular semi-diameter (radius) in degrees, using topocentric distance
     * when [location] is provided (varies ~0.245° at apogee to ~0.280° at perigee).
     */
    fun getMoonAngularRadiusDeg(timeMillis: Long, location: LatLong? = null): Double {
        val (moonEqKm, eqEqDeg) = getMoonApparentGeocentricKmAndEqEq(timeMillis)
        val distKm = if (location != null) {
            val thetaRad = (meanSiderealTime(timeMillis, location.longitude).toDouble() + eqEqDeg) * DEGREES_TO_RADIANS_D
            val phiRad = location.latitude.toDouble() * DEGREES_TO_RADIANS_D
            val obs = observerGeocentricKm(thetaRad, phiRad)
            val dx = moonEqKm[0] - obs[0]
            val dy = moonEqKm[1] - obs[1]
            val dz = moonEqKm[2] - obs[2]
            sqrt(dx * dx + dy * dy + dz * dz)
        } else {
            sqrt(moonEqKm[0] * moonEqKm[0] + moonEqKm[1] * moonEqKm[1] + moonEqKm[2] * moonEqKm[2])
        }
        return asin((MOON_RADIUS_KM / distKm).coerceIn(0.0, 1.0)) * RADIANS_TO_DEGREES_D
    }

    /**
     * Returns the Sun's true angular semi-diameter (radius) in degrees from Earth-Sun distance
     * (varies ~0.262° at aphelion to ~0.271° at perihelion).
     */
    fun getSunAngularRadiusDeg(timeMillis: Long): Double {
        val earthHelio = SolarSystemBody.Earth.getHeliocentricCoordinates(timeMillis)
        val distAU = sqrt(
            earthHelio.x.toDouble() * earthHelio.x +
                earthHelio.y.toDouble() * earthHelio.y +
                earthHelio.z.toDouble() * earthHelio.z
        ).coerceAtLeast(0.5)
        return asin((SUN_RADIUS_AU / distAU).coerceIn(0.0, 1.0)) * RADIANS_TO_DEGREES_D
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
     * Returns topocentric horizontal coordinates for the Moon using exact WGS84
     * 3D vector parallax and nutation (apparent local sidereal time).
     */
    fun getMoonHorizontal(timeMillis: Long, location: LatLong): HorizontalCoords {
        val (moonEqKm, eqEqDeg) = getMoonApparentGeocentricKmAndEqEq(timeMillis)

        val lastDeg = meanSiderealTime(timeMillis, location.longitude).toDouble() + eqEqDeg
        val thetaRad = lastDeg * DEGREES_TO_RADIANS_D
        val phiRad = location.latitude.toDouble() * DEGREES_TO_RADIANS_D

        val obs = observerGeocentricKm(thetaRad, phiRad)
        val dx = moonEqKm[0] - obs[0]
        val dy = moonEqKm[1] - obs[1]
        val dz = moonEqKm[2] - obs[2]

        val cosTheta = cos(thetaRad)
        val sinTheta = sin(thetaRad)
        val sinPhi = sin(phiRad)
        val cosPhi = cos(phiRad)
        val proj = cosTheta * dx + sinTheta * dy
        val south = sinPhi * proj - cosPhi * dz
        val east = -sinTheta * dx + cosTheta * dy
        val zenith = cosPhi * proj + sinPhi * dz

        val rTopo = sqrt(dx * dx + dy * dy + dz * dz)
        val azDeg = normalizeAngle(atan2(east, -south) * RADIANS_TO_DEGREES_D)
        val altDeg = asin((zenith / rTopo).coerceIn(-1.0, 1.0)) * RADIANS_TO_DEGREES_D

        return HorizontalCoords(azimuthDeg = azDeg, altitudeDeg = altDeg)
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
