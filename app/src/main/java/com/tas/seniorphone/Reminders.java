package com.tas.seniorphone;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * Seven medicine times and eye drops. Each has at most one dose a day: once confirmed, nothing asks for it again that day.
 * The app can not know whether a medicine was really taken, so repeats never say "take it"; they say "press the tick if you did".
 */
final class Reminders {
    static final int COUNT = 8, DROPS = 7, WAITING = 0, DONE = 1, UNSURE = 2, SKIPPED = 3, TRIES = 3;
    static final String[] NAME = {"ก่อนอาหารเช้า", "หลังอาหารเช้า", "ก่อนอาหารกลางวัน", "หลังอาหารกลางวัน", "ก่อนอาหารเย็น", "หลังอาหารเย็น", "ก่อนนอน", "หยอดตา"};
    private static final String[] SAY = {"ก่อนข้าวเช้า", "หลังข้าวเช้า", "ก่อนข้าวเที่ยง", "หลังข้าวเที่ยง", "ก่อนข้าวเย็น", "หลังข้าวเย็น", "ก่อนนอน", ""};
    private static final int[] AT = {390, 450, 690, 750, 1020, 1080, 1230, 1260};
    private Reminders() {}

    private static SharedPreferences p(Context c) { return Store.get(c).p; }
    static boolean on(Context c, int i) { return p(c).getBoolean("medOn" + i, false); }
    static int minute(Context c, int i) { return p(c).getInt("medAt" + i, AT[i]); }
    static String own(Context c, int i) { return p(c).getString("medText" + i, ""); }
    static String clock(int m) { return String.format(Locale.US, "%02d:%02d", m / 60, m % 60); }

    static String text(Context c, int i) {
        if (!own(c, i).isEmpty()) return own(c, i);
        return i == DROPS ? "ถึงเวลาหยอดตา หยอดแล้ว กดเครื่องหมายถูก" : "ถึงเวลากินยา " + SAY[i] + " กินแล้ว กดเครื่องหมายถูก";
    }

    static String again(int i) {
        return (i == DROPS ? "ถ้าหยอดตาแล้ว" : "ถ้ากินยา " + SAY[i] + " แล้ว") + " กดเครื่องหมายถูก ไม่ต้อง" + (i == DROPS ? "หยอด" : "กิน") + "ซ้ำ ถ้าไม่แน่ใจ กดรูปโทรศัพท์";
    }

    // ---- today's dose ----
    static int today() { Calendar t = Calendar.getInstance(); return (t.get(Calendar.YEAR) * 100 + t.get(Calendar.MONTH) + 1) * 100 + t.get(Calendar.DAY_OF_MONTH); }
    private static int now() { Calendar t = Calendar.getInstance(); return t.get(Calendar.HOUR_OF_DAY) * 60 + t.get(Calendar.MINUTE); }
    static int day(Context c, int i) { return p(c).getInt("medDay" + i, 0); }
    static int state(Context c, int i) { return p(c).getInt("medState" + i, WAITING); }
    static int tries(Context c, int i) { return p(c).getInt("medTry" + i, 0); }
    private static void put(Context c, int i, int day, int state, int tries) {
        p(c).edit().putInt("medDay" + i, day).putInt("medState" + i, state).putInt("medTry" + i, tries).commit();
    }

    /** The daily alarm. False when this dose was already confirmed today. */
    static boolean open(Context c, int i) {
        if (day(c, i) == today() && state(c, i) == DONE) return false;
        put(c, i, today(), WAITING, 0);
        return true;
    }

    /** A repeat is only wanted while nobody has answered. */
    static boolean unanswered(Context c, int i) { return on(c, i) && day(c, i) != 0 && state(c, i) == WAITING; }

    /** The voice ended without an answer: again after five minutes, three times in all, then it is left to the family. */
    static void gaveUp(Context c, int i) {
        if (!unanswered(c, i)) return;
        int n = tries(c, i) + 1;
        put(c, i, day(c, i), n < TRIES ? WAITING : UNSURE, n);
        if (n < TRIES) later(c, i); else log(c, i, day(c, i), UNSURE);
    }

    /** The tick. The page may be answered late, but only for the dose that it showed. */
    static void confirm(Context c, int i, int day) {
        if (day(c, i) != day || state(c, i) == DONE) return;
        put(c, i, day, DONE, tries(c, i));
        c.getSystemService(AlarmManager.class).cancel(intent(c, i, true));
        log(c, i, day, DONE);
    }

    /** One line per dose, newest first: day|time of day|minute|state. */
    private static void log(Context c, int i, int day, int state) {
        StringBuilder b = new StringBuilder(day + "|" + i + "|" + now() + "|" + state);
        int n = 1;
        for (String l : p(c).getString("medLog", "").split("\n"))
            if (!l.isEmpty() && !l.startsWith(day + "|" + i + "|") && n++ < 120) b.append('\n').append(l);
        p(c).edit().putString("medLog", b.toString()).apply();
    }

