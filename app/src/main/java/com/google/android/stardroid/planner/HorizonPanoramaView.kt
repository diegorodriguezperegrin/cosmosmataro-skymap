package com.google.android.stardroid.planner

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import com.google.android.stardroid.ephemeris.EphemerisCalculator
import com.google.android.stardroid.ephemeris.PlannerMath
import com.google.android.stardroid.math.LatLong
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.pow

/**
 * PeakFinder / udeuschle-style 360° Horizon Panorama View.
 * Renders layered Terrarium terrain ridge silhouettes (from 60 km to 400 m)
 * with atmospheric depth shading, cached 24h celestial arcs, Sun/Moon/Galactic Center
 * at true angular scale, and compass/elevation guides.
 */
class HorizonPanoramaView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    companion object {
        const val AZIMUTH_SAMPLES = 360 // 1° resolution around 360°
        const val DISTANCE_BANDS = 40
        private const val MIN_DIST_M = 400.0
        private const val MAX_DIST_M = 60_000.0

        private const val ARC_SAMPLES = 73 // -12h .. +12h every 20 minutes
        private const val ARC_HALF_SPAN_MS = 12L * 3_600_000L
        private const val ARC_STEP_MS = 20L * 60_000L
        private const val ARC_CACHE_TTL_MS = 60_000L

        private val CARDINALS = arrayOf("N", "NE", "E", "SE", "S", "SO", "O", "NO")
        private val CARDINAL_AZ = doubleArrayOf(0.0, 45.0, 90.0, 135.0, 180.0, 225.0, 270.0, 315.0)

