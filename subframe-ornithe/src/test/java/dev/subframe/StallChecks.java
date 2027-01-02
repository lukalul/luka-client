package dev.subframe;

/** A frame that took long to draw must not stand still in the replay and then jump. */
public final class StallChecks {
    private StallChecks() {
    }

    public static void main(String[] args) {
        // 1 ms frames at 20 ticks a second, the view turning 1 degree a ms; frame 20 took 30 ms to draw
        Recording r = take(0);
        for (double ms = 1; ms < 65; ms += 0.25) {
            long t = (long) (ms * 1e6);
            near(r.gameTimeAt(t) * 50, ms, 0.001, "game time at " + ms);
            near(r.timeAtGame(ms / 50), t, 10, "time at game " + ms);
            // the aim steps with the frames, but never stays behind by more than one of them
            near(r.yawAt(t), ms, 1.001, "yaw at " + ms);
            near(r.pitchAt(t), ms / 10, 0.1001, "pitch at " + ms);
        }
        // the same with the long time in a tick before the drawing
        r = take(25);
        for (double ms = 1; ms < 65; ms += 0.25) {
            near(r.gameTimeAt((long) (ms * 1e6)) * 50, ms, 0.001, "game time with a long tick at " + ms);
        }
        // mouse reports inside the stall win over the straight way through it
        r = take(0);
        r.aimT = new long[] {30_000_000L, 40_000_000L};
        r.aimYaw = new float[] {21f, 48f};
        r.aimPitch = new float[] {2f, 5f};
        r.aimCount = 2;
        near(r.yawAt(25_000_000L), 20, 0, "before the first report");
        near(r.yawAt(35_000_000L), 21, 0, "first report");
        near(r.yawAt(45_000_000L), 48, 0, "second report");
        near(r.yawAt(50_000_000L), 50, 0, "next frame");
        // ordinary frames keep stepping: no blending of the aim at a steady 100 FPS
        r = new Recording();
        for (int i = 0; i < 50; i++) {
            add(r, i * 10.0, i * 10.0, i * 10 + 9.0);
        }
        r.computeApplied();
        near(r.yawAt(105_000_000L), 100, 0, "steady frames step");
        System.out.println("stall checks ok");
    }

    /** Frames 0 to 19 and 50 to 99 take 1 ms, frame 20 takes 30 ms, tickMs of them in the tick that starts it. */
    private static Recording take(double tickMs) {
        Recording r = new Recording();
        for (int i = 0; i < 100; i++) {
            if (i > 20 && i < 50) {
                continue;
            }
            // with a long tick the numbers are moved so that the tick begins exactly at frame 20
            double g = tickMs > 0 ? i + 30 : i;
            boolean slow = i == 20;
            add(r, i, i + (slow ? tickMs : 0), slow ? 49.9 : i + 0.9);
            if (tickMs > 0) {
                r.frameG[r.frameCount - 1] = g / 50;
            }
        }
        if (tickMs > 0) {
            r.tickStart.put(1, 20_000_000L);
            r.computeApplied();
            for (int i = 0; i < r.frameCount; i++) {
                r.frameG[i] -= 30 / 50.0;
            }
        } else {
            r.tickStart.put(1, 50_000_000L);
            r.computeApplied();
        }
        return r;
    }

    private static void add(Recording r, double ms, double drawMs, double endMs) {
        int k = r.frameCount;
        r.frameT = java.util.Arrays.copyOf(r.frameT, k + 1);
        r.frameStart = java.util.Arrays.copyOf(r.frameStart, k + 1);
        r.frameG = java.util.Arrays.copyOf(r.frameG, k + 1);
        r.frameYaw = java.util.Arrays.copyOf(r.frameYaw, k + 1);
        r.framePitch = java.util.Arrays.copyOf(r.framePitch, k + 1);
        r.frameT[k] = (long) (endMs * 1e6);
        r.frameStart[k] = (long) (drawMs * 1e6);
        r.frameG[k] = ms / 50;
        r.frameYaw[k] = (float) ms;
        r.framePitch[k] = (float) (ms / 10);
        r.frameCount = k + 1;
    }

    private static void near(double got, double want, double off, String what) {
        if (Math.abs(got - want) > off + 1e-4) {
            throw new AssertionError(what + ": " + got + ", not " + want);
        }
    }
}
