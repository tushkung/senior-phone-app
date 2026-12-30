package com.tas.seniorphone;

/** Pure phone number helpers (no Android classes, so they can be unit tested). */
final class PhoneNum {
    private PhoneNum() {}

    /** Thai numbers become 0xxxxxxxxx. Returns "" when nothing usable is left. */
    static String normalize(String raw) {
        if (raw == null) return "";
        StringBuilder b = new StringBuilder();
        for (char c : raw.trim().toCharArray()) {
            if (c >= '0' && c <= '9') b.append(c);
            else if (c == '+' && b.length() == 0) b.append(c);
            else if (c == ' ' || c == '-' || c == '(' || c == ')' || c == '.') continue;
            else return "";
        }
        String s = b.toString();
        if (s.startsWith("+66")) s = "0" + strip0(s.substring(3));
        else if (s.startsWith("0066")) s = "0" + strip0(s.substring(4));
        return s.equals("+") ? "" : s;
    }

    private static String strip0(String s) { return s.startsWith("0") ? s.substring(1) : s; }

    /** A family member's number: 9-10 digit Thai number, or an international one. */
    static boolean validPersonal(String raw) {
        String s = normalize(raw);
        return s.matches("0[1-9]\\d{7,8}") || s.matches("\\+[1-9]\\d{7,14}");
    }

    static boolean same(String a, String b) {
        String x = normalize(a);
        return !x.isEmpty() && x.equals(normalize(b));
    }
}
