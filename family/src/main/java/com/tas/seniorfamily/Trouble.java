package com.tas.seniorfamily;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.os.PowerManager;
import com.tas.seniornet.Calls;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Problems go to one person only. On that phone (the elder's phone says who it is) they pop up;
 * every other phone sends its own problems on, by way of the elder's phone, and shows nothing.
 */
final class Trouble {
    private Trouble() {}
    private static final long SILENT = 45 * 60_000L, AGAIN = 12 * 3_600_000L; // still gone after half a day: told once more, also when the first was put away
    private static final String LOST = "ขาดการติดต่อตั้งแต่";
    private static boolean sending;

    static boolean main(App a) { return a.p.getBoolean("main", false); }

    static void show(App a, String words, long when) {
        String text = words.replace('\n', ' ');
        if (text.isEmpty()) return;
        List<Object[]> all = open(a);
        all.removeIf(x -> x[1].equals(text));
        all.add(0, new Object[]{when, text});
        save(a, all);
        a.getSystemService(NotificationManager.class).notify(tag(text), 7, new Notification.Builder(a, "trouble").setSmallIcon(R.drawable.ic_phone).setContentTitle("แจ้งปัญหา " + time(when))
            .setContentText(text).setStyle(new Notification.BigTextStyle().bigText(text)).setAutoCancel(true).setWhen(when).setShowWhen(true)
            .setContentIntent(PendingIntent.getActivity(a, 8, new Intent(a, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)).build());
        a.redraw();
    }

    private static String tag(String text) { return "t" + text.hashCode(); }

    /** What nobody has taken note of yet, the newest first: {when, text}. Nothing is written over by the next one. */
    static List<Object[]> open(App a) {
        List<Object[]> l = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (String s : a.p.getString("open", "").split("\n")) {
            int cut = s.indexOf('|');
            if (cut < 1) continue;
            long at = Long.parseLong(s.substring(0, cut));
            if (now - at < 24 * 3_600_000L && l.size() < 20) l.add(new Object[]{at, s.substring(cut + 1)});
        }
        return l;
    }
    private static void save(App a, List<Object[]> l) {
        StringBuilder b = new StringBuilder();
        for (Object[] x : l) b.append(x[0]).append('|').append(((String) x[1]).replace('\n', ' ')).append('\n');
        a.p.edit().putString("open", b.toString()).apply();
    }

    /** "I have seen it": this one goes, the others stay. If it happens again it comes again. */
    static void seen(App a, String text) {
        List<Object[]> all = open(a);
        all.removeIf(x -> x[1].equals(text));
        save(a, all);
        a.getSystemService(NotificationManager.class).cancel(tag(text), 7);
    }

    /** From the version that kept only one. */
    static void move(App a) {
        String old = a.p.getString("trouble", "");
        if (old.isEmpty()) return;
        List<Object[]> l = new ArrayList<>();
        l.add(new Object[]{a.p.getLong("troubleAt", 0), old});
        save(a, l);
        a.p.edit().remove("trouble").remove("troubleAt").apply();
    }

    static String time(long t) {
        boolean today = new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date()).equals(new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date(t)));
        return new SimpleDateFormat(today ? "HH:mm" : "d/M HH:mm", Locale.US).format(new Date(t)) + (today ? " น." : "");
    }

    /** Something on this phone. */
    static void local(App a, String text, int hours) {
        long now = System.currentTimeMillis(), last = a.p.getLong("told " + text.hashCode(), 0);
        if (now >= last && now - last < hours * 3_600_000L) return;
        a.p.edit().putLong("told " + text.hashCode(), now).apply();
        if (main(a)) { show(a, text, now); return; }
        String all = a.p.getString("waiting", "");
        if (all.split("\n").length < 10) a.p.edit().putString("waiting", (all.isEmpty() ? "" : all + "\n") + new SimpleDateFormat("HH:mm", Locale.US).format(new Date(now)) + " " + text.replace('\n', ' ')).commit();
        send(a);
    }

    static void send(App a) {
        String all = a.p.getString("waiting", ""), w = all.split("\n")[0];
        if (w.isEmpty() || sending || Calls.get() == null || !Calls.get().online()) return;
        try {
            sending = true;
            Calls.get().tell(App.DAD, new JSONObject().put("text", w), ok -> {
                sending = false;
                if (!ok) return;
                String now = a.p.getString("waiting", "");
                if (now.startsWith(w)) a.p.edit().putString("waiting", now.length() > w.length() ? now.substring(w.length() + 1) : "").commit();
                send(a);
            });
        } catch (JSONException e) { sending = false; }
    }

    /** Every twenty minutes: is the elder's phone still there, and can this one ring? */
    static void look(App a) {
        if (a.link() == null || Calls.get() == null) return;
        if (!a.mic()) local(a, "แอปโทรหาพ่อไม่ได้สิทธิ์ไมโครโฟน", 12);
        if (!a.getSystemService(NotificationManager.class).areNotificationsEnabled()) local(a, "แอปโทรหาพ่อถูกปิดแจ้งเตือน สายผ่านเน็ตจะไม่ขึ้น", 12);
        if (!a.getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(a.getPackageName())) local(a, "แอปโทรหาพ่ออาจถูกหยุดตอนปิดจอ", 24);
        // Only a question that was sent while this phone was online, and stayed without an answer, counts.
        long seen = a.p.getLong("seen", 0), asked = a.p.getLong("probe", 0);
        if (main(a) && Calls.get().online() && seen > 0 && seen < asked && System.currentTimeMillis() - seen > SILENT && (!a.p.getBoolean("lost", false) || System.currentTimeMillis() - a.p.getLong("lostTold", 0) > AGAIN)) {
            for (Object[] x : open(a)) if (((String) x[1]).contains(LOST)) seen(a, (String) x[1]);
            a.p.edit().putBoolean("lost", true).putLong("lostTold", System.currentTimeMillis()).apply();
            LinkService.words();
            show(a, "เครื่อง" + a.dad() + LOST + " " + time(seen) + " อาจแบตหมด ปิดเครื่อง หรือเน็ตบ้านหลุด ลองโทรผ่านซิมดูก่อน", System.currentTimeMillis());
        }
        a.p.edit().putLong("probe", Calls.get().online() ? System.currentTimeMillis() : 0).apply();
        if (Calls.get().state() == Calls.State.IDLE) Calls.get().ask(App.DAD);
        send(a);
    }

    /** It answers. */
    static void back(App a) {
        if (!a.p.getBoolean("lost", false)) return;
        a.p.edit().remove("lost").apply();
        for (Object[] x : open(a)) if (((String) x[1]).contains(LOST)) seen(a, (String) x[1]); // it is over
        show(a, "เครื่อง" + a.dad() + "กลับมาติดต่อได้แล้ว", System.currentTimeMillis());
    }
}
