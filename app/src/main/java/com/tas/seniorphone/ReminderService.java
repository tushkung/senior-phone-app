package com.tas.seniorphone;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import java.io.IOException;
import java.util.ArrayDeque;

/** Plays a family member's recording (or a Thai voice, or a tone) three times, or until acknowledged. */
public class ReminderService extends Service {
    private static final AudioAttributes ALARM = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
    private static ReminderService me;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final ArrayDeque<Integer> waiting = new ArrayDeque<>();
    private MediaPlayer mp;
    private int which = -1, left, lastStart;
    private boolean badFile;
    private static long round; // one number per time a reminder starts
    private final Runnable play = this::playOnce;
    private boolean popped; // the pop-up is showing now
    private final Runnable watch = new Runnable() {
        @Override public void run() {
            if (which < 0 || CallHub.busy()) return;
            boolean need = !ReminderActivity.ready(ReminderService.this, round);
            if (need != popped) { popped = need; foreground(which, need); }
            h.postDelayed(this, 1000);
        }
    };

    static boolean active() { return me != null && me.which >= 0; }

    /** The Thai voice failed: play the tone now instead of staying silent. */
    static void voiceFailed() {
        if (!active()) return;
        me.h.removeCallbacks(me.play);
        me.sound();
    }

    static boolean current(long r) { return me != null && me.which >= 0 && r == round; }

    /** The elder pressed "done". A page from an earlier round can not silence a newer one. */
    static void acknowledge(long r) { if (current(r)) me.next(); }

    /** A call arrived: everything not yet acknowledged comes back five minutes later. */
    static void deferForCall(Context c) {
        if (me == null) return;
        if (me.which >= 0) Reminders.later(c, me.which);
        for (int i : me.waiting) Reminders.later(c, i);
        me.waiting.clear();
        me.quiet();
        me.which = -1;
        ReminderActivity.close();
        me.stopSelfResult(me.lastStart);
    }

    @Override public IBinder onBind(Intent i) { return null; }
    @Override public void onCreate() { super.onCreate(); me = this; }

    @Override public int onStartCommand(Intent in, int flags, int id) {
        lastStart = id;
        int i = in == null ? -1 : in.getIntExtra("i", -1);
        boolean wanted = i >= 0 && Reminders.on(this, i), call = CallHub.busy();
        if (which < 0) foreground(Math.max(i, 0), false); // required after startForegroundService; next() opens the page with its own round
        if (i >= 0) Reminders.schedule(this, i);
        if (wanted && call) Reminders.later(this, i);
        else if (wanted && which != i && !waiting.contains(i)) waiting.add(i);
        if (which < 0) next();
        return START_NOT_STICKY;
    }

    private void foreground(int i, boolean full) {
        PendingIntent open = PendingIntent.getActivity(this, 60 + i, page(i), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = new Notification.Builder(this, full ? "reminder" : "ongoing").setSmallIcon(R.drawable.ic_phone)
            .setContentTitle(Reminders.text(this, i)).setContentIntent(open).setCategory(Notification.CATEGORY_ALARM).setOngoing(true);
        if (full) b.setFullScreenIntent(open, true);
        if (android.os.Build.VERSION.SDK_INT >= 31) b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        startForeground(full ? 10 : 9, b.build());
    }

    private Intent page(int i) { return new Intent(this, ReminderActivity.class).putExtra("i", i).putExtra("round", round).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); }

    private void quiet() {
        h.removeCallbacksAndMessages(null);
        release();
        Voice.stop();
    }

    private void next() {
        quiet();
        Integer i = waiting.poll();
        if (i == null) { which = -1; stopSelfResult(lastStart); return; }
        which = i;
        left = 3;
        badFile = false;
        round++;
        foreground(i, false);
        try { startActivity(page(i)); } catch (RuntimeException e) { /* the pop-up below opens it */ }
        popped = false;
        h.postDelayed(watch, 1500);
        play.run();
    }

    private void playOnce() {
        if (which < 0 || CallHub.busy()) return;
        if (left-- <= 0) { next(); return; } // the page stays on screen until it is pressed
        Ui.buzz(this, 500);
        sound();
    }

    private void sound() {
        release();
        boolean recorded = !badFile && Store.get(this).voiceFile(which).exists();
        if (!recorded && Voice.ready()) {
            Voice.say(Reminders.text(this, which), AudioAttributes.USAGE_ALARM);
            h.postDelayed(play, Voice.longest(Reminders.text(this, which)) + 8_000); // after the voice had its chance to fail
            return;
        }
        if (recorded && start(Uri.fromFile(Store.get(this).voiceFile(which)))) return;
        Uri tone = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
        if (tone == null || !start(tone)) h.postDelayed(play, 15_000);
    }

    private boolean start(Uri u) {
        mp = new MediaPlayer();
        try {
            mp.setAudioAttributes(ALARM);
            mp.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK);
            mp.setDataSource(this, u);
            mp.setOnPreparedListener(x -> { if (x == mp) x.start(); });
            mp.setOnCompletionListener(x -> { if (x == mp) h.postDelayed(play, 10_000); });
            mp.setOnErrorListener((x, w, e) -> {
                if (x != mp) return true;
                if (!badFile && Store.get(this).voiceFile(which).exists()) { badFile = true; sound(); } // broken recording: Thai voice or tone now
                else { release(); h.postDelayed(play, 5_000); }
                return true;
            });
            mp.prepareAsync();
            return true;
        } catch (IOException | RuntimeException e) { release(); return false; }
    }

    private void release() { if (mp != null) { mp.release(); mp = null; } }

    @Override public void onDestroy() {
        me = null;
        h.removeCallbacksAndMessages(null);
        release();
        Voice.stop();
        super.onDestroy();
    }
}
