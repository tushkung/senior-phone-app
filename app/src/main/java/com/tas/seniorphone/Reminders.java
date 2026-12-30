package com.tas.seniorphone;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import java.util.Calendar;

final class Reminders {
    private Reminders() {}

    static boolean on(Context c, int i) { return Store.get(c).p.getBoolean("remOn" + i, false); }
    static int minute(Context c, int i) { return Store.get(c).p.getInt("remAt" + i, 8 * 60); }
    static String text(Context c, int i) { return Store.get(c).p.getString("remText" + i, "ถึงเวลาหยอดตาแล้ว"); }

    static void save(Context c, int i, boolean on, int minute, String text) {
        SharedPreferences.Editor e = Store.get(c).p.edit();
        e.putBoolean("remOn" + i, on).putInt("remAt" + i, minute).putString("remText" + i, text).apply();
        schedule(c, i);
    }

    static void scheduleAll(Context c) { for (int i = 0; i < Store.REMINDERS; i++) schedule(c, i); }

    static void schedule(Context c, int i) {
        if (!on(c, i)) {
            AlarmManager m = c.getSystemService(AlarmManager.class);
            m.cancel(intent(c, i, 0));
            m.cancel(intent(c, i, 100));
            return;
        }
        Calendar t = Calendar.getInstance();
        t.set(Calendar.HOUR_OF_DAY, minute(c, i) / 60);
        t.set(Calendar.MINUTE, minute(c, i) % 60);
        t.set(Calendar.SECOND, 0);
        t.set(Calendar.MILLISECOND, 0);
        if (t.getTimeInMillis() <= System.currentTimeMillis()) t.add(Calendar.DAY_OF_YEAR, 1);
        set(c, t.getTimeInMillis(), intent(c, i, 0));
    }

    /** During a call: try again five minutes later. */
    static void later(Context c, int i) { set(c, System.currentTimeMillis() + 300_000, intent(c, i, 100)); }

    private static void set(Context c, long at, PendingIntent p) {
        AlarmManager m = c.getSystemService(AlarmManager.class);
        if (exact(c)) {
            try { m.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p); return; }
            catch (SecurityException e) { /* permission just removed */ }
        }
        m.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p);
    }

    static boolean exact(Context c) {
        return android.os.Build.VERSION.SDK_INT < 31 || c.getSystemService(AlarmManager.class).canScheduleExactAlarms();
    }

    private static PendingIntent intent(Context c, int i, int offset) {
        return PendingIntent.getForegroundService(c, 20 + i + offset, new Intent(c, ReminderService.class).setAction("play").putExtra("i", i),
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }
}
