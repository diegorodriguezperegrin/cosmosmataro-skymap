package com.google.android.stardroid.space

import com.google.android.stardroid.ephemeris.ELP2000LunarTheory
import com.google.android.stardroid.ephemeris.SolarSystemBody
import com.google.android.stardroid.math.*
import com.google.android.stardroid.math.MathUtils.cos
import com.google.android.stardroid.math.MathUtils.sin
import com.google.android.stardroid.math.MathUtils.atan2
import com.google.android.stardroid.math.MathUtils.asin
import java.util.Date

/**
 * An object that orbits Earth.
 */
abstract class EarthOrbitingObject(solarSystemBody : SolarSystemBody) : SolarSystemObject(solarSystemBody) {
    override fun getRaDec(date: Date, location: LatLong?): RaDec {
        // 1. Get Geocentric Vector (Equatorial)
        // For Moon, we use ELP2000 directly to avoid float32 precision loss from (Earth + Moon) - Earth
        val geoVector = if (solarSystemBody == SolarSystemBody.Moon) {
            ELP2000LunarTheory.getGeocentricCoordinates(date.time)
        } else {
            val myHelio = solarSystemBody.getHeliocentricCoordinates(date.time)
            val earthHelio = SolarSystemBody.Earth.getHeliocentricCoordinates(date.time)
            myHelio - earthHelio
        }
        val geoEqu = convertToEquatorialCoordinates(geoVector) 
        // geoEqu is (x, y, z) in Equatorial Frame (J2000). 
        // We need RA, Dec, and Distance (AU)
        
        val raRad = atan2(geoEqu.y, geoEqu.x)
        val decRad = asin(geoEqu.z / geoEqu.length)
        val distAU = geoEqu.length
        
        // If no location, return Geocentric
        if (location == null) {
            return RaDec(mod2pi(raRad) * RADIANS_TO_DEGREES, decRad * RADIANS_TO_DEGREES)
        }

        // 2. Apply Topocentric Parallax
        // Reference: Meeus Ch 40
        val latRad = location.latitude * DEGREES_TO_RADIANS
        val rhoSinPhi = sin(latRad)
        val rhoCosPhi = cos(latRad)
        
        // Sidereal Time
        val gstDeg = meanSiderealTime(date.time, 0f)
        val lstDeg = gstDeg + location.longitude
        val lstRad = lstDeg * DEGREES_TO_RADIANS
        
        // Hour Angle H = LST - RA
        val hRad = lstRad - raRad
        
        // Parallax Constant (Earth Radius / 1 AU)
        // 1 AU = 149,597,870.7 km
        // Earth Eq Radius = 6,378.14 km
        // sin(pi) = 6378.14 / 149597870.7 = 4.2635e-5
        val sinPi = 4.2635e-5f / distAU // scaled by inverse distance
        
        // Meeus 40.2
        val termA = -rhoCosPhi * sinPi * sin(hRad)
        val termB = cos(decRad) - rhoCosPhi * sinPi * cos(hRad)
        val deltaRa = atan2(termA, termB)
        val raTopRad = raRad + deltaRa
        
        // Meeus 40.3
        val num = (sin(decRad) - rhoSinPhi * sinPi) * cos(deltaRa)
        val den = cos(decRad) - rhoCosPhi * sinPi * cos(hRad)
        val decTopRad = atan2(num, den)

        return RaDec(mod2pi(raTopRad) * RADIANS_TO_DEGREES, decTopRad * RADIANS_TO_DEGREES)
    }
}
