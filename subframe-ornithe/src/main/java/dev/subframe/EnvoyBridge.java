package dev.subframe;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * What a server shows through luka (waypoints, team view, name tags, cooldowns, holograms, borders) and the player's own
 * waypoints, in recordings. The server's part arrives as plugin messages, which are in the recorded packets, but playback
 * gives packets to the game directly and Envoy reads them on the connection: they are handed over here, on the
 * recording's clock. Two things only the client knows are written into the packets as messages of their own, which the
 * game and older versions ignore: the moment the last server's state was dropped, and the player's own waypoints.
 * Found by class name (no compile link); without Envoy nothing happens.
 */
final class EnvoyBridge {
    static final String FORGET = "subframe|srv", OWN = "subframe|wp";
    private static final String APOLLO = "lunar:apollo";
    /** Bytes between the channel name and the data of a custom payload. */
    private static final int LENGTH_BYTES = 0;
    /** Envoy keeps a team mate's last position this long, so that much of the team's past is played on a jump. */
    private static final long TEAM_PAST = 4_000_000_000L;
    /** More brand messages than this: a server that sends its name all the time, not moves to other servers. */
    private static final int MOVES = 12;

    private static Method begin, end, clock, forget, apollo, own, capture;
    private static java.lang.reflect.Field onForget;
    private static boolean resolved, missing;

    private enum Kind { FORGET, OWN, WORLD, TEAM, OTHER }

    private static final class Message {
        long t;
        Kind kind;
        byte[] data;
    }

    private static Recording read;
    private static final List<Message> messages = new ArrayList<Message>();
    private static int next;
    private static long at = Long.MIN_VALUE;
    private static boolean playing;

    private EnvoyBridge() {
    }

    private static boolean ready() {
        if (!resolved) {
            resolved = true;
            try {
                Class<?> c = Class.forName("dev.envoy.net.ReplayFeed");
                begin = c.getMethod("begin");
                end = c.getMethod("end");
                clock = c.getMethod("clock", long.class);
                forget = c.getMethod("forget");
                apollo = c.getMethod("apollo", byte[].class, boolean.class);
                own = c.getMethod("ownWaypoints", String.class);
                capture = c.getMethod("ownWaypoints");
                onForget = c.getField("onForget");
            } catch (Throwable notThere) {
                missing = true;
            }
        }
        return !missing;
    }

    // ---- recording

    /** From now on {@code run} is called whenever the last server's state is dropped (null: no more). */
    static void whenForgotten(Runnable run) {
        if (!ready()) {
            return;
        }
        try {
            onForget.set(null, run);
        } catch (Throwable t) {
            stop(t);
        }
    }

    /** The player's own waypoints here as text (the same object while nothing changed), or null. */
    static String ownWaypoints() {
        if (!ready()) {
            return null;
        }
        try {
            return (String) capture.invoke(null);
        } catch (Throwable t) {
            stop(t);
            return null;
        }
    }

    // ---- playback

    /** Before each replay frame at recording time t (ns): everything the client had been told by then. */
    static void at(Recording rec, long t) {
        if (!ready()) {
            return;
        }
        try {
            if (read != rec) {
                read(rec);
            }
            if (!playing || t < at) {
                playing = true;
                next = 0;
                clock.invoke(null, t);
                begin.invoke(null);
            }
            at = t;
            int to = next;
            while (to < messages.size() && messages.get(to).t <= t) {
                to++;
            }
            if (to > next) {
                feed(next, to, t);
                next = to;
            }
            clock.invoke(null, t);
        } catch (Throwable error) {
            stop(error);
        }
    }

