package dev.luka.mixin.move;

import dev.luka.module.move.SnapTapModule;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec2;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Snap Tap: after vanilla has read the movement keys, lets the module pick a direction when both opposite keys are held. */
@Mixin(KeyboardInput.class)
public abstract class SnapTapInputMixin extends ClientInput {
    @Inject(method = "tick", at = @At("TAIL"), require = 0)
    private void luka$snapTap(CallbackInfo ci) {
        try {
            Input[] out = {keyPresses};
            Vec2 move = SnapTapModule.apply(keyPresses, out);
            if (move == null) return;
            keyPresses = out[0];
            moveVector = move;
        } catch (Throwable t) {
            dev.luka.Luka.report("snap tap input", t); // fail open: vanilla movement stays as it was
        }
    }
}
