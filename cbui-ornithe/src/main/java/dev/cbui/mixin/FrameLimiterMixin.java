package dev.cbui.mixin;

import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** The FPS cap, the per-frame yield and the display update at the end of the game loop go through luka's limiter (see dev.cbui.render.FrameLimiter). */
@Mixin(Minecraft.class)
public abstract class FrameLimiterMixin {
  @Redirect(method = "runGameLoop", require = 0, at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/Display;sync(I)V"))
  private void cbui$frameCap(int fps) {
    dev.cbui.render.FrameLimiter.sync(fps);
  }

  @Redirect(method = "runGameLoop", require = 0, at = @At(value = "INVOKE", target = "Ljava/lang/Thread;yield()V"))
  private void cbui$frameYield() {
    dev.cbui.render.FrameLimiter.endOfFrame();
  }

  @Redirect(method = "updateDisplay", require = 0, at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/Display;update()V"))
  private void cbui$displayUpdate() {
    dev.cbui.render.FrameLimiter.displayUpdate();
  }
}
