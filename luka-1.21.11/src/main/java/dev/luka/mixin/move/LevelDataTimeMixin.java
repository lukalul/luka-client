package dev.luka.mixin.move;

import dev.luka.module.move.TimeChangerModule;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Time Changer on 1.21.11: the client level's day time reports the chosen time of day (the stored value is left alone).
 * 26.3 hooked its new overworld clock instead; the Nether and End have fixed time on both, so they ignore it.
 */
@Mixin(ClientLevel.ClientLevelData.class)
public abstract class LevelDataTimeMixin {
    @Inject(method = "getDayTime", at = @At("RETURN"), cancellable = true, require = 0)
    private void luka$time(CallbackInfoReturnable<Long> cir) {
        cir.setReturnValue(TimeChangerModule.totalTicks(cir.getReturnValueJ()));
    }
}
