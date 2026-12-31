package com.tas.seniornet;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * One call at a time over the internet, for both apps. Main thread only.
 * The order: call (with offer) → ring → answer (with answer) → sound; bye ends it from either side.
 */
public final class Calls {
    public enum State { IDLE, CALLING, RINGING_THERE, RINGING_HERE, CONNECTING, TALKING }
    /** Why it ended. OFFLINE, NO_ANSWER and FAILED are the ones where a SIM call makes sense. */
    public enum End { DONE, REFUSED, BUSY, MISSED, OFFLINE, NO_ANSWER, FAILED }
    public interface Listener {
        void changed(int peer, State s);
        void ended(int peer, End why, boolean incoming);
        /** The other phone told how it is, for example its battery. */
        default void news(int peer, JSONObject j) {}
        /** Something went wrong over there. */
        default void note(int peer, JSONObject j) {}
        default void online(boolean on) {}
    }
    /** Answers "how are you" on the elder's phone. Null: say nothing. */
    public interface Status { JSONObject now(int peer); }

    private static final long OLD = 20_000;
    private static final int NO_RING = 14_000, ARRIVE = 12_000 /* a call that arrives later never rings, for by then the caller goes on by SIM */, NO_ANSWER = 35_000, NO_SOUND = 20_000;
    private static Calls me;
    private final Context c;
    private final boolean elder;
    private final Listener out;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Mailbox mail;
    private final Map<Integer, Pair> peers = new LinkedHashMap<>();
    /** Between two family phones, the one that made the code takes the place of the elder's phone. */
    private java.util.Set<Integer> hosts = java.util.Collections.emptySet();
    private final ArrayDeque<String> seen = new ArrayDeque<>();
    private String server;
    public Status status;

    private State state = State.IDLE;
    private int peer = -1;
    private volatile String id = ""; // of the call; read by the sender too
    private String offer, asked = "";
    private boolean incoming;
    private Talk talk;
    private final Runnable tooLong = this::tooLong;

    public static Calls start(Context c, boolean elder, String server, Listener l) {
        if (me == null) me = new Calls(c, elder, server, l);
        return me;
    }
    public static Calls get() { return me; }

    private Calls(Context c, boolean elder, String server, Listener l) {
        this.c = c.getApplicationContext();
        this.elder = elder;
        this.server = server;
        out = l;
        mail = new Mailbox(this.c, server, new Mailbox.Reader() {
            @Override public void mail(String box, String text) { read(box, text); }
            @Override public void online(boolean on) { out.online(on); }
        });
    }

    /** The links as they are now. A call with somebody who was removed ends. */
    public void peers(String server, Map<Integer, Pair> now) { peers(server, now, java.util.Collections.emptySet()); }
    public void peers(String server, Map<Integer, Pair> now, java.util.Set<Integer> hosts) {
        this.server = server;
        this.hosts = hosts;
        if (state != State.IDLE && !now.containsKey(peer)) end();
        peers.clear();
        peers.putAll(now);
        StringBuilder b = new StringBuilder();
        for (Map.Entry<Integer, Pair> e : peers.entrySet()) b.append(b.length() == 0 ? "" : ",").append(e.getValue().box(first(e.getKey())));
        mail.listen(server, b.toString());
    }

    private boolean first(int i) { return elder || hosts.contains(i); }
    public boolean linked(int i) { return peers.containsKey(i); }
    public boolean online() { return mail.online(); }
    public void check() { mail.check(); }
    public State state() { return state; }
    /** Which call it is now; "" for none. */
    public String id() { return id; }
    public int peer() { return peer; }
    public boolean incoming() { return incoming; }

    /** The name of the new call, or null when there can be none now. How it goes on is always told to the listener. */
    public String call(int i) {
        if (state != State.IDLE || !peers.containsKey(i)) return null;
        begin(i, UUID.randomUUID().toString(), false);
        set(State.CALLING, NO_RING);
        String mine = id;
        if (open()) talk.offer();
        return mine;
    }

    public void answer() {
        if (state != State.RINGING_HERE) return;
        set(State.CONNECTING, NO_SOUND);
        if (open()) talk.answer(offer);
    }

    /** Hang up, refuse, or give up; whatever fits the moment. */
    public void end() {
        if (state == State.IDLE) return;
        post(peer, state == State.RINGING_HERE ? "no" : "bye", id, null);
        finish(state == State.RINGING_HERE ? End.REFUSED : End.DONE);
    }

    public void mute(boolean m) { if (talk != null) talk.mute(m); }
    public void hold(boolean on) { if (talk != null) talk.hold(on); }

    /** A message that is not about a call. done: whether the server has it. */
    public void tell(int i, JSONObject j, java.util.function.Consumer<Boolean> done) {
        if (!peers.containsKey(i)) { done.accept(false); return; }
        post(i, "note", UUID.randomUUID().toString(), j, null, done);
    }

    /** Asks the other phone how it is. */
    public void ask(int i) { if (peers.containsKey(i)) post(i, "how", asked = UUID.randomUUID().toString(), null); }

    private long madeAt;
    private void begin(int i, String id, boolean in) {
        madeAt = mail.now(); // counted from the press, not from when the offer was ready
        peer = i;
        this.id = id;
        incoming = in;
        offer = null;
    }

    private void set(State s, int limit) {
        state = s;
        h.removeCallbacks(tooLong);
        if (limit > 0) h.postDelayed(tooLong, limit);
        out.changed(peer, s);
    }