    static List<String> history(Context c) {
        List<String> out = new ArrayList<>();
        for (String l : p(c).getString("medLog", "").split("\n")) {
            String[] x = l.split("\\|");
            if (x.length != 4) continue;
            int d = Integer.parseInt(x[0]), s = Integer.parseInt(x[3]);
            out.add(String.format(Locale.US, "%d/%d  ", d % 100, d / 100 % 100) + NAME[Integer.parseInt(x[1])] + (s == DONE ? "  กดว่าแล้ว " + clock(Integer.parseInt(x[2])) : "  ยังไม่ยืนยัน"));
        }
        return out;
    }

    static String status(Context c, int i) {
        if (!on(c, i)) return "ปิดอยู่";
        String s = "เตือน " + clock(minute(c, i)) + " น.";
        if (day(c, i) != today()) return s;
        int k = state(c, i);
        return s + (k == DONE ? "  วันนี้กดแล้ว" : k == UNSURE ? "  วันนี้ยังไม่ยืนยัน" : k == WAITING ? "  กำลังเตือน" : "  เริ่มพรุ่งนี้");
    }

    // ---- settings and alarms ----
    static void save(Context c, int i, boolean on, int minute, String own) {
        boolean timing = on != on(c, i) || minute != minute(c, i);
        SharedPreferences.Editor e = p(c).edit();
        e.putBoolean("medOn" + i, on).putInt("medAt" + i, minute).putString("medText" + i, own.trim()).putBoolean("medMoved", true).apply();
        if (timing && !(day(c, i) == today() && state(c, i) == DONE)) put(c, i, minute <= now() ? today() : 0, SKIPPED, 0); // a time that passed today starts tomorrow
        schedule(c, i);
    }

    /** Reminders set in versions before 0.4 had no time of day. They must be set again, and the caregiver is told so. */
    static boolean oldOnes(Context c) {
        if (p(c).getBoolean("medMoved", false)) return false;
        for (int i = 0; i < 4; i++) if (p(c).getBoolean("remOn" + i, false)) return true;
        return false;
    }

    static void scheduleAll(Context c) { for (int i = 0; i < COUNT; i++) schedule(c, i); }

    static void schedule(Context c, int i) {
        if (!on(c, i)) {
            AlarmManager m = c.getSystemService(AlarmManager.class);
            m.cancel(intent(c, i, false));
            m.cancel(intent(c, i, true));
            return;
        }
        Calendar t = Calendar.getInstance();
        t.set(Calendar.HOUR_OF_DAY, minute(c, i) / 60);
        t.set(Calendar.MINUTE, minute(c, i) % 60);
        t.set(Calendar.SECOND, 0);
        t.set(Calendar.MILLISECOND, 0);
        if (t.getTimeInMillis() <= System.currentTimeMillis()) t.add(Calendar.DAY_OF_YEAR, 1);
        set(c, t.getTimeInMillis(), intent(c, i, false));
    }

    /** The phone was off: ask about a dose of the last hour, and note older ones of today as unconfirmed. */
    static void afterBoot(Context c) {
        for (int i = 0; i < COUNT; i++) {
            if (!on(c, i)) continue;
            int late = now() - minute(c, i);
            if (day(c, i) != 0 && day(c, i) < today() && state(c, i) == WAITING) { log(c, i, day(c, i), UNSURE); put(c, i, day(c, i), UNSURE, TRIES); }
            if (day(c, i) == today()) { if (state(c, i) == WAITING) later(c, i); }
            else if (late > 0 && late <= 60) { put(c, i, today(), WAITING, 0); later(c, i); }
            else if (late > 60) { put(c, i, today(), UNSURE, TRIES); log(c, i, today(), UNSURE); }
        }
    }

    /** Five minutes later: after a call, or because nobody answered. */
    static void later(Context c, int i) {
        int ms = App.debug ? p(c).getInt("medDelay", 300_000) : 300_000;
        set(c, System.currentTimeMillis() + ms, intent(c, i, true));
    }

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

    /** For the caregiver: shows and says it now without touching today's dose. */
    static void tryNow(Context c, int i) {
        c.startForegroundService(new Intent(c, ReminderService.class).setAction("try").putExtra("i", i).putExtra("test", true));
    }

    private static PendingIntent intent(Context c, int i, boolean later) {
        return PendingIntent.getForegroundService(c, 20 + i + (later ? 100 : 0), new Intent(c, ReminderService.class).setAction("play").putExtra("i", i).putExtra("later", later),
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }
}
