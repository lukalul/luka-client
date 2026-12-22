package dev.subframe;

import java.lang.reflect.Method;

/**
 * luka's rank icons and capes in recordings (the luka logo of the other player vanished near the
 * end of a replay, because playback asked luka's service live). While recording, luka's
 * {@code dev.cbui.social.LukaNet.replayCapture} gives the luka users shown, as JSON, when that changes (and every
 * 10 s); they are written as {@link Recorder#REC_LUKA}. A replay hands the snapshot in force at each moment back to
 * luka, which then shows exactly that. Found by class name (no compile link); without luka nothing happens.
 */
final class LukaBridge {
    private static Method capture, apply, end;
    private static boolean resolved, missing;
    private static int applied = -1;

    private LukaBridge() {
    }

    private static boolean ready() {
        if (!resolved) {
            resolved = true;
            try {
                Class<?> c = Class.forName("dev.cbui.social.LukaNet");
                capture = c.getMethod("replayCapture");
                apply = c.getMethod("replayApplyAt", String.class, long.class);
                end = c.getMethod("replayEnd");
            } catch (Throwable notThere) {
                missing = true;
            }
        }
        return !missing;
    }

    /** Recording: a snapshot to write now, or null. */
    static String capture() {
        if (!ready()) {
            return null;
        }
        try {
            return (String) capture.invoke(null);
        } catch (Throwable t) {
            missing = true;
            SubFrameMod.LOG.warn("luka user capture stopped: " + t);
            return null;
        }
    }

    /** Before each replay frame at recording time t (ns): the last snapshot at or before t (the first one before it). */
    static void at(Recording rec, long t) {
        if (!ready() || rec.lukaCount == 0) {
            return;
        }
        int i = 0;
        while (i + 1 < rec.lukaCount && rec.lukaT[i + 1] <= t) {
            i++;
        }
        if (i == applied) {
            return;
        }
        applied = i;
        try {
            apply.invoke(null, rec.lukaData[i], (t - rec.lukaT[i]) / 1_000_000L);
        } catch (Throwable error) {
            missing = true;
            SubFrameMod.LOG.warn("luka user playback stopped: " + error);
        }
    }

    /** The replay closed: luka goes back to its live service. */
    static void end() {
        applied = -1;
        if (!ready()) {
            return;
        }
        try {
            end.invoke(null);
        } catch (Throwable ignored) {
            // nothing to undo
        }
    }
}
