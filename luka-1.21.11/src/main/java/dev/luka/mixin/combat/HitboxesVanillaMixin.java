package dev.luka.mixin.combat;

import dev.luka.module.combat.HitboxesModule;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.debug.EntityHitboxDebugRenderer;
import net.minecraft.util.debug.DebugValueAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Hitboxes: while the module is on, the game's own F3+B boxes are not drawn (luka's replace them). */
@Mixin(EntityHitboxDebugRenderer.class)
public abstract class HitboxesVanillaMixin {
    @Inject(method = "emitGizmos", at = @At("HEAD"), cancellable = true, require = 0)
    private void luka$hideVanilla(double x, double y, double z, DebugValueAccess access, Frustum frustum, float partial, CallbackInfo ci) {
        try {
            if (HitboxesModule.hidesGameBoxes()) ci.cancel();
        } catch (Throwable ignored) {
            // vanilla boxes then
        }
    }
}
