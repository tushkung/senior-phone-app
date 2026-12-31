package com.tas.seniorphone;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

/** A battery drawn as one long bar. Its length tells the level; colour and a sign only add to that:
 *  black, green with lightning while charging, red with a mark when nearly empty. */
@SuppressLint("ViewConstructor")
class BatteryBar extends View {
    private static final int EMPTY = 0xFFFFFFFF, BLACK = 0xFF000000, GREEN = 0xFF15803D, RED = 0xFFB91C1C;
    private final Ui u;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private final Path bolt = new Path();
    private int level = -1;
    private boolean charging;

    BatteryBar(Ui u) { super(u.c); this.u = u; }

    void set(int level, boolean charging) {
        this.level = level;
        this.charging = charging;
        setContentDescription(level < 0 ? "แบต" : (charging ? "กำลังชาร์จ " : "แบต ") + level + "%");
        invalidate();
    }

    @Override protected void onDraw(Canvas c) {
        float line = u.dp(3), nub = u.dp(7), w = getWidth() - nub, h = getHeight();
        paint.setColor(u.ink);
        paint.setStyle(Paint.Style.FILL);
        box.set(w - line, h * 0.28f, w + nub, h * 0.72f);
        c.drawRoundRect(box, u.dp(3), u.dp(3), paint);
        box.set(0, 0, w, h);
        c.drawRoundRect(box, u.dp(8), u.dp(8), paint);
        paint.setColor(EMPTY); // the empty part is white in every state, so what is left always stands out from it
        box.inset(line, line);
        c.drawRoundRect(box, u.dp(6), u.dp(6), paint);
        if (level < 0) return;

        box.inset(line, line);
        float right = box.right;
        box.right = box.left + box.width() * Math.max(level, 4) / 100f;
        paint.setColor(charging ? GREEN : level <= App.LOW ? RED : BLACK);
        c.drawRoundRect(box, u.dp(4), u.dp(4), paint);

        float x = right / 2 + line, y = h / 2;
        if (charging) sign(c, x, y, h * 0.42f);
        else if (level <= App.LOW) { // the bar is short here, so the sign always stands on the empty part
            paint.setColor(RED);
            paint.setTypeface(Typeface.DEFAULT_BOLD);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(h * 0.86f);
            c.drawText("!", x, y - (paint.ascent() + paint.descent()) / 2, paint);
        }
    }

    /** Lightning with a white edge: clear on the filled and on the empty part. */
    private void sign(Canvas c, float x, float y, float r) {
        bolt.reset();
        bolt.moveTo(x + r * 0.35f, y - r);
        bolt.lineTo(x - r * 0.75f, y + r * 0.2f);
        bolt.lineTo(x - r * 0.05f, y + r * 0.2f);
        bolt.lineTo(x - r * 0.35f, y + r);
        bolt.lineTo(x + r * 0.75f, y - r * 0.2f);
        bolt.lineTo(x + r * 0.05f, y - r * 0.2f);
        bolt.close();
        paint.setColor(EMPTY);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(u.dp(5));
        paint.setStrokeJoin(Paint.Join.ROUND);
        c.drawPath(bolt, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(BLACK);
        c.drawPath(bolt, paint);
    }
}
