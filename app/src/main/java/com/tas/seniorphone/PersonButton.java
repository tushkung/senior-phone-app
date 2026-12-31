package com.tas.seniorphone;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.widget.LinearLayout;

/** Tap to call, or press and hold with a progress bar. */
@SuppressLint("ViewConstructor")
class PersonButton extends LinearLayout {
    private final int holdMs;
    private final Runnable call, tooShort;
    private final Paint fill = new Paint();
    private long started;
    private final Runnable done = () -> { started = 0; invalidate(); Ui.buzz(getContext(), 120); fire(); };

    PersonButton(Context c, int holdMs, Runnable call, Runnable tooShort) {
        super(c);
        this.holdMs = holdMs;
        this.call = call;
        this.tooShort = tooShort;
        fill.setColor(0xFF7D7D7D);
        setClickable(true);
        setFocusable(true);
        // Normal taps and TalkBack both arrive here; for hold buttons touch never clicks.
        setOnClickListener(v -> fire());
    }

    void progress(int color) { fill.setColor(color); }

    private void fire() { call.run(); }

    @SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouchEvent(MotionEvent e) {
        if (holdMs <= 0) return super.onTouchEvent(e);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                started = SystemClock.uptimeMillis();
                Ui.buzz(getContext(), 30);
                postDelayed(done, holdMs);
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (started != 0 && (e.getX() < 0 || e.getY() < 0 || e.getX() > getWidth() || e.getY() > getHeight())) stop(true);
                return true;
            case MotionEvent.ACTION_UP: stop(true); return true;
            case MotionEvent.ACTION_POINTER_DOWN: // a second finger is a grip, not a press
            case MotionEvent.ACTION_CANCEL: stop(false); return true;
            default: return true;
        }
    }

    private void stop(boolean explain) {
        if (started == 0) return;
        started = 0;
        removeCallbacks(done);
        invalidate();
        if (explain) tooShort.run();
    }

    @Override protected void onDetachedFromWindow() { super.onDetachedFromWindow(); stop(false); }

    @Override protected void dispatchDraw(Canvas c) {
        if (started != 0) {
            float k = Math.min(1f, (SystemClock.uptimeMillis() - started) / (float) holdMs);
            c.drawRect(0, 0, getWidth() * k, getHeight(), fill);
            postInvalidateOnAnimation();
        }
        super.dispatchDraw(c);
    }
}
