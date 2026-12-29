package dev.cbui.mixin;

import dev.cbui.config.FpsLimit;
import net.minecraft.client.settings.GameSettings;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * "Quake Pro" is the top of the FOV slider, see {@link dev.cbui.config.OptionSteps}. Every options load: a saved 260 (the game's own "Unlimited") means unlimited, see
 * {@link FpsLimit#OLD_UNLIMITED}.
 */
@Mixin(GameSettings.class)
public abstract class FpsLimitOptionsMixin {
  @ModifyConstant(method = "getKeyBinding", constant = @Constant(floatValue = 110.0F), require = 0)
  private float cbui$topFov(float vanilla) {
    return dev.cbui.config.OptionSteps.MAX_FOV;
  }

  @Inject(method = "loadOptions", at = @At("TAIL"), require = 0)
  private void cbui$oldUnlimited(CallbackInfo ci) {
    GameSettings self = (GameSettings) (Object) this;
    if (self.limitFramerate == FpsLimit.OLD_UNLIMITED) self.limitFramerate = FpsLimit.MAX;
  }
}
