// Copyright 2008 Google Inc.
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//     http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.
package com.google.android.stardroid.renderer

import android.content.res.Resources
import android.opengl.GLES20
import android.opengl.Matrix
import com.google.android.stardroid.math.MathUtils
import com.google.android.stardroid.math.PI
import com.google.android.stardroid.math.TWO_PI
import com.google.android.stardroid.math.Vector3
import com.google.android.stardroid.renderer.shader.TextureShaderProgram
import com.google.android.stardroid.renderer.util.SearchHelper
import com.google.android.stardroid.renderer.util.TextureManager
import com.google.android.stardroid.renderer.util.TextureReference
import com.google.android.stardroid.renderer.util.TexturedQuad
import org.cosmosmataro.skymap.R
import javax.microedition.khronos.opengles.GL10
import kotlin.math.min

class SearchArrow {
    // The arrow quad is 10% of the screen width or height, whichever is smaller.
    private val ARROW_SIZE = 0.1f
    // The circle quad is 40% of the screen width or height, whichever is smaller.
    private val CIRCLE_SIZE = 0.4f

    // The target position is (1, theta, phi) in spherical coordinates.
    private var mTargetTheta = 0f
    private var mTargetPhi = 0f
    private var mCircleQuad: TexturedQuad? = null
    private var mArrowQuad: TexturedQuad? = null
    private var mArrowOffset = 0f
    private var mCircleSizeFactor = 0f
    private var mArrowSizeFactor = 0f
    private var mFullCircleScaleFactor = 0f

    private var mArrowTex: TextureReference? = null
    private var mCircleTex: TextureReference? = null
    private var mLastAngle = 0f

    private val baseModel = FloatArray(16)
    private val circleModel = FloatArray(16)
    private val circleMVP = FloatArray(16)
    private val arrowModel = FloatArray(16)
    private val arrowMVP = FloatArray(16)

    fun reloadTextures(gl: GL10, res: Resources?, textureManager: TextureManager) {
        mArrowTex = textureManager.getTextureFromResource(gl, R.drawable.arrow)
        mCircleTex = textureManager.getTextureFromResource(gl, R.drawable.arrowcircle)
        if (mArrowQuad != null) {
            mArrowQuad?.setTexture(mArrowTex)
        } else if (mArrowSizeFactor > 1f && mArrowTex != null) {
            mArrowQuad = TexturedQuad(
                mArrowTex!!,
                0f, 0f, 0f,
                0.5f, 0f, 0f,
                0f, 0.5f, 0f
            )
        }
        if (mCircleQuad != null) {
            mCircleQuad?.setTexture(mCircleTex)
        } else if (mCircleSizeFactor > 1f && mCircleTex != null) {
            mCircleQuad = TexturedQuad(
                mCircleTex!!,
                0f, 0f, 0f,
                0.5f, 0f, 0f,
                0f, 0.5f, 0f
            )
        }
    }

    fun resize(gl: GL10?, screenWidth: Int, screenHeight: Int, fullCircleSize: Float) {
        mArrowSizeFactor = ARROW_SIZE * min(screenWidth.toFloat(), screenHeight.toFloat())
        mFullCircleScaleFactor = fullCircleSize
        mCircleSizeFactor = CIRCLE_SIZE * mFullCircleScaleFactor
        mArrowOffset = mCircleSizeFactor + mArrowSizeFactor

        if (mArrowTex != null) {
            mArrowQuad = TexturedQuad(
                mArrowTex!!,
                0f, 0f, 0f,
                0.5f, 0f, 0f,
                0f, 0.5f, 0f
            )
        }

        if (mCircleTex != null) {
            mCircleQuad = TexturedQuad(
                mCircleTex!!,
                0f, 0f, 0f,
                0.5f, 0f, 0f,
                0f, 0.5f, 0f
            )
        }
    }

