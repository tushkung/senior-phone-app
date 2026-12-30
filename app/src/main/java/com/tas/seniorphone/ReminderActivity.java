package com.tas.seniorphone;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.LinearLayout;

public class ReminderActivity extends Activity {
    private static ReminderActivity me;
    private boolean front;
    private long shown = -1;
    /** This round is really in front of the elder: resumed and the screen is on. */
    static boolean ready(android.content.Context c, long round) {
        return me != null && me.front && me.shown == round && c.getSystemService(android.os.PowerManager.class).isInteractive();
    }
    @Override protected void onResume() { super.onResume(); front = true; }
    @Override protected void onPause() { super.onPause(); front = false; }

    static void close() { if (me != null) me.finish(); }

    @Override protected void onCreate(Bundle b) { super.onCreate(b); me = this; if (b == null && stale(getIntent())) finish(); else show(getIntent()); }
    @Override protected void onDestroy() { super.onDestroy(); if (me == this) me = null; }
    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); if (stale(i)) return; setIntent(i); show(i); }

    /** Opened late, after a call or a newer reminder took over. */
    private static boolean stale(Intent i) { return CallHub.busy() || !ReminderService.current(i.getLongExtra("round", -1)); }

    private void show(Intent in) {
        Ui u = new Ui(this);
        int i = in.getIntExtra("i", 0);
        long round = in.getLongExtra("round", -1);
        shown = round;
        LinearLayout r = u.col();
        r.setGravity(Gravity.CENTER);
        r.setPadding(u.dp(28), 0, u.dp(28), 0);
        r.addView(u.text(Reminders.text(this, i), 38, u.ink));
        LinearLayout ok = u.button(0, "ทำแล้ว", null, u.light ? Ui.GREEN : Ui.PALE, u.light ? 0xFFFFFFFF : Ui.GREEN, 38);
        ok.setOnClickListener(v -> { finish(); ReminderService.acknowledge(round); });
        r.addView(ok, u.lp(-1, u.dp(130), 0, 40));
        Ui.setRoot(this, r, u.bg);
    }
}
