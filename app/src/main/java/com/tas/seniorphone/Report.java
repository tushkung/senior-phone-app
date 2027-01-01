package com.tas.seniorphone;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.app.role.RoleManager;
import android.content.Context;
import android.media.AudioManager;
import android.os.Build;
import android.os.PowerManager;
import android.os.StatFs;
import android.telephony.TelephonyManager;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** The text that a caregiver copies and gives to Claude. Without names, numbers, pictures, medicine texts or the PIN. */
final class Report {
    private Report() {}
    static final String[] SIGNS = {"โทรออกไม่ได้ หรือโทรผิดคน", "สายเข้าไม่ขึ้น หรือไม่มีเสียง", "รับสายหรือวางสายไม่ได้", "ลำโพงหรือเสียงพูดผิดปกติ", "เตือนยาไม่ตรงเวลา หรือไม่เตือน",
        "เตือนยาซ้ำ หรือบันทึกผิด", "หน้าจอค้าง ดับ หรือกดไม่ติด", "กลับหน้าหลักไม่ได้", "แบตเตอรี่หรือการชาร์จผิดปกติ", "แอปปิดเอง"};

    /** Call from a background thread. signs and own: what the caregiver ticked and typed. */
    static String text(Context c, String signs, String own) {
        StringBuilder b = new StringBuilder("รายงานปัญหาแอป Senior Phone (repo tushkung/senior-phone-app)\nช่วยอ่านแล้วหาสาเหตุ และแก้แอปให้ด้วย\n");
        b.append("\n[อาการ]\n").append(signs.isEmpty() ? "ไม่ได้เลือก\n" : signs);
        if (!own.trim().isEmpty()) b.append("เล่าเพิ่ม: ").append(clean(c, own.trim())).append('\n');
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US);
        b.append("เวลาที่คัดลอก: ").append(f.format(new Date())).append('\n');
        part(b, "เครื่อง", () -> phone(c));
        part(b, "การตั้งค่า", () -> settings(c));
        part(b, "แอปเคยถูกปิดเพราะ", () -> exits(c, f));
        part(b, "บันทึกเหตุการณ์ล่าสุด", () -> Diary.recent(150));
        return b.toString();
    }

    private interface Part { String get() throws Exception; }
    private static void part(StringBuilder b, String title, Part p) {
        String s;
        try { s = p.get(); } catch (Exception e) { s = "อ่านไม่ได้ " + e.getClass().getSimpleName(); } // one bad line must not cost the report
        b.append("\n[").append(title).append("]\n").append(s).append('\n');
    }

    private static String phone(Context c) throws Exception {
        android.content.pm.PackageInfo v = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
        ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
        c.getSystemService(ActivityManager.class).getMemoryInfo(m);
        RoleManager r = c.getSystemService(RoleManager.class);
        AudioManager a = c.getSystemService(AudioManager.class);
        PowerManager p = c.getSystemService(PowerManager.class);
        return "app " + v.versionName + " (" + v.getLongVersionCode() + ")  " + Build.MANUFACTURER + " " + Build.MODEL + "  Android " + Build.VERSION.RELEASE + " API " + Build.VERSION.SDK_INT
            + "\nram free " + m.availMem / 1_048_576 + "/" + m.totalMem / 1_048_576 + " MB  low " + m.lowMemory + "  storage free " + new StatFs(c.getFilesDir().getPath()).getAvailableBytes() / 1_048_576 + " MB"
            + "\nhome " + r.isRoleHeld(RoleManager.ROLE_HOME) + "  dialer " + r.isRoleHeld(RoleManager.ROLE_DIALER) + "  sim " + c.getSystemService(TelephonyManager.class).getSimState() + " (5=ready)  exact alarm " + Reminders.exact(c)
            + "\nbattery " + App.battery + "% charging " + App.charging + "  saver " + p.isPowerSaveMode() + "  unrestricted " + p.isIgnoringBatteryOptimizations(c.getPackageName())
            + "\nthai voice " + Voice.ready() + " (" + Voice.state() + ")  media " + a.getStreamVolume(AudioManager.STREAM_MUSIC) + "  volume ring " + a.getStreamVolume(AudioManager.STREAM_RING) + " alarm " + a.getStreamVolume(AudioManager.STREAM_ALARM) + " call " + a.getStreamVolume(AudioManager.STREAM_VOICE_CALL) + "  ringer mode " + a.getRingerMode() + " (2=normal)"
            + "\ninternet calls online " + NetLink.online() + "  microphone allowed " + NetLink.mic(c) + "\ntime zone " + java.util.TimeZone.getDefault().getID();
    }

    private static String settings(Context c) {
        Store s = Store.get(c);
        StringBuilder b = new StringBuilder("light " + s.lightTheme() + "  hold " + s.holdMs() + "ms  auto speaker " + s.autoSpeaker() + "  say caller " + s.speakCaller() + "  stay on " + s.stayOn() + "  1669 real " + s.real1669());
        for (int i = 0; i < Store.PEOPLE; i++) {
            Store.Person p = s.person(i);
            b.append("\nperson ").append(i + 1).append(": on ").append(p.on).append("  callable ").append(p.callable()).append("  hold ").append(p.hold).append("  second page ").append(p.more).append("  photo ").append(s.hasPhoto(i)).append("  internet link ").append(NetLink.linked(c, i));
        }
        for (int i = 0; i < Reminders.COUNT; i++) if (Reminders.on(c, i))
            b.append("\nmed ").append(i).append(": ").append(Reminders.clock(Reminders.minute(c, i))).append("  day ").append(Reminders.day(c, i)).append("  state ").append(Reminders.state(c, i)).append("  tries ").append(Reminders.tries(c, i)).append("  recording ").append(s.voiceFile(i).exists());
        return b.append("\n(med 0-5 = before/after morning, noon, evening; 6 bedtime; 7 eye drops. state 0 waiting 1 confirmed 2 unanswered 3 from tomorrow)").toString();
    }

    private static String exits(Context c, SimpleDateFormat f) {
        if (Build.VERSION.SDK_INT < 30) return "-";
        List<ApplicationExitInfo> l = c.getSystemService(ActivityManager.class).getHistoricalProcessExitReasons(null, 0, 8);
        StringBuilder b = new StringBuilder("(4 crash, 5 native crash, 6 not responding, 3 low memory, 10 stopped by user)");
        for (ApplicationExitInfo x : l) b.append('\n').append(f.format(new Date(x.getTimestamp()))).append("  reason ").append(x.getReason()).append(" status ").append(x.getStatus());
        return b.toString();
    }

    /** The caregiver may have typed a name, a phone number or the PIN. It can not catch everything, so the page asks to read it first. */
    static String clean(Context c, String s) {
        for (int i = 0; i < Store.PEOPLE; i++) {
            String n = Store.get(c).person(i).name.trim();
            String also = Store.get(c).called(i).trim();
            if (also.length() > 1) s = s.replace(also, "[คนที่ " + (i + 1) + "]");
            if (n.length() > 1) s = s.replace(n, "[คนที่ " + (i + 1) + "]");
        }
        s = s.replaceAll("(?i)SP1[-A-Z2-9 ]{20,}", "[รหัสเชื่อม]");
        return s.replaceAll("\\+?\\d(?:[ .-]?\\d){5,}", "[เลข]");
    }
}
