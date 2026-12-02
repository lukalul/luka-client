package dev.subframe;

import java.lang.reflect.Method;

/**
 * luka's HUD input in recordings (2026-12-02, owner: everything luka added must work in replays, CPS and mouse movement
 * included): keys held, clicks, mouse movement and the block being broken, as luka's {@code dev.cbui.input.InputTrack}
 * keeps them. Recorded next to the frames as {@link Recorder#REC_INPUT}; played back in order on the replay's clock.
 * Found by class name (no compile link); without luka nothing is recorded or played.
 */
final class InputBridge {
    private static Method capture, replay, clock, reset, end;
    private static boolean resolved, missing;
    private static int next;
    private static long lastT = Long.MIN_VALUE;

    private InputBridge() {
    }

    private static boolean ready() {
        if (!resolved) {
            resolved = true;
            try {
                Class<?> c = Class.forName("dev.cbui.input.InputTrack");
                capture = c.getMethod("capture", long.class);
                replay = c.getMethod("replay", int[].class);
                clock = c.getMethod("replayClock", long.class);
                reset = c.getMethod("replayReset");
                end = c.getMethod("replayEnd");
            } catch (Throwable notThere) {
                missing = true;
            }
        }
        return !missing;
    }

    /** What changed since the last frame, or null (recording). */
    static int[] capture(long nowNs) {
        if (!ready()) {
            return null;
        }
        try {
            return (int[]) capture.invoke(null, nowNs);
        } catch (Throwable t) {
            missing = true;
            SubFrameMod.LOG.warn("luka input capture stopped: " + t);
            return null;
        }
    }

    /** Before each replay frame at recording time t (ns): every entry up to t, in order. */
    static void at(Recording rec, long t) {
        if (!ready() || rec.inputCount == 0 && lastT == Long.MIN_VALUE) {
            return;
        }
        try {
            if (t < lastT) {
                next = 0;
                reset.invoke(null);
            }
            lastT = t;
            clock.invoke(null, t / 1_000_000L);
            while (next < rec.inputCount && rec.inputT[next] <= t) {
                replay.invoke(null, (Object) rec.inputData[next]);
                next++;
            }
        } catch (Throwable error) {
            missing = true;
            SubFrameMod.LOG.warn("luka input playback stopped: " + error);
        }
    }

    /** The replay closed. */
    static void end() {
        next = 0;
        lastT = Long.MIN_VALUE;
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
