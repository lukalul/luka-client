package dev.luka.mixin.render;

import dev.luka.Luka;
import dev.luka.module.render.OverlayTweaks;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.world.level.material.FogType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Overlay Tweaks, sky in cleared lava. 26.3 decided this in GameRenderer.extractCamera (the camera state's fog type); 1.21.11
 * decides it in LevelRenderer.addSkyPass, which skips the sky when the camera is in lava (or powder snow).
 */
@Mixin(LevelRenderer.class)
public abstract class SkyFluidMixin {
    @Redirect(method = "addSkyPass", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/Camera;getFluidInCamera()Lnet/minecraft/world/level/material/FogType;"), require = 0)
    private FogType luka$skyFluid(Camera camera) {
        FogType vanilla = camera.getFluidInCamera();
        try {
            return OverlayTweaks.fogType(vanilla, FogType.NONE);
        } catch (Throwable t) {
            Luka.report("Overlay Tweaks sky", t);
            return vanilla;
        }
    }
}
