package com.bourim.lumapad;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.view.View;

/** Decorative waveform, never samples any microphone. */
final class MusePulse extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG); private int tint=0xffc3dbff; void setTint(int value){tint=value;invalidate();}
    MusePulse(Context context) {
        super(context);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }
    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (getWidth() <= 0 || getHeight() <= 0) return;
        final boolean moving = ValueAnimator.areAnimatorsEnabled();
        final float t = moving ? (SystemClock.uptimeMillis() % 2400L) * (float)(Math.PI / 1200.0) : 0f;
        final int n = 21;
        final float step = getWidth() / (n + 1f);
        final float half = Math.min(step * .23f, getResources().getDisplayMetrics().density * 1.35f);
        final float y = getHeight() * .5f;
        for (int i = 0; i < n; i++) {
            float u = i / (n - 1f);
            float taper = .25f + .75f * (float)Math.sin(Math.PI * u);
            float amplitude = .44f + .27f * (float)Math.sin(t * 2f - i * .48f)
                    + .18f * (float)Math.cos(t * 3f + i * .64f);
            float h = Math.max(half, y * taper * amplitude);
            float x = step * (i + 1f);
            paint.setColor(tint);
            paint.setAlpha(110 + (int)(145 * taper));
            canvas.drawRoundRect(x-half, y-h, x+half, y+h, half, half, paint);
        }
        if (moving && isShown()) postInvalidateOnAnimation();
    }
}