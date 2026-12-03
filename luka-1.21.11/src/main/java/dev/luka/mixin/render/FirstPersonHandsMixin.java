package dev.luka.mixin.render;

import dev.luka.module.render.ShakeTweaks;
import net.minecraft.client.renderer.ItemInHandRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * Shake Tweaks "Hand follows the view rigidly": renderHandsWithItems turns the hand by (view rotation - lagging bob rotation)
 * * 0.1 (the first two Axis.rotationDegrees calls, pitch then yaw); a zero angle there is the bob rotation equal to the view.
 */
@Mixin(ItemInHandRenderer.class)
public abstract class FirstPersonHandsMixin {
    @ModifyArg(method = "renderHandsWithItems", at = @At(value = "INVOKE",
            target = "Lcom/mojang/math/Axis;rotationDegrees(F)Lorg/joml/Quaternionf;", ordinal = 0), index = 0, require = 0)
    private float luka$rigidHandPitch(float degrees) {
        return luka$lag(degrees);
    }

    @ModifyArg(method = "renderHandsWithItems", at = @At(value = "INVOKE",
            target = "Lcom/mojang/math/Axis;rotationDegrees(F)Lorg/joml/Quaternionf;", ordinal = 1), index = 0, require = 0)
    private float luka$rigidHandYaw(float degrees) {
        return luka$lag(degrees);
    }

    private static float luka$lag(float degrees) {
        try {
            return ShakeTweaks.keepsHandLag() ? degrees : 0f;
        } catch (Throwable t) {
            dev.luka.Luka.report("Shake Tweaks hand lag", t);
            return degrees;
        }
    }
}
