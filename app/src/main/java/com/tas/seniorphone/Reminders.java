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
    private static final long LATE = 3_600_000;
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

    /** Said after the first time. It must stay safe for somebody who already took it. */
    static String again(int i) {
        return (i == DROPS ? "เรื่องยาหยอดตา ถ้าหยอดแล้ว" : "เรื่องยา " + SAY[i] + " ถ้ากินแล้ว") + " กดเครื่องหมายถูก ไม่ต้อง" + (i == DROPS ? "หยอด" : "กิน") + "ซ้ำ ถ้าไม่แน่ใจ กดรูปโทรศัพท์";
    }

    static String trial(int i) { return "นี่คือการทดสอบ ไม่ต้อง" + (i == DROPS ? "หยอดตา" : "กินยา"); }

    // ---- one dose: the day it belongs to, its state, and how many times it was asked ----
    static int dayOf(long ms) {
        Calendar t = Calendar.getInstance();
        t.setTimeInMillis(ms);
        return (t.get(Calendar.YEAR) * 100 + t.get(Calendar.MONTH) + 1) * 100 + t.get(Calendar.DAY_OF_MONTH);
    }
    static int today() { return dayOf(System.currentTimeMillis()); }
    static int day(Context c, int i) { return p(c).getInt("medDay" + i, 0); }
    static int state(Context c, int i) { return p(c).getInt("medState" + i, WAITING); }
    static int tries(Context c, int i) { return p(c).getInt("medTry" + i, 0); }

    /** The state and its line in the history are one write. False when the phone could not store it. */
    private static boolean put(Context c, int i, int day, int state, int tries) {
        SharedPreferences.Editor e = p(c).edit().putInt("medDay" + i, day).putInt("medState" + i, state).putInt("medTry" + i, tries);
        if (day != 0 && state != SKIPPED && (state != WAITING || tries > 0)) e.putString("medLog", logged(c, i, day, state));
        boolean ok = e.commit();
        Diary.add("med " + i + " day " + day + " state " + state + " tries " + tries + (ok ? "" : " NOT STORED"));
        unsaved = !ok;
        if (state == UNSURE && day == today()) Trouble.tell(c, "คุณพ่อยังไม่กดยืนยันเรื่องยา " + NAME[i], 12);
        return ok;
    }
    private static boolean unsaved; // the last write failed: what is in memory is not on the disk

    /** What is known about one dose, also after its time or the date was changed. -1: it was never asked. */
    private static int known(Context c, int i, int day) {
        for (String l : p(c).getString("medLog", "").split("\n")) if (l.startsWith(day + "|" + i + "|")) return l.charAt(l.length() - 1) - '0';
        return -1;
    }

    /** A dose that nobody answered must not disappear when the next one starts. */
    private static void settle(Context c, int i) { if (day(c, i) != 0 && state(c, i) == WAITING) put(c, i, day(c, i), UNSURE, tries(c, i)); }

    /** The daily alarm. True when this dose has to be asked now. at: when it was meant to ring; 0 only in the phone tests. */
    static boolean open(Context c, int i, long at) {
        if (!on(c, i) || at == 0 && !App.debug) return false;
        if (at == 0) at = System.currentTimeMillis();
        else if (at <= p(c).getLong("medSince" + i, 0) || !clock(minute(c, i)).equals(new java.text.SimpleDateFormat("HH:mm", Locale.US).format(new java.util.Date(at)))) return false; // sent before the time was changed
        int d = dayOf(at), had = day(c, i), known = known(c, i, d);
        if (had == d) return state(c, i) == WAITING && tries(c, i) == 0; // answered, given up, or already being asked
        settle(c, i);
        if (known == DONE) { put(c, i, d, DONE, TRIES); return false; }
        if (System.currentTimeMillis() - at > LATE) { put(c, i, d, UNSURE, 0); return false; } // hours late: the family decides
        p(c).edit().putLong("medDue" + i, at).commit();
        put(c, i, d, WAITING, had > d || known >= 0 ? 1 : 0); // told before, or the clock was set back: only ask, do not tell to take it
        return true;
    }

    /** A dose that nobody has answered. The answer of an older day does not count for it. */
    static boolean unanswered(Context c, int i) { return on(c, i) && day(c, i) != 0 && state(c, i) == WAITING; }

    /** Stored before a sound is made, so a crash or a call can not make the phone say "take it" twice. 0: asked often enough. */
    static int begin(Context c, int i) {
        int n = tries(c, i) + 1;
        if (n > TRIES || n == 1 && System.currentTimeMillis() - p(c).getLong("medDue" + i, 0) > LATE) {
            // asked often enough, or a long call made it too late to say "take it"
            put(c, i, day(c, i), UNSURE, TRIES); cancelLater(c, i); return 0; }
        return put(c, i, day(c, i), WAITING, n) ? n : 2; // not stored: use the safe words
    }

    /** The voice ended without an answer: again after five minutes, three times in all, then it is left to the family. */
    static void ended(Context c, int i) {
        if (!unanswered(c, i)) return;
        if (tries(c, i) < TRIES) { later(c, i); return; }
        cancelLater(c, i);
        put(c, i, day(c, i), UNSURE, TRIES);
    }

    /** The tick, for the dose that the page showed. 1: stored, 0: that dose is not open any more, -1: could not be stored. */
    static int confirm(Context c, int i, int day) {
        if (day(c, i) != day || state(c, i) == SKIPPED) return 0;
        if (state(c, i) == DONE && !unsaved) return 1;
        if (!put(c, i, day, DONE, tries(c, i))) return -1;
        cancelLater(c, i);
        return 1;
    }

    /** One line per dose, newest first: day of the dose|time of day|when it was written|state. */
    private static String logged(Context c, int i, int day, int state) {
        StringBuilder b = new StringBuilder(day + "|" + i + "|" + System.currentTimeMillis() + "|" + state);
        int n = 1;
        for (String l : p(c).getString("medLog", "").split("\n"))
            if (!l.isEmpty() && !l.startsWith(day + "|" + i + "|") && n++ < 120) b.append('\n').append(l);
        return b.toString();
    }

    static List<String> history(Context c) {
        List<String> out = new ArrayList<>();
        for (String l : p(c).getString("medLog", "").split("\n")) {
            String[] x = l.split("\\|");
            if (x.length != 4) continue;
            int d = Integer.parseInt(x[0]), s = Integer.parseInt(x[3]);
            long at = Long.parseLong(x[2]);
            String when = new java.text.SimpleDateFormat(dayOf(at) == d ? "HH:mm" : "d/M HH:mm", Locale.US).format(new java.util.Date(at));
            out.add(String.format(Locale.US, "%d/%d  ", d % 100, d / 100 % 100) + NAME[Integer.parseInt(x[1])] + (s == DONE ? "  กดว่าแล้ว " + when : s == WAITING ? "  กำลังเตือน" : "  ยังไม่ยืนยัน"));
        }
        return out;
    }

    static String status(Context c, int i) {
        if (!on(c, i)) return "ปิดอยู่";
        String s = "เตือน " + clock(minute(c, i)) + " น.";
        if (day(c, i) != today()) return s;
        int k = state(c, i);
        return s + (k == DONE ? "  วันนี้กดแล้ว เตือนอีกครั้งพรุ่งนี้" : k == UNSURE ? "  วันนี้ยังไม่ยืนยัน" : k == WAITING ? "  กำลังเตือน" : "  เริ่มพรุ่งนี้");
    }

    // ---- settings and alarms ----
    /** False when the phone could not store it, for example because it is full. */
    static boolean save(Context c, int i, boolean on, int minute, String own) {
        boolean timing = on != on(c, i) || minute != minute(c, i);
        SharedPreferences.Editor e = p(c).edit();
        e.putBoolean("medOn" + i, on).putInt("medAt" + i, minute).putString("medText" + i, own.trim());
        if (timing) e.putLong("medSince" + i, System.currentTimeMillis());
        boolean ok = e.commit();
        if (timing) {
            Diary.add("med " + i + (on ? " set to " + clock(minute) : " switched off") + (ok ? "" : " NOT STORED"));
            cancelLater(c, i);
            boolean passed = clockAt(minute, 0) <= System.currentTimeMillis();
            if (!(day(c, i) == today() && state(c, i) == DONE)) { settle(c, i); ok &= put(c, i, passed ? today() : 0, SKIPPED, 0); } // a time that passed today starts tomorrow
        }
        schedule(c, i);
        return ok;
    }

    /** Reminders set in versions before 0.4 had no time of day. They must be set again, and the caregiver is told so until they say it is complete. */
    static boolean oldOnes(Context c) {
        if (p(c).getBoolean("medMoved", false)) return false;
        for (int i = 0; i < 4; i++) if (p(c).getBoolean("remOn" + i, false)) return true;
        return false;
    }

    static void allSet(Context c) { p(c).edit().putBoolean("medMoved", true).apply(); }

    static void scheduleAll(Context c) { for (int i = 0; i < COUNT; i++) schedule(c, i); }

    static void schedule(Context c, int i) {
        if (!on(c, i)) {
            c.getSystemService(AlarmManager.class).cancel(intent(c, i, false, 0));
            cancelLater(c, i);
            return;
        }
        long at = clockAt(minute(c, i), 0);
        if (at <= System.currentTimeMillis()) at = clockAt(minute(c, i), 1);
        set(c, at, intent(c, i, false, at));
    }

    private static long clockAt(int minute, int days) {
        Calendar t = Calendar.getInstance();
        t.add(Calendar.DAY_OF_YEAR, days);
        t.set(Calendar.HOUR_OF_DAY, minute / 60);
        t.set(Calendar.MINUTE, minute % 60);
        t.set(Calendar.SECOND, 0);
        t.set(Calendar.MILLISECOND, 0);
        return t.getTimeInMillis();
    }

    private static void cancelLater(Context c, int i) { c.getSystemService(AlarmManager.class).cancel(intent(c, i, true, 0)); }

    /**
     * After a restart, a change of the clock or a crash: finds the latest time each medicine was due.
     * Up to an hour late it is asked in a few minutes; later than that it is only noted as unconfirmed.
     */
    static void recover(Context c) {
        long now = System.currentTimeMillis();
        for (int i = 0; i < COUNT; i++) {
            if (!on(c, i)) continue;
            long at = clockAt(minute(c, i), 0), since = p(c).getLong("medSince" + i, 0);
            if (since > now) p(c).edit().putLong("medSince" + i, since = now).commit(); // it was set while the clock was ahead
            if (at > now) at = clockAt(minute(c, i), -1);
            int d = dayOf(at);
            boolean late = now - at > LATE;
            if (day(c, i) < d) { settle(c, i); missed(c, i, at, since); }
            if (day(c, i) == d) {
                if (state(c, i) != WAITING) continue;
                if (late) put(c, i, d, UNSURE, tries(c, i)); else later(c, i);
            } else if (since > 0 && at > since) { // it was due while it was switched on, and never started
                if (open(c, i, at)) later(c, i);
            }
        }
    }

    /** The phone was off for days: the history gets a line for each dose of the last week that never rang. */
    private static void missed(Context c, int i, long latest, long since) {
        for (int k = 7; since > 0 && k > 0; k--) {
            Calendar t = Calendar.getInstance();
            t.setTimeInMillis(latest);
            t.add(Calendar.DAY_OF_YEAR, -k);
            int d = dayOf(t.getTimeInMillis());
            if (t.getTimeInMillis() > since && d > day(c, i) && known(c, i, d) < 0) p(c).edit().putString("medLog", logged(c, i, d, UNSURE)).commit();
        }
    }

    /** Five minutes later: after a call, or because nobody answered. */
    static void later(Context c, int i) {
        int ms = App.debug ? p(c).getInt("medDelay", 300_000) : 300_000;
        set(c, System.currentTimeMillis() + ms, intent(c, i, true, 0));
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

    private static PendingIntent intent(Context c, int i, boolean later, long at) {
        return PendingIntent.getForegroundService(c, 20 + i + (later ? 100 : 0), new Intent(c, ReminderService.class).setAction("play").putExtra("i", i).putExtra("later", later).putExtra("at", at),
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }
}