    private static void feed(int from, int to, long t) throws Exception {
        // a jump: of what came before the last move to another server only what outlives it counts
        int start = from, lastOwn = -1, lastWorld = -1;
        for (int i = from; i < to; i++) {
            Kind kind = messages.get(i).kind;
            if (kind == Kind.FORGET) {
                start = i;
            } else if (kind == Kind.OWN) {
                lastOwn = i;
            } else if (kind == Kind.WORLD) {
                lastWorld = i;
            }
        }
        for (int i = from; i < to; i++) {
            Message m = messages.get(i);
            if (i < start && i != lastWorld || m.kind == Kind.OWN || m.kind == Kind.TEAM && m.t < t - TEAM_PAST && moreTeam(i, to)) {
                continue;
            }
            clock.invoke(null, m.t);
            if (m.kind == Kind.FORGET) {
                forget.invoke(null);
                if (lastWorld >= 0 && lastWorld < i) {
                    apollo.invoke(null, messages.get(lastWorld).data, true);
                }
            } else {
                apollo.invoke(null, m.data, t - m.t > 1_000_000_000L);
            }
        }
        if (lastOwn >= 0) {
            own.invoke(null, new String(messages.get(lastOwn).data, "UTF-8"));
        }
    }

    private static boolean moreTeam(int i, int to) {
        for (int j = i + 1; j < to; j++) {
            if (messages.get(j).kind == Kind.TEAM) {
                return true;
            }
        }
        return false;
    }

    /** Picks the messages out of the recorded packets. */
    private static void read(Recording rec) throws Exception {
        read = rec;
        messages.clear();
        next = 0;
        playing = false;
        boolean marked = false;
        int brands = 0;
        for (Recording.Pkt p : rec.packets) {
            if (p.id == 0x3F) {
                String channel = Replay.markerChannel(p.data);
                if (FORGET.equals(channel)) {
                    marked = true;
                } else if ("MC|Brand".equals(channel)) {
                    brands++;
                }
            }
        }
        boolean named = false;
        for (Recording.Pkt p : rec.packets) {
            if (p.id == 0x01) {
                add(p.t, Kind.FORGET, null);
                named = false;
                continue;
            }
            if (p.id != 0x3F) {
                continue;
            }
            String channel = Replay.markerChannel(p.data);
            if (FORGET.equals(channel)) {
                add(p.t, Kind.FORGET, null);
            } else if (OWN.equals(channel)) {
                add(p.t, Kind.OWN, body(p.data, channel));
            } else if (APOLLO.equals(channel)) {
                byte[] data = body(p.data, channel);
                String type = new String(data, 0, Math.min(data.length, 96), "ISO-8859-1");
                add(p.t, type.contains("UpdateTeamMembers") ? Kind.TEAM : type.contains("UpdatePlayerWorld") ? Kind.WORLD : Kind.OTHER, data);
            } else if ("MC|Brand".equals(channel) && !marked && brands <= MOVES) {
                // recordings from before the marks: a server tells its name once, when the player gets there
                if (named) {
                    add(p.t, Kind.FORGET, null);
                }
                named = true;
            }
        }
        if (!messages.isEmpty()) {
            SubFrameMod.LOG.info("[server features] " + messages.size() + " messages in the recording" + (marked ? "" : ", no marks for server changes"));
        }
    }

    private static void add(long t, Kind kind, byte[] data) {
        Message m = new Message();
        m.t = t;
        m.kind = kind;
        m.data = data;
        messages.add(m);
    }

    /** The data after the channel name (its length takes one byte: all names here are short ASCII). */
    private static byte[] body(byte[] packet, String channel) {
        int from = Math.min(packet.length, 1 + channel.length() + LENGTH_BYTES);
        return java.util.Arrays.copyOfRange(packet, from, packet.length);
    }

    /** The replay closed: Envoy goes back to the connection and the real clock. */
    static void end() {
        read = null;
        messages.clear();
        next = 0;
        at = Long.MIN_VALUE;
        if (!playing || !ready()) {
            return;
        }
        playing = false;
        try {
            end.invoke(null);
        } catch (Throwable t) {
            stop(t);
        }
    }

    private static void stop(Throwable t) {
        missing = true;
        SubFrameMod.LOG.warn("Server features in replays stopped: " + (t.getCause() != null ? t.getCause() : t));
        try {
            end.invoke(null);
        } catch (Throwable ignored) {
            // nothing to undo
        }
    }
}
