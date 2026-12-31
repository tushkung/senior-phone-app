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
    private static Runnable after;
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
            tts.setSpeechRate(0.9f);
            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String id) { MAIN.post(() -> { if (id.equals(now)) await(length); }); }
                @Override public void onDone(String id) { MAIN.post(() -> { if (id.equals(now)) ended(); }); }
                @Override public void onError(String id) { MAIN.post(() -> { if (id.equals(now)) failed(); }); }
            });
        }));
    }

    /** Test phones have no voice at all: there a sentence is two seconds of silence. mode 2 lets it fail. Never in the released app. */
    private static boolean pretend() { return App.debug && !ready && mode() > 0 && SystemClock.elapsedRealtime() - failedAt > RETRY; }
    private static int mode() { return Store.get(app).p.getInt("pretendVoice", 0); }

    static boolean ready() { return pretend() || ready && SystemClock.elapsedRealtime() - failedAt > RETRY; }

    /** Again after the caregiver may have installed the Thai voice. */
    static void check() {
        if (tts == null && app != null) { init(app); return; }
        if (!started) return;
        ready = false;
        failedAt = -RETRY;
        try {
            if (tts.setLanguage(new Locale("th", "TH")) < TextToSpeech.LANG_AVAILABLE) return;
            if (inPhone(tts.getVoice())) { ready = true; return; }
            for (android.speech.tts.Voice v : tts.getVoices())
                if (inPhone(v) && tts.setVoice(v) == TextToSpeech.SUCCESS) { ready = true; return; }
        } catch (RuntimeException e) { /* an engine that can not list its voices counts as having none */ }
    }

    /** Thai, installed, and able to speak without Wi-Fi: a reminder must not depend on the internet. */
    private static boolean inPhone(android.speech.tts.Voice v) {
        return v != null && v.getLocale().getLanguage().equals(new Locale("th").getLanguage()) && !v.isNetworkConnectionRequired()
            && (v.getFeatures() == null || !v.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED));
    }

    /** The most time a sentence may need, in milliseconds. */
    static long longest(String text) { return 5000 + 300L * text.length(); }

    private static void await(long ms) {
        MAIN.removeCallbacks(late);
        MAIN.postDelayed(late, ms);
    }

    private static void ended() {
        MAIN.removeCallbacks(late);
        Runnable next = after;
        after = null;
        if (next != null) next.run();
    }

    /** Speech did not come out: use plain sounds for the next ten minutes, starting with this one. */
    private static void failed() {
        Runnable next = after;
        stop();
        failedAt = SystemClock.elapsedRealtime();
        Diary.add("thai voice failed");
        if (next != null) next.run();
        else if (ReminderService.active()) ReminderService.voiceFailed();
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

    static void say(String text, int usage) { say(text, usage, null); }

    /** next runs once when the sentence ended or failed, but not after stop() or when a newer sentence took over. */
    static void say(String text, int usage, Runnable next) {
        if (!ready()) { if (next != null) MAIN.post(next); return; }
        after = next;
        if (tts != null) tts.setAudioAttributes(new AudioAttributes.Builder().setUsage(usage).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
        now = "v" + ++count;
        length = longest(text);
        await(6000);
        String mine = now;
        if (pretend()) {
            MAIN.postDelayed(() -> { if (mine.equals(now)) { if (mode() == 2) failed(); else ended(); } }, 2000);
            return;
        }
        if (tts.speak(text, TextToSpeech.QUEUE_FLUSH, new Bundle(), mine) != TextToSpeech.SUCCESS)
            MAIN.post(() -> { if (mine.equals(now)) failed(); });
    }

    /** General hints never talk over a call or a medicine reminder. */
    static void hint(String text) { if (!CallHub.busy() && !ReminderService.active()) say(text, AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY); }

    /** One soft note first, so that the words are not missed. It is not the bell of the medicine and not the ringtone. */
    static void notice(String text, java.util.function.BooleanSupplier still, java.util.function.Consumer<Boolean> said) {
        if (!ready()) { chime(); said.accept(true); return; }
        try { // the phone may be asleep: the words must not break off
            app.getSystemService(android.os.PowerManager.class).newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "senior:notice").acquire(12_000);
        } catch (RuntimeException e) { /* it speaks when it wakes up */ }
        try {
            android.media.ToneGenerator t = new android.media.ToneGenerator(android.media.AudioManager.STREAM_MUSIC, 55);
            t.startTone(android.media.ToneGenerator.TONE_PROP_BEEP, 250);
            MAIN.postDelayed(t::release, 600);
        } catch (RuntimeException e) { /* the words follow all the same */ }
        MAIN.postDelayed(() -> { // during the note it may have been plugged in, or somebody may call
            if (!still.getAsBoolean()) return;
            boolean free = !CallHub.busy() && !ReminderService.active();
            if (free) { Diary.add("notice"); hint(text); }
            said.accept(free);
        }, 750);
    }

    static void stop() {
        now = "";
        after = null;
        MAIN.removeCallbacks(late);
        if (tts != null) tts.stop();
    }
}