    private void tooLong() {
        End why = state == State.CALLING ? End.OFFLINE : state == State.RINGING_THERE ? End.NO_ANSWER : state == State.RINGING_HERE ? End.MISSED : End.FAILED;
        if (state != State.RINGING_HERE) post(peer, why == End.FAILED ? "fail" : "bye", id, null);
        finish(why);
    }

    private void finish(End why) {
        if (state == State.IDLE) return;
        h.removeCallbacks(tooLong);
        int was = peer;
        boolean in = incoming;
        Talk t = talk;
        talk = null;
        state = State.IDLE;
        peer = -1;
        id = "";
        offer = null;
        if (t != null) t.close();
        out.ended(was, why, in);
    }

    private boolean open() {
        String mine = id;
        try {
            talk = new Talk(c, new Talk.Events() {
                @Override public void description(String sdp) {
                    if (!mine.equals(id)) return;
                    post(peer, incoming ? "answer" : "call", mine, sdp);
                }
                @Override public void connected() { if (mine.equals(id) && state == State.CONNECTING) set(State.TALKING, 0); }
                @Override public void lost() {
                    if (!mine.equals(id)) return;
                    post(peer, state == State.TALKING ? "bye" : "fail", mine, null);
                    finish(state == State.TALKING ? End.DONE : End.FAILED);
                }
            });
            return true;
        } catch (RuntimeException | UnsatisfiedLinkError e) { h.post(() -> { if (mine.equals(id)) finish(End.FAILED); }); return false; }
    }

    private void post(int to, String kind, String id, JSONObject more, String sdp) { post(to, kind, id, more, sdp, null); }
    private void post(int to, String kind, String id, JSONObject more, String sdp, java.util.function.Consumer<Boolean> done) {
        Pair p = peers.get(to);
        if (p == null) return;
        try {
            JSONObject j = more == null ? new JSONObject() : more;
            j.put("t", kind).put("id", id).put("at", kind.equals("call") ? madeAt : mail.now());
            if (sdp != null) j.put("sdp", sdp);
            String box = p.box(!first(to));
            mail.send(box, p.seal(box, j.toString()), () -> !kind.equals("call") || id.equals(this.id), ok -> {
                if (done != null) done.accept(ok);
                if (!ok && id.equals(this.id) && state == State.CALLING) finish(End.OFFLINE);
            });
        } catch (JSONException | java.security.GeneralSecurityException | java.io.IOException e) { if (done != null) done.accept(false); if (id.equals(this.id)) finish(End.FAILED); }
    }
    private void post(int to, String kind, String id, String sdp) { post(to, kind, id, null, sdp); }

    private void read(String box, String text) {
        for (Map.Entry<Integer, Pair> e : peers.entrySet()) {
            if (!e.getValue().box(first(e.getKey())).equals(box)) continue;
            String s = e.getValue().open(box, text);
            if (s == null) return;
            try { take(e.getKey(), new JSONObject(s)); } catch (JSONException x) { /* not ours */ }
            return;
        }
    }

    private void take(int from, JSONObject j) throws JSONException {
        long at = j.optLong("at"), age = at == 0 || mail.now() == 0 ? 0 : mail.now() - at; // locked inside the message, so an old one can not be sent again
        String kind = j.getString("t"), call = j.getString("id");
        boolean current = state != State.IDLE && from == peer && call.equals(id);
        switch (kind) {
            case "call":
                if (at == 0 || mail.now() == 0 || age > ARRIVE || seen.contains(call)) return; // an old call, or the same one again after a reconnect
                seen.addLast(call);
                if (seen.size() > 50) seen.removeFirst();
                boolean both = state != State.IDLE && from == peer && !incoming && state.ordinal() <= State.RINGING_THERE.ordinal();
                if (both && first(from)) return; // both pressed at once: the elder's call goes on
                if (both) {
                    Talk t = talk;
                    talk = null;
                    if (t != null) t.close();
                    begin(from, call, true);
                    offer = j.getString("sdp");
                    set(State.CONNECTING, NO_SOUND);
                    if (open()) talk.answer(offer);
                    return;
                }
                if (state != State.IDLE || !free(from)) { post(from, "busy", call, null); return; }
                begin(from, call, true);
                offer = j.getString("sdp");
                post(from, "ring", call, null);
                set(State.RINGING_HERE, NO_ANSWER + 5_000);
                break;
            case "ring": if (current && state == State.CALLING) set(State.RINGING_THERE, NO_ANSWER); break;
            case "answer":
                if (!current || incoming || state != State.CALLING && state != State.RINGING_THERE) return;
                set(State.CONNECTING, NO_SOUND);
                talk.answered(j.getString("sdp"));
                break;
            case "busy": if (current && !incoming) finish(End.BUSY); break;
            case "no": if (current && !incoming) finish(End.REFUSED); break;
            case "fail": if (current) finish(state == State.RINGING_HERE ? End.MISSED : End.FAILED); break;
            case "bye": if (current) finish(state == State.RINGING_HERE ? End.MISSED : End.DONE); break;
            case "how":
                JSONObject n = age > OLD || status == null ? null : status.now(from);
                if (n != null) post(from, "fine", call, n, null);
                break;
            case "note":
                if (seen.contains(call)) return;
                seen.addLast(call);
                out.note(from, j);
                break;
            case "fine": if (call.equals(asked) && age <= OLD) out.news(from, j); break;
            default:
        }
    }

    /** False while the phone is in a SIM call. */
    public java.util.function.IntPredicate ready = i -> true;
    private boolean free(int from) { return ready.test(from); }
}
