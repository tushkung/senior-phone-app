package com.tas.seniornet;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * The secret that one family member shares with the elder's phone. Everything is made from it: the two mailbox names, which nobody can guess,
 * and the key that locks every message. No Android classes, so it can be unit tested.
 */
public final class Pair {
    private static final String ABC = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"; // without I O 0 1
    private static final int SECRET = 16, CHECK = 3, NONCE = 12, MOST = 64_000;
    private static final SecureRandom RANDOM = new SecureRandom();
    private final byte[] secret;

    private Pair(byte[] s) { secret = s; }

    public static Pair fresh() {
        byte[] s = new byte[SECRET];
        RANDOM.nextBytes(s);
        return new Pair(s);
    }

    /** What is sent once, by LINE for example: SP1- and groups of four. */
    public String code() {
        byte[] all = Arrays.copyOf(secret, SECRET + CHECK);
        System.arraycopy(sha(secret), 0, all, SECRET, CHECK);
        StringBuilder b = new StringBuilder("SP1");
        int bits = 0, n = 0, put = 0;
        for (byte x : all) {
            bits = bits << 8 | x & 255;
            for (n += 8; n >= 5; n -= 5) { if (put++ % 4 == 0) b.append('-'); b.append(ABC.charAt(bits >> n - 5 & 31)); }
        }
        if (n > 0) { if (put % 4 == 0) b.append('-'); b.append(ABC.charAt(bits << 5 - n & 31)); }
        return b.toString();
    }

    /** Finds the code anywhere in a pasted message. Null when there is none or a letter is wrong. */
    public static Pair parse(String text) {
        if (text == null) return null;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("SP1((?:[\\s-]*[A-Z2-9]){31})", java.util.regex.Pattern.CASE_INSENSITIVE).matcher(text);
        while (m.find()) {
            String s = m.group(1).replaceAll("[\\s-]", "").toUpperCase(java.util.Locale.ROOT);
            byte[] all = new byte[SECRET + CHECK];
            int bits = 0, n = 0, k = 0;
            boolean good = true;
            for (int i = 0; i < s.length(); i++) {
                int v = ABC.indexOf(s.charAt(i));
                if (v < 0) { good = false; break; }
                bits = bits << 5 | v;
                n += 5;
                if (n >= 8 && k < all.length) { all[k++] = (byte) (bits >> n - 8); n -= 8; }
            }
            byte[] secret = Arrays.copyOf(all, SECRET);
            if (good && Arrays.equals(Arrays.copyOfRange(all, SECRET, SECRET + CHECK), Arrays.copyOf(sha(secret), CHECK))) return new Pair(secret);
        }
        return null;
    }

    /** The mailbox that the elder's phone reads, or the one that the family member reads. */
    public String box(boolean elder) {
        StringBuilder b = new StringBuilder("sp1_");
        for (byte x : Arrays.copyOf(mac(elder ? "box elder" : "box family"), 20)) b.append(String.format(java.util.Locale.US, "%02x", x));
        return b.toString();
    }

    /** Packed, locked, and tied to its mailbox, so a message can not be sent back to where it came from. */
    public String seal(String box, String text) throws GeneralSecurityException, IOException {
        ByteArrayOutputStream z = new ByteArrayOutputStream();
        try (GZIPOutputStream g = new GZIPOutputStream(z)) { g.write(text.getBytes(StandardCharsets.UTF_8)); }
        byte[] nonce = new byte[NONCE];
        RANDOM.nextBytes(nonce);
        byte[] body = cipher(Cipher.ENCRYPT_MODE, nonce, box).doFinal(z.toByteArray()), all = Arrays.copyOf(nonce, NONCE + body.length);
        System.arraycopy(body, 0, all, NONCE, body.length);
        return Base64.getEncoder().encodeToString(all);
    }

    /** Null for anything that was not made with this secret for this mailbox. */
    public String open(String box, String sealed) {
        try {
            byte[] all = Base64.getDecoder().decode(sealed.trim());
            if (all.length <= NONCE) return null;
            byte[] z = cipher(Cipher.DECRYPT_MODE, Arrays.copyOf(all, NONCE), box).doFinal(all, NONCE, all.length - NONCE);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (GZIPInputStream g = new GZIPInputStream(new ByteArrayInputStream(z))) {
                byte[] b = new byte[4096];
                for (int n; (n = g.read(b)) > 0; ) { out.write(b, 0, n); if (out.size() > MOST) return null; }
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IOException | IllegalArgumentException e) { return null; }
    }

    private Cipher cipher(int mode, byte[] nonce, String box) throws GeneralSecurityException {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(mode, new SecretKeySpec(mac("key"), "AES"), new GCMParameterSpec(128, nonce));
        c.updateAAD(box.getBytes(StandardCharsets.UTF_8));
        return c;
    }

    private byte[] mac(String what) {
        try {
            Mac m = Mac.getInstance("HmacSHA256");
            m.init(new SecretKeySpec(secret, "HmacSHA256"));
            return m.doFinal(what.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
    }

    private static byte[] sha(byte[] b) {
        try { return MessageDigest.getInstance("SHA-256").digest(b); }
        catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
    }
}
