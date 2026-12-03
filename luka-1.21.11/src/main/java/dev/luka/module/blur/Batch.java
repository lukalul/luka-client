package dev.luka.module.blur;

import dev.luka.module.Module;
import java.util.List;

/** The blur batch: Motion Blur. */
public final class Batch {
    private Batch() { }

    public static void register(List<Module> out) {
        out.add(new MotionBlurModule());
    }
}
