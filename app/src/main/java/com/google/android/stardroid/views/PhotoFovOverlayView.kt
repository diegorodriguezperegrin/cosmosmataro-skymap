package com.google.android.stardroid.views

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import kotlin.math.tan

/**
 * Draws a PhotoPills-style camera Field of View (FoV) framing rectangle centered on the sky map,
 * scaled accurately to the current OpenGL vertical field of view.
 */
class PhotoFovOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var screenVerticalFovDeg: Float = 45f
    private var cameraHorizontalFovDeg: Float = 73.7f
    private var cameraVerticalFovDeg: Float = 53.1f
    private var focalLengthMm: Float = 24f

    private val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(220, 0, 229, 255)
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(90, 0, 229, 255)
        style = Paint.Style.STROKE
        strokeWidth = 1.5f
        pathEffect = DashPathEffect(floatArrayOf(10f, 10f), 0f)
    }

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(230, 0, 229, 255)
        textSize = 32f
        textAlign = Paint.Align.CENTER
    }

    fun updateFov(
        screenVerticalFovDeg: Float,
        cameraHorizontalFovDeg: Float,
        cameraVerticalFovDeg: Float,
        focalLengthMm: Float
    ) {
        this.screenVerticalFovDeg = screenVerticalFovDeg.coerceIn(5f, 150f)
        this.cameraHorizontalFovDeg = cameraHorizontalFovDeg.coerceIn(0.5f, 170f)
        this.cameraVerticalFovDeg = cameraVerticalFovDeg.coerceIn(0.5f, 170f)
        this.focalLengthMm = focalLengthMm
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val degToRad = Math.PI / 180.0
        val halfScreenV = tan((screenVerticalFovDeg * 0.5) * degToRad)
        val halfScreenH = halfScreenV * (w / h)

        val halfCamH = tan((cameraHorizontalFovDeg * 0.5) * degToRad)
        val halfCamV = tan((cameraVerticalFovDeg * 0.5) * degToRad)

        val rectHalfW = ((w * 0.5) * (halfCamH / halfScreenH)).toFloat()
        val rectHalfH = ((h * 0.5) * (halfCamV / halfScreenV)).toFloat()

        val cx = w * 0.5f
        val cy = h * 0.5f

        val left = (cx - rectHalfW).coerceAtLeast(8f)
        val right = (cx + rectHalfW).coerceAtMost(w - 8f)
        val top = (cy - rectHalfH).coerceAtLeast(8f)
        val bottom = (cy + rectHalfH).coerceAtMost(h - 8f)

        canvas.drawRect(left, top, right, bottom, framePaint)

        // Rule of thirds guides if large enough
        if (right - left > 120f && bottom - top > 120f) {
            val thirdW = (right - left) / 3f
            val thirdH = (bottom - top) / 3f
            canvas.drawLine(left + thirdW, top, left + thirdW, bottom, gridPaint)
            canvas.drawLine(left + 2 * thirdW, top, left + 2 * thirdW, bottom, gridPaint)
            canvas.drawLine(left, top + thirdH, right, top + thirdH, gridPaint)
            canvas.drawLine(left, top + 2 * thirdH, right, top + 2 * thirdH, gridPaint)
        }

        val clipped = rectHalfW > w * 0.5f || rectHalfH > h * 0.5f
        val label = if (clipped) {
            String.format(
                "%.0fmm · %.1f°×%.1f° (zoom out)",
                focalLengthMm,
                cameraHorizontalFovDeg,
                cameraVerticalFovDeg
            )
        } else {
            String.format(
                "%.0fmm · %.1f°×%.1f°",
                focalLengthMm,
                cameraHorizontalFovDeg,
                cameraVerticalFovDeg
            )
        }
        canvas.drawText(label, cx, (top - 14f).coerceAtLeast(40f), textPaint)
    }
}
