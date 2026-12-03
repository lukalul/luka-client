package dev.luka.mixin.combat;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.luka.module.combat.BetterHurtCamModule;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * BetterHurtCam on GameRenderer.bobHurt. Its rotations, in bytecode order: 0 death roll (Z), 1 yaw by -hurtDir (Y),
 * 2 the tilt (Z, times the Damage Tilt option), 3 yaw back by hurtDir (Y).
 */
@Mixin(GameRenderer.class)
public abstract class HurtCamMixin {
    @Inject(method = "bobHurt", at = @At("HEAD"), cancellable = true, require = 0)
    private void luka$hurtCamOff(PoseStack pose, float partial, CallbackInfo ci) {
        try {
            if (BetterHurtCamModule.cancel()) ci.cancel();
        } catch (Throwable ignored) {
            // vanilla then
        }
    }

    // 1.21.11: bobHurt reads options.damageTiltStrength().get() as a Double (its only unboxing)
    @Redirect(method = "bobHurt", at = @At(value = "INVOKE", target = "Ljava/lang/Double;doubleValue()D"), require = 0)
    private double luka$hurtCamStrength(Double boxed) {
        double vanilla = boxed;
        try {
            return BetterHurtCamModule.strength(vanilla);
        } catch (Throwable t) {
            return vanilla;
        }
    }

    @ModifyArg(method = "bobHurt", at = @At(value = "INVOKE",
            target = "Lcom/mojang/math/Axis;rotationDegrees(F)Lorg/joml/Quaternionf;", ordinal = 1), index = 0, require = 0)
    private float luka$hurtCamYawIn(float angle) {
        try {
            return BetterHurtCamModule.yaw(angle);
        } catch (Throwable t) {
            return angle;
        }
    }

    @ModifyArg(method = "bobHurt", at = @At(value = "INVOKE",
            target = "Lcom/mojang/math/Axis;rotationDegrees(F)Lorg/joml/Quaternionf;", ordinal = 3), index = 0, require = 0)
    private float luka$hurtCamYawOut(float angle) {
        try {
            return BetterHurtCamModule.yaw(angle);
        } catch (Throwable t) {
            return angle;
        }
    }
}
