package dev.cbui.mixin;

import dev.cbui.feature.snaptap.SnapTapModule;
import net.minecraft.util.MovementInput;
import net.minecraft.util.MovementInputFromOptions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Snap Tap: after vanilla has read the movement keys, lets the module pick a direction when both opposite keys are held. */
@Mixin(MovementInputFromOptions.class)
public abstract class SnapTapMovementInputMixin extends MovementInput {
  @Inject(method = "updatePlayerMoveState", at = @At("RETURN"), require = 0)
  private void cbui$snapTap(CallbackInfo ci) {
    try {
      SnapTapModule.apply(this);
    } catch (Throwable ignored) {
      // fail open: vanilla movement stays as it was
    }
  }
}
