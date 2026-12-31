package com.tas.seniorphone;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageDecoder;
import android.graphics.Rect;
import android.net.Uri;
import android.os.SystemClock;
import android.util.Base64;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.SecureRandom;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/** All settings live in app-private storage on this phone only. */
final class Store {
    static final int PEOPLE = 4, REMINDERS = Reminders.COUNT;
    private static Store me;
    final Context c;
    final SharedPreferences p;
    private final Bitmap[] photos = new Bitmap[PEOPLE];

    static synchronized Store get(Context c) {
        if (me == null) me = new Store(c.getApplicationContext());
        return me;
    }

    private Store(Context c) { this.c = c; p = c.getSharedPreferences("senior", Context.MODE_PRIVATE); }

    static final class Person {
        int i; String name, number; boolean hold, more, on; // more: only on the "other people" page
        boolean callable() { return on && PhoneNum.validPersonal(number); }
    }

    Person person(int i) {
        Person x = new Person();
        x.i = i;
        x.name = p.getString("name" + i, "");
        x.number = p.getString("num" + i, "");
        x.hold = p.getBoolean("hold" + i, false);
        x.more = p.getBoolean("more" + i, false);
        x.on = p.getBoolean("on" + i, false);
        return x;
    }

    /** What the family calls this person among themselves. The elder may know another name; that one stays on his pages and in the spoken words. */
    String called(int i) { String s = p.getString("alias" + i, "").trim(); return s.isEmpty() ? person(i).name : s; }

    void savePerson(Person x) {
        SharedPreferences.Editor e = p.edit();
        put(e, x);
        e.apply();
    }

    private static void put(SharedPreferences.Editor e, Person x) {
        e.putString("name" + x.i, x.name).putString("num" + x.i, PhoneNum.normalize(x.number))
            .putBoolean("hold" + x.i, x.hold).putBoolean("more" + x.i, x.more).putBoolean("on" + x.i, x.on);
    }

    /** Null when unknown, or when two people share the number (never show the wrong face). */
    Person byNumber(String n) {
        Person hit = null;
        for (int i = 0; i < PEOPLE; i++) {
            Person x = person(i);
            if (x.on && PhoneNum.same(x.number, n)) {
                if (hit != null) return null;
                hit = x;
            }
        }
        return hit;
    }

    boolean onlyKnown() { return p.getBoolean("onlyKnown", true); }

    /** The name of a number that is not a person on the page but may ring, such as a hospital. Null: not one of them. Each line: name, number. */
    String friendly(String n) {
        for (String line : p.getString("okNumbers", "").split("\n")) {
            java.util.regex.Matcher m = OTHER.matcher(line);
            if (!m.find() || !PhoneNum.same(m.group(), n)) continue;
            String name = (line.substring(0, m.start()) + line.substring(m.end())).replaceAll("[:,]", " ").trim();
            return name.isEmpty() ? m.group().trim() : name;
        }
        return null;
    }
    static final java.util.regex.Pattern OTHER = java.util.regex.Pattern.compile("\\+?[0-9][0-9 -]*[0-9]");

    /** Also true when two people share the number: then no face is shown, but it must ring. */
    private boolean known(String n) {
        for (int i = 0; i < PEOPLE; i++) if (person(i).on && PhoneNum.same(person(i).number, n)) return true;
        return friendly(n) != null || PhoneNum.same(n, Dialer.EMERGENCY);
    }

    /** After a call for help the ambulance calls back from numbers nobody knows: everything rings for six hours. */
    void helpCalled() { p.edit().putLong("openFrom", System.currentTimeMillis()).commit(); }

    /** Must this call stay silent? Only when somebody is linked and can be told right now; without internet everything rings. */
    boolean stranger(String n) {
        long since = System.currentTimeMillis() - p.getLong("openFrom", 0);
        return onlyKnown() && !known(n) && Math.abs(since) > 6 * 3_600_000L && Trouble.to(c) >= 0 && com.tas.seniornet.Calls.get() != null && com.tas.seniornet.Calls.get().online();
    }

    boolean lightTheme() { return p.getBoolean("light", false); }
    boolean autoSpeaker() { return p.getBoolean("autoSpeaker", true); }
    boolean speakCaller() { return p.getBoolean("speakCaller", true); }
    boolean stayOn() { return p.getBoolean("stayOn", true); }
    boolean speakBattery() { return p.getBoolean("speakBattery", true); }
    boolean real1669() { return p.getBoolean("real1669", false); }
    int holdMs() { return p.getInt("holdMs", 1000); }

    /** The settings name the photo file, so name, number and photo always change together. "" means no photo. */
    private File photoFile(int i) { return new File(c.getFilesDir().getPath() + "/" + p.getString("pic" + i, "photo" + i + ".jpg")); }

