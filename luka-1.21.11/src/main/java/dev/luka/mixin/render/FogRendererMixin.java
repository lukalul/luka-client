package dev.luka.mixin.render;

import dev.luka.Luka;
import dev.luka.module.render.OverlayTweaks;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.fog.FogRenderer;
import net.minecraft.world.level.material.FogType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Overlay Tweaks "Clear water" / "Clear lava": the fog type both setupFog and computeFogColor ask for. With the camera in a
 * cleared liquid it answers ATMOSPHERIC, so the open-air fog environment (distance and colour) is used.
 */
@Mixin(FogRenderer.class)
public abstract class FogRendererMixin {
    @Inject(method = "getFogType", at = @At("RETURN"), cancellable = true, require = 0)
    private void luka$clearFluid(Camera camera, CallbackInfoReturnable<FogType> cir) {
        try {
            FogType vanilla = cir.getReturnValue();
            FogType wanted = OverlayTweaks.fogType(vanilla, FogType.ATMOSPHERIC);
            if (wanted != vanilla) cir.setReturnValue(wanted);
        } catch (Throwable t) {
            Luka.report("Overlay Tweaks fog", t);
        }
    }
}
