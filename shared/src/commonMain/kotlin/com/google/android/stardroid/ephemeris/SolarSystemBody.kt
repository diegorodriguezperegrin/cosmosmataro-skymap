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

import com.google.android.stardroid.base.TimeConstants
import com.google.android.stardroid.math.DEGREES_TO_RADIANS_D
import com.google.android.stardroid.math.julianCenturies
import com.google.android.stardroid.math.positiveMod
import com.google.android.stardroid.math.Vector3
import com.google.android.stardroid.math.convertToEclipticCoordinates
import com.google.android.stardroid.math.convertToEquatorialCoordinatesOfDate
import com.google.android.stardroid.math.heliocentricCoordinatesFromOrbitalElements
import com.google.android.stardroid.math.precessDateToJ2000
import kotlin.math.PI


/**
 * A data holder for some static data about solar system objects.
 * These are usually planets.
 */
// Add Color, magnitude, etc.
enum class SolarSystemBody(
    // How frequently to update the body's position
    val updateFrequencyMs: Long
) {
    // The order here is the order in which they are drawn.  To ensure that during
    // conjunctions they display "naturally" order them in reverse distance from Earth.
    // TODO(jontayler): do this more rigorously - the only times it could really matter are when
    // Mercury and Venus ought to be behind the Sun.
    Pluto(TimeConstants.MILLISECONDS_PER_HOUR),
    Neptune(TimeConstants.MILLISECONDS_PER_HOUR),
    Uranus(TimeConstants.MILLISECONDS_PER_HOUR),
    Saturn(TimeConstants.MILLISECONDS_PER_HOUR),
    Jupiter(TimeConstants.MILLISECONDS_PER_HOUR),
    Mars(TimeConstants.MILLISECONDS_PER_HOUR),
    Sun(TimeConstants.MILLISECONDS_PER_HOUR),
    Mercury(TimeConstants.MILLISECONDS_PER_HOUR),
    Venus(TimeConstants.MILLISECONDS_PER_HOUR),
    Moon(TimeConstants.MILLISECONDS_PER_MINUTE),
    Earth(TimeConstants.MILLISECONDS_PER_HOUR);

    // Taken from JPL's Planetary Positions page: http://ssd.jpl.nasa.gov/?planet_pos
    // This gives us a good approximation for the years 1800 to 2050 AD.
    // TODO(serafini): Update the numbers so we can extend the approximation to cover 
    // 3000 BC to 3000 AD.
    fun getOrbitalElements(date: Long): OrbitalElements {
        // Centuries since J2000 (computed in Double to avoid Float truncation on mean longitudes)
        val jc = julianCenturies(date)
        val twoPi = 2.0 * PI
        return when (this) {
            Mercury -> {
                val a = (0.38709927 + 0.00000037 * jc).toFloat()
                val e = (0.20563593 + 0.00001906 * jc).toFloat()
                val i = ((7.00497902 - 0.00594749 * jc) * DEGREES_TO_RADIANS_D).toFloat()
                val l = positiveMod((252.25032350 + 149472.67411175 * jc) * DEGREES_TO_RADIANS_D, twoPi).toFloat()
                val w = ((77.45779628 + 0.16047689 * jc) * DEGREES_TO_RADIANS_D).toFloat()
                val o = ((48.33076593 - 0.12534081 * jc) * DEGREES_TO_RADIANS_D).toFloat()
                OrbitalElements(a, e, i, o, w, l)
            }
            Venus -> {
                val a = (0.72333566 + 0.00000390 * jc).toFloat()
                val e = (0.00677672 - 0.00004107 * jc).toFloat()
                val i = ((3.39467605 - 0.00078890 * jc) * DEGREES_TO_RADIANS_D).toFloat()
                val l = positiveMod((181.97909950 + 58517.81538729 * jc) * DEGREES_TO_RADIANS_D, twoPi).toFloat()
                val w = ((131.60246718 + 0.00268329 * jc) * DEGREES_TO_RADIANS_D).toFloat()
                val o = ((76.67984255 - 0.27769418 * jc) * DEGREES_TO_RADIANS_D).toFloat()
                OrbitalElements(a, e, i, o, w, l)
            }
            Earth -> {
                val a = (1.00000261 + 0.00000562 * jc).toFloat()
                val e = (0.01671123 - 0.00004392 * jc).toFloat()
                val i = ((-0.00001531 - 0.01294668 * jc) * DEGREES_TO_RADIANS_D).toFloat()
                val l = positiveMod((100.46457166 + 35999.37244981 * jc) * DEGREES_TO_RADIANS_D, twoPi).toFloat()
                val w = ((102.93768193 + 0.32327364 * jc) * DEGREES_TO_RADIANS_D).toFloat()
                val o = 0.0f
                OrbitalElements(a, e, i, o, w, l)
            }
            Mars -> {
                val a = (1.52371034 + 0.00001847 * jc).toFloat()
                val e = (0.09339410 + 0.00007882 * jc).toFloat()
                val i = ((1.84969142 - 0.00813131 * jc) * DEGREES_TO_RADIANS_D).toFloat()
                val l = positiveMod((-4.55343205 + 19140.30268499 * jc) * DEGREES_TO_RADIANS_D, twoPi).toFloat()
                val w = ((-23.94362959 + 0.44441088 * jc) * DEGREES_TO_RADIANS_D).toFloat()
                val o = ((49.55953891 - 0.29257343 * jc) * DEGREES_TO_RADIANS_D).toFloat()
                OrbitalElements(a, e, i, o, w, l)
            }
            Jupiter -> {
                val a = (5.20288700 - 0.00011607 * jc).toFloat()
                val e = (0.04838624 - 0.00013253 * jc).toFloat()
                val i = ((1.30439695 - 0.00183714 * jc) * DEGREES_TO_RADIANS_D).toFloat()
                val l = positiveMod((34.39644051 + 3034.74612775 * jc) * DEGREES_TO_RADIANS_D, twoPi).toFloat()
                val w = ((14.72847983 + 0.21252668 * jc) * DEGREES_TO_RADIANS_D).toFloat()
                val o = ((100.47390909 + 0.20469106 * jc) * DEGREES_TO_RADIANS_D).toFloat()
                OrbitalElements(a, e, i, o, w, l)
            }
            Saturn -> {
                val a = (9.53667594 - 0.00125060 * jc).toFloat()
                val e = (0.05386179 - 0.00050991 * jc).toFloat()
                val i = ((2.48599187 + 0.00193609 * jc) * DEGREES_TO_RADIANS_D).toFloat()
                val l = positiveMod((49.95424423 + 1222.49362201 * jc) * DEGREES_TO_RADIANS_D, twoPi).toFloat()
                val w = ((92.59887831 - 0.41897216 * jc) * DEGREES_TO_RADIANS_D).toFloat()
                val o = ((113.66242448 - 0.28867794 * jc) * DEGREES_TO_RADIANS_D).toFloat()
                OrbitalElements(a, e, i, o, w, l)
            }
            Uranus -> {
                val a = (19.18916464 - 0.00196176 * jc).toFloat()
                val e = (0.04725744 - 0.00004397 * jc).toFloat()
                val i = ((0.77263783 - 0.00242939 * jc) * DEGREES_TO_RADIANS_D).toFloat()
                val l = positiveMod((313.23810451 + 428.48202785 * jc) * DEGREES_TO_RADIANS_D, twoPi).toFloat()
                val w = ((170.95427630 + 0.40805281 * jc) * DEGREES_TO_RADIANS_D).toFloat()
                val o = ((74.01692503 + 0.04240589 * jc) * DEGREES_TO_RADIANS_D).toFloat()
                OrbitalElements(a, e, i, o, w, l)
            }
            Neptune -> {
                val a = (30.06992276 + 0.00026291 * jc).toFloat()
                val e = (0.00859048 + 0.00005105 * jc).toFloat()
                val i = ((1.77004347 + 0.00035372 * jc) * DEGREES_TO_RADIANS_D).toFloat()
                val l = positiveMod((-55.12002969 + 218.45945325 * jc) * DEGREES_TO_RADIANS_D, twoPi).toFloat()
                val w = ((44.96476227 - 0.32241464 * jc) * DEGREES_TO_RADIANS_D).toFloat()
                val o = ((131.78422574 - 0.00508664 * jc) * DEGREES_TO_RADIANS_D).toFloat()
                OrbitalElements(a, e, i, o, w, l)
            }
            Pluto -> {
                val a = (39.48211675 - 0.00031596 * jc).toFloat()
                val e = (0.24882730 + 0.00005170 * jc).toFloat()
                val i = ((17.14001206 + 0.00004818 * jc) * DEGREES_TO_RADIANS_D).toFloat()
                val l = positiveMod((238.92903833 + 145.20780515 * jc) * DEGREES_TO_RADIANS_D, twoPi).toFloat()
                val w = ((224.06891629 - 0.04062942 * jc) * DEGREES_TO_RADIANS_D).toFloat()
                val o = ((110.30393684 - 0.01183482 * jc) * DEGREES_TO_RADIANS_D).toFloat()
                OrbitalElements(a, e, i, o, w, l)
            }
            else -> throw RuntimeException("Unknown orbital elements for Solar System Object: $this")
        }
    }

    fun getHeliocentricCoordinates(date: Long): Vector3 {
        if (this == Sun) {
            return Vector3(0f, 0f, 0f)
        }
        if (this == Moon) {
            // ELP2000 returns ecliptic coordinates of date; precess to J2000 ecliptic before adding to Earth J2000.
            val earthHelio = Earth.getHeliocentricCoordinates(date)
            val moonEclOfDate = ELP2000LunarTheory.getGeocentricCoordinates(date)
            val moonEqJ2000 = precessDateToJ2000(convertToEquatorialCoordinatesOfDate(moonEclOfDate, date), date)
            val moonEclJ2000 = convertToEclipticCoordinates(moonEqJ2000)
            return earthHelio + moonEclJ2000
        }

        // Use JPL Keplerian orbital elements (VSOP87 truncated tables are deprecated)
        return heliocentricCoordinatesFromOrbitalElements(this.getOrbitalElements(date))
    }


}