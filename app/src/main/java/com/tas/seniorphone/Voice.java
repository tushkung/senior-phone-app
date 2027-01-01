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

    private static final String GOOGLE = "com.google.android.tts";
    private static boolean sure, other; // sure: the phone itself says this voice is installed; other: use the phone's own choice of engine instead
    private static String state = "starting";
    private static Runnable told;

    static void init(Context c) {
        app = c.getApplicationContext();
        if (tts != null) return;
        started = false;
        TextToSpeech[] mine = new TextToSpeech[1];
        // The button for the Thai voice opens Google's speech app. The phone may speak with another one by default, which then knows nothing of it.
        String engine = other || !has(GOOGLE) ? null : GOOGLE;
        mine[0] = tts = new TextToSpeech(app, s -> MAIN.post(() -> {
            if (tts == null || tts != mine[0]) return;
            if (s != TextToSpeech.SUCCESS) { state = "engine error " + s; tts.shutdown(); tts = null; second(engine); return; }
            started = true;
            look(engine);
            if (!ready && second(engine)) return;
            tts.setSpeechRate(0.9f);
            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String id) { MAIN.post(() -> { if (id.equals(now)) await(length); }); }
                @Override public void onDone(String id) { MAIN.post(() -> { if (id.equals(now)) ended(); }); }
                @Override public void onError(String id) { MAIN.post(() -> { if (id.equals(now)) failed(); }); }
            });
            tell();
        }), engine);
    }

    /** Google's engine has no Thai voice: once more with the engine the phone uses by itself. */
    private static boolean second(String engine) {
        if (engine == null) { tell(); return false; }
        other = true;
        if (tts != null) { tts.shutdown(); tts = null; }
        init(app);
        return true;
    }

    private static void tell() { Runnable t = told; told = null; if (t != null) t.run(); }
    private static boolean has(String pkg) {
        try { return app.getPackageManager().getApplicationInfo(pkg, 0).enabled; } catch (android.content.pm.PackageManager.NameNotFoundException e) { return false; }
    }

    /** Test phones have no voice at all: there a sentence is two seconds of silence. mode 2 lets it fail. Never in the released app. */
    private static boolean pretend() { return App.debug && !ready && mode() > 0 && SystemClock.elapsedRealtime() - failedAt > RETRY; }
    private static int mode() { return Store.get(app).p.getInt("pretendVoice", 0); }

    static boolean ready() { return pretend() || ready && SystemClock.elapsedRealtime() - failedAt > RETRY; }

    /** Again after the caregiver may have installed the Thai voice. A fresh start: an engine that runs already may still list what it had before. */
    static void check(Runnable then) {
        if (app == null) return;
        if (CallHub.busy() || ReminderService.active()) { if (then != null) then.run(); return; } // never cuts off a caller's name or a medicine reminder
        told = then;
        stop();
        ready = sure = other = false;
        failedAt = -RETRY;
        if (tts != null) { tts.shutdown(); tts = null; }
        init(app);
    }

    /** The voices are asked one by one. setLanguage() alone is not enough: it can answer "no" although an installed voice works when it is named. */
    private static void look(String engine) {
        ready = sure = false;
        StringBuilder b = new StringBuilder(engine == null ? "default" : "google");
        try {
            int lang = tts.setLanguage(new Locale("th", "TH"));
            b.append(" lang ").append(lang);
            android.speech.tts.Voice maybe = null;
            java.util.Set<android.speech.tts.Voice> all = tts.getVoices();
            for (android.speech.tts.Voice x : all == null ? java.util.Collections.<android.speech.tts.Voice>emptySet() : all) {
                if (!x.getLocale().getLanguage().startsWith("th")) continue; // "th", or "tha" on some engines
                boolean net = x.isNetworkConnectionRequired(), in = x.getFeatures() == null || !x.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED);
                b.append(net ? " net" : " local").append(in ? "+" : "-");
                if (!net && in && !sure && tts.setVoice(x) == TextToSpeech.SUCCESS) ready = sure = true;
                if (!net && maybe == null) maybe = x;
            }
            // Nothing that is surely there: still try, because a sentence that does not come out is noticed and replaced by a sound.
            if (!ready && maybe != null && lang >= TextToSpeech.LANG_AVAILABLE) ready = tts.setVoice(maybe) == TextToSpeech.SUCCESS;
            if (!ready && maybe == null && lang >= TextToSpeech.LANG_AVAILABLE) ready = true;
        } catch (RuntimeException e) { b.append(" ").append(e.getClass().getSimpleName()); }
        state = b.append(ready ? sure ? " ok" : " unsure" : " none").toString();
        Diary.add("voice " + state);
    }
    static boolean sure() { return pretend() || ready() && sure; }
    static String state() { return state; }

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
        loud();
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
    static void hint(String text) {
        if (CallHub.busy() || ReminderService.active()) return;
        loud();
        if (ready()) say(text, AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY);
        else beep(); // never silent: the press was felt
    }

    /** Spoken words use the volume of music. The side keys turn it down easily and nobody here would find out why the phone went quiet. */
    private static void loud() {
        android.media.AudioManager a = app.getSystemService(android.media.AudioManager.class);
        int max = a.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC);
        try { if (a.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) * 10 < max * 4) a.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, Math.round(max * 0.7f), 0); }
        catch (RuntimeException e) { /* "do not disturb" forbids it */ }
    }

    private static void beep() {
        try {
            android.media.ToneGenerator t = new android.media.ToneGenerator(android.media.AudioManager.STREAM_MUSIC, 55);
            t.startTone(android.media.ToneGenerator.TONE_PROP_BEEP, 250);
            MAIN.postDelayed(t::release, 600);
        } catch (RuntimeException e) { /* no free audio track */ }
    }

    /** One soft note first, so that the words are not missed. It is not the bell of the medicine and not the ringtone. */
    static void notice(String text, java.util.function.BooleanSupplier still, java.util.function.Consumer<Boolean> said) {
        loud();
        if (!ready()) { chime(); said.accept(true); return; }
        try { // the phone may be asleep: the words must not break off
            app.getSystemService(android.os.PowerManager.class).newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "senior:notice").acquire(12_000);
        } catch (RuntimeException e) { /* it speaks when it wakes up */ }
        beep();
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
