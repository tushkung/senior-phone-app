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
    private boolean first = true;

    @Override public void onCreate() {
        super.onCreate();
        NotificationManager nm = getSystemService(NotificationManager.class);
        NotificationChannel in = new NotificationChannel("incoming", "สายเข้า", NotificationManager.IMPORTANCE_HIGH);
        in.setSound(null, null); // Telecom plays the ringtone
        NotificationChannel on = new NotificationChannel("ongoing", "กำลังคุยสาย", NotificationManager.IMPORTANCE_LOW);
        NotificationChannel rem = new NotificationChannel("reminder", "เตือนยา", NotificationManager.IMPORTANCE_HIGH);
        rem.setSound(null, null); // ReminderService plays the voice
        nm.createNotificationChannel(in);
        nm.createNotificationChannel(on);
        nm.createNotificationChannel(rem);
        Voice.init(this);
        Reminders.scheduleAll(this);
        registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) { onBattery(i); }
        }, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
    }

    private void onBattery(Intent i) {
        int scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        battery = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / Math.max(1, scale);
        boolean was = charging;
        charging = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
        boolean speak = Store.get(this).speakBattery();
        if (!first && charging && !was && speak) Voice.hint("เสียบชาร์จแล้ว");
        first = false;
        if (charging) { warned = 101; return; }
        int step = battery <= 5 ? 5 : battery <= 10 ? 10 : battery <= 20 ? 20 : 101;
        if (step >= warned) return;
        warned = step;
        int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        if (speak && (step == 5 || (h >= 7 && h < 21))) Voice.hint("แบตเตอรี่ใกล้หมด ช่วยเสียบสายชาร์จด้วย");
    }
}
