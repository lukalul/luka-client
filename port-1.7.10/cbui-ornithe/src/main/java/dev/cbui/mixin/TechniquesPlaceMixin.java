package dev.cbui.mixin;

import dev.cbui.hud.module.TechniquesModule;
import net.minecraft.client.multiplayer.PlayerControllerMP;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Techniques: which blocks you placed yourself (looks only, the click goes on as it was). */
@Mixin(PlayerControllerMP.class)
public abstract class TechniquesPlaceMixin {
  @Inject(method = "onPlayerRightClick", at = @At("HEAD"), require = 0)
  private void cbui$beforeUse(CallbackInfoReturnable<Boolean> cir) {
    TechniquesModule.onUse(false);
  }

  @Inject(method = "onPlayerRightClick", at = @At("RETURN"), require = 0)
  private void cbui$afterUse(CallbackInfoReturnable<Boolean> cir) {
    TechniquesModule.onUse(true);
  }
}
