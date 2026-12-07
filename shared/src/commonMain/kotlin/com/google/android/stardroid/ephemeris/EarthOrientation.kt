package com.google.android.stardroid.ephemeris

/**
 * Earth Orientation Parameters from IERS.
 * 
 * These parameters describe irregularities in Earth's rotation:
 * - Polar Motion: Wobble of Earth's rotation axis (~10m at poles)
 * - UT1-UTC: Difference between uniform time and Earth rotation time
 */
data class EarthOrientationParameters(
    val mjd: Double,              // Modified Julian Date
    val polarMotionX: Double,     // arcseconds (positive toward Greenwich)
    val polarMotionY: Double,     // arcseconds (positive toward 90°W)
    val ut1MinusUtc: Double,      // seconds (UT1 - UTC)
    val isPrediction: Boolean     // true if predicted, false if observed
) {
    companion object {
        /**
         * Parse a CSV line from eop.dat file.
         * Format: mjd,pmX,pmY,ut1-utc,isPrediction
         */
        fun fromCSV(line: String): EarthOrientationParameters? {
            return try {
                val parts = line.split(",")
                if (parts.size != 5) return null
                
                EarthOrientationParameters(
                    mjd = parts[0].toDouble(),
                    polarMotionX = parts[1].toDouble(),
                    polarMotionY = parts[2].toDouble(),
                    ut1MinusUtc = parts[3].toDouble(),
                    isPrediction = parts[4].toBoolean()
                )
            } catch (e: Exception) {
                null
            }
        }
        
        /**
         * Convert to CSV format for storage.
         */
        fun toCSV(eop: EarthOrientationParameters): String {
            return "${eop.mjd},${eop.polarMotionX},${eop.polarMotionY},${eop.ut1MinusUtc},${eop.isPrediction}"
        }
    }
}

/**
 * Global EOP data cache.
 */
object EOPData {
    private var eopList: List<EarthOrientationParameters> = emptyList()
    
    fun load(data: List<EarthOrientationParameters>) {
        eopList = data.sortedBy { it.mjd }
    }
    
    /**
     * Get EOP for a specific Modified Julian Date using binary search and linear interpolation.
     * Returns null if [eopList] is empty or [mjd] is outside the loaded range.
     * Unwraps ±1.0 s leap-second jumps in UT1-UTC before interpolating.
     */
    fun getEOPForDate(mjd: Double): EarthOrientationParameters? {
        if (eopList.isEmpty()) return null
        if (mjd < eopList.first().mjd || mjd > eopList.last().mjd) return null
        if (mjd == eopList.first().mjd) return eopList.first()
        if (mjd == eopList.last().mjd) return eopList.last()

        var lo = 0
        var hi = eopList.lastIndex
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val midMjd = eopList[mid].mjd
            when {
                midMjd < mjd -> lo = mid + 1
                midMjd > mjd -> hi = mid - 1
                else -> return eopList[mid]
            }
        }
        // lo is insertion index; hi = lo - 1
        val a = eopList[hi]
        val b = eopList[lo]
        val span = b.mjd - a.mjd
        if (span <= 0.0) return a
        val t = (mjd - a.mjd) / span

        // Unwrap ±1.0 s leap-second discontinuity in UT1-UTC
        var ut1B = b.ut1MinusUtc
        val diff = ut1B - a.ut1MinusUtc
        if (diff > 0.5) {
            ut1B -= 1.0
        } else if (diff < -0.5) {
            ut1B += 1.0
        }

        return EarthOrientationParameters(
            mjd = mjd,
            polarMotionX = a.polarMotionX + t * (b.polarMotionX - a.polarMotionX),
            polarMotionY = a.polarMotionY + t * (b.polarMotionY - a.polarMotionY),
            ut1MinusUtc = a.ut1MinusUtc + t * (ut1B - a.ut1MinusUtc),
            isPrediction = a.isPrediction || b.isPrediction
        )
    }
    
    /**
     * Get current EOP (for today).
     */
    fun getCurrentEOP(): EarthOrientationParameters? {
        val nowMJD = System.currentTimeMillis() / 86400000.0 + 40587.0
        return getEOPForDate(nowMJD)
    }
}
