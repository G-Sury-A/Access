package com.example.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import androidx.annotation.ColorInt
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Renders lightweight, anti-aliased depth-rich Stark Canvas bitmaps for Jetpack Glance widgets,
 * matching the in-app ArcReactorCoreHero, NeuralTelemetryHorizonHero, and VaultChamberCylinderHero.
 * Strictly bounded (~160KB reactor, ~122KB radar, ~87KB vault tube) to stay well within Android's
 * per-widget RemoteViews IPC bitmap budget across multi-DPI launchers.
 */
object AccessWidgetGraphics {

    /**
     * Mini 3D machined Arc Reactor bitmap for FocusRingWidget & MasterHubWidget.
     * Renders CNC bevel bezel, 10 radial electromagnetic stator coils with wire striations,
     * volumetric plasma ring, smoked sapphire glass center backing, and dome specular sheen.
     */
    fun renderFocusRingBitmap(
        progress: Float,
        @ColorInt trackColor: Int,
        @ColorInt accentStartColor: Int,
        @ColorInt accentEndColor: Int,
        @ColorInt tickColor: Int,
        sizePx: Int = 200
    ): Bitmap {
        val clamped = progress.coerceIn(0f, 1f)
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val cx = sizePx / 2f
        val cy = sizePx / 2f
        val maxR = sizePx / 2f

        val outerBezelR = maxR * 0.90f
        val innerBezelR = maxR * 0.77f
        val coilOuterR = maxR * 0.74f
        val coilInnerR = maxR * 0.56f
        val plasmaRingR = maxR * 0.555f
        val centerDiscR = maxR * 0.505f

        // Ambient glow cast outward
        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                cx, cy, maxR,
                intArrayOf(
                    withAlpha(accentStartColor, 68),
                    withAlpha(accentStartColor, 20),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0.45f, 0.78f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(cx, cy, maxR, glowPaint)

        // Outer CNC-machined bezel ring
        val bezelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                cx - outerBezelR, cy - outerBezelR,
                cx + outerBezelR, cy + outerBezelR,
                intArrayOf(
                    Color.parseColor("#5C4F48"),
                    Color.parseColor("#2B2320"),
                    Color.parseColor("#14100E"),
                    Color.parseColor("#473B35")
                ),
                null,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(cx, cy, outerBezelR, bezelPaint)

        val bezelRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(65, 255, 255, 255)
            style = Paint.Style.STROKE
            strokeWidth = sizePx * 0.008f
        }
        canvas.drawCircle(cx, cy, outerBezelR - sizePx * 0.004f, bezelRimPaint)

        // 24 bezel detent ticks
        val detentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeCap = Paint.Cap.ROUND
            style = Paint.Style.STROKE
        }
        for (i in 0 until 24) {
            val major = i % 2 == 0
            val rad = (i * 15.0 - 90.0) * PI / 180.0
            val rOut = outerBezelR - sizePx * 0.015f
            val rIn = outerBezelR - sizePx * (if (major) 0.055f else 0.036f)
            detentPaint.color = if (major) Color.argb(95, 243, 239, 234) else Color.argb(38, 243, 239, 234)
            detentPaint.strokeWidth = sizePx * (if (major) 0.009f else 0.005f)
            canvas.drawLine(
                (cx + cos(rad) * rIn).toFloat(), (cy + sin(rad) * rIn).toFloat(),
                (cx + cos(rad) * rOut).toFloat(), (cy + sin(rad) * rOut).toFloat(),
                detentPaint
            )
        }

