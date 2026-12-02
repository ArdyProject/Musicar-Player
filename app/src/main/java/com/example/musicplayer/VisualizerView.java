package com.example.musicplayer;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;

public class VisualizerView extends View {
    private byte[] fftBytes;
    private Paint barPaint;
    private int barCount = 48;
    private float[] smoothedHeights;

    public VisualizerView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        barPaint = new Paint();
        barPaint.setAntiAlias(true);
        barPaint.setStyle(Paint.Style.FILL);
        smoothedHeights = new float[barCount];
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        Shader shader = new LinearGradient(0, h, 0, 0,
                Color.parseColor("#00E676"),
                Color.parseColor("#00B0FF"),
                Shader.TileMode.CLAMP);
        barPaint.setShader(shader);
    }

    public void updateVisualizer(byte[] fft) {
        this.fftBytes = fft;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int width = getWidth();
        int height = getHeight();
        float totalBarWidth = (float) width / barCount;
        float barWidth = totalBarWidth * 0.65f;

        for (int i = 0; i < barCount; i++) {
            float targetHeight = 10f;

            if (fftBytes != null && (i * 2 + 1) < fftBytes.length) {
                byte rfk = fftBytes[i * 2];
                byte ifk = fftBytes[i * 2 + 1];
                float magnitude = (float) Math.hypot(rfk, ifk);
                
                int dbValue = (int) (20 * Math.log10(magnitude + 1));
                targetHeight = (dbValue / 45f) * height;
                if (targetHeight < 10f) targetHeight = 10f;
                if (targetHeight > height) targetHeight = height;
            }

            if (targetHeight > smoothedHeights[i]) {
                smoothedHeights[i] = targetHeight;
            } else {
                smoothedHeights[i] = Math.max(10f, smoothedHeights[i] * 0.85f);
            }

            float left = i * totalBarWidth + (totalBarWidth - barWidth) / 2;
            float top = height - smoothedHeights[i];
            float right = left + barWidth;
            float bottom = height;

            canvas.drawRoundRect(left, top, right, bottom, 8f, 8f, barPaint);
        }
    }
}
