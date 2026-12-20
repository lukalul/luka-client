package dev.subframe.mixin;

import net.minecraft.util.MovementInput;
import net.minecraft.util.MovementInputFromOptions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * While a replay is watched the player is the recorded one: the viewer's movement keys (which fly the free camera)
 * must not walk it. Without this it took a step each tick before the recorded state put it back, so a player standing
 * still played footsteps whenever the viewer held a key. Sneak keeps the recorded value (PlayerState.applyTo).
 */
@Mixin(MovementInputFromOptions.class)
abstract class MovementInputReplayMixin extends MovementInput {
    @Inject(method = "updatePlayerMoveState", at = @At("HEAD"), cancellable = true, require = 0)
    private void subframe$recordedOnly(CallbackInfo ci) {
        if (!dev.subframe.SubFrameMod.replayHoldsPlayer()) return;
        moveStrafe = 0;
        moveForward = 0;
        jump = false;
        ci.cancel();
    }
}
