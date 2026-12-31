package com.tas.seniorfamily;

import android.app.AlarmManager;
import android.app.Application;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import com.tas.seniornet.Calls;
import com.tas.seniornet.Pair;
import java.io.File;
import java.util.Collections;
import org.json.JSONObject;

/** Settings of this phone, and the one place where news about calls arrives. */
public class App extends Application implements Calls.Listener {
    static final int DAD = 0;
    static App me;
    static boolean debug;
    SharedPreferences p;
    Runnable ui; // the page in front
    String last = ""; // how the last call ended, in words

    @Override public void onCreate() {
        super.onCreate();
        me = this;
        debug = (getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        p = getSharedPreferences("family", MODE_PRIVATE);
        NotificationManager nm = getSystemService(NotificationManager.class);
        NotificationChannel in = new NotificationChannel("incoming", "สายเข้า", NotificationManager.IMPORTANCE_HIGH);
        in.setSound(null, null); // LinkService rings
        nm.createNotificationChannel(in);
        nm.createNotificationChannel(new NotificationChannel("missed", "สายที่ไม่ได้รับ", NotificationManager.IMPORTANCE_DEFAULT));
        nm.createNotificationChannel(new NotificationChannel("trouble", "เครื่องคุณพ่อมีปัญหา", NotificationManager.IMPORTANCE_HIGH));
        nm.createNotificationChannel(new NotificationChannel("link", "รอรับสาย", NotificationManager.IMPORTANCE_MIN));
        refresh();
    }

    Pair link() { return Pair.parse(p.getString("link", "")); }
    String dad() { return p.getString("name", "คุณพ่อ"); }
    String number() { return p.getString("number", ""); }
    File face() { return new File(getFilesDir(), "face.jpg"); }
    boolean mic() { return checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED; }

    /** Starts or stops listening, according to the settings. */
    void refresh() {
        Pair k = link();
        String server = debug ? p.getString("server", "https://ntfy.sh") : "https://ntfy.sh";
        if (Calls.get() == null) {
            if (k == null) return;
            Calls.start(this, false, server, this).ready = i -> debug && p.getBoolean("samePhone", false) || getSystemService(android.media.AudioManager.class).getMode() == android.media.AudioManager.MODE_NORMAL;
        }
        Calls.get().peers(server, k == null ? Collections.emptyMap() : Collections.singletonMap(DAD, k));
        PendingIntent poke = PendingIntent.getBroadcast(this, 1, new Intent(this, Wake.class).setAction("link"), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        AlarmManager a = getSystemService(AlarmManager.class);
        if (k == null) a.cancel(poke); else a.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, android.os.SystemClock.elapsedRealtime() + 1_200_000, poke);
        if (k == null) stopService(new Intent(this, LinkService.class)); else LinkService.show(this);
    }

    void redraw() { if (ui != null) ui.run(); }

    @Override public void changed(int peer, Calls.State s) {
        if (debug) android.util.Log.i("SeniorNet", s.name());
        LinkService.show(this);
        redraw();
    }

    @Override public void ended(int peer, Calls.End why, boolean incoming) {
        if (debug) android.util.Log.i("SeniorNet", "END_" + why);
        boolean sim = !incoming && (why == Calls.End.OFFLINE || why == Calls.End.FAILED);
        switch (why) {
            case REFUSED: last = incoming ? "" : dad() + " ไม่ได้รับสาย"; break;
            case BUSY: last = dad() + " กำลังคุยสายอื่น"; break;
            case OFFLINE: case FAILED: last = incoming ? "สายหลุด" : "กำลังเปลี่ยนไปโทรผ่านซิม"; break;
            case NO_ANSWER: last = dad() + " ยังไม่รับสาย"; break;
            case MISSED: last = ""; LinkService.missed(this); break;
            default: last = "วางสายแล้ว";
        }
        p.edit().putLong("lastCall", System.currentTimeMillis()).putBoolean("lastIn", incoming).apply();
        LinkService.show(this);
        redraw();
        if (!sim) return;
        Trouble.local(this, "โทรหา" + dad() + "ผ่านเน็ตไม่ติด เปลี่ยนไปโทรผ่านซิมแล้ว", 1);
        new android.os.Handler(getMainLooper()).postDelayed(this::sim, 800);
    }

    /** By SIM. It must work without another touch. */
    void sim() {
        if (Calls.get() != null && Calls.get().state() != Calls.State.IDLE) return;
        String n = number();
        boolean ok = false;
        if (!n.isEmpty()) try {
            if (checkSelfPermission(android.Manifest.permission.CALL_PHONE) == android.content.pm.PackageManager.PERMISSION_GRANTED)
                getSystemService(android.telecom.TelecomManager.class).placeCall(android.net.Uri.fromParts("tel", n, null), null);
            else startActivity(new Intent(Intent.ACTION_DIAL, android.net.Uri.fromParts("tel", n, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            ok = true;
        } catch (RuntimeException e) { /* told below */ }
        if (debug) android.util.Log.i("SeniorNet", ok ? "SIM" : "NOSIM");
        if (!ok) { last = n.isEmpty() ? "ยังไม่ได้ใส่เบอร์ของเครื่อง" + dad() : "โทรไม่ติด"; Trouble.local(this, "โทรหา" + dad() + "ไม่ติด ทั้งผ่านเน็ตและซิม", 1); redraw(); }
    }

    @Override public void note(int peer, JSONObject j) { Trouble.show(this, j.optString("text"), j.optLong("when", System.currentTimeMillis())); }

    @Override public void news(int peer, JSONObject j) {
        Trouble.back(this);
        p.edit().putBoolean("main", j.optBoolean("main")).putInt("battery", j.optInt("battery", -1)).putBoolean("charging", j.optBoolean("charging")).putLong("seen", System.currentTimeMillis()).apply();
        redraw();
    }

    @Override public void online(boolean on) { if (on) Trouble.send(this); redraw(); }
}
