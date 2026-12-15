package dev.cbui.mixin;

import dev.cbui.config.FpsLimit;
import net.minecraft.client.settings.GameSettings;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Every options load: a saved 260 (the game's own "Unlimited") means unlimited, see {@link FpsLimit#OLD_UNLIMITED}. */
@Mixin(GameSettings.class)
public abstract class FpsLimitOptionsMixin {
  @Inject(method = "loadOptions", at = @At("TAIL"), require = 0)
  private void cbui$oldUnlimited(CallbackInfo ci) {
    GameSettings self = (GameSettings) (Object) this;
    if (self.limitFramerate == FpsLimit.OLD_UNLIMITED) self.limitFramerate = FpsLimit.MAX;
  }
}
