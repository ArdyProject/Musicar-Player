package com.musicar.player.ui.view

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import kotlin.math.sin
import kotlin.random.Random

class AudioVisualizerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val barCount = 28
    private val barHeights = FloatArray(barCount) { 0.15f }
    private val targetHeights = FloatArray(barCount) { 0.15f }
    private var isPlaying = false
    private var phase = 0f

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val rect = RectF()

    private val animator = object : Runnable {
        override fun run() {
            phase += 0.28f
            for (i in 0 until barCount) {
                if (isPlaying) {
                    val wave = (sin(phase + i * 0.45f) + 1f) * 0.35f
                    val jitter = Random.nextFloat() * 0.35f
                    targetHeights[i] = (0.18f + wave + jitter).coerceIn(0.15f, 1.0f)
                } else {
                    targetHeights[i] = 0.12f
                }
                barHeights[i] += (targetHeights[i] - barHeights[i]) * 0.25f
            }
            invalidate()
            if (isPlaying || barHeights.any { it > 0.14f }) {
                postDelayed(this, 45L)
            }
        }
    }

    fun setPlaying(playing: Boolean) {
        if (isPlaying != playing) {
            isPlaying = playing
            removeCallbacks(animator)
            post(animator)
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            paint.shader = LinearGradient(
                0f, h.toFloat(), 0f, 0f,
                intArrayOf(0xFF059669.toInt(), 0xFF10B981.toInt(), 0xFF6EE7B7.toInt()),
                null,
                Shader.TileMode.CLAMP
            )
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width == 0 || height == 0) return

        val totalSpacing = width * 0.35f
        val barWidth = (width - totalSpacing) / barCount
        val gap = totalSpacing / (barCount + 1)
        val radius = barWidth / 2f

        for (i in 0 until barCount) {
            val left = gap + i * (barWidth + gap)
            val barH = (height * barHeights[i]).coerceAtLeast(barWidth)
            val top = (height - barH) / 2f
            rect.set(left, top, left + barWidth, top + barH)
            canvas.drawRoundRect(rect, radius, radius, paint)
        }
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(animator)
        super.onDetachedFromWindow()
    }
}
