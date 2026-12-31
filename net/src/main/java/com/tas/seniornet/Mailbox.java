package com.tas.seniornet;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONException;
import org.json.JSONObject;

/** Keeps one quiet connection to an ntfy server and passes on what arrives. The server only sees locked text and random names. */
final class Mailbox {
    interface Reader { void mail(String box, String text); void online(boolean on); }
    private static final int SILENCE = 120_000; // the server says something every 45 seconds or so
    private final Context c;
    private final Reader reader;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final ExecutorService sender = Executors.newSingleThreadExecutor();
    private final PowerManager.WakeLock awake;
    private volatile String server, boxes = "";
    private volatile int turn; // a newer connection makes older threads stop
    private volatile HttpURLConnection line;
    private volatile long heard = -SILENCE;
    private volatile String lastId = ""; // the newest one that was handled
    private volatile long clock; // server time minus this phone's running time, so a wrong clock here does no harm
    private final android.content.SharedPreferences memory;
    private boolean on;

    Mailbox(Context c, String server, Reader r) {
        this.c = c.getApplicationContext();
        this.server = server;
        reader = r;
        memory = this.c.getSharedPreferences("mail", Context.MODE_PRIVATE);
        awake = this.c.getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "senior:mail");
        awake.setReferenceCounted(false);
        this.c.getSystemService(ConnectivityManager.class).registerDefaultNetworkCallback(new ConnectivityManager.NetworkCallback() {
            private Network now;
            @Override public void onAvailable(Network n) { h.post(() -> { if (!n.equals(now)) { now = n; again(); } }); }
            @Override public void onLost(Network n) { h.post(() -> { if (n.equals(now)) { now = null; stop(); } }); }
        });
    }

    /** Comma separated names; empty to stop. */
    void listen(String server, String boxes) {
        if (boxes.equals(this.boxes) && server.equals(this.server)) { check(); return; }
        this.server = server;
        this.boxes = boxes;
        lastId = boxes.equals(memory.getString("of", "")) ? memory.getString("last", "") : "";
        again();
    }

    /** The time on the server; 0 while unknown. */
    long now() { return clock == 0 ? 0 : SystemClock.elapsedRealtime() + clock; }

    boolean online() { return on && SystemClock.elapsedRealtime() - heard < SILENCE; }

    /** Called now and then: a connection can die without a word, for example while the phone slept. */
    void check() { if (!boxes.isEmpty() && SystemClock.elapsedRealtime() - heard > SILENCE) again(); }

    private void stop() {
        HttpURLConnection old;
        synchronized (this) { turn++; old = line; line = null; }
        if (old != null) new Thread(old::disconnect).start(); // may touch the network
        tell(false);
    }

    private void again() {
        stop();
        if (boxes.isEmpty()) return;
        heard = SystemClock.elapsedRealtime(); // gives the new one time to start
        int mine = turn;
        new Thread(() -> read(mine), "senior-mail").start();
    }

    private void tell(boolean now) {
        if (on == now) return;
        on = now;
        reader.online(now);
    }

    private void read(int mine) {
        long pause = 1000;
        while (mine == turn) {
            long began = SystemClock.elapsedRealtime();
            try { follow(mine); } catch (IOException | RuntimeException e) { /* tried again below */ }
            h.post(() -> { if (mine == turn) tell(false); });
            if (SystemClock.elapsedRealtime() - began > 60_000) pause = 1000;
            SystemClock.sleep(pause);
            pause = Math.min(pause * 2, 60_000);
        }
    }

    private void follow(int mine) throws IOException {
        HttpURLConnection u = (HttpURLConnection) new URL(server + "/" + boxes + "/json?since=" + (lastId.isEmpty() ? "30s" : lastId)).openConnection();
        u.setConnectTimeout(15_000);
        u.setReadTimeout(SILENCE);
        synchronized (this) { if (mine != turn) return; line = u; }
        try (BufferedReader in = new BufferedReader(new InputStreamReader(u.getInputStream(), StandardCharsets.UTF_8))) {
            for (String s; mine == turn && (s = in.readLine()) != null; ) {
                heard = SystemClock.elapsedRealtime();
                JSONObject j;
                try { j = new JSONObject(s); } catch (JSONException e) { continue; }
                String event = j.optString("event");
                long at = j.optLong("time") * 1000;
                if (event.equals("open") || event.equals("keepalive")) {
                    clock = at - heard;
                    h.post(() -> { if (mine == turn) tell(true); });
                } else if (event.equals("message")) {
                    awake.acquire(15_000);
                    h.post(() -> {
                        if (mine != turn) return; // the next connection brings it again
                        lastId = j.optString("id");
                        memory.edit().putString("last", lastId).putString("of", boxes).apply(); // after a restart, messages that came meanwhile are fetched
                        reader.mail(j.optString("topic"), j.optString("message"));
                    });
                }
            }
        } finally { u.disconnect(); }
    }

    /** done gets true when the server took it. wanted: asked again right before sending, so a call that was given up never rings later. */
    void send(String box, String text, java.util.function.BooleanSupplier wanted, java.util.function.Consumer<Boolean> done) {
        String to = server;
        awake.acquire(15_000);
        sender.execute(() -> {
            boolean ok = false;
            for (int k = 0; k < 2 && !ok && wanted.getAsBoolean(); k++) try {
                HttpURLConnection u = (HttpURLConnection) new URL(to + "/" + box).openConnection();
                u.setConnectTimeout(6_000);
                u.setReadTimeout(6_000);
                u.setRequestMethod("POST");
                u.setRequestProperty("Firebase", "no");
                u.setDoOutput(true);
                try (OutputStream o = u.getOutputStream()) { o.write(text.getBytes(StandardCharsets.UTF_8)); }
                ok = u.getResponseCode() / 100 == 2;
                u.disconnect();
            } catch (IOException | RuntimeException e) { /* once more */ }
            boolean sent = ok;
            h.post(() -> done.accept(sent));
        });
    }
}
