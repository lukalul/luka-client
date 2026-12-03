package dev.luka.mixin.combat;

import dev.luka.module.combat.BlockOverlayModule;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.state.LevelRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Block Overlay: after vanilla extracted the outline of the aimed-at block, luka draws its own and clears vanilla's. */
@Mixin(LevelRenderer.class)
public abstract class BlockOverlayMixin {
    @Inject(method = "extractBlockOutline", at = @At("TAIL"), require = 0)
    private void luka$blockOverlay(Camera camera, LevelRenderState state, CallbackInfo ci) {
        try {
            BlockOverlayModule.extracted(state);
        } catch (Throwable t) {
            dev.luka.Luka.report("block overlay hook", t);
        }
    }
}
