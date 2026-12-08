package dev.luka.module.blur;

/**
 * The motion-blur weight math of the 1.8.9 mod (motionblur AlphaMath), unchanged: the weights apply as they are at 240 FPS
 * and are scaled by frame time so the trail lasts the same real time at any frame rate.
 */
final class BlurMath {
    /** The frame rate at which a level's weight applies unscaled (the reference client it is tuned against, played at ~240 FPS). */
    static final int REFERENCE_FPS = 240;
    static final double MAX_KEEP = 0.999;
    static final double MAX_DT = 0.25;
    static final double MIN_DT = 0.0001;
    static final double MAX_WEIGHT_V2 = 0.99;
    static final double MAX_WEIGHT_V3 = 0.675;
    static final int MODE_PHOSPHOR = 0, MODE_BLEND = 1, MODE_CAPPED = 2;

    private BlurMath() { }

    /**
     * Share of the previous (blurred) frame kept per blended frame at the reference frame rate, level 1..10:
     * V1 phosphor {@code 0.69 + 0.03 * level}; V2 blend {@code level / 10} (at most 0.99); V3 capped {@code 0.95 * level / 10}
     * (at most 0.675).
     */
    static double frameWeight(int level, int mode) {
        int l = clamp(level, 0, 10);
        if (l == 0) return 0.0;
        return switch (mode) {
            case MODE_PHOSPHOR -> 0.69 + 0.03 * l;
            case MODE_BLEND -> Math.min(MAX_WEIGHT_V2, l / 10.0);
            default -> Math.min(MAX_WEIGHT_V3, 0.95 * l / 10.0);
        };
    }

    /** {@code weight^(dt * 240)}, dt clamped to 0.0001..0.25 s, at most 0.999. */
    static double retention(double weight, double dtSeconds) {
        double w = clamp(weight, 0.0, 0.99);
        double dt = clamp(dtSeconds, MIN_DT, MAX_DT);
        return Math.min(MAX_KEEP, Math.pow(w, dt * REFERENCE_FPS));
    }

    /** The seconds one blend stands for before there is a clock: N frames at the reference frame rate. */
    static double referenceDt(int frameSkip) {
        return clamp(frameSkip, 1, 10) / (double) REFERENCE_FPS;
    }

    static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    private static double clamp(double v, double min, double max) {
        if (Double.isNaN(v)) return min;
        return Math.max(min, Math.min(max, v));
    }
}
