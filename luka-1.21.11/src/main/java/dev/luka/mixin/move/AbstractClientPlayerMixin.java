package dev.luka.mixin.move;

import dev.luka.module.move.FovChangerModule;
import net.minecraft.client.player.AbstractClientPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** FOVChanger: the player's FOV multiplier (speed, sprint, flying, bow). */
@Mixin(AbstractClientPlayer.class)
public abstract class AbstractClientPlayerMixin {
    @Inject(method = "getFieldOfViewModifier", at = @At("HEAD"), cancellable = true, require = 0)
    private void luka$fov(boolean firstPerson, float effectScale, CallbackInfoReturnable<Float> cir) {
        try {
            FovChangerModule m = FovChangerModule.active();
            if (m == null) return;
            float out = m.playerMultiplier((AbstractClientPlayer) (Object) this, firstPerson, effectScale);
            if (!Float.isNaN(out)) cir.setReturnValue(out);
        } catch (Throwable t) {
            dev.luka.Luka.report("fov changer", t);
        }
    }
}
