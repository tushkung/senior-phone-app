package com.tas.seniorphone;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.media.ToneGenerator;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.telecom.Call;

/**
 * Rings for one call. The manifest tells Android that this app rings by itself, so ringtone and spoken name can take
 * turns: the name starts after the ringtone stopped, and the ringtone returns when the voice reports that it ended or failed.
 */
final class Ringer {
    private static final AudioAttributes RING = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
    private final Context c;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Runnable speak = this::speak, verify = this::verify;
    private final Runnable beep = this::beep;
    private boolean soft;
    private Call owner;
    private Ringtone tune;
    private ToneGenerator spare;

    Ringer(Context c) { this.c = c; }

    /** soft: somebody is being talked to, so only short beeps in the ear or speaker. */
    void start(Call call, boolean soft) {
        if (owner == call && this.soft == soft) return;
        stop();
        owner = call;
        this.soft = soft;
        if (soft) { beep.run(); return; }
        sound();
        h.postDelayed(speak, 3000);
    }

    void stop() {
        if (owner == null) return;
        owner = null;
        h.removeCallbacksAndMessages(null);
        hush();
        Voice.stop();
        App.trace("stop");
    }

    private void sound() {
        hush();
        App.trace("ring");
        AudioManager am = c.getSystemService(AudioManager.class);
        if (am.getRingerMode() != AudioManager.RINGER_MODE_SILENT) {
            Vibrator v = c.getSystemService(Vibrator.class);
            if (v != null && v.hasVibrator()) v.vibrate(VibrationEffect.createWaveform(new long[]{0, 800, 1200}, 0), Ui.FELT);
        }
        try { // a new one each time: a stopped Ringtone does not reliably play again
            tune = RingtoneManager.getRingtone(c, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE));
            if (tune != null) {
                tune.setAudioAttributes(RING);
                tune.setLooping(true);
                tune.play();
            }
        } catch (RuntimeException e) { tune = null; }
        h.postDelayed(verify, 1000);
    }

    /** No ringtone came out although the volume is up: a plain phone tone, so a call is never silent. */
    private void verify() {
        AudioManager am = c.getSystemService(AudioManager.class);
        if (owner == null) return;
        h.postDelayed(verify, 2000); // again, for as long as it should ring
        if (spare != null || am.getRingerMode() != AudioManager.RINGER_MODE_NORMAL || am.getStreamVolume(AudioManager.STREAM_RING) == 0) return;
        try { if (tune != null && tune.isPlaying()) return; } catch (RuntimeException e) { /* treat as not playing */ }
        App.trace("spare");
        spare = tone(AudioManager.STREAM_RING, ToneGenerator.MAX_VOLUME, ToneGenerator.TONE_SUP_RINGTONE);
    }

    private static ToneGenerator tone(int stream, int volume, int kind) {
        try {
            ToneGenerator t = new ToneGenerator(stream, volume);
            if (t.startTone(kind)) return t;
            t.release();
        } catch (RuntimeException e) { /* no free audio track now: tried again shortly */ }
        return null;
    }

    /** Android leaves the waiting tone to an app that rings by itself. */
    private void beep() {
        if (owner == null) return;
        hush();
        App.trace("beep");
        spare = tone(AudioManager.STREAM_VOICE_CALL, 85, ToneGenerator.TONE_PROP_BEEP2);
        h.postDelayed(beep, 4000);
    }

    private void hush() {
        h.removeCallbacks(verify);
        try { if (tune != null) tune.stop(); } catch (RuntimeException e) { /* already gone */ }
        tune = null;
        if (spare != null) { spare.release(); spare = null; }
        Vibrator v = c.getSystemService(Vibrator.class);
        if (v != null) v.cancel();
    }

    private void speak() {
        Call call = owner;
        if (call == null || !Store.get(c).speakCaller() || !Voice.ready()) return; // just keeps ringing
        Store.Person p = Store.get(c).byNumber(CallHub.number(call));
        hush();
        App.trace("say");
        String other = Store.get(c).friendly(CallHub.number(call));
        Voice.say(p != null ? p.name + " โทรมา" : other != null ? other + " โทรมา" : "มีสายจากคนไม่รู้จัก", AudioAttributes.USAGE_NOTIFICATION_RINGTONE, () -> {
            if (owner != call) return;
            sound();
            h.postDelayed(speak, 4500);
        });
    }
}
