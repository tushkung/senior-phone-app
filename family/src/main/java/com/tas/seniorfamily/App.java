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
    private long next;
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
        long now = android.os.SystemClock.elapsedRealtime();
        if (k == null) { a.cancel(poke); next = 0; }
        else if (next <= now) { // opening the app often must not push the next look away
            next = now + 1_200_000;
            a.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, next, poke);
        }
        if (k == null) stopService(new Intent(this, LinkService.class)); else LinkService.show(this);
    }

    /** A page went away. Android starts the next page before it stops this one, so the next one may already be in front. */
    void left(Runnable page) { if (ui == page) ui = null; }

    void redraw() { if (ui != null) ui.run(); }

    @Override public void changed(int peer, Calls.State s) {
        if (debug) android.util.Log.i("SeniorNet", s.name());
        LinkService.show(this);
        redraw();
    }

    @Override public void ended(int peer, Calls.End why, boolean incoming) {
        if (debug) android.util.Log.i("SeniorNet", (ui == null ? "NOPAGE " : "") + "END_" + why);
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
        Trouble.local(this, "โทรหา" + dad() + "ผ่านเน็ตไม่ติด กำลังโทรผ่านซิมแทน", 1);
        later.removeCallbacks(bySim);
        later.postDelayed(bySim, 800);
    }

    private final android.os.Handler later = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable bySim = this::sim;
    /** A new press: what was still to come from the last one is void. */
    void fresh() { later.removeCallbacks(bySim); last = ""; }

    /** By SIM. It must work without another touch. */
    void sim() {
        if (Calls.get() != null && Calls.get().state() != Calls.State.IDLE) return;
        later.removeCallbacks(bySim);
        String n = number();
        boolean ok = false, may = checkSelfPermission(android.Manifest.permission.CALL_PHONE) == android.content.pm.PackageManager.PERMISSION_GRANTED;
        if (!n.isEmpty()) try {
            if (may)
                getSystemService(android.telecom.TelecomManager.class).placeCall(android.net.Uri.fromParts("tel", n, null), null);
            else startActivity(new Intent(Intent.ACTION_DIAL, android.net.Uri.fromParts("tel", n, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            ok = true;
        } catch (RuntimeException e) { /* told below */ }
        if (debug) android.util.Log.i("SeniorNet", ok ? "SIM" : "NOSIM");
        if (ok && !may) Trouble.local(this, "แอปโทรหาพ่อไม่ได้สิทธิ์โทรผ่านซิมเอง ต้องกดปุ่มโทรอีกครั้ง", 1);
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
