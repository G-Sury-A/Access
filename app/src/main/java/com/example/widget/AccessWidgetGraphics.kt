package com.example.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import androidx.annotation.ColorInt
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Renders lightweight, anti-aliased sculptural Canvas bitmaps for Jetpack Glance widgets.
 * Dimensions are strictly bounded (~190KB for ring, ~140KB for sparkline) so RemoteViews stays
 * well under Android's per-widget bitmap memory ceiling across foldables and multi-DPI launchers.
 */
object AccessWidgetGraphics {

    fun renderFocusRingBitmap(
        progress: Float,
        @ColorInt trackColor: Int,
        @ColorInt accentStartColor: Int,
        @ColorInt accentEndColor: Int,
        @ColorInt tickColor: Int,
        sizePx: Int = 216
    ): Bitmap {
        val clamped = progress.coerceIn(0f, 1f)
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val cx = sizePx / 2f
        val cy = sizePx / 2f
        val strokeW = sizePx * 0.105f
        val pad = strokeW * 1.15f
        val rect = RectF(pad, pad, sizePx - pad, sizePx - pad)

        // Subtle outer architectural watch notches (12 dial detents)
        val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = tickColor
            strokeWidth = sizePx * 0.012f
            strokeCap = Paint.Cap.ROUND
            style = Paint.Style.STROKE
        }
        val outerR = (sizePx / 2f) - sizePx * 0.02f
        val innerR = outerR - sizePx * 0.042f
        for (i in 0 until 12) {
            val angleRad = (i * 30.0 - 90.0) * PI / 180.0
            val sx = (cx + innerR * cos(angleRad)).toFloat()
            val sy = (cy + innerR * sin(angleRad)).toFloat()
            val ex = (cx + outerR * cos(angleRad)).toFloat()
            val ey = (cy + outerR * sin(angleRad)).toFloat()
            canvas.drawLine(sx, sy, ex, ey, tickPaint)
        }

        // Base matte ring track
        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = trackColor
            style = Paint.Style.STROKE
            strokeWidth = strokeW
            strokeCap = Paint.Cap.ROUND
        }
        canvas.drawArc(rect, -90f, 360f, false, trackPaint)

        // Subtle ambient glow under active arc
        val sweep = (clamped * 360f).coerceAtLeast(if (clamped > 0f) 10f else 0f)
        if (sweep > 0f) {
            val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = (accentStartColor and 0x00FFFFFF) or 0x33000000
                style = Paint.Style.STROKE
                strokeWidth = strokeW * 1.65f
                strokeCap = Paint.Cap.ROUND
            }
            canvas.drawArc(rect, -90f, sweep, false, glowPaint)

            val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = strokeW
                strokeCap = Paint.Cap.ROUND
                shader = LinearGradient(
                    0f,
                    0f,
                    sizePx.toFloat(),
                    sizePx.toFloat(),
                    accentStartColor,
                    accentEndColor,
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawArc(rect, -90f, sweep, false, arcPaint)
        }

        return bitmap
    }

    fun renderNeuralSparklineBitmap(
        hourlyCurve: List<Float>,
        threshold: Float,
        currentHour: Int,
        @ColorInt lineColor: Int,
        @ColorInt fillTopColor: Int,
        @ColorInt thresholdColor: Int,
        @ColorInt dotOuterColor: Int,
        widthPx: Int = 320,
        heightPx: Int = 96
    ): Bitmap {
        val points = if (hourlyCurve.size >= 4) hourlyCurve else List(24) { 0.25f }
        val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val padX = 14f
        val padTop = 12f
        val padBottom = 10f
        val usableW = (widthPx - padX * 2f).coerceAtLeast(1f)
        val usableH = (heightPx - padTop - padBottom).coerceAtLeast(1f)

        // Dashed calibrated auto-threshold hairline
        val clampedThresh = threshold.coerceIn(0.08f, 0.95f)
        val threshY = padTop + (1f - clampedThresh) * usableH
        val threshPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = thresholdColor
            style = Paint.Style.STROKE
            strokeWidth = 2f
            pathEffect = DashPathEffect(floatArrayOf(8f, 8f), 0f)
        }
        canvas.drawLine(padX, threshY, widthPx - padX, threshY, threshPaint)

        val coords = points.mapIndexed { idx, v ->
            val x = padX + (idx.toFloat() / (points.size - 1).coerceAtLeast(1)) * usableW
            val y = padTop + (1f - v.coerceIn(0f, 1f)) * usableH
            x to y
        }

        val linePath = Path()
        val fillPath = Path()
        coords.forEachIndexed { idx, (x, y) ->
            if (idx == 0) {
                linePath.moveTo(x, y)
                fillPath.moveTo(x, heightPx - padBottom)
                fillPath.lineTo(x, y)
            } else {
                val (px, py) = coords[idx - 1]
                val midX = (px + x) / 2f
                linePath.cubicTo(midX, py, midX, y, x, y)
                fillPath.cubicTo(midX, py, midX, y, x, y)
            }
        }
        val lastX = coords.last().first
        fillPath.lineTo(lastX, heightPx - padBottom)
        fillPath.close()

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            shader = LinearGradient(
                0f,
                padTop,
                0f,
                heightPx - padBottom,
                fillTopColor,
                0x00000000,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawPath(fillPath, fillPaint)

        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = lineColor
            style = Paint.Style.STROKE
            strokeWidth = 4.5f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        canvas.drawPath(linePath, linePaint)

        // Glowing current-hour marker dot
        val hourIdx = currentHour.coerceIn(0, coords.lastIndex)
        val (hx, hy) = coords[hourIdx]
        val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = (lineColor and 0x00FFFFFF) or 0x44000000
            style = Paint.Style.FILL
        }
        canvas.drawCircle(hx, hy, 10.5f, haloPaint)

        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = dotOuterColor
            style = Paint.Style.FILL
        }
        canvas.drawCircle(hx, hy, 6.5f, ringPaint)

        val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = lineColor
            style = Paint.Style.FILL
        }
        canvas.drawCircle(hx, hy, 4f, corePaint)

        return bitmap
    }
}
