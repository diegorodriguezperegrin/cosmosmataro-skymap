package com.google.android.stardroid.ephemeris

import com.google.android.stardroid.math.DEGREES_TO_RADIANS
import com.google.common.truth.Truth.assertThat
import org.junit.Test

private const val TOL = 1e-5f

class OrbitalElementsTest {
    // Test values from http://www.jgiesen.de/kepler/kepler.html
    @Test
    fun testCalculateAnomaly() {
        val elements = OrbitalElements(
            distance = 0.0f,
            eccentricity= 0.0f,
            inclination= 0.0f,
            ascendingNode= 0.0f,
            perihelion= 0.0f,
            meanLongitude= 0.0f
        )
        assertThat(elements.anomaly).isWithin(TOL).of(0.0f)

        val elements2 = OrbitalElements(
            distance = 0.0f,
            eccentricity = 0.25f,
            inclination = 0.0f,
            ascendingNode = 0.0f,
            perihelion = 30 * DEGREES_TO_RADIANS,
            meanLongitude = 120 * DEGREES_TO_RADIANS
        )
        assertThat(elements2.anomaly).isWithin(TOL).of(117.54979f * DEGREES_TO_RADIANS)
    }
    @Test
    fun testCometPhysicsHighEccentricityBeforeAndAfterPerihelion() {
        val perihelionTime = 1600000000000L
        val dayMs = 86400000L

        // High eccentricity comet (e = 0.967, like Halley) 100 days BEFORE perihelion (dt < 0)
        val posBefore = CometPhysics.getHeliocentricCoordinates(
            perihelionDistanceAU = 0.586,
            eccentricity = 0.967,
            inclinationDeg = 162.3,
            ascendingNodeDeg = 58.42,
            argPerihelionDeg = 111.33,
            timeOfPerihelion = perihelionTime,
            targetDate = perihelionTime - 100 * dayMs
        )
        assertThat(posBefore.x.isNaN()).isFalse()
        assertThat(posBefore.y.isNaN()).isFalse()
        assertThat(posBefore.z.isNaN()).isFalse()
        assertThat(posBefore.length2).isGreaterThan(0f)

        // Same comet 100 days AFTER perihelion (dt > 0)
        val posAfter = CometPhysics.getHeliocentricCoordinates(
            perihelionDistanceAU = 0.586,
            eccentricity = 0.967,
            inclinationDeg = 162.3,
            ascendingNodeDeg = 58.42,
            argPerihelionDeg = 111.33,
            timeOfPerihelion = perihelionTime,
            targetDate = perihelionTime + 100 * dayMs
        )
        assertThat(posAfter.x.isNaN()).isFalse()
        assertThat(posAfter.y.isNaN()).isFalse()
        assertThat(posAfter.z.isNaN()).isFalse()
        assertThat(posAfter.length2).isGreaterThan(0f)
    }
}
