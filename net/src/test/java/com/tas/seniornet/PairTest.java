package com.tas.seniornet;

import static org.junit.Assert.*;
import org.junit.Test;

public class PairTest {
    @Test public void codeSurvivesPasting() {
        for (int i = 0; i < 500; i++) {
            Pair p = Pair.fresh();
            Pair q = Pair.parse("รหัสเชื่อมแอป\n " + p.code().toLowerCase(java.util.Locale.ROOT).replace("-", " - ") + "\nวางในแอป");
            assertNotNull(p.code(), q);
            assertEquals(p.box(true), q.box(true));
        }
    }

    @Test public void wrongLetterIsRefused() {
        String c = Pair.fresh().code();
        for (int i = 4; i < c.length() - 1; i++) if (c.charAt(i) != '-') assertNull(Pair.parse(c.substring(0, i) + (c.charAt(i) == 'A' ? 'B' : 'A') + c.substring(i + 1)));
        assertNull(Pair.parse(""));
        assertNull(Pair.parse(null));
        assertNull(Pair.parse(c.substring(0, c.length() - 3)));
    }

    @Test public void onlyTheRightSecretAndBoxOpen() throws Exception {
        Pair p = Pair.fresh(), x = Pair.fresh();
        String box = p.box(true), s = p.seal(box, "สวัสดี".repeat(300));
        assertEquals("สวัสดี".repeat(300), p.open(box, s));
        assertNull(p.open(p.box(false), s));
        assertNull(x.open(box, s));
        assertNull(p.open(box, "ไม่ใช่"));
        assertNull(p.open(box, s.substring(0, s.length() - 8)));
        assertNotEquals(s, p.seal(box, "สวัสดี".repeat(300)));
        assertNotEquals(p.box(true), p.box(false));
        assertTrue(box.matches("[a-z0-9_]{1,64}"));
    }
}
