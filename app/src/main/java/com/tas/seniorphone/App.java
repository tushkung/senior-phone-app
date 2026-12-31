package com.tas.seniorphone;

import android.app.Application;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import java.util.Calendar;

public class App extends Application {
    static final int LOW = 20;
    private static App me;
    static int battery = -1;
    static boolean charging;
    private int warned = 101;
    private boolean first = true, full, toldPlug;
    private final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable plug = this::plugged;

    @Override public void onCreate() {
        super.onCreate();
        me = this;
        Diary.open(this);
        Diary.add("app start");
        debug = (getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        NotificationManager nm = getSystemService(NotificationManager.class);
        NotificationChannel in = new NotificationChannel("incoming", "สายเข้า", NotificationManager.IMPORTANCE_HIGH);
        in.setSound(null, null); // Telecom plays the ringtone
        NotificationChannel on = new NotificationChannel("ongoing", "กำลังคุยสาย", NotificationManager.IMPORTANCE_LOW);
        NotificationChannel rem = new NotificationChannel("reminder", "เตือนยา", NotificationManager.IMPORTANCE_HIGH);
        rem.setSound(null, null); // ReminderService plays the voice
        nm.createNotificationChannel(in);
        nm.createNotificationChannel(on);
        nm.createNotificationChannel(rem);
        nm.createNotificationChannel(new NotificationChannel("link", "รอรับสายผ่านเน็ต", NotificationManager.IMPORTANCE_MIN));
        Voice.init(this);
        Reminders.scheduleAll(this);
        NetLink.refresh(this);
        Reminders.recover(this); // Android may have ended the app between two reminders
        registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) { onBattery(i); }
        }, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
    }

    static boolean debug;
    /** For the automatic phone tests; release builds write nothing. */
    static void trace(String s) { if (debug) android.util.Log.i("SeniorRing", s); }

    private void onBattery(Intent i) {
        int scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        battery = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / Math.max(1, scale);
        boolean was = charging;
        charging = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
        if (!first && charging != was) { // a loose plug goes on and off: speak once it has settled
            h.removeCallbacks(plug);
            h.postDelayed(plug, 1500);
        }
        if (first) toldPlug = charging;
        if (charging && (first || !was)) full = battery >= 100;
        first = false;
        if (charging) {
            if (battery >= 100 && !full) { full = true; if (day()) say("แบตเต็มแล้ว"); }
            return;
        }
        low();
    }

    private long nextLook;
    private long toldAt; // when the low battery was last spoken of; 0: this level not yet

    /** Asked at every change of the battery and every quarter of an hour. */
    static void look() { if (me != null) me.low(); }

    private void low() {
        if (charging || battery < 0 || battery > LOW) return;
        long at = android.os.SystemClock.elapsedRealtime();
        if (nextLook <= at) { // a clock of its own: the battery is also watched on a phone without any internet link
            nextLook = at + 900_000;
            getSystemService(android.app.AlarmManager.class).setAndAllowWhileIdle(android.app.AlarmManager.ELAPSED_REALTIME_WAKEUP, nextLook,
                android.app.PendingIntent.getBroadcast(this, 71, new Intent(this, BootReceiver.class).setAction("battery"), android.app.PendingIntent.FLAG_IMMUTABLE | android.app.PendingIntent.FLAG_UPDATE_CURRENT));
        }
        int step = battery <= 5 ? 5 : battery <= 10 ? 10 : LOW;
        boolean fresh = step < warned;
        if (fresh) {
            warned = step;
            toldAt = 0;
            Diary.add("battery low " + battery + "%");
            Trouble.tell(this, "เครื่องคุณพ่อแบตเหลือ " + battery + "% ยังไม่ได้ชาร์จ", 1); // the family hears of each level once
        }
        // By day again and again until it is plugged in, more often when less is left. At night only the last level, once; the rest waits for the morning.
        long now = android.os.SystemClock.elapsedRealtime(), every = minutes(step == 5 ? 15 : step == 10 ? 30 : 60);
        if (day() ? toldAt != 0 && now - toldAt < every - every / 8 : step != 5 || toldAt != 0) return; // the clock that asks is not exact
        if (!Store.get(this).speakBattery()) return;
        if (CallHub.busy() || ReminderService.active()) { later(); return; }
        if (now < sayingUntil) return;
        sayingUntil = now + 3000;
        Voice.notice(step == 5 ? "แบตจะหมดแล้ว เสียบสายชาร์จเดี๋ยวนี้" : step == 10 ? "แบตเหลือน้อยแล้ว เสียบสายชาร์จด้วย" : "แบตใกล้หมด เสียบสายชาร์จด้วย", () -> !charging, done -> {
            if (!done) { later(); return; } // it was cut off: not counted as said
            toldAt = now;
            Diary.add("battery said " + step);
        });
    }
    private final Runnable again = this::low;
    private long sayingUntil;
    private void later() { h.removeCallbacks(again); h.postDelayed(again, 60_000); }
    private long minutes(int m) { return m * (debug && Store.get(this).p.getBoolean("pretendFast", false) ? 1000L : 60_000L); }

    /** Plugging in is answered at any hour, because the phone is often charged at bedtime. */
    private void plugged() {
        if (charging) { warned = 101; toldAt = 0; } // only once settled, so a loose plug does not repeat the low warning
        if (charging == toldPlug) return;
        toldPlug = charging;
        Diary.add((charging ? "plugged in " : "unplugged ") + battery + "%");
        if (charging) say("เสียบชาร์จแบตแล้ว"); else if (day()) say("ถอดสายชาร์จแล้ว");
    }

    private void say(String text) {
        if (!Store.get(this).speakBattery() || CallHub.busy() || ReminderService.active()) return;
        if (Voice.ready()) Voice.hint(text); else Voice.chime();
    }

    /** From 21:00 to 07:00. */
    static boolean night(Context c) { return !day() || debug && Store.get(c).p.getBoolean("pretendNight", false); }

    private static boolean day() {
        if (debug && me.pretend("pretendDay")) return true;
        int t = Calendar.getInstance().get(Calendar.HOUR_OF_DAY); return t >= 7 && t < 21;
    }
    private boolean pretend(String k) { return Store.get(this).p.getBoolean(k, false); }
}
