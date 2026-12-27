package com.nexacode.noor;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

/**
 * Progress line showing the reading position inside one juz'.
 * It only shows where you are: pages are turned by swiping the page itself.
 * RTL: zero sits at the right edge.
 */
public class MushafBar extends View {

    private final Paint pTrack = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pThumb = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pTick = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private float fraction = 0f;

    public MushafBar(Context c) { super(c); init(); }
    public MushafBar(Context c, AttributeSet a) { super(c, a); init(); }

    private void init() {
        pTrack.setColor(0xFFE9EDEB);
        pFill.setColor(0xFF0E7C66);
        pThumb.setColor(0xFF0E7C66);
        pTick.setColor(0x22000000);
        setClickable(false);
        setFocusable(false);
    }

    public void setColors(int track, int accent) {
        pTrack.setColor(track); pFill.setColor(accent); pThumb.setColor(accent);
        pTick.setColor(accent & 0x33FFFFFF);
        invalidate();
    }

    public void setFraction(float f) {
        float v = Math.max(0f, Math.min(1f, f));
        if (Math.abs(v - fraction) < 0.0005f) return;
        fraction = v;
        invalidate();
    }

    public float getFraction() { return fraction; }

    private float dp(float v) { return v * getResources().getDisplayMetrics().density; }

    @Override protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (w <= 0) return;
        float cy = h / 2f;
        float barH = dp(6);
        float inset = dp(16);
        float left = inset, right = w - inset;
        r.set(left, cy - barH / 2f, right, cy + barH / 2f);
        c.drawRoundRect(r, barH, barH, pTrack);

        float x = right - (right - left) * fraction;
        if (x < right) {
            r.set(x, cy - barH / 2f, right, cy + barH / 2f);
            c.drawRoundRect(r, barH, barH, pFill);
        }
        for (int i = 1; i < 20; i++) {
            float tx = right - (right - left) * (i / 20f);
            c.drawLine(tx, cy - dp(10), tx, cy + dp(10), pTick);
        }
        c.drawCircle(x, cy, dp(9), pThumb);
    }
}
