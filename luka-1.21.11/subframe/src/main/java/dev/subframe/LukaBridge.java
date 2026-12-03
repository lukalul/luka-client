package dev.subframe;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.lang.reflect.Method;

/**
 * luka in recordings (2026-12-03, owner: luka's replay extras on 1.21.11 too), found by class name (no compile link;
 * without luka nothing is recorded or played):
 * - {@link Recorder#LUKA}: the luka users shown while recording (dev.luka.module.online.LukaNet.replayCapture, JSON),
 *   so a replay shows the same rank icons and capes instead of asking luka's service at playback time;
 * - {@link Recorder#INPUT}: the player's keys and clicks (dev.luka.module.hud.InputTrack.capture), so Keystrokes and
 *   CPS show the recorded player.
 */
final class LukaBridge {
    private static Method capture, apply, end, inCapture, inReplay, inEnd;
    private static boolean resolved, missingNet, missingInput;

    private LukaBridge() {
    }

    private static void resolve() {
        if (resolved) {
            return;
        }
        resolved = true;
        try {
            Class<?> c = Class.forName("dev.luka.module.online.LukaNet");
            capture = c.getMethod("replayCapture");
            apply = c.getMethod("replayApply", String.class);
            end = c.getMethod("replayEnd");
        } catch (Throwable notThere) {
            missingNet = true;
        }
        try {
            Class<?> c = Class.forName("dev.luka.module.hud.InputTrack");
            inCapture = c.getMethod("capture");
            inReplay = c.getMethod("replay", int[].class);
            inEnd = c.getMethod("replayEnd");
        } catch (Throwable notThere) {
            missingInput = true;
        }
    }

    /** Recording: the luka users snapshot to write now, or null. */
    static String captureUsers() {
        resolve();
        if (missingNet) {
            return null;
        }
        try {
            return (String) capture.invoke(null);
        } catch (Throwable t) {
            missingNet = true;
            SubFrameMod.LOG.warn("luka user capture stopped: " + t);
            return null;
        }
    }

    /** Recording: the input change to write now, or null. */
    static int[] captureInput() {
        resolve();
        if (missingInput) {
            return null;
        }
        try {
            return (int[]) inCapture.invoke(null);
        } catch (Throwable t) {
            missingInput = true;
            SubFrameMod.LOG.warn("luka input capture stopped: " + t);
            return null;
        }
    }

    /** Playback of one LUKA record. */
    static void applyUsers(byte[] data) {
        resolve();
        if (missingNet) {
            return;
        }
        try {
            apply.invoke(null, new DataInputStream(new ByteArrayInputStream(data)).readUTF());
        } catch (Throwable t) {
            missingNet = true;
            SubFrameMod.LOG.warn("luka user playback stopped: " + t);
        }
    }

    /** Playback of one INPUT record. */
    static void applyInput(byte[] data) {
        resolve();
        if (missingInput) {
            return;
        }
        try {
            DataInputStream d = new DataInputStream(new ByteArrayInputStream(data));
            int[] v = new int[Math.max(0, Math.min(64, d.readShort()))];
            for (int i = 0; i < v.length; i++) {
                v[i] = d.readInt();
            }
            inReplay.invoke(null, (Object) v);
        } catch (Throwable t) {
            missingInput = true;
            SubFrameMod.LOG.warn("luka input playback stopped: " + t);
        }
    }

    /** The replay starts over (joins again): recorded input starts from nothing. */
    static void restart() {
        resolve();
        try {
            if (!missingInput) {
                inEnd.invoke(null);
            }
        } catch (Throwable ignored) {
            // nothing to undo
        }
    }

    /** The replay closed: luka goes back to the live service and live input. */
    static void end() {
        restart();
        try {
            if (!missingNet) {
                end.invoke(null);
            }
        } catch (Throwable ignored) {
            // nothing to undo
        }
    }
}