        private val GRID_ALTITUDES = intArrayOf(0, 10, 20, 30, 45)
        private val GRID_LABELS = arrayOf("0°", "10°", "20°", "30°", "45°")
    }

    private val density = resources.displayMetrics.density
    private fun dp(value: Float): Float = value * density
    private fun sp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)

    // Ridge data: [bandIndex][azIndex] = apparent elevation angle in degrees
    // bandIndex 0 = farthest (60 km), bandIndex DISTANCE_BANDS-1 = nearest (400 m)
    @Volatile
    private var ridgeBands: Array<FloatArray>? = null

    @Volatile var observerLoc: LatLong = LatLong(41.5381f, 2.4445f)
    @Volatile var timeMillis: Long = System.currentTimeMillis()
    @Volatile var cameraAzimuthDeg: Double = 180.0
    @Volatile var cameraAltitudeDeg: Double = 4.0
    @Volatile var focalLengthMm: Double = 35.0
    @Volatile var cameraHeightAboveGroundM: Double = 1.7

    // Cached 24h celestial arc samples (preallocated, zero per-frame allocations)
    private val sunArcAz = DoubleArray(ARC_SAMPLES)
    private val sunArcAlt = DoubleArray(ARC_SAMPLES)
    private val moonArcAz = DoubleArray(ARC_SAMPLES)
    private val moonArcAlt = DoubleArray(ARC_SAMPLES)
    private val gcArcAz = DoubleArray(ARC_SAMPLES)
    private val gcArcAlt = DoubleArray(ARC_SAMPLES)
    private var lastArcTimeMillis: Long = Long.MIN_VALUE
    private var lastArcObserverLoc: LatLong? = null

    // Preallocated rendering objects (zero allocations in onDraw)
    private val skyPaint = Paint()
    private val ridgeFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val ridgeStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(0.9f)
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(70, 255, 255, 255)
        style = Paint.Style.STROKE
        strokeWidth = dp(0.75f)
        pathEffect = DashPathEffect(floatArrayOf(dp(4f), dp(4f)), 0f)
    }
    private val horizonLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(120, 255, 255, 255)
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(210, 255, 255, 255)
        textSize = sp(11f)
        textAlign = Paint.Align.CENTER
    }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.25f)
    }
    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val bodyLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = sp(10.5f)
        textAlign = Paint.Align.CENTER
    }

    private val ridgePath = Path()
    private val arcPath = Path()
    private var lastSkyBucket = -999
    private var lastHeight = 0

    // Precomputed band fill & stroke colors (far -> near)
    private val bandFillColors = IntArray(DISTANCE_BANDS) { i ->
        val t = i.toFloat() / (DISTANCE_BANDS - 1)
        val r = (120 * (1f - t) + 18 * t).toInt()
        val g = (140 * (1f - t) + 24 * t).toInt()
        val b = (170 * (1f - t) + 36 * t).toInt()
        Color.rgb(r, g, b)
    }
    private val bandStrokeColors = IntArray(DISTANCE_BANDS) { i ->
        val t = i.toFloat() / (DISTANCE_BANDS - 1)
        val r = (175 * (1f - t) + 70 * t).toInt()
        val g = (195 * (1f - t) + 95 * t).toInt()
        val b = (220 * (1f - t) + 125 * t).toInt()
        Color.rgb(r, g, b)
    }

    fun computeHorizonBandsBlocking(
        repo: TerrainElevationRepository,
        obs: LatLong,
        heightAboveGroundM: Double
    ): Double? {
        val groundElevRaw = repo.getElevationMeters(obs.latitude.toDouble(), obs.longitude.toDouble())
        val obsElev = (groundElevRaw ?: 0.0) + heightAboveGroundM

        val bands = Array(DISTANCE_BANDS) { FloatArray(AZIMUTH_SAMPLES) }
        for (b in 0 until DISTANCE_BANDS) {
            // b=0 is farthest (MAX_DIST_M), b=DISTANCE_BANDS-1 is nearest (MIN_DIST_M)
            val frac = 1.0 - (b.toDouble() / (DISTANCE_BANDS - 1))
            val dist = MIN_DIST_M + (MAX_DIST_M - MIN_DIST_M) * frac.pow(2.2)

            for (azIdx in 0 until AZIMUTH_SAMPLES) {
                val azDeg = azIdx.toDouble()
                val pt = PlannerMath.destinationPoint(obs, azDeg, dist)
                val elev = repo.getElevationMeters(pt.latitude.toDouble(), pt.longitude.toDouble())
                val angle = if (elev != null) {
                    PlannerMath.apparentElevationAngleDeg(obsElev, elev, dist).toFloat()
                } else {
                    -10f
                }
                bands[b][azIdx] = angle
            }
        }
        ridgeBands = bands
        postInvalidate()
        return groundElevRaw
    }

    private fun ensureArcsCached(t: Long, obs: LatLong) {
        if (lastArcObserverLoc == obs && abs(t - lastArcTimeMillis) <= ARC_CACHE_TTL_MS) {
            return
        }
        lastArcObserverLoc = obs
        lastArcTimeMillis = t
        val start = t - ARC_HALF_SPAN_MS
        for (i in 0 until ARC_SAMPLES) {
            val ts = start + i * ARC_STEP_MS
            val sun = EphemerisCalculator.getSunHorizontal(ts, obs)
            sunArcAz[i] = sun.azimuthDeg
            sunArcAlt[i] = sun.apparentAltitudeDeg

            val moon = EphemerisCalculator.getMoonHorizontal(ts, obs)
            moonArcAz[i] = moon.azimuthDeg
            moonArcAlt[i] = moon.apparentAltitudeDeg

            val gc = EphemerisCalculator.getGalacticCenterHorizontal(ts, obs)
            gcArcAz[i] = gc.azimuthDeg
            gcArcAlt[i] = gc.apparentAltitudeDeg
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val vFovDeg = (2.0 * atan(24.0 / (2.0 * focalLengthMm)) * 180.0 / PI).coerceIn(1.5, 110.0)
        val hFovDeg = vFovDeg * (w / h)

        val t = timeMillis
        val obs = observerLoc
        ensureArcsCached(t, obs)

        val sunCoords = EphemerisCalculator.getSunHorizontal(t, obs)
        val moonCoords = EphemerisCalculator.getMoonHorizontal(t, obs)
        val gcCoords = EphemerisCalculator.getGalacticCenterHorizontal(t, obs)

        // 1. Sky background gradient
        drawSkyGradient(canvas, w, h, sunCoords.altitudeDeg)

        // 2. Elevation grid lines (0°, +10°, +20°, +30°, +45°)
        drawElevationGrid(canvas, w, h, vFovDeg)

        // 3. Cached 24h Celestial Arcs (behind mountain ridges!)
        drawCachedArc(canvas, w, h, hFovDeg, vFovDeg, sunArcAz, sunArcAlt, Color.argb(140, 255, 193, 7))
        drawCachedArc(canvas, w, h, hFovDeg, vFovDeg, moonArcAz, moonArcAlt, Color.argb(140, 144, 202, 249))
        drawCachedArc(canvas, w, h, hFovDeg, vFovDeg, gcArcAz, gcArcAlt, Color.argb(140, 206, 147, 216))

        // 4. Celestial Bodies at true angular scale (behind mountain ridges!)
        val sunRadiusDeg = EphemerisCalculator.getSunAngularRadiusDeg(t)
        val moonRadiusDeg = EphemerisCalculator.getMoonAngularRadiusDeg(t, obs)
        drawCelestialBody(canvas, w, h, hFovDeg, vFovDeg, sunCoords, sunRadiusDeg, Color.rgb(255, 235, 140), "☀")
        drawCelestialBody(canvas, w, h, hFovDeg, vFovDeg, moonCoords, moonRadiusDeg, Color.rgb(245, 230, 185), "🌙")
        drawCelestialBody(canvas, w, h, hFovDeg, vFovDeg, gcCoords, 0.50, Color.rgb(206, 147, 216), "GC")

        // 5. Layered Terrarium Mountain Silhouettes (far -> near)
        val bands = ridgeBands
        if (bands != null) {
            val halfHFov = hFovDeg * 0.5
            val minAz = cameraAzimuthDeg - halfHFov - 2.0
            val maxAz = cameraAzimuthDeg + halfHFov + 2.0
            val stepDeg = if (hFovDeg < 15.0) 0.25 else 1.0
            val overdrawPx = dp(4f)

            for (b in 0 until DISTANCE_BANDS) {
                val band = bands[b]
                ridgePath.reset()
                var first = true
                var lastPx = w + overdrawPx
                var az = minAz
                while (az <= maxAz) {
                    val alt = sampleBandInterpolated(band, az)
                    val dAz = az - cameraAzimuthDeg
                    val px = (w * 0.5 + (dAz / halfHFov) * (w * 0.5)).toFloat()
                    val py = altToScreenY(alt.toDouble(), h, vFovDeg)
                    if (first) {
                        ridgePath.moveTo(px, h + overdrawPx)
                        ridgePath.lineTo(px, py)
                        first = false
                    } else {
                        ridgePath.lineTo(px, py)
                    }
                    lastPx = px
                    az += stepDeg
                }
                ridgePath.lineTo(lastPx, h + overdrawPx)
                ridgePath.close()

                ridgeFillPaint.color = bandFillColors[b]
                ridgeStrokePaint.color = bandStrokeColors[b]
                canvas.drawPath(ridgePath, ridgeFillPaint)
                canvas.drawPath(ridgePath, ridgeStrokePaint)
            }
        }

        // 6. Compass cardinal labels on 0° horizon
        val yHorizon = altToScreenY(0.0, h, vFovDeg).coerceIn(dp(32f), h - dp(56f))
        val tickHalf = dp(4f)
        val labelOffset = dp(14f)
        for (i in CARDINALS.indices) {
            val dAz = wrap180(CARDINAL_AZ[i] - cameraAzimuthDeg)
            if (abs(dAz) <= hFovDeg * 0.55) {
                val px = azToScreenX(CARDINAL_AZ[i], w, hFovDeg)
                canvas.drawLine(px, yHorizon - tickHalf, px, yHorizon + tickHalf, horizonLinePaint)
                canvas.drawText(CARDINALS[i], px, yHorizon + labelOffset, labelPaint)
            }
        }
    }

    private fun drawSkyGradient(canvas: Canvas, w: Float, h: Float, sunAlt: Double) {
        val bucket = when {
            sunAlt > 6.0 -> 3
            sunAlt > -4.0 -> 2
            sunAlt > -12.0 -> 1
            else -> 0
        }
        if (bucket != lastSkyBucket || height != lastHeight) {
            lastSkyBucket = bucket
            lastHeight = height
            val (topCol, botCol) = when (bucket) {
                3 -> Color.rgb(32, 86, 158) to Color.rgb(138, 185, 228)
                2 -> Color.rgb(42, 46, 92) to Color.rgb(218, 118, 72)
                1 -> Color.rgb(14, 22, 52) to Color.rgb(48, 66, 112)
                else -> Color.rgb(5, 8, 18) to Color.rgb(18, 26, 48)
            }
            skyPaint.shader = LinearGradient(0f, 0f, 0f, h, topCol, botCol, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, w, h, skyPaint)
    }

    private fun drawElevationGrid(canvas: Canvas, w: Float, h: Float, vFovDeg: Double) {
        val marginPx = dp(16f)
        val labelX = dp(18f)
        val labelDy = dp(3f)
        for (i in GRID_ALTITUDES.indices) {
            val alt = GRID_ALTITUDES[i]
            val py = altToScreenY(alt.toDouble(), h, vFovDeg)
            if (py in marginPx..(h - marginPx)) {
                canvas.drawLine(0f, py, w, py, if (alt == 0) horizonLinePaint else gridPaint)
                canvas.drawText(GRID_LABELS[i], labelX, py - labelDy, labelPaint)
            }
        }
    }

    private fun drawCachedArc(
        canvas: Canvas,
        w: Float,
        h: Float,
        hFovDeg: Double,
        vFovDeg: Double,
        azSamples: DoubleArray,
        altSamples: DoubleArray,
        color: Int
    ) {
        arcPaint.color = color
        arcPath.reset()
        var started = false
        var prevPx = 0f
        for (i in 0 until ARC_SAMPLES) {
            val az = azSamples[i]
            val alt = altSamples[i]
            val dAz = wrap180(az - cameraAzimuthDeg)
            if (abs(dAz) <= hFovDeg * 0.65 && alt > -10.0) {
                val px = azToScreenX(az, w, hFovDeg)
                val py = altToScreenY(alt, h, vFovDeg)
                if (!started || abs(px - prevPx) > w * 0.5f) {
                    arcPath.moveTo(px, py)
                    started = true
                } else {
                    arcPath.lineTo(px, py)
                }
                prevPx = px
            } else {
                started = false
            }
        }
        canvas.drawPath(arcPath, arcPaint)
    }

    private fun drawCelestialBody(
        canvas: Canvas,
        w: Float,
        h: Float,
        hFovDeg: Double,
        vFovDeg: Double,
        coords: EphemerisCalculator.HorizontalCoords,
        angularRadiusDeg: Double,
        color: Int,
        label: String
    ) {
        val dAz = wrap180(coords.azimuthDeg - cameraAzimuthDeg)
        if (abs(dAz) > hFovDeg * 0.6) return
        val px = azToScreenX(coords.azimuthDeg, w, hFovDeg)
        val py = altToScreenY(coords.apparentAltitudeDeg, h, vFovDeg)
        val radiusPx = ((angularRadiusDeg / (vFovDeg * 0.5)) * (h * 0.5)).toFloat().coerceAtLeast(dp(3f))

        bodyPaint.color = color
        canvas.drawCircle(px, py, radiusPx, bodyPaint)
        bodyLabelPaint.color = color
        canvas.drawText(label, px, py - radiusPx - dp(4f), bodyLabelPaint)
    }

    private fun sampleBandInterpolated(band: FloatArray, azDeg: Double): Float {
        var norm = azDeg % 360.0
        if (norm < 0.0) norm += 360.0
        val i0 = norm.toInt() % AZIMUTH_SAMPLES
        val i1 = (i0 + 1) % AZIMUTH_SAMPLES
        val frac = (norm - norm.toInt()).toFloat()
        return band[i0] * (1f - frac) + band[i1] * frac
    }

    private fun azToScreenX(azDeg: Double, w: Float, hFovDeg: Double): Float {
        val dAz = wrap180(azDeg - cameraAzimuthDeg)
        return (w * 0.5 + (dAz / (hFovDeg * 0.5)) * (w * 0.5)).toFloat()
    }

    private fun altToScreenY(altDeg: Double, h: Float, vFovDeg: Double): Float {
        val dAlt = altDeg - cameraAltitudeDeg
        return (h * 0.5 - (dAlt / (vFovDeg * 0.5)) * (h * 0.5)).toFloat()
    }

    private fun wrap180(deg: Double): Double {
        var d = (deg + 180.0) % 360.0
        if (d < 0.0) d += 360.0
        return d - 180.0
    }
}
