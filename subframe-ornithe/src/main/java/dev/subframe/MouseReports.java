package dev.subframe;

import java.lang.reflect.Method;

/**
 * The mouse reports since the last frame, kept in a small fixed ring. The window library stamps each report with
 * SDL_GetTicksNS, which is turned into System.nanoTime() with an offset measured on the game thread.
 */
public final class MouseReports {
    static final int CAPACITY = 1024;
    private static final Object LOCK = new Object();
    private static final long[] time = new long[CAPACITY];
    /** When the game picked each report up (System.nanoTime): all reports of one pick-up are the same few microseconds. */
    private static final long[] came = new long[CAPACITY];
    private static final double[] dx = new double[CAPACITY];
    private static final double[] dy = new double[CAPACITY];
    private static int head, size;
    /** How many of the oldest reports were there when the frame began: those turned its view, later ones turn the next. */
    private static int ready;

    private static Method ticksNs;
    private static boolean looked;
    private static boolean available;
    private static boolean measured;
    private static long offset;
    private static long measuredAt;

    private MouseReports() {
    }

    /** A mouse report while the mouse is grabbed: counts since the last report, LWJGL directions (dy up positive). */
    public static void add(double x, double y, long eventTime) {
        synchronized (LOCK) {
            time[head] = eventTime;
            came[head] = System.nanoTime();
            dx[head] = x;
            dy[head] = y;
            head = (head + 1) % CAPACITY;
            if (size < CAPACITY) {
                size++;
            } else if (ready > 0) {
                ready--;
            }
        }
    }

    /**
     * A frame begins: its view is turned by the reports that are here now. The game picks up the next ones at the end of
     * the same frame, before the frame is written down.
     */
    static void frameBegins() {
        synchronized (LOCK) {
            ready = size;
        }
    }

    /**
     * Takes the reports that turned the view since the last drain into the given arrays (at least {@link #CAPACITY}
     * long), each with its age in ns when the game picked up the newest of them. Returns how many, or 0 when the SDL
     * clock is not there.
     */
    static int drain(long[] outAge, double[] outDx, double[] outDy) {
        boolean known = clock(System.nanoTime());
        synchronized (LOCK) {
            int n = ready;
            int start = (head - size + CAPACITY) % CAPACITY;
            size -= n;
            ready = 0;
            if (!known || n == 0) {
                return 0;
            }
            long picked = came[(start + n - 1) % CAPACITY];
            for (int i = 0; i < n; i++) {
                int k = (start + i) % CAPACITY;
                outAge[i] = Math.max(0, picked - (time[k] + offset));
                outDx[i] = dx[k];
                outDy[i] = dy[k];
            }
            return n;
        }
    }

    /** Measures the SDL clock offset when it is first needed and again every five seconds. */
    private static boolean clock(long now) {
        if (!looked) {
            looked = true;
            try {
                Class<?> c = Class.forName("org.lwjgl.sdl.SDLTimer");
                Method m = c.getMethod("SDL_GetTicksNS");
                if (m.getReturnType() == long.class) {
                    ticksNs = m;
                    available = true;
                }
            } catch (Throwable missing) {
                available = false;
            }
        }
        if (!available) {
            return false;
        }
        if (!measured || now - measuredAt >= 5_000_000_000L) {
            try {
                long before = System.nanoTime();
                long ticks = (Long) ticksNs.invoke(null);
                long after = System.nanoTime();
                offset = (before + after) / 2 - ticks;
                measuredAt = now;
                measured = true;
            } catch (Throwable failed) {
                available = false;
                return false;
            }
        }
        return true;
    }
}
