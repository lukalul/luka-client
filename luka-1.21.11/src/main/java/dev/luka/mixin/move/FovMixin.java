package dev.luka.mixin.move;

import dev.luka.module.move.FovChangerModule;
import dev.luka.module.move.ZoomModule;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Zoom (world and hand FOV) and FOVChanger (underwater narrowing). 1.21.11 works out both in GameRenderer.getFov(camera,
 * partial, useFovSetting): true for the world, false for the hand (26.3 had Camera.calculateFov / calculateHudFov).
 */
@Mixin(GameRenderer.class)
public abstract class FovMixin {
    @Inject(method = "getFov", at = @At("RETURN"), cancellable = true, require = 0)
    private void luka$zoom(Camera camera, float partial, boolean world, CallbackInfoReturnable<Float> cir) {
        try {
            cir.setReturnValue(ZoomModule.fov(cir.getReturnValueF(), partial, world));
        } catch (Throwable t) {
            dev.luka.Luka.report("zoom fov", t);
        }
    }

    @ModifyConstant(method = "getFov", constant = @Constant(floatValue = 0.85714287f), require = 0)
    private float luka$water(float vanilla) {
        try {
            return FovChangerModule.waterFactor(vanilla);
        } catch (Throwable t) {
            dev.luka.Luka.report("fov water", t);
            return vanilla;
        }
    }
}