        // Deep recessed reactor cavity well
        val cavityPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                cx, cy, innerBezelR,
                intArrayOf(
                    withAlpha(accentStartColor, 72),
                    Color.parseColor("#2A201D"),
                    Color.parseColor("#0D0A09")
                ),
                floatArrayOf(0.2f, 0.72f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(cx, cy, innerBezelR, cavityPaint)

        // 10 sculpted radial electromagnetic stator coils with wire-winding striations
        val coilCount = 10
        val litCoils = (clamped * coilCount).roundToInt().coerceIn(0, coilCount)
        val coilPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val coilRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = sizePx * 0.006f
        }
        val wireDark = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(145, 0, 0, 0)
            strokeWidth = sizePx * 0.0065f
        }
        val wireLight = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(65, 243, 239, 234)
            strokeWidth = sizePx * 0.003f
        }
        val coilPath = Path()
        val halfWTop = sizePx * 0.056f
        val halfWBot = sizePx * 0.041f
        val yTop = cy - coilOuterR
        val yBot = cy - coilInnerR

        for (c in 0 until coilCount) {
            val isLit = c < litCoils
            canvas.save()
            canvas.rotate(c * (360f / coilCount), cx, cy)
            coilPath.reset()
            coilPath.moveTo(cx - halfWTop, yTop)
            coilPath.lineTo(cx + halfWTop, yTop)
            coilPath.lineTo(cx + halfWBot, yBot)
            coilPath.lineTo(cx - halfWBot, yBot)
            coilPath.close()

            if (isLit) {
                coilPaint.shader = LinearGradient(
                    cx, yTop, cx, yBot,
                    intArrayOf(
                        withAlpha(accentEndColor, 140),
                        withAlpha(accentStartColor, 235),
                        Color.argb(200, 243, 239, 234)
                    ),
                    null,
                    Shader.TileMode.CLAMP
                )
            } else {
                coilPaint.shader = LinearGradient(
                    cx, yTop, cx, yBot,
                    intArrayOf(Color.parseColor("#473933"), Color.parseColor("#1D1715")),
                    null,
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawPath(coilPath, coilPaint)

            // 3 fine coil wire striations
            for (w in 1..3) {
                val frac = w / 4f
                val wy = yTop + (yBot - yTop) * frac
                val hw = halfWTop + (halfWBot - halfWTop) * frac - sizePx * 0.004f
                canvas.drawLine(cx - hw, wy, cx + hw, wy, wireDark)
                canvas.drawLine(cx - hw, wy - 1f, cx + hw, wy - 1f, wireLight)
            }

            coilRimPaint.color = if (isLit) Color.argb(128, 243, 239, 234) else Color.argb(72, 110, 92, 84)
            canvas.drawPath(coilPath, coilRimPaint)
            canvas.restore()
        }

        // Layered volumetric plasma core ring
        val plasmaHalo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(accentStartColor, 90)
            style = Paint.Style.STROKE
            strokeWidth = sizePx * 0.055f
        }
        canvas.drawCircle(cx, cy, plasmaRingR, plasmaHalo)

        val plasmaMain = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentStartColor
            style = Paint.Style.STROKE
            strokeWidth = sizePx * 0.022f
        }
        canvas.drawCircle(cx, cy, plasmaRingR, plasmaMain)

        val plasmaCore = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(215, 243, 239, 234)
            style = Paint.Style.STROKE
            strokeWidth = sizePx * 0.008f
        }
        canvas.drawCircle(cx, cy, plasmaRingR - sizePx * 0.005f, plasmaCore)

        // Smoked sapphire center glass disc for crisp Warm Alabaster readout contrast
        val discPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                cx, cy - centerDiscR * 0.25f, centerDiscR * 1.15f,
                intArrayOf(
                    Color.parseColor("#2A221E"),
                    Color.parseColor("#130F0E"),
                    Color.parseColor("#0A0807")
                ),
                null,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(cx, cy, centerDiscR, discPaint)

        // Curved sapphire glass specular highlight (upper-left arc)
        val glassR = innerBezelR - sizePx * 0.025f
        val glassRect = RectF(cx - glassR, cy - glassR, cx + glassR, cy + glassR)
        val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = sizePx * 0.036f
            strokeCap = Paint.Cap.ROUND
            color = Color.argb(46, 255, 255, 255)
        }
        canvas.drawArc(glassRect, 200f, 82f, false, sheenPaint)

        return bitmap
    }

    /**
     * Recessed dark diagnostic radar oscilloscope curve bitmap for NeuralPulseWidget & MasterHubWidget.
     */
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
        val points = if (hourlyCurve.size >= 4) hourlyCurve else List(24) { 0.06f }
        val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val bgRect = RectF(0f, 0f, widthPx.toFloat(), heightPx.toFloat())
        val corner = heightPx * 0.22f
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 0f, heightPx.toFloat(),
                Color.parseColor("#221B18"),
                Color.parseColor("#120E0D"),
                Shader.TileMode.CLAMP
            )
        }
        val bgPath = Path().apply { addRoundRect(bgRect, corner, corner, Path.Direction.CW) }
        canvas.save()
        canvas.clipPath(bgPath)
        canvas.drawRect(bgRect, bgPaint)

        // Subtle oscilloscope graticule lines
        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(14, 243, 239, 234)
            strokeWidth = 1f
        }
        for (i in 1..3) {
            val y = (heightPx / 4f) * i
            canvas.drawLine(0f, y, widthPx.toFloat(), y, gridPaint)
        }
        for (j in 1..5) {
            val x = (widthPx / 6f) * j
            canvas.drawLine(x, 0f, x, heightPx.toFloat(), gridPaint)
        }

        val padX = 14f
        val padTop = 12f
        val padBottom = 10f
        val usableW = (widthPx - padX * 2f).coerceAtLeast(1f)
        val usableH = (heightPx - padTop - padBottom).coerceAtLeast(1f)

        // Dashed calibrated threshold line
        val clampedThresh = threshold.coerceIn(0.08f, 0.95f)
        val threshY = padTop + (1f - clampedThresh) * usableH
        val threshPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = thresholdColor
            style = Paint.Style.STROKE
            strokeWidth = 2f
            pathEffect = DashPathEffect(floatArrayOf(8f, 7f), 0f)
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
        fillPath.lineTo(coords.last().first, heightPx - padBottom)
        fillPath.close()

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            shader = LinearGradient(
                0f, padTop, 0f, heightPx - padBottom,
                fillTopColor, 0x00000000, Shader.TileMode.CLAMP
            )
        }
        canvas.drawPath(fillPath, fillPaint)

        val lineGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(lineColor, 72)
            style = Paint.Style.STROKE
            strokeWidth = 7f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        canvas.drawPath(linePath, lineGlowPaint)

        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = lineColor
            style = Paint.Style.STROKE
            strokeWidth = 3.2f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        canvas.drawPath(linePath, linePaint)

        // Glowing current-hour vertical stem + marker dot
        val hourIdx = currentHour.coerceIn(0, coords.lastIndex)
        val (hx, hy) = coords[hourIdx]
        val stemPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(lineColor, 95)
            strokeWidth = 1.6f
        }
        canvas.drawLine(hx, padTop, hx, heightPx - padBottom, stemPaint)
        canvas.drawCircle(hx, hy, 10f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(lineColor, 82) })
        canvas.drawCircle(hx, hy, 5.8f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F3EFEA") })
        canvas.drawCircle(hx, hy, 3.3f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = lineColor })

        canvas.restore()

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(38, 243, 239, 234)
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
        }
        canvas.drawRoundRect(
            RectF(0.75f, 0.75f, widthPx - 0.75f, heightPx - 0.75f),
            corner, corner, borderPaint
        )

        return bitmap
    }

    /**
     * Horizontal pressurized dual-chamber glass cylinder bitmap for TimeVaultWidget & MasterHubWidget.
     * Displays 7d expiring saved minutes (warm copper/terracotta) and permanent reward minutes (sage)
     * sealed inside CNC metallic end-caps with rivets, millimeter ticks, and top glass sheen.
     */
    fun renderVaultChamberBitmap(
        saved7dMinutes: Int,
        permanentMinutes: Int,
        widthPx: Int = 320,
        heightPx: Int = 64
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val total = (saved7dMinutes + permanentMinutes).coerceAtLeast(0)
        val capacity = maxOf(60, ((total + 29) / 30) * 30).toFloat()
        val savedFrac = (saved7dMinutes.coerceAtLeast(0) / capacity).coerceIn(0f, 1f)
        val permFrac = (permanentMinutes.coerceAtLeast(0) / capacity).coerceIn(0f, 1f - savedFrac)

        val capW = (heightPx * 0.34f).coerceAtLeast(16f)
        val tubeLeft = capW - 2f
        val tubeRight = widthPx - capW + 2f
        val tubeRect = RectF(tubeLeft, 4f, tubeRight, heightPx - 4f)
        val tubeR = 8f

        // Recessed smoked glass cavity
        val cavityPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 0f, heightPx.toFloat(),
                intArrayOf(Color.parseColor("#0D0A09"), Color.parseColor("#241E1B"), Color.parseColor("#130F0E")),
                null,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(tubeRect, tubeR, tubeR, cavityPaint)

        val innerRect = RectF(tubeLeft + 3f, 7f, tubeRight - 3f, heightPx - 7f)
        val innerPath = Path().apply { addRoundRect(innerRect, 5f, 5f, Path.Direction.CW) }
        val innerW = innerRect.width().coerceAtLeast(1f)
        val savedW = savedFrac * innerW
        val permW = permFrac * innerW

        canvas.save()
        canvas.clipPath(innerPath)

        // 7-day expiring saved chamber (copper/terracotta)
        if (savedW > 1f) {
            val savedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, innerRect.top, 0f, innerRect.bottom,
                    intArrayOf(Color.parseColor("#DA927B"), Color.parseColor("#AC5F4F"), Color.parseColor("#7A3C31")),
                    null,
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(innerRect.left, innerRect.top, innerRect.left + savedW, innerRect.bottom, savedPaint)
        }

        // Permanent reward chamber (mineral sage)
        if (permW > 1f) {
            val permPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, innerRect.top, 0f, innerRect.bottom,
                    intArrayOf(Color.parseColor("#ACC6B5"), Color.parseColor("#758F7E"), Color.parseColor("#4B6454")),
                    null,
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(innerRect.left + savedW, innerRect.top, innerRect.left + savedW + permW, innerRect.bottom, permPaint)
        }

        // Brass seam divider between chambers
        if (savedW > 2f && permW > 2f) {
            val seamPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(220, 243, 239, 234)
                strokeWidth = 2.2f
            }
            canvas.drawLine(innerRect.left + savedW, innerRect.top, innerRect.left + savedW, innerRect.bottom, seamPaint)
        }

        // Millimeter ruler ticks
        val ticks = 20
        val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        for (i in 1 until ticks) {
            val tx = innerRect.left + (innerW / ticks) * i
            val major = i % 5 == 0
            tickPaint.color = Color.argb(if (major) 120 else 48, 243, 239, 234)
            tickPaint.strokeWidth = if (major) 1.5f else 0.9f
            canvas.drawLine(tx, innerRect.bottom - if (major) 11f else 6f, tx, innerRect.bottom, tickPaint)
        }

        // Curved glass cylinder top specular highlight
        val specPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, innerRect.top, 0f, innerRect.top + innerRect.height() * 0.42f,
                Color.argb(80, 255, 255, 255),
                Color.TRANSPARENT,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(innerRect.left, innerRect.top, innerRect.right, innerRect.top + innerRect.height() * 0.42f, specPaint)
        canvas.restore()

        // Outer glass bezel line
        canvas.drawRoundRect(
            tubeRect, tubeR, tubeR,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(60, 243, 239, 234)
                style = Paint.Style.STROKE
                strokeWidth = 1.2f
            }
        )

        // Left & Right CNC metal end-caps with recessed micro-rivets
        val capPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 0f, heightPx.toFloat(),
                intArrayOf(
                    Color.parseColor("#7D7169"),
                    Color.parseColor("#423833"),
                    Color.parseColor("#201A17"),
                    Color.parseColor("#544842")
                ),
                null,
                Shader.TileMode.CLAMP
            )
        }
        val capRim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(58, 243, 239, 234)
            style = Paint.Style.STROKE
            strokeWidth = 1f
        }
        val rivetDark = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(150, 0, 0, 0) }
        val rivetLite = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(82, 243, 239, 234) }
        listOf(0f, widthPx - capW).forEach { cx ->
            val r = RectF(cx, 0f, cx + capW, heightPx.toFloat())
            canvas.drawRoundRect(r, 7f, 7f, capPaint)
            canvas.drawRoundRect(RectF(cx + 0.5f, 0.5f, cx + capW - 0.5f, heightPx - 0.5f), 7f, 7f, capRim)
            val rx = cx + capW / 2f
            canvas.drawCircle(rx, 13f, 2.8f, rivetDark)
            canvas.drawCircle(rx - 0.6f, 12.2f, 1.1f, rivetLite)
            canvas.drawCircle(rx, heightPx - 13f, 2.8f, rivetDark)
            canvas.drawCircle(rx - 0.6f, heightPx - 13.8f, 1.1f, rivetLite)
        }

        return bitmap
    }

    private fun withAlpha(@ColorInt color: Int, alpha: Int): Int {
        return (color and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)
    }
}
