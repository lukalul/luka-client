package dev.cbui.mixin;

import java.nio.FloatBuffer;
import net.minecraft.client.renderer.ActiveRenderInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The camera of this frame, which the game reads once at its start. */
@Mixin(ActiveRenderInfo.class)
public interface ActiveRenderInfoAccessor {
  @Accessor("MODELVIEW")
  static FloatBuffer cbui$modelview() { throw new AssertionError(); }

  @Accessor("PROJECTION")
  static FloatBuffer cbui$projection() { throw new AssertionError(); }
}
