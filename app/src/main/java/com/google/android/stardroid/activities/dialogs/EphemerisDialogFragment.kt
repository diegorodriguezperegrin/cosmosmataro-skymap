package com.google.android.stardroid.activities.dialogs

import android.app.AlertDialog
import android.app.Dialog
import android.os.Bundle
import android.view.LayoutInflater
import android.widget.TextView
import androidx.fragment.app.DialogFragment
import com.google.android.stardroid.activities.DynamicStarMapActivity
import com.google.android.stardroid.ephemeris.EphemerisCalculator
import org.cosmosmataro.skymap.R
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Displays Sun, Moon, Twilight, Golden/Blue Hour, and Galactic Center ephemeris
 * for the current model time (including Time Travel) and observer location.
 */
class EphemerisDialogFragment : DialogFragment() {

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val activity = requireActivity() as DynamicStarMapActivity
        val model = activity.model
        val timeMillis = model.time.time
        val location = model.location

        val cal = Calendar.getInstance().apply {
            timeInMillis = timeMillis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val dayStartMillis = cal.timeInMillis

        val summary = EphemerisCalculator.calculateDaySummary(timeMillis, dayStartMillis, location)

        val view = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_ephemeris, null)

        val dateTimeFmt = SimpleDateFormat("EEE, d MMM yyyy HH:mm", Locale.getDefault())
        val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())

        fun fmtTime(millis: Long?): String = if (millis != null) timeFmt.format(Date(millis)) else "--:--"
        fun fmtCoords(c: EphemerisCalculator.HorizontalCoords): String =
            String.format(Locale.US, "Az: %.1f°  |  Alt: %.1f°", c.azimuthDeg, c.altitudeDeg)

        view.findViewById<TextView>(R.id.ephem_header_date).text = dateTimeFmt.format(Date(timeMillis))
        view.findViewById<TextView>(R.id.ephem_header_location).text = String.format(
            Locale.US,
            getString(R.string.ephem_location_format),
            location.latitude,
            location.longitude
        )

        val sun = summary.sun
        view.findViewById<TextView>(R.id.ephem_sun_position).text = fmtCoords(sun.current)
        view.findViewById<TextView>(R.id.ephem_sun_rise_set).text = getString(
            R.string.ephem_rise_set_transit_format,
            fmtTime(sun.sunriseMillis),
            fmtTime(sun.sunsetMillis),
            fmtTime(sun.transitMillis),
            sun.transitAltitudeDeg
        )
        view.findViewById<TextView>(R.id.ephem_sun_golden_blue).text = getString(
            R.string.ephem_golden_blue_format,
            fmtTime(sun.goldenHourMorningStartMillis),
            fmtTime(sun.goldenHourMorningEndMillis),
            fmtTime(sun.goldenHourEveningStartMillis),
            fmtTime(sun.goldenHourEveningEndMillis),
            fmtTime(sun.blueHourMorningStartMillis),
            fmtTime(sun.blueHourMorningEndMillis),
            fmtTime(sun.blueHourEveningStartMillis),
            fmtTime(sun.blueHourEveningEndMillis)
        )
        view.findViewById<TextView>(R.id.ephem_sun_twilights).text = getString(
            R.string.ephem_twilights_format,
            fmtTime(sun.civilDawnMillis),
            fmtTime(sun.civilDuskMillis),
            fmtTime(sun.nauticalDawnMillis),
            fmtTime(sun.nauticalDuskMillis),
            fmtTime(sun.astronomicalDawnMillis),
            fmtTime(sun.astronomicalDuskMillis)
        )

        val moon = summary.moon
        val phaseLabel = getString(
            when (moon.phase) {
                EphemerisCalculator.MoonPhase.NEW_MOON -> R.string.moon_phase_new
                EphemerisCalculator.MoonPhase.WAXING_CRESCENT -> R.string.moon_phase_waxing_crescent
                EphemerisCalculator.MoonPhase.FIRST_QUARTER -> R.string.moon_phase_first_quarter
                EphemerisCalculator.MoonPhase.WAXING_GIBBOUS -> R.string.moon_phase_waxing_gibbous
                EphemerisCalculator.MoonPhase.FULL_MOON -> R.string.moon_phase_full
                EphemerisCalculator.MoonPhase.WANING_GIBBOUS -> R.string.moon_phase_waning_gibbous
                EphemerisCalculator.MoonPhase.LAST_QUARTER -> R.string.moon_phase_last_quarter
                EphemerisCalculator.MoonPhase.WANING_CRESCENT -> R.string.moon_phase_waning_crescent
            }
        )
        view.findViewById<TextView>(R.id.ephem_moon_phase).text =
            String.format(Locale.US, "%s (%.0f%%)", phaseLabel, moon.illuminationPercent)
        view.findViewById<TextView>(R.id.ephem_moon_position).text = fmtCoords(moon.current)
        view.findViewById<TextView>(R.id.ephem_moon_rise_set).text = getString(
            R.string.ephem_rise_set_transit_format,
            fmtTime(moon.moonriseMillis),
            fmtTime(moon.moonsetMillis),
            fmtTime(moon.transitMillis),
            moon.transitAltitudeDeg
        )

        val gc = summary.galacticCenter
        view.findViewById<TextView>(R.id.ephem_gc_position).text = fmtCoords(gc.current)
        view.findViewById<TextView>(R.id.ephem_gc_rise_set).text = getString(
            R.string.ephem_rise_set_transit_format,
            fmtTime(gc.riseMillis),
            fmtTime(gc.setMillis),
            fmtTime(gc.transitMillis),
            gc.transitAltitudeDeg
        )

        return AlertDialog.Builder(requireContext())
            .setTitle(R.string.ephem_dialog_title)
            .setView(view)
            .setPositiveButton(android.R.string.ok, null)
            .create()
    }
}
