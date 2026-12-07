package com.google.android.stardroid.planner

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.util.Log
import android.util.LruCache
import com.google.android.stardroid.ephemeris.PlannerMath
import com.google.android.stardroid.math.LatLong
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Fetches and caches AWS/Mapzen Terrarium elevation PNG tiles (no API key required)
 * and Esri satellite imagery tiles to compute terrain elevations, horizon profiles,
 * and 3D terrain textures.
 */
class TerrainElevationRepository(context: Context) {

    private val cacheDir = File(context.cacheDir, "terrarium_tiles").apply { mkdirs() }
    private val memoryCache = LruCache<String, Bitmap>(192)
    private val failedTileTimestamps = ConcurrentHashMap<String, Long>()

    companion object {
        private const val TAG = "TerrainElevRepo"
        private const val ZOOM = 11
        private const val SAT_ZOOM = 13
        private const val FAILED_TTL_MS = 60_000L
        private const val CONNECT_TIMEOUT_MS = 5000
        private const val READ_TIMEOUT_MS = 5000
        private const val TILE_URL_FMT = "https://s3.amazonaws.com/elevation-tiles-prod/terrarium/%d/%d/%d.png"
        private const val SAT_URL_FMT = "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/%d/%d/%d"
    }

    fun getSatelliteColor(lat: Double, lon: Double): Int? {
        val coord = PlannerMath.latLonToTilePixel(lat, lon, SAT_ZOOM)
        val bitmap = getSatTileBitmap(coord.z, coord.x, coord.y) ?: return null
        if (bitmap.width <= 0 || bitmap.height <= 0) return null
        val px = coord.pixelX.coerceIn(0, bitmap.width - 1)
        val py = coord.pixelY.coerceIn(0, bitmap.height - 1)
        return bitmap.getPixel(px, py)
    }

    fun getElevationMeters(lat: Double, lon: Double): Double? {
        val coord = PlannerMath.latLonToTilePixel(lat, lon, ZOOM)
        val bitmap = getTileBitmap(coord.z, coord.x, coord.y) ?: return null
        if (bitmap.width <= 0 || bitmap.height <= 0) return null
        val px = coord.pixelX.coerceIn(0, bitmap.width - 1)
        val py = coord.pixelY.coerceIn(0, bitmap.height - 1)
        val pixel = bitmap.getPixel(px, py)
        return PlannerMath.decodeTerrariumElevationMeters(
            Color.red(pixel),
            Color.green(pixel),
            Color.blue(pixel)
        )
    }

    fun sampleHorizonProfile(
        origin: LatLong,
        bearingDeg: Double,
        maxDistanceM: Double = 20_000.0,
        stepM: Double = 500.0
    ): List<PlannerMath.HorizonProfilePoint> {
        val obsElev = getElevationMeters(origin.latitude.toDouble(), origin.longitude.toDouble())
            ?: return emptyList()

        val result = ArrayList<PlannerMath.HorizonProfilePoint>()
        var d = stepM
        while (d <= maxDistanceM) {
            val pt = PlannerMath.destinationPoint(origin, bearingDeg, d)
            val elev = getElevationMeters(pt.latitude.toDouble(), pt.longitude.toDouble())
            if (elev != null) {
                val angle = PlannerMath.apparentElevationAngleDeg(obsElev, elev, d)
                result.add(PlannerMath.HorizonProfilePoint(d, elev, angle))
            }
            d += stepM
        }
        return result
    }

    private fun decodeOptions(isDataTile: Boolean): BitmapFactory.Options {
        return BitmapFactory.Options().apply {
            if (isDataTile) {
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inPremultiplied = false
            } else {
                inPreferredConfig = Bitmap.Config.RGB_565
            }
        }
    }

    private fun getTileBitmap(z: Int, x: Int, y: Int): Bitmap? {
        val key = "${z}_${x}_${y}"
        memoryCache.get(key)?.let { return it }

        val opts = decodeOptions(isDataTile = true)
        val file = File(cacheDir, "$key.png")
        if (file.exists() && file.length() > 0L) {
            BitmapFactory.decodeFile(file.absolutePath, opts)?.let { bmp ->
                memoryCache.put(key, bmp)
                return bmp
            }
        }

        return downloadTileBitmap(
            key = key,
            urlStr = String.format(Locale.US, TILE_URL_FMT, z, x, y),
            file = file,
            options = opts
        )
    }

    private fun getSatTileBitmap(z: Int, x: Int, y: Int): Bitmap? {
        val key = "sat_${z}_${x}_${y}"
        memoryCache.get(key)?.let { return it }

        val opts = decodeOptions(isDataTile = false)
        val file = File(cacheDir, "$key.jpg")
        if (file.exists() && file.length() > 0L) {
            BitmapFactory.decodeFile(file.absolutePath, opts)?.let { bmp ->
                memoryCache.put(key, bmp)
                return bmp
            }
        }

        return downloadTileBitmap(
            key = key,
            urlStr = String.format(Locale.US, SAT_URL_FMT, z, y, x),
            file = file,
            options = opts
        )
    }

    private fun downloadTileBitmap(
        key: String,
        urlStr: String,
        file: File,
        options: BitmapFactory.Options
    ): Bitmap? {
        val now = System.currentTimeMillis()
        val failedAt = failedTileTimestamps[key]
        if (failedAt != null && (now - failedAt) < FAILED_TTL_MS) {
            return null
        }

        var conn: HttpURLConnection? = null
        var tmpFile: File? = null
        return try {
            val url = URL(urlStr)
            conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
            }
            if (conn.responseCode == HttpURLConnection.HTTP_OK) {
                val bytes = conn.inputStream.use { it.readBytes() }
                val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                if (decoded != null) {
                    tmpFile = File.createTempFile("tile_", ".tmp", cacheDir)
                    FileOutputStream(tmpFile).use { it.write(bytes) }
                    if (!tmpFile.renameTo(file)) {
                        tmpFile.delete()
                    }
                    failedTileTimestamps.remove(key)
                    memoryCache.put(key, decoded)
                    decoded
                } else {
                    failedTileTimestamps[key] = now
                    null
                }
            } else {
                Log.w(TAG, "Tile HTTP ${conn.responseCode} for $urlStr")
                failedTileTimestamps[key] = now
                null
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to download tile $urlStr: ${e.message}")
            tmpFile?.let { if (it.exists()) it.delete() }
            failedTileTimestamps[key] = now
            null
        } finally {
            conn?.disconnect()
        }
    }
}
