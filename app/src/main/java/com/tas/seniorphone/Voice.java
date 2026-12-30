package com.tas.seniorphone;

import android.content.Context;
import android.media.AudioAttributes;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import java.util.Locale;

/** Offline Thai speech. Everything still works when the phone has no Thai voice. */
final class Voice {
    private static TextToSpeech tts;
    private static boolean ready, started;

    static void init(Context c) {
        if (tts != null) return;
        tts = new TextToSpeech(c.getApplicationContext(), s -> {
            if (s != TextToSpeech.SUCCESS || tts == null) return;
            started = true;
            check();
            tts.setSpeechRate(0.9f);
        });
    }

    static boolean ready() { return ready; }

    /** Again after the caregiver may have installed the Thai voice. */
    static void check() { if (started) ready = tts.setLanguage(new Locale("th", "TH")) >= TextToSpeech.LANG_AVAILABLE; }

    /** Two notes for a phone without a Thai voice, so plugging in is never silent. */
    static void chime() {
        try {
            android.media.ToneGenerator t = new android.media.ToneGenerator(android.media.AudioManager.STREAM_MUSIC, 90);
            t.startTone(android.media.ToneGenerator.TONE_PROP_ACK, 600);
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(t::release, 1200);
        } catch (RuntimeException e) { /* no free audio track: the picture still shows it */ }
    }

    static void say(String text, int usage) {
        if (!ready) return;
        tts.setAudioAttributes(new AudioAttributes.Builder().setUsage(usage).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, new Bundle(), "v");
    }

    /** General hints stay silent during a call. */
    static void hint(String text) { if (!CallHub.busy()) say(text, AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY); }

    static void stop() { if (tts != null) tts.stop(); }
}
