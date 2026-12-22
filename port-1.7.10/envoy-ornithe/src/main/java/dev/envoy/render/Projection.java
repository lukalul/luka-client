package dev.envoy.render;

import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import net.minecraft.client.gui.ScaledResolution;
import dev.envoy.mixins.ActiveRenderInfoAccessor;
import org.lwjgl.BufferUtils;
import org.lwjgl.util.glu.GLU;

public final class Projection {
    public static final FloatBuffer MODELVIEW = BufferUtils.createFloatBuffer(16);
    public static final FloatBuffer PROJECTION = BufferUtils.createFloatBuffer(16);
    public static final IntBuffer VIEWPORT = BufferUtils.createIntBuffer(16);
    private static final FloatBuffer WINDOW_POINT = BufferUtils.createFloatBuffer(3);
    private static boolean current;

    private Projection() { }
    public static void newFrame() { current = false; }

    /** The camera the game noted for this frame: asking the driver again would make the game wait for it. */
    public static void ensure() {
        if (current) return;
        copy(ActiveRenderInfoAccessor.envoy$modelview(), MODELVIEW);
        copy(ActiveRenderInfoAccessor.envoy$projection(), PROJECTION);
        for (int i = 0; i < 4; i++) VIEWPORT.put(i, ActiveRenderInfoAccessor.envoy$viewport().get(i));
        current = true;
    }

    public static double[] toScreen(double x, double y, double z, ScaledResolution resolution) {
        ensure();
        return projectPoint((float) x, (float) y, (float) z, resolution);
    }

    private static double[] projectPoint(float x, float y, float z, ScaledResolution resolution) {
        WINDOW_POINT.clear();
        if (!GLU.gluProject(x, y, z, MODELVIEW, PROJECTION, VIEWPORT, WINDOW_POINT)) return null;
        float depth = WINDOW_POINT.get(2);
        if (depth < 0F || depth > 1F) return null;
        double horizontal = WINDOW_POINT.get(0) * resolution.getScaledWidth() / VIEWPORT.get(2);
        double vertical = WINDOW_POINT.get(1) * resolution.getScaledHeight() / VIEWPORT.get(3);
        return new double[] { horizontal, resolution.getScaledHeight() - vertical };
    }

    private static void copy(FloatBuffer from, FloatBuffer to) {
        for (int i = 0; i < 16; i++) to.put(i, from.get(i));
    }
}
