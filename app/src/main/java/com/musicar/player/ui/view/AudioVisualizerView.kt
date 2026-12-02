package com.musicar.player.ui.view

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.media.audiofx.Visualizer
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin

class AudioVisualizerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val barCount = 32
    private val barHeights = FloatArray(barCount) { 0.08f }
    private val targetHeights = FloatArray(barCount) { 0.08f }
    private val peakCaps = FloatArray(barCount) { 0.08f }

    private var visualizer: Visualizer? = null
    private var attachedSessionId: Int = -1
    private var isPlaying = false
    private var hasLiveAudioData = false
    private var beatPulse = 0f
    private var bassEnergyAvg = 0.15f
    private var idlePhase = 0f

    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val capPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xFFA7F3D0.toInt()
    }
    private val rect = RectF()

    private val renderLoop = object : Runnable {
        override fun run() {
            if (!isPlaying) {
                // Smoothly decay bars back to rest
                var stillMoving = false
                for (i in 0 until barCount) {
                    barHeights[i] += (0.07f - barHeights[i]) * 0.22f
                    peakCaps[i] = (peakCaps[i] - 0.015f).coerceAtLeast(barHeights[i])
                    if (barHeights[i] > 0.085f) stillMoving = true
                }
                beatPulse *= 0.8f
                invalidate()
                if (stillMoving) {
                    postDelayed(this, 16L)
                }
                return
            }

            if (hasLiveAudioData) {
                // Smooth interpolation towards live FFT targets + beat punch
                for (i in 0 until barCount) {
                    val bassWeight = 1f - (i.toFloat() / barCount) * 0.65f
                    val boostedTarget = (targetHeights[i] + beatPulse * bassWeight * 0.32f)
                        .coerceIn(0.08f, 1.0f)

                    val factor = if (boostedTarget > barHeights[i]) 0.62f else 0.24f
                    barHeights[i] += (boostedTarget - barHeights[i]) * factor

                    if (barHeights[i] >= peakCaps[i]) {
                        peakCaps[i] = barHeights[i]
                    } else {
                        peakCaps[i] = (peakCaps[i] - 0.012f).coerceAtLeast(barHeights[i])
                    }
                }
                beatPulse *= 0.78f
            } else {
                // Gentle low-amplitude breathing fallback when RECORD_AUDIO permission not granted yet
                idlePhase += 0.14f
                for (i in 0 until barCount) {
                    val wave = (sin(idlePhase + i * 0.35f) + 1f) * 0.12f
                    barHeights[i] += ((0.10f + wave) - barHeights[i]) * 0.2f
                    peakCaps[i] = barHeights[i]
                }
            }

            invalidate()
            postDelayed(this, 16L)
        }
    }

    fun attachToAudioSession(sessionId: Int) {
        if (sessionId < 0) return
        val hasPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasPerm) {
            hasLiveAudioData = false
            return
        }

        if (visualizer != null && attachedSessionId == sessionId) {
            try {
                if (visualizer?.enabled != isPlaying) {
                    visualizer?.enabled = isPlaying
                }
            } catch (_: Exception) {
            }
            return
        }

        releaseVisualizer()
        try {
            val vis = Visualizer(sessionId)
            val captureRange = Visualizer.getCaptureSizeRange()
            vis.captureSize = captureRange[1].coerceAtMost(1024)

            vis.setDataCaptureListener(
                object : Visualizer.OnDataCaptureListener {
                    override fun onWaveFormDataCapture(
                        visualizer: Visualizer?,
                        waveform: ByteArray?,
                        samplingRate: Int
                    ) {
                    }

                    override fun onFftDataCapture(
                        visualizer: Visualizer?,
                        fft: ByteArray?,
                        samplingRate: Int
                    ) {
                        if (fft != null && fft.size >= 4) {
                            processFftData(fft)
                        }
                    }
                },
                Visualizer.getMaxCaptureRate() / 2,
                false,
                true
            )

            vis.enabled = isPlaying
            visualizer = vis
            attachedSessionId = sessionId
        } catch (e: Exception) {
            e.printStackTrace()
            hasLiveAudioData = false
        }
    }

    private fun processFftData(fft: ByteArray) {
        val binCount = fft.size / 2
        if (binCount <= 2) return

        val magnitudes = FloatArray(binCount)
        for (k in 1 until binCount) {
            val real = fft[2 * k].toFloat()
            val imag = fft[2 * k + 1].toFloat()
            val mag = hypot(real, imag)
            // Convert amplitude to normalized decibel scale (0.0 .. 1.0)
            val db = if (mag > 0.5f) (20f * ln(mag) / ln(10f)) else 0f
            magnitudes[k] = ((db - 8f) / 48f).coerceIn(0f, 1f)
        }

        // Logarithmic frequency mapping across 32 bars (sub-bass to treble)
        val minBin = 1f
        val maxBin = (binCount * 0.72f).coerceAtLeast(barCount.toFloat())
        val ratio = maxBin / minBin

        var currentBassSum = 0f
        val bassBands = 6

        for (i in 0 until barCount) {
            val startF = minBin * ratio.pow(i.toFloat() / barCount)
            val endF = minBin * ratio.pow((i + 1).toFloat() / barCount)
            val startIdx = startF.toInt().coerceIn(1, binCount - 1)
            val endIdx = endF.toInt().coerceIn(startIdx, binCount - 1)

            var peak = 0f
            var sum = 0f
            var count = 0
            for (b in startIdx..endIdx) {
                val v = magnitudes[b]
                if (v > peak) peak = v
                sum += v
                count++
            }
            val avg = if (count > 0) sum / count else 0f
            // Blend peak and average for crisp beat transients
            val bandEnergy = (peak * 0.65f + avg * 0.35f).coerceIn(0.08f, 1.0f)
            targetHeights[i] = bandEnergy

            if (i < bassBands) {
                currentBassSum += bandEnergy
            }
        }

        // Beat / Kick onset detection from low-frequency bands
        val instantBass = currentBassSum / bassBands
        if (instantBass > bassEnergyAvg * 1.24f && instantBass > 0.28f) {
            beatPulse = ((instantBass - bassEnergyAvg) * 2.2f).coerceIn(0.15f, 1.0f)
        }
        bassEnergyAvg = bassEnergyAvg * 0.86f + instantBass * 0.14f
        hasLiveAudioData = true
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
        } finally {
            visualizer = null
            attachedSessionId = -1
            hasLiveAudioData = false
        }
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
        val capHeight = (barWidth * 0.55f).coerceAtLeast(3f)

        for (i in 0 until barCount) {
            val left = gap + i * (barWidth + gap)
            val barH = (height * barHeights[i]).coerceAtLeast(barWidth)
            val bottom = height.toFloat()
            val top = (bottom - barH).coerceAtLeast(capHeight + 3f)

            rect.set(left, top, left + barWidth, bottom)
            canvas.drawRoundRect(rect, radius, radius, barPaint)

            // Draw floating peak-hold indicator dot above each bar
            val capY = (bottom - height * peakCaps[i] - capHeight - 2f).coerceAtLeast(0f)
            rect.set(left, capY, left + barWidth, capY + capHeight)
            canvas.drawRoundRect(rect, radius, radius, capPaint)
        }
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(renderLoop)
        releaseVisualizer()
        super.onDetachedFromWindow()
    }
}
