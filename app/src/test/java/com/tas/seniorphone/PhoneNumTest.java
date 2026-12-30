package com.tas.seniorphone;

import static org.junit.Assert.*;
import org.junit.Test;

public class PhoneNumTest {
    @Test public void normalizesThaiForms() {
        for (String s : new String[]{"0800000001", "080-000-0001", "+66800000001", "+66 80 000 0001", "0066800000001", "+660800000001"})
            assertEquals(s, "0800000001", PhoneNum.normalize(s));
    }
    @Test public void neverMatchesByTailOrEmpty() {
        assertFalse(PhoneNum.same("0800000001", "0900000001"));
        assertFalse(PhoneNum.same("0800000001", "00000001"));
        assertFalse(PhoneNum.same("", ""));
        assertFalse(PhoneNum.same(null, null));
        assertTrue(PhoneNum.same("+66800000001", "080 000 0001"));
    }
    @Test public void rejectsEmergencyAndServiceCodes() {
        for (String s : new String[]{"1669", "191", "*123#", "0800000001,1", "", null, "abc", "+66"})
            assertFalse(String.valueOf(s), PhoneNum.validPersonal(s));
        assertTrue(PhoneNum.validPersonal("0800000001"));
        assertTrue(PhoneNum.validPersonal("045000001"));
        assertTrue(PhoneNum.validPersonal("+81312345678"));
    }
}
