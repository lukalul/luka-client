package dev.cbui.mixin;

import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** The FPS cap at the end of the game loop goes through luka's limiter (see dev.cbui.render.FrameLimiter). */
@Mixin(Minecraft.class)
public abstract class FrameLimiterMixin {
  @Redirect(method = "runGameLoop", require = 0, at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/Display;sync(I)V"))
  private void cbui$frameCap(int fps) {
    dev.cbui.render.FrameLimiter.sync(fps);
  }
}
