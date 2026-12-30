package com.tas.seniorphone;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.LinearLayout;

public class ReminderActivity extends Activity {
    static boolean visible;
    @Override protected void onStart() { super.onStart(); visible = true; }
    @Override protected void onStop() { super.onStop(); visible = false; }

    private static ReminderActivity me;
    static void close() { if (me != null) me.finish(); }

    @Override protected void onCreate(Bundle b) { super.onCreate(b); me = this; show(getIntent()); }
    @Override protected void onDestroy() { super.onDestroy(); if (me == this) me = null; }
    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); show(i); }

    private void show(Intent in) {
        Ui u = new Ui(this);
        int i = in.getIntExtra("i", 0);
        long round = in.getLongExtra("round", -1);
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
