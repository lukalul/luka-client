package dev.envoy.render;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;

/** A shader pack drops faint pixels and lights the rest: with one on, marks in the world are drawn after its last pass. */
final class AfterPack {
    private static MethodHandle later;
    private static boolean looked;

    private AfterPack() { }

    /** True when the renderer (asked by name) runs {@code draw} later in this frame; false: draw now. */
    static boolean takes(Runnable draw) {
        if (!looked) {
            looked = true;
            try {
                later = MethodHandles.publicLookup().unreflect(
                    Class.forName("yt.ren.astatine.shaderpack.ShaderpackApi").getMethod("afterPack", Runnable.class));
            } catch (ReflectiveOperationException | LinkageError none) {
                // another renderer, or an older one
            }
        }
        if (later == null) return false;
        try {
            return (boolean) later.invokeExact(draw);
        } catch (Throwable broken) {
            later = null;
            return false;
        }
    }
}
