package com.tas.seniorphone;

import android.content.Context;
import android.media.AudioAttributes;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import java.util.Locale;

/** Offline Thai speech. Everything still works when the phone has no Thai voice. */
final class Voice {
    private static TextToSpeech tts;
    private static boolean ready, started;
    private static final long RETRY = 600_000;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static String now = ""; // the sentence that matters; news about older ones is ignored
    private static long count, length; // length: the longest this sentence may take
    private static final Runnable late = Voice::failed; // it did not start or did not finish in time
    private static Context app;
    private static long failedAt = -RETRY;

    static void init(Context c) {
        app = c.getApplicationContext();
        if (tts != null) return;
        tts = new TextToSpeech(app, s -> MAIN.post(() -> {
            if (tts == null) return;
            if (s != TextToSpeech.SUCCESS) { tts.shutdown(); tts = null; return; } // check() starts it again
            started = true;
            check();
            if (!ready && App.debug) { // test phones have no Thai voice: any voice will do
                ready = tts.setLanguage(Locale.US) >= TextToSpeech.LANG_AVAILABLE;
                App.trace("voice " + ready);
            }
            tts.setSpeechRate(0.9f);
            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String id) { MAIN.post(() -> { if (id.equals(now)) await(length); }); }
                @Override public void onDone(String id) { MAIN.post(() -> { if (id.equals(now)) MAIN.removeCallbacks(late); }); }
                @Override public void onError(String id) { MAIN.post(() -> { if (id.equals(now)) failed(); }); }
            });
        }));
    }

    static boolean ready() { return ready && SystemClock.elapsedRealtime() - failedAt > RETRY; }

    /** Again after the caregiver may have installed the Thai voice. */
    static void check() {
        if (tts == null && app != null) { init(app); return; }
        if (!started) return;
        ready = tts.setLanguage(new Locale("th", "TH")) >= TextToSpeech.LANG_AVAILABLE;
        failedAt = -RETRY;
        try { // a voice that lives in the phone also speaks without Wi-Fi
            android.speech.tts.Voice used = tts.getVoice();
            if (!ready || used == null || !used.isNetworkConnectionRequired()) return;
            for (android.speech.tts.Voice v : tts.getVoices())
                if (v.getLocale().getLanguage().equals(new Locale("th").getLanguage()) && !v.isNetworkConnectionRequired()
                    && !v.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)) { if (tts.setVoice(v) == TextToSpeech.SUCCESS) return; }
            ready = false; // only an online voice: a reminder must not depend on Wi-Fi
        } catch (RuntimeException e) { /* some engines list no voices: keep the default one */ }
    }

    private static void await(long ms) {
        MAIN.removeCallbacks(late);
        MAIN.postDelayed(late, ms);
    }

    /** Speech did not come out: use plain sounds for the next ten minutes, starting with this one. */
    private static void failed() {
        stop();
        failedAt = SystemClock.elapsedRealtime();
        if (ReminderService.active()) ReminderService.voiceFailed();
        else if (!CallHub.busy()) chime();
    }

    /** Two notes for a phone without a Thai voice, so plugging in is never silent. */
    static void chime() {
        try {
            android.media.ToneGenerator t = new android.media.ToneGenerator(android.media.AudioManager.STREAM_MUSIC, 90);
            t.startTone(android.media.ToneGenerator.TONE_PROP_ACK, 600);
            MAIN.postDelayed(t::release, 1200);
        } catch (RuntimeException e) { /* no free audio track: the picture still shows it */ }
    }

    static void say(String text, int usage) {
        if (!ready()) return;
        tts.setAudioAttributes(new AudioAttributes.Builder().setUsage(usage).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
        now = "v" + ++count;
        length = 5000 + 300L * text.length();
        await(6000);
        String mine = now;
        if (tts.speak(text, TextToSpeech.QUEUE_FLUSH, new Bundle(), mine) != TextToSpeech.SUCCESS)
            MAIN.post(() -> { if (mine.equals(now)) failed(); });
    }

    /** General hints never talk over a call or a medicine reminder. */
    static void hint(String text) { if (!CallHub.busy() && !ReminderService.active()) say(text, AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY); }

    static void stop() {
        now = "";
        MAIN.removeCallbacks(late);
        if (tts != null) tts.stop();
    }
}
