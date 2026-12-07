package com.google.android.stardroid.layers

import android.content.SharedPreferences
import android.content.res.Resources
import android.graphics.Color
import com.google.android.stardroid.control.AstronomerModel
import com.google.android.stardroid.ephemeris.EphemerisCalculator
import com.google.android.stardroid.math.DEGREES_TO_RADIANS_D
import com.google.android.stardroid.math.RaDec
import com.google.android.stardroid.math.Vector3
import com.google.android.stardroid.math.getGeocentricCoords
import com.google.android.stardroid.math.getPrecessionMatrix
import com.google.android.stardroid.math.precessDateToJ2000
import com.google.android.stardroid.renderables.ImagePrimitive
import com.google.android.stardroid.renderables.LinePrimitive
import com.google.android.stardroid.renderables.PointPrimitive
import com.google.android.stardroid.renderables.TextPrimitive
import com.google.android.stardroid.renderer.RendererObjectManager.UpdateType
import org.cosmosmataro.skymap.R
import java.util.EnumSet

/**
 * Renders 24-hour sky trajectory arcs (-12h to +12h around model time) for the Sun,
 * Moon, and Galactic Center (Milky Way core), with hourly tick marks.
 */
class SkyArcsLayer(
    private val model: AstronomerModel,
    resources: Resources,
    private val prefs: SharedPreferences
) : AbstractLayer(resources, prefs) {

    override val layerDepthOrder = 51
    override val layerNameId = R.string.show_sky_arcs_pref
    override val preferenceId = PREF_SHOW_SKY_ARCS

    private var currentLineList: List<LinePrimitive> = emptyList()
    private val emptyTextList = emptyList<TextPrimitive>()
    private val emptyPointList = emptyList<PointPrimitive>()
    private val emptyImageList = emptyList<ImagePrimitive>()

    private var lastCalculatedTimeMillis: Long = 0L

    override fun initialize() {
        rebuildArcsIfVisible()
    }

    override fun setVisible(visible: Boolean) {
        super.setVisible(visible)
        if (visible) {
            rebuildArcsIfVisible()
        } else {
            currentLineList = emptyList()
            refresh()
        }
    }

    override fun updateLayerForControllerChange() {
        val now = model.time.time
        if (kotlin.math.abs(now - lastCalculatedTimeMillis) > 60_000L || currentLineList.isEmpty()) {
            rebuildArcsIfVisible()
        }
    }

    fun rebuildArcsIfVisible() {
        if (!prefs.getBoolean(preferenceId, false)) {
            currentLineList = emptyList()
            refresh()
            return
        }

        val centerTime = model.time.time
        lastCalculatedTimeMillis = centerTime

        val lines = ArrayList<LinePrimitive>()
        // Sun arc (amber)
        buildBodyArc(
            centerTime = centerTime,
            color = abgr(210, 255, 193, 7),
            lineWidth = 1.6f,
            raDecProvider = { t -> EphemerisCalculator.getSunRaDec(t) },
            outLines = lines
        )
        // Moon arc (ice blue) in J2000 with topocentric parallax matching Moon layer
        buildBodyArc(
            centerTime = centerTime,
            color = abgr(210, 144, 202, 249),
            lineWidth = 1.4f,
            raDecProvider = { t -> EphemerisCalculator.getMoonRaDecJ2000(t, model.location) },
            outLines = lines
        )
        // Galactic Center arc (violet)
        buildBodyArc(
            centerTime = centerTime,
            color = abgr(200, 206, 147, 216),
            lineWidth = 1.4f,
            raDecProvider = { EphemerisCalculator.getGalacticCenterRaDec() },
            outLines = lines
        )

        currentLineList = lines
        refresh()
    }

    private fun buildBodyArc(
        centerTime: Long,
        color: Int,
        lineWidth: Float,
        raDecProvider: (Long) -> RaDec,
        outLines: MutableList<LinePrimitive>
    ) {
        val halfSpanMs = 12 * 3_600_000L
        val stepMs = 15 * 60_000L
        val tickIntervalMs = 3_600_000L

        // Past (-12h .. 0): solid line
        val pastLine = LinePrimitive(color, mutableListOf(), lineWidth)
        var t = centerTime - halfSpanMs
        while (t <= centerTime) {
            pastLine.vertices.add(diurnalPoint(t, centerTime, raDecProvider))
            if ((t - centerTime) % tickIntervalMs == 0L) {
                addTick(t, centerTime, color, raDecProvider, outLines)
            }
            t += stepMs
        }
        pastLine.vertices.add(diurnalPoint(centerTime, centerTime, raDecProvider))
        if (pastLine.vertices.size > 1) {
            outLines.add(pastLine)
        }

        // Future (0 .. +12h): dashed line (every other 15-min segment)
        var futureT = centerTime
        val endTime = centerTime + halfSpanMs
        var drawDash = true
        while (futureT < endTime) {
            val nextT = (futureT + stepMs).coerceAtMost(endTime)
            if (drawDash) {
                val seg = LinePrimitive(color, mutableListOf(), lineWidth)
                seg.vertices.add(diurnalPoint(futureT, centerTime, raDecProvider))
                seg.vertices.add(diurnalPoint(nextT, centerTime, raDecProvider))
                outLines.add(seg)
            }
            if ((nextT - centerTime) % tickIntervalMs == 0L) {
                addTick(nextT, centerTime, color, raDecProvider, outLines)
            }
            drawDash = !drawDash
            futureT = nextT
        }
    }

    private fun diurnalPoint(
        time: Long,
        centerTime: Long,
        raDecProvider: (Long) -> RaDec
    ): Vector3 {
        val vJ2000 = getGeocentricCoords(raDecProvider(time))
        val vDate = getPrecessionMatrix(time) * vJ2000
        val offsetMs = time - centerTime
        // Rotate around the celestial pole of date by sidereal rate (86164.0905 s/day)
        val angleRad = -(offsetMs / SIDEREAL_DAY_MS) * 2.0 * kotlin.math.PI
        val cosA = kotlin.math.cos(angleRad).toFloat()
        val sinA = kotlin.math.sin(angleRad).toFloat()
        val vRot = Vector3(
            vDate.x * cosA - vDate.y * sinA,
            vDate.x * sinA + vDate.y * cosA,
            vDate.z
        )
        val result = precessDateToJ2000(vRot, centerTime)
        result.normalize()
        return result
    }

    private fun addTick(
        time: Long,
        centerTime: Long,
        color: Int,
        raDecProvider: (Long) -> RaDec,
        outLines: MutableList<LinePrimitive>
    ) {
        val p0 = diurnalPoint(time, centerTime, raDecProvider)
        val p1 = diurnalPoint(time + 5 * 60_000L, centerTime, raDecProvider)
        val tangent = p1 - p0
        if (tangent.length2 > 0f) {
            tangent.normalize()
            val perp = p0 * tangent
            perp.normalize()
            val tickSize = 0.008f
            val tickLine = LinePrimitive(color, mutableListOf(), 1.2f)
            tickLine.vertices.add(p0 + perp * tickSize)
            tickLine.vertices.add(p0 - perp * tickSize)
            outLines.add(tickLine)
        }
    }

    private fun refresh() {
        redraw(
            emptyTextList,
            emptyPointList,
            currentLineList,
            emptyList(),
            emptyImageList,
            EnumSet.of(UpdateType.Reset)
        )
    }

    private fun abgr(a: Int, r: Int, g: Int, b: Int): Int {
        return ((a and 0xff) shl 24) or ((b and 0xff) shl 16) or ((g and 0xff) shl 8) or (r and 0xff)
    }

    companion object {
        const val PREF_SHOW_SKY_ARCS = "source_provider.sky_arcs"
        private const val SIDEREAL_DAY_MS = 86_164_090.5
    }
}
