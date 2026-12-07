package com.google.android.stardroid.activities.dialogs

import android.app.AlertDialog
import android.app.Dialog
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import androidx.fragment.app.DialogFragment
import com.google.android.stardroid.activities.DynamicStarMapActivity
import com.google.android.stardroid.photo.PhotoCalculators
import org.cosmosmataro.skymap.R
import java.util.Locale

/**
 * Interactive PhotoPills-style Astrophotography Calculators dialog:
 * Spot Stars (NPF / 500), Star Trails, Hyperfocal/DoF, Field of View (+ Sky Overlay), and ND Filter.
 */
class PhotoCalculatorsDialogFragment : DialogFragment() {

    companion object {
        const val PREF_FOV_OVERLAY_ENABLED = "photo_fov_overlay_enabled"
        const val PREF_FOV_H_DEG = "photo_fov_h_deg"
        const val PREF_FOV_V_DEG = "photo_fov_v_deg"
        const val PREF_SENSOR_INDEX = "photo_calc_sensor_index"
        const val PREF_FOCAL_MM = "photo_calc_focal_mm"
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val activity = requireActivity() as DynamicStarMapActivity
        val prefs = android.preference.PreferenceManager.getDefaultSharedPreferences(activity)
        val view = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_photo_calculators, null)

        val sensorSpinner = view.findViewById<Spinner>(R.id.calc_sensor_spinner)
        val focalInput = view.findViewById<EditText>(R.id.calc_input_focal)
        val apertureInput = view.findViewById<EditText>(R.id.calc_input_aperture)
        val mpInput = view.findViewById<EditText>(R.id.calc_input_mp)
        val distInput = view.findViewById<EditText>(R.id.calc_input_distance)
        val trailsMinInput = view.findViewById<EditText>(R.id.calc_input_trails_min)
        val ndStopsInput = view.findViewById<EditText>(R.id.calc_input_nd_stops)
        val baseShutterInput = view.findViewById<EditText>(R.id.calc_input_base_shutter)
        val fovOverlayCheck = view.findViewById<CheckBox>(R.id.calc_toggle_fov_overlay)

        val resSpotStars = view.findViewById<TextView>(R.id.calc_res_spot_stars)
        val resFov = view.findViewById<TextView>(R.id.calc_res_fov)
        val resDof = view.findViewById<TextView>(R.id.calc_res_dof)
        val resTrailsNd = view.findViewById<TextView>(R.id.calc_res_trails_nd)

        val presets = PhotoCalculators.SensorPreset.values()
        val adapter = ArrayAdapter(
            requireContext(),
            android.R.layout.simple_spinner_item,
            presets.map { it.label }
        ).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        sensorSpinner.adapter = adapter

        val savedSensorIdx = prefs.getInt(PREF_SENSOR_INDEX, 0).coerceIn(0, presets.lastIndex)
        sensorSpinner.setSelection(savedSensorIdx)
        val savedFocal = prefs.getFloat(PREF_FOCAL_MM, 24f)
        focalInput.setText(if (savedFocal % 1f == 0f) savedFocal.toInt().toString() else savedFocal.toString())
        fovOverlayCheck.isChecked = prefs.getBoolean(PREF_FOV_OVERLAY_ENABLED, false)

        fun parseDoubleOr(edit: EditText, fallback: Double): Double {
            return edit.text.toString().replace(',', '.').toDoubleOrNull() ?: fallback
        }

        fun formatDuration(seconds: Double): String {
            return when {
                seconds < 1.0 -> String.format(Locale.US, "%.3f s (1/%.0f s)", seconds, 1.0 / seconds.coerceAtLeast(0.0001))
                seconds < 60.0 -> String.format(Locale.US, "%.1f s", seconds)
                else -> {
                    val mins = (seconds / 60.0).toInt()
                    val rem = seconds % 60.0
                    String.format(Locale.US, "%d min %.0f s", mins, rem)
                }
            }
        }

        fun recalculate() {
            val sensor = presets[sensorSpinner.selectedItemPosition.coerceIn(0, presets.lastIndex)]
            val focal = parseDoubleOr(focalInput, 24.0)
            val aperture = parseDoubleOr(apertureInput, 2.8)
            val mp = parseDoubleOr(mpInput, sensor.defaultMegapixels)
            val dist = parseDoubleOr(distInput, 10.0)
            val trailsMin = parseDoubleOr(trailsMinInput, 60.0)
            val ndStops = parseDoubleOr(ndStopsInput, 10.0)
            val baseShutter = parseDoubleOr(baseShutterInput, 0.01)

            val spot = PhotoCalculators.calculateSpotStars(sensor, mp, focal, aperture)
            resSpotStars.text = String.format(
                Locale.US,
                getString(R.string.calc_spot_stars_result_fmt),
                spot.npfPinpointSeconds,
                spot.npfSlightTrailSeconds,
                spot.rule500Seconds,
                spot.pixelPitchUm
            )

            val fov = PhotoCalculators.calculateFov(sensor, focal)
            resFov.text = String.format(
                Locale.US,
                getString(R.string.calc_fov_result_fmt),
                fov.horizontalDeg,
                fov.verticalDeg,
                fov.diagonalDeg
            )

            val dof = PhotoCalculators.calculateHyperfocalAndDof(sensor, focal, aperture, dist)
            val farText = if (dof.farLimitMeters.isInfinite()) "∞" else String.format(Locale.US, "%.2f m", dof.farLimitMeters)
            resDof.text = String.format(
                Locale.US,
                getString(R.string.calc_dof_result_fmt),
                dof.hyperfocalMeters,
                dof.nearLimitMeters,
                farText
            )

            val trails = PhotoCalculators.calculateStarTrails(trailsMin, spot.npfSlightTrailSeconds)
            val ndSec = PhotoCalculators.calculateNdExposure(baseShutter, ndStops)
            resTrailsNd.text = String.format(
                Locale.US,
                getString(R.string.calc_trails_nd_result_fmt),
                trails.arcDegrees,
                trails.frameCount,
                trails.timelapseDurationSeconds30fps,
                formatDuration(ndSec)
            )

            prefs.edit()
                .putInt(PREF_SENSOR_INDEX, sensorSpinner.selectedItemPosition)
                .putFloat(PREF_FOCAL_MM, focal.toFloat())
                .putFloat(PREF_FOV_H_DEG, fov.horizontalDeg.toFloat())
                .putFloat(PREF_FOV_V_DEG, fov.verticalDeg.toFloat())
                .apply()

            activity.updatePhotoFovOverlay()
        }

        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                recalculate()
            }
        }

        listOf(focalInput, apertureInput, mpInput, distInput, trailsMinInput, ndStopsInput, baseShutterInput)
            .forEach { it.addTextChangedListener(watcher) }

        sensorSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, v: View?, position: Int, id: Long) {
                recalculate()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        fovOverlayCheck.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean(PREF_FOV_OVERLAY_ENABLED, isChecked).apply()
            recalculate()
        }

        recalculate()

        return AlertDialog.Builder(requireContext())
            .setTitle(R.string.calc_dialog_title)
            .setView(view)
            .setPositiveButton(android.R.string.ok, null)
            .create()
    }
}
