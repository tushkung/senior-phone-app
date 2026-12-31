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
    static int battery = -1;
    static boolean charging;
    private int warned = 101;
    private boolean first = true, full, toldPlug;
    private final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable plug = this::plugged;

    @Override public void onCreate() {
        super.onCreate();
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
        int step = battery <= 5 ? 5 : battery <= 10 ? 10 : battery <= 20 ? 20 : 101;
        if (step >= warned) return;
        warned = step;
        Diary.add("battery low " + battery + "%");
        Trouble.tell(this, "เครื่องคุณพ่อแบตเหลือ " + battery + "% ยังไม่ได้ชาร์จ", 1);
        if (step == 5 || day()) say(step == 5 ? "แบตจะหมดแล้ว เสียบสายชาร์จเดี๋ยวนี้" : "แบตใกล้หมด ช่วยเสียบสายชาร์จด้วย");
    }

    /** Plugging in is answered at any hour, because the phone is often charged at bedtime. */
    private void plugged() {
        if (charging) warned = 101; // only once settled, so a loose plug does not repeat the low warning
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

    private static boolean day() { int t = Calendar.getInstance().get(Calendar.HOUR_OF_DAY); return t >= 7 && t < 21; }
}
