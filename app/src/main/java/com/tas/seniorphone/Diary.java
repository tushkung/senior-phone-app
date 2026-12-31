package com.tas.seniorphone;

import android.content.Context;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * What the app did lately, kept on this phone only, for the problem report. Fixed words and numbers:
 * callers must never pass a name, a phone number or a text that somebody typed.
 */
final class Diary {
    private Diary() {}
    private static final int MAX = 64_000; // two files of this size at most
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static File now, old;
    private static String last = "";

    static void open(Context c) {
        now = new File(c.getFilesDir(), "diary.txt");
        old = new File(c.getFilesDir(), "diary-old.txt");
        Thread.UncaughtExceptionHandler next = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try { write(stamp() + " CRASH " + where(e) + "\n"); } catch (Throwable x) { /* the real error is what matters */ }
            if (next != null) next.uncaughtException(t, e);
        });
    }

    static void add(String event) {
        String line = stamp() + " " + event + "\n";
        try { IO.execute(() -> { if (!event.equals(last)) write(line); last = event; }); } catch (RuntimeException e) { /* never in the way of a call */ }
    }

    private static String stamp() { return new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(new Date()); }

    private static synchronized void write(String line) {
        if (now == null) return;
        if (now.length() > MAX) { old.delete(); now.renameTo(old); }
        try (FileOutputStream f = new FileOutputStream(now, true)) { f.write(line.getBytes(StandardCharsets.UTF_8)); }
        catch (IOException e) { /* a full phone: calls matter more */ }
    }

    /** Only the kind of error and the lines of code. Its message could hold a number. */
    private static String where(Throwable e) {
        StringBuilder b = new StringBuilder();
        for (int k = 0; e != null && k < 4; k++, e = e.getCause()) {
            b.append(e.getClass().getName());
            StackTraceElement[] s = e.getStackTrace();
            for (int i = 0; i < Math.min(12, s.length); i++) b.append("\n    ").append(s[i]);
            b.append(e.getCause() == null ? "" : "\n  by ");
        }
        return b.toString();
    }

    /** The newest lines. Call from a background thread. */
    static synchronized String recent(int lines) {
        StringBuilder b = new StringBuilder();
        for (File f : new File[]{old, now}) try { if (f != null && f.exists()) b.append(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8)); } catch (IOException e) { /* the other one is enough */ }
        String[] l = b.toString().split("\n");
        return String.join("\n", java.util.Arrays.asList(l).subList(Math.max(0, l.length - lines), l.length));
    }
}