    fun draw(
        gl: GL10, lookDir: Vector3, upDir: Vector3, searchHelper: SearchHelper,
        nightVisionMode: Boolean, shader: TextureShaderProgram, projectionMatrix: FloatArray?
    ) {
        if (lookDir.length2 < 0.0001f || upDir.length2 < 0.0001f || projectionMatrix == null) {
            return
        }

        val clampedLookY = lookDir.y.coerceIn(-1f, 1f)
        val lookPhi = MathUtils.acos(clampedLookY)
        val lookTheta = MathUtils.atan2(lookDir.z, lookDir.x)

        // Positive diffPhi means you need to look up.
        val diffPhi = lookPhi - mTargetPhi

        // Positive diffTheta means you need to look right.
        var diffTheta = lookTheta - mTargetTheta

        // diffTheta could potentially be in the range from (-2*Pi, 2*Pi), but we need it in the range (-Pi, Pi).
        if (diffTheta > PI) {
            diffTheta -= TWO_PI
        } else if (diffTheta < -PI) {
            diffTheta += TWO_PI
        }

        var angle = MathUtils.atan2(diffPhi, diffTheta)

        val roll = angleBetweenVectorsWithRespectToAxis(Vector3(0f, 1f, 0f), upDir, lookDir)
        angle += roll

        // Distance is a normalized value of the distance.
        val distance = 1.0f / (1.414f * PI) *
                MathUtils.sqrt(diffTheta * diffTheta + diffPhi * diffPhi)

        // Prevent rapid spinning when very close to the target.
        if (distance > 0.005f) { // ~0.9 degrees threshold
            mLastAngle = angle
        } else {
            angle = mLastAngle
        }

        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)

        // Rotate in Z. Matrix.setRotateM takes angle in degrees.
        Matrix.setRotateM(baseModel, 0, angle * 180.0f / PI, 0f, 0f, -1f)

        // 0 means the circle is not expanded at all. 1 means fully expanded.
        val expandFactor = searchHelper.transitionFactor

        val r: Float
        val g: Float
        val b: Float
        val a: Float
        if (nightVisionMode) {
            r = if (expandFactor > 0.05f) 1.0f else 0.6f
            g = 0f
            b = 0f
            a = if (expandFactor > 0.05f) 0.7f else 1.0f
        } else {
            if (expandFactor > 0.05f) {
                r = 1.0f
                g = 0.5f
                b = 0f
                a = 0.7f
            } else {
                r = 1.0f - distance
                g = 0f
                b = distance
                a = 1.0f
            }
        }

        // 1. Draw Circle
        val circleScale = mFullCircleScaleFactor * expandFactor +
                mCircleSizeFactor * (1f - expandFactor)

        Matrix.scaleM(circleModel, 0, baseModel, 0, circleScale, circleScale, circleScale)
        Matrix.multiplyMM(circleMVP, 0, projectionMatrix, 0, circleModel, 0)
        mCircleQuad?.draw(gl, shader, circleMVP, r, g, b, a)

        // 2. Draw Arrow (visible whenever approaching or not fully centered)
        if (expandFactor < 0.95f) {
            val arrowAlpha = a * (1.0f - expandFactor)
            Matrix.translateM(arrowModel, 0, baseModel, 0, mArrowOffset * 0.5f, 0f, 0f)
            Matrix.scaleM(
                arrowModel,
                0,
                arrowModel,
                0,
                mArrowSizeFactor,
                mArrowSizeFactor,
                mArrowSizeFactor
            )
            Matrix.multiplyMM(arrowMVP, 0, projectionMatrix, 0, arrowModel, 0)
            mArrowQuad?.draw(gl, shader, arrowMVP, r, g, b, arrowAlpha)
        }

        GLES20.glDisable(GLES20.GL_BLEND)
    }

    fun setTarget(position: Vector3) {
        val normPos = position.normalizedCopy()
        if (normPos.length2 < 0.0001f) return
        val clampedY = normPos.y.coerceIn(-1f, 1f)
        mTargetPhi = MathUtils.acos(clampedY)
        mTargetTheta = MathUtils.atan2(normPos.z, normPos.x)
    }

    companion object {
        private fun angleBetweenVectorsWithRespectToAxis(
            v1: Vector3,
            v2: Vector3,
            axis: Vector3
        ): Float {
            if (axis.length2 < 0.0001f) return 0f
            val axisNorm = axis.normalizedCopy()
            var v1proj = v1.minus(v1.projectOnto(axisNorm))
            if (v1proj.length2 < 0.0001f) return 0f
            v1proj = v1proj.normalizedCopy()

            val perp = axisNorm * v1proj
            val cosAngle = (v1proj dot v2).coerceIn(-1f, 1f)
            val sinAngle = -(perp dot v2)

            return MathUtils.atan2(sinAngle, cosAngle)
        }
    }
}
