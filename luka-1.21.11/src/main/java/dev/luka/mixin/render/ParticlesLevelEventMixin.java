package dev.luka.mixin.render;

import dev.luka.module.render.ParticlesModule;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelEventHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Particles: splash potions (level events 2002, and 2007 for instant ones). With the burst off only the glass breaking sound
 * plays; otherwise the burst's opacity is applied while vanilla spawns it (ParticlesEngineMixin.add).
 */
@Mixin(LevelEventHandler.class)
public abstract class ParticlesLevelEventMixin {
    @Shadow @Final private ClientLevel level;

    @Inject(method = "levelEvent", at = @At("HEAD"), cancellable = true, require = 0)
    private void luka$splashStart(int event, BlockPos pos, int data, CallbackInfo ci) {
        try {
            if (!ParticlesModule.splashStart(event)) return;
            ci.cancel();
            if (level != null) {
                level.playLocalSound(pos, SoundEvents.SPLASH_POTION_BREAK, SoundSource.NEUTRAL, 1f, level.random.nextFloat() * 0.1f + 0.9f, false);
            }
        } catch (Throwable t) {
            dev.luka.Luka.report("particles splash", t);
        }
    }

    @Inject(method = "levelEvent", at = @At("RETURN"), require = 0)
    private void luka$splashEnd(int event, BlockPos pos, int data, CallbackInfo ci) {
        ParticlesModule.splashEnd();
    }
}
