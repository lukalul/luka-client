package dev.cbui.mixin;

import dev.cbui.config.FpsLimit;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The game caps the frame rate only below the Max FPS option's top; luka's top is {@link FpsLimit#MAX}, not 260. */
@Mixin(Minecraft.class)
public abstract class FpsLimitMixin {
  @Inject(method = "isFramerateLimitBelowMax", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$fpsTop(CallbackInfoReturnable<Boolean> cir) {
    cir.setReturnValue(((Minecraft) (Object) this).getLimitFramerate() < FpsLimit.MAX);
  }
}
