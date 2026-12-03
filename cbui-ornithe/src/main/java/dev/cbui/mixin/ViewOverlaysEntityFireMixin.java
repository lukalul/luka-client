package dev.cbui.mixin;

import dev.cbui.feature.viewoverlays.ViewOverlaysModule;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Overlay Tweaks: "Fire on other entities" off skips the flames drawn on burning entities in the world. */
@Mixin(Render.class)
public abstract class ViewOverlaysEntityFireMixin {
  @Inject(method = "renderEntityOnFire", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$hideEntityFire(Entity entity, double x, double y, double z, float partialTicks, CallbackInfo ci) {
    if (ViewOverlaysModule.hideEntityFire()) ci.cancel();
  }
}