    boolean hasPhoto(int i) { return photoFile(i).isFile(); }

    synchronized Bitmap photo(int i) {
        if (photos[i] == null && photoFile(i).isFile()) photos[i] = BitmapFactory.decodeFile(photoFile(i).getPath());
        return photos[i];
    }

    /** Square, small copy. Re-encoding also drops EXIF data such as location. */
    Runnable importPhoto(int i, Uri u) throws IOException {
        String name = writePhoto(i, square(u));
        return () -> publish(p.edit().putString("pic" + i, name));
    }

    /** The pills of one time of day. */
    void importMedPhoto(int i, Uri u) throws IOException {
        File tmp = new File(c.getFilesDir(), "medphoto" + i + ".tmp");
        try (FileOutputStream o = new FileOutputStream(tmp)) {
            if (!square(u).compress(Bitmap.CompressFormat.JPEG, 88, o)) throw new IOException("compress");
            o.getFD().sync();
        }
        if (!tmp.renameTo(medPhoto(i))) throw new IOException("rename");
    }

    private Bitmap square(Uri u) throws IOException {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.getContentResolver(), u), (d, info, s) -> {
            int w = info.getSize().getWidth(), h = info.getSize().getHeight();
            float k = 480f / Math.min(w, h);
            int tw = Math.max(480, Math.round(w * k)), th = Math.max(480, Math.round(h * k));
            d.setTargetSize(tw, th);
            int x = (tw - 480) / 2, y = (th - 480) / (th > tw ? 4 : 2);
            d.setCrop(new Rect(x, y, x + 480, y + 480));
            d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
        });
    }

    private String writePhoto(int i, Bitmap src) throws IOException {
        String name = "photo" + i + "-" + System.nanoTime() + ".jpg";
        try (FileOutputStream o = new FileOutputStream(new File(c.getFilesDir(), name))) {
            if (!src.compress(Bitmap.CompressFormat.JPEG, 88, o)) throw new IOException("compress");
            o.getFD().sync();
        }
        return name;
    }

    /** One commit switches everything. Runs on the main thread, where every page and call reads people, so nobody sees a mix. */
    private synchronized void publish(SharedPreferences.Editor e) {
        Person[] was = new Person[PEOPLE];
        File[] old = new File[PEOPLE];
        for (int i = 0; i < PEOPLE; i++) { was[i] = person(i); old[i] = photoFile(i); }
        boolean good = e.commit();
        if (!good) { // the values in memory did change: put the old people back
            SharedPreferences.Editor back = p.edit();
            for (int i = 0; i < PEOPLE; i++) { put(back, was[i]); back.putString("pic" + i, old[i].equals(c.getFilesDir()) ? "" : old[i].getName()); }
            back.apply();
        }
        java.util.Set<File> used = new java.util.HashSet<>();
        for (int i = 0; i < PEOPLE; i++) { photos[i] = null; used.add(photoFile(i)); }
        for (File f : old) if (f.isFile() && !used.contains(f)) f.delete(); // only what was in use: another import may be writing
        if (changed != null) changed.run();
        if (!good) throw new IllegalStateException("not saved");
    }

    /** Set by the home page while it shows, so its buttons never keep an old number. */
    Runnable changed;

    /**
     * One zip made by the caregiver: setup.json plus photo0.jpg ... photo3.jpg. Everything is checked and written first; the returned step switches to it at once.
     */
    Runnable importSetup(Uri u) throws IOException {
        java.util.Map<String, byte[]> files = new java.util.HashMap<>();
        int total = 0;
        try (InputStream in = c.getContentResolver().openInputStream(u)) {
            if (in == null) throw new IOException("open");
            java.util.zip.ZipInputStream z = new java.util.zip.ZipInputStream(in);
            byte[] b = new byte[16384];
            for (java.util.zip.ZipEntry e; (e = z.getNextEntry()) != null; ) {
                if (!e.getName().matches("setup\\.json|photo[0-3]\\.jpg") || files.containsKey(e.getName())) throw new IOException("unexpected file"); // also bounds how much is read
                java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
                for (int n; (n = z.read(b)) > 0; ) {
                    if ((total += n) > 8_000_000) throw new IOException("too large");
                    o.write(b, 0, n);
                }
                files.put(e.getName(), o.toByteArray());
            }
        }
        if (!files.containsKey("setup.json")) throw new IOException("no setup.json");
        Person[] all = new Person[PEOPLE];
        Bitmap[] pics = new Bitmap[PEOPLE];
        try {
            org.json.JSONArray a = new org.json.JSONObject(new String(files.get("setup.json"), java.nio.charset.StandardCharsets.UTF_8)).getJSONArray("people");
            for (int i = 0; i < PEOPLE; i++) {
                Person x = all[i] = new Person();
                x.i = i;
                x.name = x.number = "";
                if (i >= a.length()) continue;
                org.json.JSONObject j = a.getJSONObject(i);
                x.name = j.getString("name").trim();
                x.number = j.getString("number");
                x.hold = j.optBoolean("hold");
                x.more = j.optBoolean("more");
                x.on = true;
                if (x.name.isEmpty() || x.name.length() > 30 || !PhoneNum.validPersonal(x.number)) throw new IOException("person " + (i + 1));
                for (int k = 0; k < i; k++) if (PhoneNum.same(all[k].number, x.number)) throw new IOException("same number");
                byte[] pic = files.get("photo" + i + ".jpg");
                if (pic == null) continue;
                pics[i] = ImageDecoder.decodeBitmap(ImageDecoder.createSource(java.nio.ByteBuffer.wrap(pic)), (d, info, s) -> {
                    d.setTargetSize(480, 480);
                    d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                });
            }
        } catch (org.json.JSONException e) { throw new IOException(e); }
        SharedPreferences.Editor e = p.edit();
        for (int i = 0; i < PEOPLE; i++) {
            put(e, all[i]);
            e.putString("pic" + i, pics[i] == null ? "" : writePhoto(i, pics[i])); // never keep the last person's face
        }
        return () -> publish(e);
    }

    File voiceFile(int i) { return new File(c.getFilesDir(), "medvoice" + i); }
    File medPhoto(int i) { return new File(c.getFilesDir(), "medphoto" + i + ".jpg"); }

    void importVoice(int i, Uri u) throws IOException {
        File tmp = new File(c.getFilesDir(), "voice" + i + ".tmp");
        try (InputStream in = c.getContentResolver().openInputStream(u); FileOutputStream o = new FileOutputStream(tmp)) {
            if (in == null) throw new IOException("open");
            byte[] b = new byte[16384];
            long total = 0;
            for (int n; (n = in.read(b)) > 0; ) {
                total += n;
                if (total > 10_000_000) throw new IOException("too large");
                o.write(b, 0, n);
            }
        } catch (IOException | SecurityException e) {
            tmp.delete();
            throw new IOException(e);
        }
        if (!tmp.renameTo(voiceFile(i))) throw new IOException("rename");
    }

    // ---- caregiver PIN ----
    boolean hasPin() { return p.contains("pin"); }

    void setPin(String pin) {
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        p.edit().putString("salt", b64(salt)).putString("pin", b64(kdf(pin, salt))).putInt("bad", 0).putLong("lockUntil", 0).apply();
    }

    /** Seconds still locked, 0 when free. Uses uptime so changing the clock does not help. */
    long lockedFor() {
        long until = p.getLong("lockUntil", 0);
        if (until == 0) return 0;
        if (p.getInt("lockBoot", -1) != boot()) { // restarted while locked: serve the full time again
            until = SystemClock.elapsedRealtime() + penalty(p.getInt("bad", 0));
            p.edit().putLong("lockUntil", until).putInt("lockBoot", boot()).commit();
        }
        long left = until - SystemClock.elapsedRealtime();
        if (left <= 0) { p.edit().putLong("lockUntil", 0).apply(); return 0; }
        return (left + 999) / 1000;
    }

    private int boot() { return android.provider.Settings.Global.getInt(c.getContentResolver(), android.provider.Settings.Global.BOOT_COUNT, 0); }
    private static long penalty(int bad) { return bad >= 15 ? 600_000 : bad >= 10 ? 300_000 : bad >= 5 ? 60_000 : 0; }

    /** Slow on purpose: call off the main thread. */
    boolean checkPin(String pin) {
        if (lockedFor() > 0) return false;
        byte[] want = Base64.decode(p.getString("pin", ""), Base64.NO_WRAP), salt = Base64.decode(p.getString("salt", ""), Base64.NO_WRAP);
        if (MessageDigest.isEqual(want, kdf(pin, salt))) {
            p.edit().putInt("bad", 0).putLong("lockUntil", 0).commit();
            return true;
        }
        int bad = p.getInt("bad", 0) + 1;
        long wait = penalty(bad);
        p.edit().putInt("bad", bad).putInt("lockBoot", boot()).putLong("lockUntil", wait == 0 ? 0 : SystemClock.elapsedRealtime() + wait).commit();
        return false;
    }

    private static byte[] kdf(String pin, byte[] salt) {
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(new PBEKeySpec(pin.toCharArray(), salt, 40_000, 256)).getEncoded();
        } catch (Exception e) { throw new IllegalStateException(e); }
    }

    private static String b64(byte[] b) { return Base64.encodeToString(b, Base64.NO_WRAP); }
}
