package dev.luka.perf;

import com.mojang.blaze3d.systems.RenderSystem;
import java.util.Arrays;
import java.util.concurrent.locks.LockSupport;
import org.lwjgl.glfw.GLFW;

/**
 * Precise frame cap (luka 1.21.11, 2026-12-03; luka's own code from the behaviour notes).
 *
 * <p>Vanilla's cap ({@code RenderSystem.limitDisplayFPS}) waits in {@code glfwWaitEventsTimeout} until "last frame's end +
 * one period" and then takes the moment it woke as the new start: every oversleep is added to the next period, so the
 * average lands under the cap and each frame's length depends on how late the wait woke. This one keeps a fixed schedule
 * (each deadline is the last deadline + one period; after a frame more than one period late the schedule starts again
 * from now), parks the thread until shortly before the deadline and spins the rest. The park margin follows the measured
 * oversleep of the recent parks (95th percentile + 0.1 ms, 0.2..2 ms): on Windows a park wakes on the system timer tick.
 * Window events are polled once at the deadline (vanilla's wait handled them while waiting), so input reaches the next
 * frame as before.
 */
public final class FrameLimiter {
    private FrameLimiter() { }

    /** Live switch (Performance module "Precise frame cap", -Dluka.preciseCap). */
    public static volatile boolean wanted;

    private static long deadline;
    private static int lastFps;
    private static long margin = 1_000_000L;
    private static final long[] OVERSLEEP = new long[64];
    private static int samples;
    /** Rig counters: frames capped, schedule restarts, current margin. */
    public static long frames, restarts;
    /** Rig counters: the longest oversleep of a park (ns) and parks that woke more than 2 ms late. */
    public static long worstOversleep, lateParks;

    public static void limit(int fps) {
        if (!wanted || fps <= 0) {
            lastFps = 0;
            RenderSystem.limitDisplayFPS(fps);
            return;
        }
        long period = 1_000_000_000L / fps;
        long now = System.nanoTime();
        if (fps != lastFps || deadline == 0) {
            lastFps = fps;
            deadline = now + period;
        } else if (now - deadline > period) {
            restarts++;
            deadline = now + period;
        } else if (now >= deadline) {
            deadline += period;  // late, but within a period: no wait, keep the schedule
            frames++;
            return;
        }
        frames++;
        long target = deadline;
        deadline = target + period;
        long remaining = target - now;
        if (remaining > margin) {
            long sleep = remaining - margin;
            long before = System.nanoTime();
            LockSupport.parkNanos(sleep);
            long over = System.nanoTime() - before - sleep;
            record(over);
        }
        while (System.nanoTime() < target) Thread.onSpinWait();
        GLFW.glfwPollEvents();
    }

    private static void record(long over) {
        if (over > worstOversleep) worstOversleep = over;
        if (over > 2_000_000L) lateParks++;
        OVERSLEEP[samples++ & 63] = Math.max(0, over);
        if ((samples & 15) == 0 && samples >= 64) {
            long[] copy = OVERSLEEP.clone();
            Arrays.sort(copy);
            margin = Math.max(200_000L, Math.min(2_000_000L, copy[60] + 100_000L));
        }
    }

    public static String rigStats() {
        return "frames " + frames + " restarts " + restarts + " margin_us " + margin / 1000 + " worst_oversleep_us " + worstOversleep / 1000
                + " late_parks " + lateParks + " on " + wanted;
    }
}
