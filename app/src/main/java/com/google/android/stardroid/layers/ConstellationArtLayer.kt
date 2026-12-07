package com.google.android.stardroid.layers

import android.content.SharedPreferences
import android.content.res.AssetManager
import android.content.res.Resources
import android.graphics.BitmapFactory
import android.util.Log
import com.google.android.stardroid.math.Vector3
import com.google.android.stardroid.renderables.AbstractAstronomicalRenderable
import com.google.android.stardroid.renderables.AstronomicalRenderable
import com.google.android.stardroid.renderables.ImagePrimitive
import com.google.android.stardroid.util.MiscUtil
import org.cosmosmataro.skymap.R
import org.json.JSONArray
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.util.ArrayList

/**
 * Layer for displaying constellation art images.
 * Data is loaded from "hevelius/art_metadata.json" in assets,
 * with exact 3D orientation vectors (cx,cy,cz, ux,uy,uz, vx,vy,vz)
 * calculated from anchor stars.
 */
class ConstellationArtLayer(
    private val assetManager: AssetManager,
    resources: Resources,
    preferences: SharedPreferences
) : AbstractRenderablesLayer(resources, false, preferences) {

    override val layerDepthOrder = 5 // Below ConstellationsLayer (10) so art renders underneath lines

    override val layerNameId = R.string.show_constellation_art_pref

    override val preferenceId = "source_provider.constellation_art"

    override fun initializeAstroSources(sources: ArrayList<AstronomicalRenderable>) {
        val metadata = loadMetadata()
        for (item in metadata) {
            try {
                // Load Bitmap
                val imagePath = "hevelius/" + item.fileName
                val stream = assetManager.open(imagePath)
                val bitmap = BitmapFactory.decodeStream(stream)
                stream.close()

                if (bitmap == null) {
                    Log.e(TAG, "Failed to decode bitmap: $imagePath")
                    continue
                }

                val location = Vector3(item.cx.toFloat(), item.cy.toFloat(), item.cz.toFloat())
                val u = Vector3(item.ux.toFloat(), item.uy.toFloat(), item.uz.toFloat())
                val v = Vector3(item.vx.toFloat(), item.vy.toFloat(), item.vz.toFloat())

                val renderable = ConstellationArt(
                    location,
                    bitmap,
                    u,
                    v,
                    resources,
                    item.name
                )
                sources.add(renderable)

            } catch (e: Exception) {
                Log.e(TAG, "Error loading constellation art: ${item.fileName}", e)
            }
        }
    }

    data class ArtMetadata(
        val id: String,
        val name: String,
        val fileName: String,
        val ra: Double,
        val dec: Double,
        val cx: Double,
        val cy: Double,
        val cz: Double,
        val ux: Double,
        val uy: Double,
        val uz: Double,
        val vx: Double,
        val vy: Double,
        val vz: Double
    )

    private fun loadMetadata(): List<ArtMetadata> {
        val list = ArrayList<ArtMetadata>()
        try {
            val inputStream = assetManager.open("hevelius/art_metadata.json")
            val reader = BufferedReader(InputStreamReader(inputStream))
            val sb = StringBuilder()
            var line: String?
            while (reader.readLine().also { line = it } != null) {
                sb.append(line)
            }
            reader.close()
            
            val jsonArray = JSONArray(sb.toString())
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                list.add(ArtMetadata(
                    obj.optString("id"),
                    obj.optString("name", "Unknown"),
                    obj.getString("file"),
                    obj.getDouble("ra"),
                    obj.getDouble("dec"),
                    obj.optDouble("cx", 0.0),
                    obj.optDouble("cy", 0.0),
                    obj.optDouble("cz", 0.0),
                    obj.optDouble("ux", 0.0),
                    obj.optDouble("uy", 0.0),
                    obj.optDouble("uz", 0.0),
                    obj.optDouble("vx", 0.0),
                    obj.optDouble("vy", 0.0),
                    obj.optDouble("vz", 0.0)
                ))
            }

        } catch (e: IOException) {
            Log.e(TAG, "Failed to load art metadata", e)
        } catch (e: Exception) {
            Log.e(TAG, "JSON error", e)
        }
        return list
    }

    companion object {
        private val TAG = MiscUtil.getTag(ConstellationArtLayer::class.java)
    }

    private class ConstellationArt(
        location: Vector3,
        bitmap: android.graphics.Bitmap,
        u: Vector3,
        v: Vector3,
        resources: Resources,
        private val nameStr: String
    ) : AbstractAstronomicalRenderable() {
        private val imagePrimitive = ImagePrimitive(location, resources, bitmap, u, v)

        override val names: MutableList<String> = mutableListOf(nameStr)

        override val searchLocation: Vector3
            get() = imagePrimitive.location

        override val images: List<ImagePrimitive>
            get() = listOf(imagePrimitive)
    }
}
