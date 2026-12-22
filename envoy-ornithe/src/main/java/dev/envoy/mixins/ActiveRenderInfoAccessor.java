package dev.envoy.mixins;

import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import net.minecraft.client.renderer.ActiveRenderInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The camera of this frame, which the game reads once at its start. */
@Mixin(ActiveRenderInfo.class)
public interface ActiveRenderInfoAccessor {
    @Accessor("MODELVIEW")
    static FloatBuffer envoy$modelview() { throw new AssertionError(); }

    @Accessor("PROJECTION")
    static FloatBuffer envoy$projection() { throw new AssertionError(); }

    @Accessor("VIEWPORT")
    static IntBuffer envoy$viewport() { throw new AssertionError(); }
}
