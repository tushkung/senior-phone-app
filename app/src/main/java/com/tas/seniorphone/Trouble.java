package com.tas.seniorphone;

import android.content.Context;
import com.tas.seniornet.Calls;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Tells one person of the family, on their own phone, what is wrong here. The elder hears nothing about it.
 * What can not be sent now waits in storage and goes out when the internet is back.
 */
final class Trouble {
    private Trouble() {}
    private static final int KEEP = 20;
    private static boolean sending;

    /** Who gets the messages: the chosen one, or else the first who is linked. -1: nobody. */
    static int to(Context c) {
        int m = Store.get(c).p.getInt("main", 0);
        if (NetLink.linked(c, m)) return m;
        for (int i = 0; i < Store.PEOPLE; i++) if (NetLink.linked(c, i)) return i;
        return -1;
    }

    /** The same words again only after some hours. */
    static void tell(Context c, String text, int hours) {
        if (to(c) < 0) return;
        android.content.SharedPreferences p = Store.get(c).p;
        long now = System.currentTimeMillis(), last = p.getLong("told " + text.hashCode(), 0);
        if (now >= last && now - last < hours * 3_600_000L) return;
        StringBuilder b = new StringBuilder();
        String[] old = p.getString("troubles", "").split("\n");
        for (int i = Math.max(0, old.length - KEEP + 1); i < old.length; i++) if (!old[i].isEmpty()) b.append(old[i]).append('\n');
        b.append(now).append('|').append(text.replace('\n', ' '));
        p.edit().putString("troubles", b.toString()).putLong("told " + text.hashCode(), now).commit();
        Diary.add("trouble noted");
        send(c);
    }

    /** One after the other; a message leaves the list only when the server has it. */
    static void send(Context c) {
        int who = to(c);
        String all = Store.get(c).p.getString("troubles", "");
        if (sending || who < 0 || all.isEmpty() || Calls.get() == null || !Calls.get().online()) return;
        String line = all.split("\n")[0];
        int cut = line.indexOf('|');
        try {
            JSONObject j = new JSONObject().put("when", Long.parseLong(line.substring(0, cut))).put("text", line.substring(cut + 1));
            sending = true;
            Calls.get().tell(who, j, ok -> {
                sending = false;
                if (!ok) return; // tried again at the next look
                String now = Store.get(c).p.getString("troubles", "");
                if (now.startsWith(line)) Store.get(c).p.edit().putString("troubles", now.length() > line.length() ? now.substring(line.length() + 1) : "").commit();
                Diary.add("trouble sent");
                send(c);
            });
        } catch (JSONException | RuntimeException e) { sending = false; Store.get(c).p.edit().remove("troubles").apply(); }
    }

    /** Every quarter of an hour: does the phone still have what it needs? */
    static void look(Context c) {
        App.look();
        if (to(c) < 0) return;
        for (String s : CareActivity.problems(c)) tell(c, "เครื่องคุณพ่อ: " + s, 12);
        if (!Voice.ready()) { tell(c, "เครื่องคุณพ่อพูดภาษาไทยไม่ได้ มีแต่เสียงติ๊ง", 24); if (!CallHub.busy() && !ReminderService.active()) Voice.check(null); }
        send(c);
    }
}
