package com.musicar.player.ui.view

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.media.audiofx.Visualizer
import android.util.AttributeSet
import android.view.View
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.pow

class AudioVisualizerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val barCount = 32
    private val barHeights = FloatArray(barCount) { 0.08f }
    private val peakHeights = FloatArray(barCount) { 0.08f }
    private val targetBands = FloatArray(barCount) { 0.08f }

    private var visualizer: Visualizer? = null
    private var attachedSessionId: Int = -1
    private var isPlaying = false
    private var hasRealFftData = false
    private var beatPulse = 0f

    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val peakPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xFFA7F3D0.toInt()
    }
    private val rect = RectF()

    private val renderLoop = object : Runnable {
        override fun run() {
            var activeEnergy = false
            for (i in 0 until barCount) {
                val target = if (isPlaying) targetBands[i] else 0.06f
                // Fast attack for beat kicks, smooth decay on release
                val smoothing = if (target > barHeights[i]) 0.58f else 0.22f
                barHeights[i] += (target - barHeights[i]) * smoothing

                if (barHeights[i] >= peakHeights[i]) {
                    peakHeights[i] = barHeights[i]
                } else {
                    peakHeights[i] = (peakHeights[i] - 0.015f).coerceAtLeast(barHeights[i])
                }

                if (barHeights[i] > 0.07f || peakHeights[i] > 0.08f) {
                    activeEnergy = true
                }
            }
            invalidate()
            if (isPlaying || activeEnergy) {
                postDelayed(this, 24L) // ~42 FPS fluid spectrum rendering
            }
        }
    }

    fun attachAudioSession(sessionId: Int) {
        if (sessionId <= 0) return
        if (attachedSessionId == sessionId && visualizer != null) return

        releaseVisualizer()
        attachedSessionId = sessionId

        try {
            val maxRate = Visualizer.getMaxCaptureRate()
            val captureSize = Visualizer.getCaptureSizeRange()[1].coerceAtMost(1024)

            visualizer = Visualizer(sessionId).apply {
                this.captureSize = captureSize
                setDataCaptureListener(
                    object : Visualizer.OnDataCaptureListener {
                        override fun onWaveFormDataCapture(
                            v: Visualizer?,
                            waveform: ByteArray?,
                            samplingRate: Int
                        ) {
                        }

                        override fun onFftDataCapture(
                            v: Visualizer?,
                            fft: ByteArray?,
                            samplingRate: Int
                        ) {
                            if (fft != null && fft.size >= 4) {
                                hasRealFftData = true
                                processFftSpectrum(fft)
                            }
                        }
                    },
                    maxRate / 2,
                    false,
                    true
                )
                enabled = true
            }
        } catch (_: Exception) {
            // Fallback gracefully if RECORD_AUDIO permission is denied or unsupported by hardware
            hasRealFftData = false
            releaseVisualizer()
        }
    }

    private fun processFftSpectrum(fft: ByteArray) {
        val binCount = fft.size / 2
        if (binCount <= 2) return

        // Logarithmic frequency distribution across 32 bars (emphasizing bass kicks & vocals)
        val minBin = 1
        val maxBin = (binCount * 0.72f).toInt().coerceAtLeast(barCount + 2)

        var bassEnergySum = 0f
        for (bar in 0 until barCount) {
            val startRatio = bar.toFloat() / barCount
            val endRatio = (bar + 1).toFloat() / barCount

            val startBin = (minBin * (maxBin.toFloat() / minBin).pow(startRatio)).toInt()
                .coerceIn(1, binCount - 1)
            val endBin = (minBin * (maxBin.toFloat() / minBin).pow(endRatio)).toInt()
                .coerceIn(startBin + 1, binCount)

            var maxMag = 0f
            for (k in startBin until endBin) {
                val real = fft[2 * k].toFloat()
                val imag = fft[2 * k + 1].toFloat()
                val mag = hypot(real, imag)
                if (mag > maxMag) maxMag = mag
            }

            // Convert magnitude to perceptual dB scale (0.06 .. 1.0)
            val db = if (maxMag > 0.5f) (20f * ln(maxMag) / ln(10f)) else 0f
            // Slight high-frequency tilt compensation so treble bars stay lively
            val tiltBoost = 1.0f + (bar.toFloat() / barCount) * 0.32f
            val normalized = ((db / 44f) * tiltBoost).coerceIn(0.06f, 1.0f)

            if (bar < 6) bassEnergySum += normalized
            targetBands[bar] = normalized
        }

        // Detect bass beat kick to add subtle rhythmic punch across bars
        val avgBass = bassEnergySum / 6f
        if (avgBass > 0.52f) {
            beatPulse = (avgBass - 0.52f) * 0.35f
            for (bar in 0 until barCount) {
                targetBands[bar] = (targetBands[bar] + beatPulse).coerceIn(0.08f, 1.0f)
            }
        }
    }

    fun setPlaying(playing: Boolean) {
        if (isPlaying != playing) {
            isPlaying = playing
            try {
                visualizer?.enabled = playing
            } catch (_: Exception) {
            }
            removeCallbacks(renderLoop)
            post(renderLoop)
        }
    }

    fun releaseVisualizer() {
        try {
            visualizer?.enabled = false
            visualizer?.release()
        } catch (_: Exception) {
        }
        visualizer = null
        attachedSessionId = -1
        hasRealFftData = false
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            barPaint.shader = LinearGradient(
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

        val totalSpacing = width * 0.34f
        val barWidth = (width - totalSpacing) / barCount
        val gap = totalSpacing / (barCount + 1)
        val radius = barWidth / 2f
        val bottomY = height.toFloat()

        for (i in 0 until barCount) {
            val left = gap + i * (barWidth + gap)
            val barH = (height * barHeights[i]).coerceAtLeast(barWidth)
            val top = bottomY - barH

            // Draw spectrum bar rising from bottom baseline
            rect.set(left, top, left + barWidth, bottomY)
            canvas.drawRoundRect(rect, radius, radius, barPaint)

            // Draw floating beat peak dot above bar
            val peakY = (bottomY - (height * peakHeights[i]) - barWidth * 0.8f)
                .coerceIn(0f, bottomY - barWidth)
            rect.set(left, peakY, left + barWidth, peakY + barWidth * 0.65f)
            canvas.drawRoundRect(rect, radius, radius, peakPaint)
        }
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(renderLoop)
        releaseVisualizer()
        super.onDetachedFromWindow()
    }
}
