package dev.subframe;

/**
 * The aim between two drawn frames, worked out from every mouse report in between. A mouse reports far more often
 * than the game draws, so one frame's step hides the way the view actually went; these points keep it.
 */
final class AimPoints {
    long[] t = new long[0];
    float[] yaw = new float[0];
    float[] pitch = new float[0];
    /** Cumulative counts per point while building, kept between calls. */
    private double[] cx = new double[0], cy = new double[0];

    /**
     * Turns the ages of n reports (see MouseReports.drain) into times between the frame at prevT and the one at nowT.
     * The newest pick-up is the aim the frame at nowT shows, so the reports keep their distance to it; when they took
     * longer than the frame itself they are drawn closer together.
     */
    static void place(long[] ages, int n, long prevT, long nowT) {
        long oldest = 0, room = nowT - prevT - 1;
        for (int i = 0; i < n; i++) {
            oldest = Math.max(oldest, ages[i]);
        }
        double scale = oldest > room && oldest > 0 ? Math.max(0, room) / (double) oldest : 1;
        for (int i = 0; i < n; i++) {
            ages[i] = nowT - (long) (ages[i] * scale);
        }
    }

    /**
     * Builds the points between the frame at prevT (aim prevYaw, prevPitch) and the frame at nowT (aim nowYaw,
     * nowPitch) from n reports at times at[] with counts dx[], dy[] (LWJGL directions, dy up positive). Returns how
     * many points were written into t, yaw and pitch, or 0 when the view did not follow the mouse.
     */
    int build(long prevT, float prevYaw, float prevPitch, long nowT, float nowYaw, float nowPitch,
              long[] at, double[] dx, double[] dy, int n, double degPerCount) {
        if (n < 2 || nowT - prevT < 2) {
            return 0;
        }
        double sumX = 0, sumY = 0;
        for (int i = 0; i < n; i++) {
            sumX += dx[i];
            sumY += dy[i];
        }
        double factorYaw = factor(sumX, nowYaw - prevYaw, degPerCount, false);
        if (Double.isNaN(factorYaw)) {
            return 0;
        }
        double factorPitch = factor(-sumY, nowPitch - prevPitch, degPerCount, true);
        if (Double.isNaN(factorPitch)) {
            return 0;
        }
        // reports before the last frame collapse just after it, reports after this frame just before it
        int m = 0;
        double cumX = 0, cumY = 0;
        for (int i = 0; i < n; i++) {
            cumX += dx[i];
            cumY += dy[i];
            long when = at[i];
            if (when <= prevT) {
                when = prevT + 1;
            } else if (when >= nowT) {
                when = nowT - 1;
            }
            if (m > 0 && t[m - 1] == when) {
                // same instant: the newest aim wins
                cx[m - 1] = cumX;
                cy[m - 1] = cumY;
            } else {
                ensure(m + 1);
                t[m] = when;
                cx[m] = cumX;
                cy[m] = cumY;
                m++;
            }
        }
        // the rounding left between the last point and the frame's own aim is spread in even steps
        double lastYaw = prevYaw + cx[m - 1] * degPerCount * factorYaw;
        double lastPitch = prevPitch - cy[m - 1] * degPerCount * factorPitch;
        double restYaw = nowYaw - lastYaw;
        double restPitch = nowPitch - lastPitch;
        for (int i = 0; i < m; i++) {
            double step = (i + 1) / (double) m;
            double y = prevYaw + cx[i] * degPerCount * factorYaw + restYaw * step;
            double p = prevPitch - cy[i] * degPerCount * factorPitch + restPitch * step;
            if (p < -90) {
                p = -90;
            } else if (p > 90) {
                p = 90;
            }
            yaw[i] = (float) y;
            pitch[i] = (float) p;
        }
        return m;
    }

    /**
     * The ratio of the real turn to what the counts would give, or NaN when the view was turned by something else.
     * Small counts cannot tell (there and back inside one frame), so they keep their own way out.
     */
    private static double factor(double counts, double realTurn, double degPerCount, boolean pitchAxis) {
        if (Math.abs(counts) < 4) {
            return 1;
        }
        double expected = counts * degPerCount;
        if (expected == 0) {
            return 1;
        }
        double f = realTurn / expected;
        if (pitchAxis) {
            // a negative factor is the inverted mouse; zero is the view stopping at straight up or down
            return f > 1.25 || f < -1.25 ? Double.NaN : f;
        }
        // yaw: the other way round, too far, or not at all means something else turned the view
        return f <= 0.01 || f > 1.25 ? Double.NaN : f;
    }

    private void ensure(int need) {
        if (need <= t.length) {
            return;
        }
        int cap = Math.max(16, Math.max(need, t.length + (t.length >> 1)));
        t = java.util.Arrays.copyOf(t, cap);
        yaw = java.util.Arrays.copyOf(yaw, cap);
        pitch = java.util.Arrays.copyOf(pitch, cap);
        cx = java.util.Arrays.copyOf(cx, cap);
        cy = java.util.Arrays.copyOf(cy, cap);
    }

    /** Index of the last entry at or before when, or -1. */
    static int at(long[] t, int count, long when) {
        int lo = 0, hi = count - 1, found = -1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (t[mid] <= when) {
                found = mid;
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        return found;
    }
}
