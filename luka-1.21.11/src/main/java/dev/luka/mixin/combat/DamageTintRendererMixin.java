package dev.luka.mixin.combat;

import dev.luka.module.combat.DamageTintModule;
import dev.luka.module.combat.NametagsModule;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** DamageTint (hurt kind and fade into the render state, then the overlay coords) and Nametags (own name in third person). */
@Mixin(LivingEntityRenderer.class)
public abstract class DamageTintRendererMixin {
    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;F)V",
            at = @At("TAIL"), require = 0)
    private void luka$tintExtract(LivingEntity entity, LivingEntityRenderState state, float partial, CallbackInfo ci) {
        try {
            DamageTintModule.extract(entity, state, partial);
        } catch (Throwable t) {
            dev.luka.Luka.report("damage tint hook", t);
        }
    }

    @Inject(method = "getOverlayCoords", at = @At("RETURN"), cancellable = true, require = 0)
    private static void luka$tintCoords(LivingEntityRenderState state, float whiteness, CallbackInfoReturnable<Integer> cir) {
        try {
            int vanilla = cir.getReturnValueI();
            int mine = DamageTintModule.overlay(state, vanilla);
            if (mine != vanilla) cir.setReturnValue(mine);
        } catch (Throwable t) {
            dev.luka.Luka.report("damage tint coords", t);
        }
    }

    @Inject(method = "shouldShowName(Lnet/minecraft/world/entity/LivingEntity;D)Z", at = @At("RETURN"), cancellable = true, require = 0)
    private void luka$ownName(LivingEntity entity, double distanceSq, CallbackInfoReturnable<Boolean> cir) {
        try {
            boolean vanilla = cir.getReturnValueZ();
            if (!vanilla && NametagsModule.ownLabel(entity, false)) cir.setReturnValue(true);
        } catch (Throwable t) {
            dev.luka.Luka.report("own nametag", t);
        }
    }
}
