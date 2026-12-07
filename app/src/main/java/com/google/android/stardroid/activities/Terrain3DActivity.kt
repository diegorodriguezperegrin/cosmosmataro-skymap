package com.google.android.stardroid.activities

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.stardroid.ephemeris.EphemerisCalculator
import com.google.android.stardroid.math.LatLong
import com.google.android.stardroid.math.normalizeAngle
import com.google.android.stardroid.planner.HorizonPanoramaView
import com.google.android.stardroid.planner.TerrainElevationRepository
import org.cosmosmataro.skymap.R
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * PeakFinder / udeuschle-style 360° Horizon Panorama View with layered Terrarium terrain silhouettes
 * and celestial trajectories (Sun, Moon, Galactic Center).
 */
class Terrain3DActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_LAT = "extra_lat"
        const val EXTRA_LON = "extra_lon"
        const val EXTRA_TIME_MILLIS = "extra_time_millis"
        const val EXTRA_INITIAL_AZIMUTH = "extra_initial_az"
        const val EXTRA_INITIAL_ALTITUDE = "extra_initial_alt"
    }

    private lateinit var panoramaView: HorizonPanoramaView
    private lateinit var repo: TerrainElevationRepository
    private lateinit var headerText: TextView
    private lateinit var statusText: TextView
    private lateinit var btnFocal: Button
    private lateinit var btnHeight: Button
    private lateinit var seekBar: SeekBar

    private val meshExecutor = Executors.newSingleThreadExecutor()
    private val focalPresets = doubleArrayOf(18.0, 35.0, 50.0, 100.0, 200.0, 500.0)
    private var focalIdx = 1 // 35mm default for wide horizon panorama
    private var droneMode = false

    private lateinit var observerLoc: LatLong
    private var dayStartMillis: Long = 0L
    private var minuteOfDay: Int = 720

    private var lastTouchX = 0f
    private var lastTouchY = 0f

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_terrain_3d)
        applySystemBarInsets(findViewById(R.id.t3d_top_hud), findViewById(R.id.t3d_bottom_bar))

        val lat = intent.getFloatExtra(EXTRA_LAT, 41.5381f)
        val lon = intent.getFloatExtra(EXTRA_LON, 2.4445f)
        observerLoc = LatLong(lat, lon)

        val initialTime = intent.getLongExtra(EXTRA_TIME_MILLIS, System.currentTimeMillis())
        val cal = Calendar.getInstance().apply { timeInMillis = initialTime }
        minuteOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        dayStartMillis = cal.timeInMillis

        headerText = findViewById(R.id.t3d_header_text)
        statusText = findViewById(R.id.t3d_status_text)
        btnFocal = findViewById(R.id.t3d_btn_focal)
        btnHeight = findViewById(R.id.t3d_btn_height)
        seekBar = findViewById(R.id.t3d_time_seekbar)

        repo = TerrainElevationRepository(this)
        panoramaView = findViewById(R.id.terrain_3d_gl)
        panoramaView.observerLoc = observerLoc
        panoramaView.timeMillis = selectedTimeMillis()
        panoramaView.cameraAzimuthDeg = intent.getDoubleExtra(EXTRA_INITIAL_AZIMUTH, 180.0)
        panoramaView.cameraAltitudeDeg = intent.getDoubleExtra(EXTRA_INITIAL_ALTITUDE, 4.0)
        panoramaView.focalLengthMm = focalPresets[focalIdx]

        panoramaView.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastTouchX = event.x
                    lastTouchY = event.y
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.x - lastTouchX
                    val dy = event.y - lastTouchY
                    lastTouchX = event.x
                    lastTouchY = event.y
                    val sensitivity = (24.0 / panoramaView.focalLengthMm) * 0.14
                    panoramaView.cameraAzimuthDeg = normalizeAngle(panoramaView.cameraAzimuthDeg - dx * sensitivity)
                    panoramaView.cameraAltitudeDeg = (panoramaView.cameraAltitudeDeg + dy * sensitivity).coerceIn(-30.0, 85.0)
                    panoramaView.invalidate()
                    updateHeader()
                }
            }
            true
        }

        btnFocal.setOnClickListener {
            focalIdx = (focalIdx + 1) % focalPresets.size
            val f = focalPresets[focalIdx]
            panoramaView.focalLengthMm = f
            btnFocal.text = "${f.toInt()}mm"
            panoramaView.invalidate()
            updateHeader()
        }

        btnHeight.setOnClickListener {
            droneMode = !droneMode
            val h = if (droneMode) 120.0 else 1.7
            panoramaView.cameraHeightAboveGroundM = h
            btnHeight.text = if (droneMode) "120m" else "1.7m"
            reloadHorizonAsync()
        }

        findViewById<Button>(R.id.t3d_btn_aim_sun).setOnClickListener {
            val c = EphemerisCalculator.getSunHorizontal(selectedTimeMillis(), observerLoc)
            aimAt(c.azimuthDeg, c.altitudeDeg)
        }
        findViewById<Button>(R.id.t3d_btn_aim_moon).setOnClickListener {
            val c = EphemerisCalculator.getMoonHorizontal(selectedTimeMillis(), observerLoc)
            aimAt(c.azimuthDeg, c.altitudeDeg)
        }
        findViewById<Button>(R.id.t3d_btn_aim_gc).setOnClickListener {
            val c = EphemerisCalculator.getGalacticCenterHorizontal(selectedTimeMillis(), observerLoc)
            aimAt(c.azimuthDeg, c.altitudeDeg)
        }

        seekBar.progress = minuteOfDay
        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                minuteOfDay = progress
                panoramaView.timeMillis = selectedTimeMillis()
                panoramaView.invalidate()
                updateHeader()
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })

        updateHeader()
        reloadHorizonAsync()
    }

    private fun reloadHorizonAsync() {
        statusText.setText(R.string.t3d_loading_mesh)
        val h = panoramaView.cameraHeightAboveGroundM
        meshExecutor.execute {
            val obsElev = panoramaView.computeHorizonBandsBlocking(repo, observerLoc, h)
            runOnUiThread {
                statusText.text = if (obsElev != null) {
                    String.format(Locale.US, getString(R.string.t3d_mesh_ready_fmt), obsElev)
                } else {
                    getString(R.string.planner_terrain_unavailable)
                }
            }
        }
    }

    private fun aimAt(azDeg: Double, altDeg: Double) {
        panoramaView.cameraAzimuthDeg = normalizeAngle(azDeg)
        panoramaView.cameraAltitudeDeg = altDeg.coerceIn(-30.0, 85.0)
        panoramaView.invalidate()
        updateHeader()
    }

    private fun selectedTimeMillis(): Long = dayStartMillis + minuteOfDay * 60_000L

    private fun updateHeader() {
        val dtFmt = SimpleDateFormat("d MMM yyyy · HH:mm", Locale.getDefault())
        headerText.text = String.format(
            Locale.US,
            "%s  |  %dmm  |  Az %.1f° · Alt %.1f°",
            dtFmt.format(Date(selectedTimeMillis())),
            panoramaView.focalLengthMm.toInt(),
            panoramaView.cameraAzimuthDeg,
            panoramaView.cameraAltitudeDeg
        )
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

    override fun onDestroy() {
        super.onDestroy()
        meshExecutor.shutdownNow()
    }
}
