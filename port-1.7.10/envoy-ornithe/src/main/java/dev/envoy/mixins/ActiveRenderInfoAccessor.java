package dev.envoy.mixins;

import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import net.minecraft.client.renderer.ActiveRenderInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The camera of this frame, which the game reads once at its start. */
@Mixin(ActiveRenderInfo.class)
public interface ActiveRenderInfoAccessor {
    @Accessor("modelview")
    static FloatBuffer envoy$modelview() { throw new AssertionError(); }

    @Accessor("projection")
    static FloatBuffer envoy$projection() { throw new AssertionError(); }

    @Accessor("viewport")
    static IntBuffer envoy$viewport() { throw new AssertionError(); }
}
