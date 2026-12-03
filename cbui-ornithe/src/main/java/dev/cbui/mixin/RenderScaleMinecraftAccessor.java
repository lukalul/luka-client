package dev.cbui.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.shader.Framebuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Render scale swaps the game's main framebuffer for a scaled one during the world pass (feature/renderscale). */
@Mixin(Minecraft.class)
public interface RenderScaleMinecraftAccessor {
  @Accessor("framebufferMc")
  void cbui$setFramebufferMc(Framebuffer framebuffer);
}
