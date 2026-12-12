package com.example.media

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.example.model.AgeFrame
import com.example.model.MorphTransitionStyle
import com.example.model.ageStageLabel
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

data class MorphBlendState(
    val fromIndex: Int,
    val toIndex: Int,
    val fromAge: Int,
    val toAge: Int,
    val blendFraction: Float,
    val displayAge: Int,
    val normalizedProgress: Float
)

/**
 * Shared deterministic Canvas renderer used for BOTH real-time Compose morph previews
 * and H.264 MP4 video frame generation so preview and downloaded video match pixel-for-pixel.
 */
class MorphFrameRenderer {

    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val overlayPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val badgeFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(188, 17, 16, 14)
        style = Paint.Style.FILL
    }
    private val badgeStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(190, 226, 179, 107)
        style = Paint.Style.STROKE
    }
    private val ageTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(246, 241, 233)
        typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
    }
    private val stageTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(226, 179, 107)
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(90, 246, 241, 233)
        strokeCap = Paint.Cap.ROUND
    }
    private val activeTrackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(226, 179, 107)
        strokeCap = Paint.Cap.ROUND
    }
    private val tickTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val drawMatrix = Matrix()
    private val badgeRect = RectF()

    companion object {
        private const val START_HOLD = 0.07f
        private const val END_HOLD = 0.11f

        fun computeBlendState(frames: List<AgeFrame>, progress: Float): MorphBlendState {
            val clamped = progress.coerceIn(0f, 1f)
            if (frames.isEmpty()) {
                return MorphBlendState(0, 0, 0, 0, 0f, 0, clamped)
            }
            if (frames.size == 1) {
                val age = frames[0].age
                return MorphBlendState(0, 0, age, age, 0f, age, clamped)
            }

            val segments = frames.size - 1
            val activeSpan = 1f - START_HOLD - END_HOLD
            val morphT = ((clamped - START_HOLD) / activeSpan).coerceIn(0f, 1f)
            val scaled = morphT * segments
            val fromIndex = floor(scaled).toInt().coerceIn(0, segments - 1)
            val toIndex = (fromIndex + 1).coerceAtMost(frames.lastIndex)
            val rawLocalT = (scaled - fromIndex).coerceIn(0f, 1f)

            // Smooth cubic Hermite curve with subtle hold plateaus near milestones
            val easedT = smoothstep(rawLocalT)
            val fromAge = frames[fromIndex].age
            val toAge = frames[toIndex].age
            val displayAge = (fromAge + (toAge - fromAge) * easedT).roundToInt()

            return MorphBlendState(
                fromIndex = fromIndex,
                toIndex = toIndex,
                fromAge = fromAge,
                toAge = toAge,
                blendFraction = easedT,
                displayAge = displayAge,
                normalizedProgress = clamped
            )
        }

        private fun smoothstep(x: Float): Float {
            val t = x.coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }
    }

    fun drawFrame(
        canvas: Canvas,
        width: Int,
        height: Int,
        frames: List<AgeFrame>,
        progress: Float,
        style: MorphTransitionStyle,
        showAgeBadge: Boolean,
        showTimelineBar: Boolean
    ): MorphBlendState {
        val state = computeBlendState(frames, progress)
        canvas.drawColor(Color.rgb(17, 16, 14))
        if (frames.isEmpty()) return state

        val fromBitmap = frames[state.fromIndex].bitmap
        val toBitmap = frames[state.toIndex].bitmap
        val t = state.blendFraction

        when (style) {
            MorphTransitionStyle.SMOOTH_DISSOLVE -> {
                // Gentle continuous Ken Burns breath across the timeline
                val globalZoom = 1.0f + 0.035f * state.normalizedProgress
                drawCenterCropBitmap(canvas, fromBitmap, width, height, globalZoom, 255)
                if (state.toIndex != state.fromIndex && t > 0.001f) {
                    val incomingScale = globalZoom * (0.992f + 0.008f * t)
                    drawCenterCropBitmap(
                        canvas,
                        toBitmap,
                        width,
                        height,
                        incomingScale,
                        (t * 255f).roundToInt().coerceIn(0, 255)
                    )
                }
                drawSoftVignette(canvas, width, height, strength = 0.28f)
            }

            MorphTransitionStyle.TIME_ZOOM -> {
                // Outgoing younger layer zooms softly inward while older layer emerges into focus
                val fromScale = 1.0f + 0.085f * t
                val toScale = 0.94f + 0.06f * t
                drawCenterCropBitmap(canvas, fromBitmap, width, height, fromScale, 255)
                if (state.toIndex != state.fromIndex && t > 0.001f) {
                    drawCenterCropBitmap(
                        canvas,
                        toBitmap,
                        width,
                        height,
                        toScale,
                        (t * 255f).roundToInt().coerceIn(0, 255)
                    )
                }
                drawSoftVignette(canvas, width, height, strength = 0.36f)
            }

            MorphTransitionStyle.CINEMA_GHOST -> {
                // Stacked darkroom ghosting with warm amber light bloom during transition peaks
                val baseScale = 1.01f + 0.03f * state.normalizedProgress
                drawCenterCropBitmap(canvas, fromBitmap, width, height, baseScale, 255)
                if (state.toIndex != state.fromIndex && t > 0.001f) {
                    // Subtle warm ghost echo layer
                    val ghostAlpha = (sin(t * PI) * 58.0).roundToInt().coerceIn(0, 255)
                    if (ghostAlpha > 0) {
                        drawCenterCropBitmap(canvas, toBitmap, width, height, baseScale * 1.035f, ghostAlpha)
                    }
                    drawCenterCropBitmap(
                        canvas,
                        toBitmap,
                        width,
                        height,
                        baseScale,
                        (t * 255f).roundToInt().coerceIn(0, 255)
                    )
                    // Subtle golden darkroom flash glow at transition midpoint
                    val glowAlpha = (sin(t * PI) * 34.0).roundToInt().coerceIn(0, 255)
                    if (glowAlpha > 0) {
                        overlayPaint.shader = RadialGradient(
                            width * 0.5f,
                            height * 0.42f,
                            max(width, height) * 0.65f,
                            Color.argb(glowAlpha, 232, 184, 108),
                            Color.TRANSPARENT,
                            Shader.TileMode.CLAMP
                        )
                        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), overlayPaint)
                        overlayPaint.shader = null
                    }
                }
                drawSoftVignette(canvas, width, height, strength = 0.45f)
            }
        }

        if (showAgeBadge) {
            drawAgeBadge(canvas, width, height, state.displayAge)
        }
        if (showTimelineBar) {
            drawTimelineOverlay(canvas, width, height, frames, state.normalizedProgress)
        }

        return state
    }

    private fun drawCenterCropBitmap(
        canvas: Canvas,
        bitmap: Bitmap,
        canvasWidth: Int,
        canvasHeight: Int,
        extraScale: Float,
        alpha: Int
    ) {
        if (alpha <= 0) return
        val bw = bitmap.width.toFloat().coerceAtLeast(1f)
        val bh = bitmap.height.toFloat().coerceAtLeast(1f)
        val baseScale = max(canvasWidth / bw, canvasHeight / bh) * extraScale
        val dx = (canvasWidth - bw * baseScale) * 0.5f
        val dy = (canvasHeight - bh * baseScale) * 0.5f

        drawMatrix.reset()
        drawMatrix.postScale(baseScale, baseScale)
        drawMatrix.postTranslate(dx, dy)

        bitmapPaint.alpha = alpha
        canvas.drawBitmap(bitmap, drawMatrix, bitmapPaint)
    }

    private fun drawSoftVignette(canvas: Canvas, width: Int, height: Int, strength: Float) {
        val alphaEdge = (strength * 255f).roundToInt().coerceIn(0, 220)
        overlayPaint.shader = RadialGradient(
            width * 0.5f,
            height * 0.48f,
            max(width, height) * 0.72f,
            intArrayOf(
                Color.TRANSPARENT,
                Color.argb(alphaEdge / 3, 12, 10, 8),
                Color.argb(alphaEdge, 10, 9, 8)
            ),
            floatArrayOf(0.55f, 0.82f, 1.0f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), overlayPaint)
        overlayPaint.shader = null
    }

    private fun drawAgeBadge(canvas: Canvas, width: Int, height: Int, displayAge: Int) {
        val unit = min(width, height) / 720f
        val ageLabel = "$displayAge tuổi"
        val stageLabel = ageStageLabel(displayAge).uppercase()

        ageTextPaint.textSize = 30f * unit
        stageTextPaint.textSize = 16f * unit
        badgeStrokePaint.strokeWidth = 2f * unit

        val padH = 22f * unit
        val padV = 12f * unit
        val gap = 14f * unit
        val ageW = ageTextPaint.measureText(ageLabel)
        val stageW = stageTextPaint.measureText(stageLabel)
        val pillW = padH * 2 + ageW + gap + stageW
        val pillH = 54f * unit
        val margin = 26f * unit

        badgeRect.set(margin, margin, margin + pillW, margin + pillH)
        val radius = pillH * 0.5f
        canvas.drawRoundRect(badgeRect, radius, radius, badgeFillPaint)
        canvas.drawRoundRect(badgeRect, radius, radius, badgeStrokePaint)

        val ageMetrics = ageTextPaint.fontMetrics
        val ageBaseline = badgeRect.centerY() - (ageMetrics.ascent + ageMetrics.descent) * 0.5f
        canvas.drawText(ageLabel, badgeRect.left + padH, ageBaseline, ageTextPaint)

        val stageMetrics = stageTextPaint.fontMetrics
        val stageBaseline = badgeRect.centerY() - (stageMetrics.ascent + stageMetrics.descent) * 0.5f
        canvas.drawText(stageLabel, badgeRect.left + padH + ageW + gap, stageBaseline, stageTextPaint)
    }

    private fun drawTimelineOverlay(
        canvas: Canvas,
        width: Int,
        height: Int,
        frames: List<AgeFrame>,
        progress: Float
    ) {
        val unit = min(width, height) / 720f
        val scrimTop = height - 115f * unit
        overlayPaint.shader = LinearGradient(
            0f,
            scrimTop,
            0f,
            height.toFloat(),
            Color.TRANSPARENT,
            Color.argb(205, 14, 12, 10),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, scrimTop, width.toFloat(), height.toFloat(), overlayPaint)
        overlayPaint.shader = null

        val padX = 44f * unit
        val barY = height - 48f * unit
        val barStart = padX
        val barEnd = width - padX
        val barWidth = (barEnd - barStart).coerceAtLeast(1f)

        trackPaint.strokeWidth = 5f * unit
        activeTrackPaint.strokeWidth = 5.5f * unit

        canvas.drawLine(barStart, barY, barEnd, barY, trackPaint)
        val headX = barStart + barWidth * progress.coerceIn(0f, 1f)
        canvas.drawLine(barStart, barY, headX, barY, activeTrackPaint)

        // Milestone ticks & numeric labels
        tickTextPaint.textSize = 18f * unit
        val count = frames.size
        frames.forEachIndexed { idx, frame ->
            val fraction = if (count <= 1) 0f else idx.toFloat() / (count - 1).toFloat()
            val x = barStart + barWidth * fraction
            val reached = progress + 0.005f >= fraction
            overlayPaint.color = if (reached) {
                Color.rgb(226, 179, 107)
            } else {
                Color.argb(150, 183, 175, 163)
            }
            canvas.drawCircle(x, barY, 5.5f * unit, overlayPaint)

            tickTextPaint.color = if (reached) {
                Color.rgb(246, 241, 233)
            } else {
                Color.argb(170, 183, 175, 163)
            }
            canvas.drawText("${frame.age}", x, barY + 26f * unit, tickTextPaint)
        }

        // Glowing travelling playhead
        overlayPaint.color = Color.argb(95, 226, 179, 107)
        canvas.drawCircle(headX, barY, 13f * unit, overlayPaint)
        overlayPaint.color = Color.rgb(246, 223, 183)
        canvas.drawCircle(headX, barY, 7f * unit, overlayPaint)
    }
}
