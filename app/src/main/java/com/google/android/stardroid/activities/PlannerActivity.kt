package com.google.android.stardroid.activities

import android.app.DatePickerDialog
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.stardroid.ephemeris.EphemerisCalculator
import com.google.android.stardroid.ephemeris.PlannerMath
import com.google.android.stardroid.math.LatLong
import com.google.android.stardroid.planner.TerrainElevationRepository
import org.cosmosmataro.skymap.R
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.tileprovider.tilesource.XYTileSource
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.MapTileIndex
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * PhotoPills-style 2D Map Planner:
 * Displays Sun, Moon, and Galactic Center rise/set/current azimuth rays on a Topo/Satellite/OSM map
 * with real-time time scrubbing and AWS Terrarium terrain horizon obstruction checks.
 */
class PlannerActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_LAT = "extra_lat"
        const val EXTRA_LON = "extra_lon"
        const val EXTRA_TIME_MILLIS = "extra_time_millis"
        private const val RAY_DISTANCE_M = 15_000.0
    }

    private enum class MapStyle { TOPO, SATELLITE, OSM }
    private enum class PinMode { OBSERVER, SUBJECT }
    private enum class HorizonTarget { SUN, MOON, GALACTIC_CENTER }

    private lateinit var mapView: MapView
    private lateinit var titleDateTime: TextView
    private lateinit var ephemReadout: TextView
    private lateinit var terrainReadout: TextView
    private lateinit var btnMapStyle: Button
    private lateinit var btnPinMode: Button
    private lateinit var btnClearSubject: Button
    private lateinit var timeSeekBar: SeekBar
    private lateinit var btnTargetSun: Button
    private lateinit var btnTargetMoon: Button
    private lateinit var btnTargetGc: Button

    private lateinit var terrainRepo: TerrainElevationRepository
    private val terrainExecutor = Executors.newSingleThreadExecutor()

    private var observerLoc = LatLong(41.5381f, 2.4445f)
    private var subjectLoc: LatLong? = null
    private var selectedDayStartMillis: Long = 0L
    private var selectedMinuteOfDay: Int = 720
    private var mapStyle = MapStyle.TOPO
    private var pinMode = PinMode.OBSERVER
    private var horizonTarget = HorizonTarget.SUN

    private var currentSummary: EphemerisCalculator.DayEphemerisSummary? = null

    private val topoTileSource: OnlineTileSourceBase = object : XYTileSource(
        "OpenTopoMap",
        0, 17, 256, ".png",
        arrayOf(
            "https://a.tile.opentopomap.org/",
            "https://b.tile.opentopomap.org/",
            "https://c.tile.opentopomap.org/"
        )
    ) {
        override fun getTileURLString(pMapTileIndex: Long): String {
            return "$baseUrl${MapTileIndex.getZoom(pMapTileIndex)}/${MapTileIndex.getX(pMapTileIndex)}/${MapTileIndex.getY(pMapTileIndex)}.png"
        }
    }

    private val satelliteTileSource: OnlineTileSourceBase = object : XYTileSource(
        "EsriWorldImagery",
        0, 18, 256, ".jpg",
        arrayOf("https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/")
    ) {
        override fun getTileURLString(pMapTileIndex: Long): String {
            return "$baseUrl${MapTileIndex.getZoom(pMapTileIndex)}/${MapTileIndex.getY(pMapTileIndex)}/${MapTileIndex.getX(pMapTileIndex)}"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val osmConfig = Configuration.getInstance()
        osmConfig.userAgentValue = packageName
        osmConfig.osmdroidBasePath = File(cacheDir, "osmdroid")
        osmConfig.osmdroidTileCache = File(cacheDir, "osmdroid/tiles")

        setContentView(R.layout.activity_planner)
        applySystemBarInsets(findViewById(R.id.planner_top_hud), findViewById(R.id.planner_bottom_bar))
        terrainRepo = TerrainElevationRepository(this)

        val lat = intent.getFloatExtra(EXTRA_LAT, 41.5381f)
        val lon = intent.getFloatExtra(EXTRA_LON, 2.4445f)
        observerLoc = LatLong(lat, lon)

        val initialTime = intent.getLongExtra(EXTRA_TIME_MILLIS, System.currentTimeMillis())
        val cal = Calendar.getInstance().apply { timeInMillis = initialTime }
        selectedMinuteOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        selectedDayStartMillis = cal.timeInMillis

        mapView = findViewById(R.id.planner_map)
        titleDateTime = findViewById(R.id.planner_title_datetime)
        ephemReadout = findViewById(R.id.planner_ephem_readout)
        terrainReadout = findViewById(R.id.planner_terrain_readout)
        btnMapStyle = findViewById(R.id.planner_btn_map_style)
        btnPinMode = findViewById(R.id.planner_btn_pin_mode)
        btnClearSubject = findViewById(R.id.planner_btn_clear_subject)
        timeSeekBar = findViewById(R.id.planner_time_seekbar)
        btnTargetSun = findViewById(R.id.planner_target_sun)
        btnTargetMoon = findViewById(R.id.planner_target_moon)
        btnTargetGc = findViewById(R.id.planner_target_gc)

        mapView.setMultiTouchControls(true)
        mapView.controller.setZoom(13.0)
        mapView.controller.setCenter(GeoPoint(observerLoc.latitude.toDouble(), observerLoc.longitude.toDouble()))
        applyMapStyle()

        timeSeekBar.progress = selectedMinuteOfDay
        timeSeekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                selectedMinuteOfDay = progress
                recomputePlan(refreshTerrain = false)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {
                refreshTerrainAsync()
            }
        })

        findViewById<Button>(R.id.planner_btn_date).setOnClickListener { showDatePicker() }
        btnMapStyle.setOnClickListener {
            mapStyle = when (mapStyle) {
                MapStyle.TOPO -> MapStyle.SATELLITE
                MapStyle.SATELLITE -> MapStyle.OSM
                MapStyle.OSM -> MapStyle.TOPO
            }
            applyMapStyle()
        }
        btnPinMode.setOnClickListener {
            pinMode = if (pinMode == PinMode.OBSERVER) PinMode.SUBJECT else PinMode.OBSERVER
            btnPinMode.setText(
                if (pinMode == PinMode.OBSERVER) R.string.planner_pin_observer else R.string.planner_pin_subject
            )
        }
        btnClearSubject.setOnClickListener {
            subjectLoc = null
            btnClearSubject.visibility = View.GONE
            recomputePlan(refreshTerrain = true)
        }

        btnTargetSun.setOnClickListener { selectHorizonTarget(HorizonTarget.SUN) }
        btnTargetMoon.setOnClickListener { selectHorizonTarget(HorizonTarget.MOON) }
        btnTargetGc.setOnClickListener { selectHorizonTarget(HorizonTarget.GALACTIC_CENTER) }
        findViewById<Button>(R.id.planner_btn_3d).setOnClickListener { open3DView() }
        updateTargetButtonsAlpha()

        recomputePlan(refreshTerrain = true)
    }

    private fun open3DView() {
        val summary = currentSummary
        val initialAz = subjectLoc?.let { PlannerMath.distanceAndBearing(observerLoc, it).bearingDeg }
            ?: when (horizonTarget) {
                HorizonTarget.SUN -> summary?.sun?.current?.azimuthDeg ?: 180.0
                HorizonTarget.MOON -> summary?.moon?.current?.azimuthDeg ?: 180.0
                HorizonTarget.GALACTIC_CENTER -> summary?.galacticCenter?.current?.azimuthDeg ?: 180.0
            }
        val initialAlt = when (horizonTarget) {
            HorizonTarget.SUN -> summary?.sun?.current?.altitudeDeg ?: 4.0
            HorizonTarget.MOON -> summary?.moon?.current?.altitudeDeg ?: 4.0
            HorizonTarget.GALACTIC_CENTER -> summary?.galacticCenter?.current?.altitudeDeg ?: 4.0
        }.coerceIn(0.0, 45.0)

        val intent = Intent(this, Terrain3DActivity::class.java).apply {
            putExtra(Terrain3DActivity.EXTRA_LAT, observerLoc.latitude)
            putExtra(Terrain3DActivity.EXTRA_LON, observerLoc.longitude)
            putExtra(Terrain3DActivity.EXTRA_TIME_MILLIS, selectedTimeMillis())
            putExtra(Terrain3DActivity.EXTRA_INITIAL_AZIMUTH, initialAz)
            putExtra(Terrain3DActivity.EXTRA_INITIAL_ALTITUDE, initialAlt)
        }
        startActivity(intent)
    }

    private fun selectHorizonTarget(target: HorizonTarget) {
        horizonTarget = target
        updateTargetButtonsAlpha()
        refreshTerrainAsync()
    }

    private fun updateTargetButtonsAlpha() {
        btnTargetSun.alpha = if (horizonTarget == HorizonTarget.SUN) 1.0f else 0.5f
        btnTargetMoon.alpha = if (horizonTarget == HorizonTarget.MOON) 1.0f else 0.5f
        btnTargetGc.alpha = if (horizonTarget == HorizonTarget.GALACTIC_CENTER) 1.0f else 0.5f
    }

    private fun applyMapStyle() {
        when (mapStyle) {
            MapStyle.TOPO -> {
                mapView.setTileSource(topoTileSource)
                btnMapStyle.setText(R.string.planner_style_topo)
            }
            MapStyle.SATELLITE -> {
                mapView.setTileSource(satelliteTileSource)
                btnMapStyle.setText(R.string.planner_style_sat)
            }
            MapStyle.OSM -> {
                mapView.setTileSource(TileSourceFactory.MAPNIK)
                btnMapStyle.setText(R.string.planner_style_osm)
            }
        }
    }

    private fun showDatePicker() {
        val cal = Calendar.getInstance().apply { timeInMillis = selectedDayStartMillis }
        DatePickerDialog(
            this,
            { _, y, m, d ->
                val newCal = Calendar.getInstance().apply {
                    set(y, m, d, 0, 0, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                selectedDayStartMillis = newCal.timeInMillis
                recomputePlan(refreshTerrain = true)
            },
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH),
            cal.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

    private fun selectedTimeMillis(): Long {
        return selectedDayStartMillis + selectedMinuteOfDay * 60_000L
    }

    private fun recomputePlan(refreshTerrain: Boolean) {
        val ts = selectedTimeMillis()
        val summary = EphemerisCalculator.calculateDaySummary(ts, selectedDayStartMillis, observerLoc)
        currentSummary = summary

        val dtFmt = SimpleDateFormat("EEE d MMM yyyy · HH:mm", Locale.getDefault())
        val tFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        fun fmt(m: Long?) = if (m != null) tFmt.format(Date(m)) else "--:--"

        titleDateTime.text = dtFmt.format(Date(ts))
        ephemReadout.text = String.format(
            Locale.US,
            getString(R.string.planner_ephem_fmt),
            summary.sun.current.azimuthDeg, summary.sun.current.apparentAltitudeDeg,
            fmt(summary.sun.sunriseMillis), fmt(summary.sun.sunsetMillis),
            summary.moon.current.azimuthDeg, summary.moon.current.apparentAltitudeDeg, summary.moon.illuminationPercent,
            fmt(summary.moon.moonriseMillis), fmt(summary.moon.moonsetMillis),
            summary.galacticCenter.current.azimuthDeg, summary.galacticCenter.current.apparentAltitudeDeg
        )

        redrawOverlays(summary, ts)
        if (refreshTerrain) {
            refreshTerrainAsync()
        }
    }

    private fun redrawOverlays(summary: EphemerisCalculator.DayEphemerisSummary, ts: Long) {
        mapView.overlays.clear()

        // Tap / long-press receiver
        mapView.overlays.add(MapEventsOverlay(object : MapEventsReceiver {
            override fun singleTapConfirmedHelper(p: GeoPoint?): Boolean = false
            override fun longPressHelper(p: GeoPoint?): Boolean {
                p ?: return false
                val loc = LatLong(p.latitude.toFloat(), p.longitude.toFloat())
                if (pinMode == PinMode.OBSERVER) {
                    observerLoc = loc
                } else {
                    subjectLoc = loc
                    btnClearSubject.visibility = View.VISIBLE
                }
                recomputePlan(refreshTerrain = true)
                return true
            }
        }))

        // Sunrise & Sunset rays
        summary.sun.sunriseMillis?.let {
            val az = EphemerisCalculator.getSunHorizontal(it, observerLoc).azimuthDeg
            addAzimuthRay(az, Color.argb(180, 255, 193, 7), 4f)
        }
        summary.sun.sunsetMillis?.let {
            val az = EphemerisCalculator.getSunHorizontal(it, observerLoc).azimuthDeg
            addAzimuthRay(az, Color.argb(180, 255, 112, 67), 4f)
        }
        // Current Sun ray
        addAzimuthRay(summary.sun.current.azimuthDeg, Color.rgb(255, 213, 79), 7f)

        // Moonrise & Moonset rays
        summary.moon.moonriseMillis?.let {
            val az = EphemerisCalculator.getMoonHorizontal(it, observerLoc).azimuthDeg
            addAzimuthRay(az, Color.argb(160, 144, 202, 249), 3.5f)
        }
        summary.moon.moonsetMillis?.let {
            val az = EphemerisCalculator.getMoonHorizontal(it, observerLoc).azimuthDeg
            addAzimuthRay(az, Color.argb(160, 92, 107, 192), 3.5f)
        }
        // Current Moon ray
        addAzimuthRay(summary.moon.current.azimuthDeg, Color.rgb(79, 195, 247), 6f)

        // Galactic Center rise/set/current
        summary.galacticCenter.riseMillis?.let {
            val az = EphemerisCalculator.getGalacticCenterHorizontal(it, observerLoc).azimuthDeg
            addAzimuthRay(az, Color.argb(150, 186, 104, 200), 3.5f)
        }
        summary.galacticCenter.setMillis?.let {
            val az = EphemerisCalculator.getGalacticCenterHorizontal(it, observerLoc).azimuthDeg
            addAzimuthRay(az, Color.argb(150, 142, 36, 170), 3.5f)
        }
        addAzimuthRay(summary.galacticCenter.current.azimuthDeg, Color.rgb(206, 147, 216), 6f)

        // Subject line & marker
        subjectLoc?.let { subj ->
            val line = Polyline().apply {
                addPoint(GeoPoint(observerLoc.latitude.toDouble(), observerLoc.longitude.toDouble()))
                addPoint(GeoPoint(subj.latitude.toDouble(), subj.longitude.toDouble()))
                outlinePaint.color = Color.rgb(0, 229, 255)
                outlinePaint.strokeWidth = 5f
            }
            mapView.overlays.add(line)

            val subjMarker = Marker(mapView).apply {
                position = GeoPoint(subj.latitude.toDouble(), subj.longitude.toDouble())
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                title = getString(R.string.planner_subject_marker)
            }
            mapView.overlays.add(subjMarker)
        }

        // Observer marker
        val obsMarker = Marker(mapView).apply {
            position = GeoPoint(observerLoc.latitude.toDouble(), observerLoc.longitude.toDouble())
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            title = getString(R.string.planner_observer_marker)
        }
        mapView.overlays.add(obsMarker)

        mapView.invalidate()
    }

    private fun addAzimuthRay(azimuthDeg: Double, color: Int, strokeWidth: Float) {
        val end = PlannerMath.destinationPoint(observerLoc, azimuthDeg, RAY_DISTANCE_M)
        val ray = Polyline().apply {
            addPoint(GeoPoint(observerLoc.latitude.toDouble(), observerLoc.longitude.toDouble()))
            addPoint(GeoPoint(end.latitude.toDouble(), end.longitude.toDouble()))
            outlinePaint.color = color
            outlinePaint.strokeWidth = strokeWidth
        }
        mapView.overlays.add(ray)
    }

    private fun refreshTerrainAsync() {
        val obs = observerLoc
        val subj = subjectLoc
        val summary = currentSummary ?: return
        val targetCoords = when (horizonTarget) {
            HorizonTarget.SUN -> summary.sun.current
            HorizonTarget.MOON -> summary.moon.current
            HorizonTarget.GALACTIC_CENTER -> summary.galacticCenter.current
        }

        terrainReadout.setText(R.string.planner_terrain_loading)
        terrainExecutor.execute {
            val obsElev = terrainRepo.getElevationMeters(obs.latitude.toDouble(), obs.longitude.toDouble())
            val profile = terrainRepo.sampleHorizonProfile(obs, targetCoords.azimuthDeg)
            val maxHorizonDeg = profile.maxOfOrNull { it.apparentAngleDeg }

            var subjText = ""
            if (subj != null) {
                val geo = PlannerMath.distanceAndBearing(obs, subj)
                val subjElev = terrainRepo.getElevationMeters(subj.latitude.toDouble(), subj.longitude.toDouble())
                val angleStr = if (obsElev != null && subjElev != null) {
                    val ang = PlannerMath.apparentElevationAngleDeg(obsElev, subjElev, geo.distanceMeters)
                    String.format(Locale.US, " · %.1f° (Δ%.0fm)", ang, subjElev - obsElev)
                } else ""
                subjText = String.format(
                    Locale.US,
                    "\n%s: %.2f km · Az %.1f°%s",
                    getString(R.string.planner_subject_marker),
                    geo.distanceMeters / 1000.0,
                    geo.bearingDeg,
                    angleStr
                )
            }

            val obsElevStr = if (obsElev != null) String.format(Locale.US, "%.0f m", obsElev) else "--"
            val horizonStr = if (maxHorizonDeg != null) {
                val blocked = targetCoords.apparentAltitudeDeg < maxHorizonDeg
                val status = getString(if (blocked) R.string.planner_horizon_blocked else R.string.planner_horizon_clear)
                String.format(Locale.US, "%.1f° (%s)", maxHorizonDeg, status)
            } else {
                getString(R.string.planner_terrain_unavailable)
            }

            runOnUiThread {
                terrainReadout.text = String.format(
                    Locale.US,
                    getString(R.string.planner_terrain_fmt),
                    obsElevStr,
                    horizonStr,
                    subjText
                )
            }
        }
    }

    private fun applySystemBarInsets(topHud: View, bottomBar: View) {
        val baseTop = topHud.paddingTop
        val baseBottom = bottomBar.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(topHud) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(v.paddingLeft, baseTop + bars.top, v.paddingRight, v.paddingBottom)
            insets
        }
        ViewCompat.setOnApplyWindowInsetsListener(bottomBar) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(v.paddingLeft, v.paddingTop, v.paddingRight, baseBottom + bars.bottom)
            insets
        }
    }

    override fun onResume() {
        super.onResume()
        mapView.onResume()
    }

    override fun onPause() {
        super.onPause()
        mapView.onPause()
    }

    override fun onDestroy() {
        super.onDestroy()
        terrainExecutor.shutdownNow()
    }
}
