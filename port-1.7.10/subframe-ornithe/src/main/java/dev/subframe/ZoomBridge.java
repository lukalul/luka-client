package dev.subframe;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * luka's Zoom in recordings: how far the player was zoomed in ({@code ZoomModule.replayCapture}) is saved in the tick state
 * and handed back while a replay plays ({@code ZoomModule.replayZoom}). Found by class name (no compile link); without luka
 * nothing is recorded.
 */
final class ZoomBridge {
    private static Method capture;
    private static Field zoom;
    private static boolean resolved, missing;

    private ZoomBridge() {
    }

    private static boolean ready() {
        if (!resolved) {
            resolved = true;
            try {
                Class<?> c = Class.forName("dev.cbui.feature.zoom.ZoomModule");
                capture = c.getMethod("replayCapture");
                zoom = c.getField("replayZoom");
            } catch (Throwable notThere) {
                missing = true;
            }
        }
        return !missing;
    }

    /** {magnification at the start of the tick, at its end, flags} while zoomed, else null (recording). */
    static float[] capture() {
        if (!ready()) {
            return null;
        }
        try {
            return (float[]) capture.invoke(null);
        } catch (Throwable t) {
            missing = true;
            SubFrameMod.LOG.warn("luka zoom capture stopped: " + t);
            return null;
        }
    }

    /** What {@link #capture} gave for this replay tick, or null: no recorded zoom. */
    static void play(float[] value) {
        if (!ready()) {
            return;
        }
        try {
            zoom.set(null, value);
        } catch (Throwable t) {
            missing = true;
        }
    }
}
