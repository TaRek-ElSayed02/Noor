package com.nexacode.noor;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

/**
 * Seek bar for the reading position inside one juz'.
 * RTL: zero sits at the right edge. Tap or drag anywhere on it to jump.
 */
public class MushafBar extends View {

    /** settled = the finger has lifted, so the reader can jump to that page. */
    public interface Listener { void onSeek(float fraction, boolean settled); }

    private final Paint pTrack = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pThumb = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pTick = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private float fraction = 0f;
    private boolean dragging = false;
    private Listener listener;

    public MushafBar(Context c) { super(c); init(); }
    public MushafBar(Context c, AttributeSet a) { super(c, a); init(); }

    private void init() {
        pTrack.setColor(0xFFE9EDEB);
        pFill.setColor(0xFF0E7C66);
        pThumb.setColor(0xFF0E7C66);
        pTick.setColor(0x22000000);
        setClickable(true);
    }

    public void setColors(int track, int accent) {
        pTrack.setColor(track); pFill.setColor(accent); pThumb.setColor(accent);
        pTick.setColor(accent & 0x33FFFFFF);
        invalidate();
    }

    public void setListener(Listener l) { listener = l; }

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
        c.drawCircle(x, cy, dp(dragging ? 11 : 9), pThumb);
        if (dragging) {
            Paint ring = pThumb;
            int a = ring.getAlpha();
            ring.setAlpha(70);
            c.drawCircle(x, cy, dp(17), ring);
            ring.setAlpha(a);
        }
    }

    private void seekTo(float x) {
        float inset = dp(16);
        float left = inset, right = getWidth() - inset;
        if (right <= left) return;
        fraction = Math.max(0f, Math.min(1f, (right - x) / (right - left)));
        invalidate();
        if (listener != null) listener.onSeek(fraction, false);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_MOVE:
                dragging = true;
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                seekTo(e.getX());
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                seekTo(e.getX());
                invalidate();
                if (listener != null) listener.onSeek(fraction, true);
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                return true;
        }
        return super.onTouchEvent(e);
    }
}
