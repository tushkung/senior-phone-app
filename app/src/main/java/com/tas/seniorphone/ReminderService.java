package com.tas.seniorphone;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import java.io.IOException;
import java.util.ArrayDeque;

/**
 * Says "time for your medicine" once per dose (a family recording, a Thai voice or a tone). Every later sound only asks whether it was taken.
 * What is unanswered lives in storage with an alarm behind it, so it survives when Android ends this process.
 */
public class ReminderService extends Service {
    private static final AudioAttributes ALARM = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
    private static ReminderService me;
    private final Handler h = new Handler(Looper.getMainLooper());
    private static final int TEST = 1000; // added to the number of a trial run
    private final ArrayDeque<Integer> waiting = new ArrayDeque<>();
    private MediaPlayer mp;
    private int which = -1, left, lastStart;
    private boolean asking; // the page asks "did you?" instead of showing what to take
    private boolean chimed, told; // the bell before the words was heard; the family recording began
    private int rings;
    private static final int BELL = 0, RECORDING = 1, ALONE = 2;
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
        if (me.which >= 0 && me.which < TEST) Reminders.later(c, me.which);
        for (int i : me.waiting) if (i < TEST) Reminders.later(c, i);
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
        boolean test = i >= 0 && in.getBooleanExtra("test", false), call = CallHub.busy();
        boolean wanted = i >= 0 && (test || Reminders.on(this, i) && (in.getBooleanExtra("later", false) ? Reminders.unanswered(this, i) : Reminders.open(this, i, in.getLongExtra("at", 0))));
        if (which < 0) foreground(Math.max(i, 0), false); // required after startForegroundService; next() opens the page with its own round
        if (i >= 0 && !test) Reminders.schedule(this, i);
        int job = test ? i + TEST : i;
        if (wanted && !test) Reminders.later(this, i); // also the safety net if this process ends before the answer
        if (wanted && !call && which != job && !waiting.contains(job)) waiting.add(job);
        if (i >= 0 && !wanted) Diary.add("med " + i + " alarm not needed");
        if (which < 0) next();
        return START_NOT_STICKY;
    }

    private void foreground(int job, boolean full) {
        int i = job % TEST;
        PendingIntent open = PendingIntent.getActivity(this, 60 + i, page(job), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = new Notification.Builder(this, full ? "reminder" : "ongoing").setSmallIcon(R.drawable.ic_phone)
            .setContentTitle(job >= TEST ? "ทดสอบเตือนยา" : "เตือนยา " + Reminders.NAME[i]).setContentIntent(open).setCategory(Notification.CATEGORY_ALARM).setOngoing(true);
        if (full) b.setFullScreenIntent(open, true);
        if (android.os.Build.VERSION.SDK_INT >= 31) b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        startForeground(full ? 10 : 9, b.build());
    }

    private Intent page(int i) { return new Intent(this, ReminderActivity.class).putExtra("i", i % TEST).putExtra("test", i >= TEST).putExtra("asking", asking).putExtra("day", Reminders.day(this, i % TEST)).putExtra("round", round).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); }

    private void quiet() {
        h.removeCallbacksAndMessages(null);
        release();
        Voice.stop();
    }

    private void next() {
        quiet();
        Integer i;
        int n = 1;
        while ((i = waiting.poll()) != null) { // the caregiver may have changed or switched off what was waiting
            if (i >= TEST) break;
            if (Reminders.unanswered(this, i) && (n = Reminders.begin(this, i)) > 0) { Reminders.later(this, i); break; }
        }
        if (i == null) { which = -1; stopSelfResult(lastStart); return; }
        which = i;
        asking = n > 1; // the words, the picture and the bell change together
        told = chimed = false;
        left = asking ? 2 : 1; // "take it" is said once, a question twice
        badFile = false;
        round++;
        Diary.add((i >= TEST ? "trial of med " : asking ? "asks about med " : "tells med ") + i % TEST + (Voice.ready() ? "" : " without voice"));
        foreground(i, false);
        try { startActivity(page(i)); } catch (RuntimeException e) { /* the pop-up below opens it */ }
        popped = false;
        h.postDelayed(watch, 1500);
        play.run();
    }

    private void playOnce() {
        if (which < 0 || CallHub.busy()) return;
        if (which < TEST && !Reminders.unanswered(this, which)) { ReminderActivity.close(); next(); return; }
        if (left-- <= 0) { if (which < TEST) Reminders.ended(this, which); next(); return; } // the page stays on screen until it is pressed
        Ui.buzz(this, 500);
        sound();
    }

    private void sound() {
        h.removeCallbacks(play);
        release();
        int i = which % TEST;
        boolean test = which >= TEST, recorded = !test && !asking && !badFile && Store.get(this).voiceFile(i).exists();
        if (!test && !chimed && (recorded || Voice.ready())) {
            chimed = true;
            if (start(bell(), BELL)) return;
        }
        if (!recorded && Voice.ready()) {
            String said = test ? Reminders.trial(i) : asking ? Reminders.again(i) : Reminders.text(this, i);
            Voice.say(said, AudioAttributes.USAGE_ALARM);
            App.trace(test ? "trial" : asking ? "again" : "first");
            h.postDelayed(play, Voice.longest(said) + 8_000); // after the voice had its chance to fail
            return;
        }
        if (recorded && start(Uri.fromFile(Store.get(this).voiceFile(i)), RECORDING)) return;
        if (test) { h.postDelayed(play, 5_000); return; } // no voice to say that it is a trial: stay silent
        if (chimed && !asking) { h.postDelayed(play, 5_000); return; } // the voice failed after its bell: a second bell could mean a second dose
        rings = 3; // three strokes without a pause are one signal
        if (!start(bell(), ALONE)) h.postDelayed(play, 15_000);
    }

    /** Two bells of our own, so the question never sounds like the order, whatever tones the phone is set to. */
    private Uri bell() { return Uri.parse("android.resource://" + getPackageName() + "/" + (asking ? R.raw.question : R.raw.medicine)); }

    private boolean start(Uri u, int kind) {
        mp = new MediaPlayer();
        try {
            mp.setAudioAttributes(ALARM);
            mp.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK);
            mp.setDataSource(this, u);
            mp.setOnPreparedListener(x -> { if (x != mp) return; if (kind == RECORDING) told = true; x.start(); });
            mp.setOnCompletionListener(x -> {
                if (x != mp) return;
                if (kind == ALONE && --rings > 0) { x.start(); return; }
                h.removeCallbacks(play);
                if (kind == BELL) sound(); else h.postDelayed(play, 10_000);
            });
            mp.setOnErrorListener((x, w, e) -> {
                if (x != mp) return true;
                h.removeCallbacks(play);
                if (kind == RECORDING && !told) { badFile = true; sound(); } // broken recording: Thai voice or bell now
                else if (kind == BELL) sound();
                else { release(); h.postDelayed(play, 5_000); }
                return true;
            });
            mp.prepareAsync();
            h.postDelayed(play, 60_000); // a player that hangs, or a very long file, must not hold up the next medicine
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
