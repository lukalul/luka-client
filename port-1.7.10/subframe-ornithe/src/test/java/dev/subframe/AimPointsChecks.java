package dev.subframe;

/** The aim between two frames, worked out from every report of the mouse. */
public final class AimPointsChecks {
    private static final double DEG = 0.15;

    private AimPointsChecks() {
    }

    public static void main(String[] args) {
        StallChecks.main(args);
        // ages become times before the new frame, with their own distances
        long[] when = {3000, 2000, 1000, 0};
        AimPoints.place(when, 4, 10000, 15000);
        check(java.util.Arrays.equals(when, new long[] {12000, 13000, 14000, 15000}), "ages to times");
        // reports over a longer time than the frame took: closer together, none before the last frame
        when = new long[] {8000, 4000, 0};
        AimPoints.place(when, 3, 10000, 14001);
        check(when[0] == 10001 && when[1] == 12001 && when[2] == 14001, "closer together");
        // four reports, 1 ms apart, between two frames 5 ms apart: each one turns the view by its own counts
        AimPoints a = new AimPoints();
        int n = a.build(0, 10f, 5f, 5000, 10f + 10 * 0.15f, 5f - 4 * 0.15f,
                new long[] {1000, 2000, 3000, 4000}, new double[] {1, 2, 3, 4}, new double[] {1, 1, 1, 1}, 4, DEG);
        check(n == 4, "four points, not " + n);
        float[] want = {10.15f, 10.45f, 10.9f, 11.5f};
        for (int i = 0; i < 4; i++) {
            check(a.t[i] == 1000 * (i + 1), "time " + i);
            near(a.yaw[i], want[i], "yaw " + i);
            near(a.pitch[i], 5f - 0.15f * (i + 1), "pitch " + i);
        }
        // there and back inside one frame: the way out must not be lost
        n = a.build(0, 0f, 0f, 3000, 0f, 0f, new long[] {1000, 2000}, new double[] {20, -20}, new double[] {0, 0}, 2, DEG);
        check(n == 2, "there and back");
        near(a.yaw[0], 3f, "the way out");
        near(a.yaw[1], 0f, "and back");
        // zoomed in: the game turned half as far, so every point does
        n = a.build(0, 0f, 0f, 3000, 1.5f, 0f, new long[] {1000, 2000}, new double[] {10, 10}, new double[] {0, 0}, 2, DEG);
        check(n == 2, "zoom");
        near(a.yaw[0], 0.75f, "half speed");
        near(a.yaw[1], 1.5f, "half speed at the end");
        // the last point always is the frame's own aim
        n = a.build(0, 0f, 0f, 3000, 3.05f, 0f, new long[] {1000, 2000}, new double[] {10, 10}, new double[] {0, 0}, 2, DEG);
        near(a.yaw[n - 1], 3.05f, "ends on the frame");
        // reports from before the last frame was drawn count as just after it, in order
        n = a.build(1000, 0f, 0f, 3000, 4.5f, 0f, new long[] {500, 900, 2000}, new double[] {10, 10, 10}, new double[] {0, 0, 0}, 3, DEG);
        long before = 1000;
        for (int i = 0; i < n; i++) {
            check(a.t[i] > before && a.t[i] < 3000, "in order, between the frames: " + a.t[i]);
            before = a.t[i];
        }
        near(a.yaw[n - 1], 4.5f, "all three counted");
        near(a.yaw[0], 3f, "the two early ones are one step");
        // reports stamped after the frame stay before it
        n = a.build(0, 0f, 0f, 3000, 3f, 0f, new long[] {2000, 3500}, new double[] {10, 10}, new double[] {0, 0}, 2, DEG);
        check(n > 0 && a.t[n - 1] < 3000, "not after its frame");
        // nothing to add
        check(a.build(0, 0f, 0f, 3000, 1.5f, 0f, new long[] {1000}, new double[] {10}, new double[] {0}, 1, DEG) == 0, "one report: the frame says it");
        check(a.build(0, 0f, 0f, 3000, 0f, 0f, new long[] {1000, 2000}, new double[] {10, 10}, new double[] {0, 0}, 2, DEG) == 0,
                "the view did not follow the mouse (freelook, a menu)");
        // the server turned the player: no smooth way there
        check(a.build(0, 0f, 0f, 3000, 180f, 0f, new long[] {1000, 2000}, new double[] {10, 10}, new double[] {0, 0}, 2, DEG) == 0, "a teleport");
        check(a.build(0, 0f, 0f, 3000, -3f, 0f, new long[] {1000, 2000}, new double[] {10, 10}, new double[] {0, 0}, 2, DEG) == 0, "the other way round");
        // inverted mouse
        n = a.build(0, 0f, 0f, 3000, 0f, 3f, new long[] {1000, 2000}, new double[] {0, 0}, new double[] {10, 10}, 2, DEG);
        check(n == 2, "inverted up and down");
        near(a.pitch[0], 1.5f, "inverted");
        // straight up: the game stops at 90
        n = a.build(0, 0f, -89f, 3000, 3f, -90f, new long[] {1000, 2000}, new double[] {10, 10}, new double[] {30, 30}, 2, DEG);
        for (int i = 0; i < n; i++) check(a.pitch[i] >= -90f && a.pitch[i] <= 90f, "never past straight up");
        near(a.yaw[0], 1.5f, "turning goes on while looking straight up");

        // looking it up: the newest of the frames and the points
        long[] t = {1000, 2000, 6000};
        check(AimPoints.at(t, 3, 999) == -1 && AimPoints.at(t, 3, 1000) == 0 && AimPoints.at(t, 3, 5999) == 1 && AimPoints.at(t, 3, 9000) == 2, "lookup");
        check(AimPoints.at(t, 0, 5000) == -1, "no points");
        System.out.println("Aim points: all checks passed");
    }

    private static void near(float is, float want, String what) {
        check(Math.abs(is - want) < 0.002f, what + ": " + is + ", not " + want);
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }
}
