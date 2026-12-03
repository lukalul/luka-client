package dev.luka.mixin.render;

import dev.luka.module.render.OverlayTweaks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * Overlay Tweaks guardian curse: strength (alpha of the face) and size. The face is placed with translate(0, -0.56, 3.5) in
 * front of the camera; a uniform scale would look the same in perspective, so the distance is divided by the size instead.
 */
@Mixin(targets = "net.minecraft.client.particle.ElderGuardianParticleGroup$ElderGuardianParticleRenderState")
public abstract class ElderGuardianStateMixin {
    @ModifyArg(method = "fromParticle", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/ARGB;colorFromFloat(FFFF)I"),
            index = 0, require = 0)
    private static float luka$curseAlpha(float alpha) {
        return OverlayTweaks.curseAlpha(alpha);
    }

    @ModifyArg(method = "fromParticle", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;translate(FFF)V"),
            index = 1, require = 0)
    private static float luka$curseY(float y) {
        return OverlayTweaks.curseDistance(y);
    }

    @ModifyArg(method = "fromParticle", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;translate(FFF)V"),
            index = 2, require = 0)
    private static float luka$curseZ(float z) {
        return OverlayTweaks.curseDistance(z);
    }
}
