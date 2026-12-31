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
import java.util.LinkedHashMap;
import java.util.Map;
import org.json.JSONObject;

/** Settings of this phone, and the one place where news about calls arrives. */
public class App extends Application implements Calls.Listener {
    static final int DAD = 0, SECOND = 1; // the second one is another family phone, or only a number
    static App me;
    static boolean debug;
    SharedPreferences p;
    Runnable ui; // the page in front
    private long next;
    int with; // who the call is or was with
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
        Trouble.move(this);
        refresh();
    }

    static String key(String k, int i) { return i == DAD ? k : k + (i + 1); }
    Pair link() { return link(DAD); }
    Pair link(int i) { return Pair.parse(p.getString(key("link", i), "")); }
    String dad() { return name(DAD); }
    String name(int i) { String n = p.getString(key("name", i), ""); return n.isEmpty() ? i == DAD ? "คุณพ่อ" : "คนที่สอง" : n; }
    String number(int i) { return p.getString(key("number", i), ""); }
    File face(int i) { return new File(getFilesDir(), key("face", i) + ".jpg"); }
    /** Is there a second one to call? */
    boolean second() { return !number(SECOND).isEmpty() || link(SECOND) != null; }
    boolean mic() { return checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED; }

    /** Starts or stops listening, according to the settings. */
    void refresh() {
        Map<Integer, Pair> k = new LinkedHashMap<>();
        for (int i = DAD; i <= SECOND; i++) if (link(i) != null) k.put(i, link(i));
        String server = debug ? p.getString("server", "https://ntfy.sh") : "https://ntfy.sh";
        if (Calls.get() == null) {
            if (k.isEmpty()) return;
            Calls.start(this, false, server, this).ready = i -> debug && p.getBoolean("samePhone", false) || getSystemService(android.media.AudioManager.class).getMode() == android.media.AudioManager.MODE_NORMAL;
        }
        Calls.get().peers(server, k, p.getBoolean("host2", false) ? Collections.singleton(SECOND) : Collections.emptySet());
        PendingIntent poke = PendingIntent.getBroadcast(this, 1, new Intent(this, Wake.class).setAction("link"), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        AlarmManager a = getSystemService(AlarmManager.class);
        long now = android.os.SystemClock.elapsedRealtime();
        if (k.isEmpty()) { a.cancel(poke); next = 0; }
        else if (next <= now) { // opening the app often must not push the next look away
            next = now + 1_200_000;
            a.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, next, poke);
        }
        if (k.isEmpty()) stopService(new Intent(this, LinkService.class)); else LinkService.show(this);
    }

    /** A page went away. Android starts the next page before it stops this one, so the next one may already be in front. */
    void left(Runnable page) { if (ui == page) ui = null; }

    void redraw() { if (ui != null) ui.run(); }

    @Override public void changed(int peer, Calls.State s) {
        with = peer;
        later.removeCallbacks(bySim); // any new call makes the SIM call of the last one void
        if (debug) android.util.Log.i("SeniorNet", s.name());
        LinkService.show(this);
        redraw();
    }

    @Override public void ended(int peer, Calls.End why, boolean incoming) {
        if (debug) android.util.Log.i("SeniorNet", "END_" + why + (ui == null ? " NOPAGE" : ""));
        boolean sim = !incoming && (why == Calls.End.OFFLINE || why == Calls.End.FAILED);
        switch (why) {
            case REFUSED: last = incoming ? "" : name(peer) + " ไม่ได้รับสาย"; break;
            case BUSY: last = name(peer) + " กำลังคุยสายอื่น"; break;
            case OFFLINE: case FAILED: last = incoming ? "สายหลุด" : "กำลังเปลี่ยนไปโทรผ่านซิม"; break;
            case NO_ANSWER: last = name(peer) + " ยังไม่รับสาย"; break;
            case MISSED: last = ""; LinkService.missed(this, peer); break;
            default: last = "วางสายแล้ว";
        }
        p.edit().putLong("lastCall", System.currentTimeMillis()).putBoolean("lastIn", incoming).apply();
        LinkService.show(this);
        redraw();
        if (!sim) return;
        Trouble.local(this, "โทรหา" + name(peer) + "ผ่านเน็ตไม่ติด กำลังโทรผ่านซิมแทน", 1);
        later.removeCallbacks(bySim);
        simFor = peer;
        later.postDelayed(bySim, 800);
    }

    private final android.os.Handler later = new android.os.Handler(android.os.Looper.getMainLooper());
    private int simFor = DAD; // whom the SIM call that is still to come is for
    private final Runnable bySim = () -> sim(simFor);
    /** A new press: what was still to come from the last one is void. */
    void fresh() { later.removeCallbacks(bySim); last = ""; }

    /** By SIM. It must work without another touch. */
    void sim(int who) {
        if (Calls.get() != null && Calls.get().state() != Calls.State.IDLE) return;
        with = who;
        later.removeCallbacks(bySim);
        String n = number(who);
        boolean ok = false, may = checkSelfPermission(android.Manifest.permission.CALL_PHONE) == android.content.pm.PackageManager.PERMISSION_GRANTED;
        if (!n.isEmpty()) try {
            if (may)
                getSystemService(android.telecom.TelecomManager.class).placeCall(android.net.Uri.fromParts("tel", n, null), null);
            else startActivity(new Intent(Intent.ACTION_DIAL, android.net.Uri.fromParts("tel", n, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            ok = true;
        } catch (RuntimeException e) { /* told below */ }
        if (debug) android.util.Log.i("SeniorNet", (ok ? "SIM " : "NOSIM ") + n);
        if (ok && !may) Trouble.local(this, "แอปโทรหาพ่อไม่ได้สิทธิ์โทรผ่านซิมเอง ต้องกดปุ่มโทรอีกครั้ง", 1);
        if (!ok) { last = n.isEmpty() ? "ยังไม่ได้ใส่เบอร์ของ" + name(who) : "โทรไม่ติด"; Trouble.local(this, "โทรหา" + name(who) + "ไม่ติด ทั้งผ่านเน็ตและซิม", 1); redraw(); }
    }

    @Override public void note(int peer, JSONObject j) { if (peer == DAD) Trouble.show(this, j.optString("text"), j.optLong("when", System.currentTimeMillis())); }

    @Override public void news(int peer, JSONObject j) {
        if (peer != DAD) return;
        Trouble.back(this);
        p.edit().putBoolean("main", j.optBoolean("main")).putInt("battery", j.optInt("battery", -1)).putBoolean("charging", j.optBoolean("charging")).putLong("seen", System.currentTimeMillis()).apply();
        LinkService.words();
        redraw();
    }

    @Override public void online(boolean on) { if (on) Trouble.send(this); redraw(); }
}
