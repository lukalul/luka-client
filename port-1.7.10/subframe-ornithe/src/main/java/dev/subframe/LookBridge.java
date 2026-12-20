package dev.subframe;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * luka's Freelook in recordings: the camera the player looked around with ({@code LookAroundModule.replayCapture}) is saved
 * in the tick state and handed back while a replay plays ({@code LookAroundModule.replayLook}), so the camera turns as it
 * did. Found by class name (no compile link); without luka nothing is recorded.
 */
final class LookBridge {
    private static Method capture;
    private static Field look;
    private static boolean resolved, missing;

    private LookBridge() {
    }

    private static boolean ready() {
        if (!resolved) {
            resolved = true;
            try {
                Class<?> c = Class.forName("dev.cbui.feature.lookaround.LookAroundModule");
                capture = c.getMethod("replayCapture");
                look = c.getField("replayLook");
            } catch (Throwable notThere) {
                missing = true;
            }
        }
        return !missing;
    }

    /** {yaw, pitch, orbit scale} while the player looks around, else null (recording). */
    static float[] capture() {
        if (!ready()) {
            return null;
        }
        try {
            return (float[]) capture.invoke(null);
        } catch (Throwable t) {
            missing = true;
            SubFrameMod.LOG.warn("luka freelook capture stopped: " + t);
            return null;
        }
    }

    /** {previous yaw, previous pitch, yaw, pitch, orbit scale} for this replay tick, or null: the camera is the player's own. */
    static void play(float[] value) {
        if (!ready()) {
            return;
        }
        try {
            look.set(null, value);
        } catch (Throwable t) {
            missing = true;
        }
    }
}
