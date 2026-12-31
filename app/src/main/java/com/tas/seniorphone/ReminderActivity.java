package com.tas.seniorphone;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;

/**
 * Shown in pictures: time of day, the pills before or after the bowl, a tick, and a phone for "I am not sure". Nothing moves.
 * When it asks again, a large question mark stands in place of the pills, so nobody who can not read takes them twice.
 */
public class ReminderActivity extends Activity {
    private static final int[] SKY = {R.drawable.ic_morning, R.drawable.ic_noon, R.drawable.ic_evening, R.drawable.ic_night};
    private static ReminderActivity me;
    private boolean front;
    private long shown = -1;
    /** This round is really in front of the elder: resumed and the screen is on. */
    static boolean ready(android.content.Context c, long round) {
        return me != null && me.front && me.shown == round && c.getSystemService(android.os.PowerManager.class).isInteractive();
    }
    @Override protected void onResume() { super.onResume(); front = true; }
    @Override protected void onPause() { super.onPause(); front = false; }

    /** A trial, started from the settings, is what the page shows. */
    static boolean trial() { return me != null && me.getIntent().getBooleanExtra("test", false) && !me.isFinishing(); }

    static void close() { if (me != null) me.finish(); }

    @Override protected void onCreate(Bundle b) { super.onCreate(b); me = this; if (stale(getIntent())) finish(); else show(getIntent()); }
    @Override protected void onDestroy() { super.onDestroy(); if (me == this) me = null; }
    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); if (stale(i)) return; setIntent(i); show(i); }

    /** Opened late, after a call or a newer reminder took over. */
    private static boolean stale(Intent i) { return CallHub.busy() || !ReminderService.current(i.getLongExtra("round", -1)); }

    private void show(Intent in) {
        Ui u = new Ui(this);
        int i = in.getIntExtra("i", 0), day = in.getIntExtra("day", 0);
        long round = in.getLongExtra("round", -1), since = SystemClock.elapsedRealtime();
        boolean test = in.getBooleanExtra("test", false), drops = i == Reminders.DROPS, asking = in.getBooleanExtra("asking", false);
        shown = round;
        LinearLayout r = u.col();
        r.setGravity(Gravity.CENTER_HORIZONTAL);
        r.setPadding(u.dp(24), u.dp(14), u.dp(24), u.dp(16));
        r.setContentDescription(Reminders.NAME[i]);

        if (test) {
            android.widget.TextView t = u.text("ทดสอบ ไม่ต้อง" + (drops ? "หยอดตา" : "กินยา"), 26, 0xFF171717);
            t.setGravity(Gravity.CENTER);
            t.setBackgroundColor(0xFFFFC247);
            t.setPadding(0, u.dp(10), 0, u.dp(10));
            r.addView(t, u.lp(-1, -2, 0, 0));
        }
        Bitmap pills = BitmapFactory.decodeFile(Store.get(this).medPhoto(i).getPath());
        if (!drops) r.addView(u.icon(SKY[Math.min(3, i / 2)], 0), new LinearLayout.LayoutParams(u.dp(118), u.dp(118)));
        if (asking) {
            LinearLayout did = u.row();
            did.setGravity(Gravity.CENTER);
            View small = u.icon(drops ? R.drawable.ic_drop : R.drawable.ic_pill, 0);
            small.setAlpha(.55f);
            did.addView(small, new LinearLayout.LayoutParams(u.dp(76), u.dp(76)));
            did.addView(u.icon(R.drawable.ic_question, u.light ? 0xFF9A5B00 : 0xFFFFC247), new LinearLayout.LayoutParams(u.dp(190), u.dp(190)));
            did.setContentDescription("ถามว่าทำแล้วหรือยัง");
            r.addView(did, u.lp(-1, 0, 1, 8));
        } else if (!drops) {
            LinearLayout order = u.row(); // what comes first stands first
            order.setGravity(Gravity.CENTER);
            boolean before = i < 6 && i % 2 == 0, bed = i == 6;
            int first = before || bed ? R.drawable.ic_pill : R.drawable.ic_eaten, last = bed ? R.drawable.ic_bed : before ? R.drawable.ic_rice : R.drawable.ic_pill;
            int size = u.dp(pills == null ? 124 : 84);
            order.addView(u.icon(first, 0), new LinearLayout.LayoutParams(size, size));
            LinearLayout.LayoutParams q = new LinearLayout.LayoutParams(u.dp(34), u.dp(34));
            q.leftMargin = q.rightMargin = u.dp(8);
            order.addView(u.icon(R.drawable.ic_next, u.ink), q);
            order.addView(u.icon(last, 0), new LinearLayout.LayoutParams(size, size));
            r.addView(order, u.lp(-1, pills == null ? 0 : -2, pills == null ? 1 : 0, 8));
        }
        if (!asking && (pills != null || drops)) {
            ImageView v = u.face(-1);
            if (pills != null) { v.clearColorFilter(); v.setImageBitmap(pills); v.setScaleType(ImageView.ScaleType.CENTER_CROP); }
            else { v = u.icon(R.drawable.ic_drop, 0); }
            r.addView(v, u.lp(-1, 0, 1, 8));
        }

        if (test) for (int k = 1; k < r.getChildCount(); k++) r.getChildAt(k).setAlpha(.3f); // faded, so it is no request
        LinearLayout ok = test ? u.picture("จบการทดสอบ", u.card, u.ink, R.drawable.ic_cross, 80) : u.picture(drops ? "หยอดแล้ว" : "กินแล้ว", u.light ? Ui.GREEN : Ui.PALE, u.light ? 0xFFFFFFFF : Ui.GREEN, R.drawable.ic_tick, 96);
        ok.setOnClickListener(v -> {
            if (SystemClock.elapsedRealtime() - since < 1200) return; // a finger that was already on its way
            Ui.buzz(this, 120);
            int saved = test ? 0 : Reminders.confirm(this, i, day);
            if (saved < 0) { Voice.say("บันทึกไม่ได้ กดรูปโทรศัพท์", android.media.AudioAttributes.USAGE_ALARM); return; }
            finish();
            ReminderService.acknowledge(round);
            if (saved > 0) Voice.hint("เก่งมาก บันทึกแล้ว");
        });
        r.addView(ok, u.lp(-1, u.dp(138), 0, 14));

        Store.Person p = helper();
        if (p != null) {
            LinearLayout ask = u.picture("ไม่แน่ใจ โทรหา " + p.name, u.card, u.ink, R.drawable.ic_question, 46, R.drawable.ic_phone, 46);
            LinearLayout.LayoutParams q = new LinearLayout.LayoutParams(u.dp(72), u.dp(72));
            q.leftMargin = u.dp(20);
            ask.addView((View) u.face(p.i), q);
            ask.setOnClickListener(v -> {
                if (SystemClock.elapsedRealtime() - since < 1200) return;
                Ui.buzz(this, 80);
                if (NetLink.call(this, p)) return;
                String why = Dialer.blocked(this);
                if (why != null || !Dialer.call(this, p.number)) Voice.say(why != null ? why : "โทรไม่ได้", android.media.AudioAttributes.USAGE_ALARM);
            });
            r.addView(ask, u.lp(-1, u.dp(96), 0, 14));
        }
        Ui.setRoot(this, r, u.bg);
    }

    /** The person of the first page, or else the first who can be called. */
    private Store.Person helper() {
        Store.Person any = null;
        for (int k = 0; k < Store.PEOPLE; k++) {
            Store.Person p = Store.get(this).person(k);
            if (!p.callable()) continue;
            if (!p.more) return p;
            if (any == null) any = p;
        }
        return any;
    }
}
