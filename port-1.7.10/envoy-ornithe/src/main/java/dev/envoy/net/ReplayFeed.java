package dev.envoy.net;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.Gson;

import dev.envoy.module.waypoint.LocalWaypoints;
import dev.envoy.module.waypoint.WaypointState;

/**
 * What a replay gives back to Envoy: the server's Apollo messages, the player's own waypoints and the clock they are
 * read against. A replay hands the recorded packets straight to the game, so none of them pass the place where Envoy
 * takes its messages from the connection. Used by the replay mod through reflection; names and signatures are fixed.
 */
public final class ReplayFeed {
    /** Any fixed start: recorded times count from here, so they never mix with zero ("no time"). */
    private static final long BASE_NANOS = 1000000000000000L;
    private static final Gson JSON = new Gson();

    private static volatile boolean active;
    private static volatile long nanos;
    private static volatile List<WaypointState.Waypoint> own = new ArrayList<WaypointState.Waypoint>();
    /** Run each time the last server's state is dropped, on the thread that drops it: the recorder writes that down. */
    public static volatile Runnable onForget;

    private static List<WaypointState.Waypoint> captured;
    private static String capturedText = "";

    private ReplayFeed() { }

    public static boolean active() { return active; }

    /** Now, for everything Envoy shows: the recording's own time in a replay. */
    public static long millis() { return active ? nanos / 1000000L : System.currentTimeMillis(); }

    public static long nanos() { return active ? nanos : System.nanoTime(); }

    public static void begin() {
        active = true;
        own = new ArrayList<WaypointState.Waypoint>();
        forget();
    }

    public static void end() {
        if (!active) return;
        forget();
        active = false;
        own = new ArrayList<WaypointState.Waypoint>();
    }

    public static void clock(long recordedNanos) { nanos = BASE_NANOS + recordedNanos; }

    public static void forget() {
        ApolloNetwork.forgetShown();
        WaypointState.currentWorld = null;
    }

    /** One recorded message. {@code late}: from before the moment jumped to, so nothing that only flashes up is shown. */
    public static void apollo(byte[] payload, boolean late) {
        if (active) ApolloNetwork.getInstance().replay(payload, late);
    }

    /** The player's own visible waypoints as text; the same string object while they stay the same. */
    public static String ownWaypoints() {
        List<WaypointState.Waypoint> now = LocalWaypoints.shown();
        if (now == captured) return capturedText;
        captured = now;
        List<Object[]> rows = new ArrayList<Object[]>();
        for (WaypointState.Waypoint point : now) {
            if (rows.size() == 200) break;
            rows.add(new Object[] { point.name, point.x, point.y, point.z, point.colorArgb });
        }
        String text = JSON.toJson(rows);
        if (!text.equals(capturedText)) capturedText = text;
        return capturedText;
    }

    public static void ownWaypoints(String text) {
        List<WaypointState.Waypoint> made = new ArrayList<WaypointState.Waypoint>();
        Object[][] rows = JSON.fromJson(text, Object[][].class);
        if (rows != null) for (Object[] row : rows) {
            made.add(LocalWaypoints.drawn(String.valueOf(row[0]), number(row[1]), number(row[2]), number(row[3]), number(row[4])));
        }
        own = made;
    }

    private static int number(Object value) { return (int) ((Number) value).longValue(); }

    public static List<WaypointState.Waypoint> own() { return own; }
}
