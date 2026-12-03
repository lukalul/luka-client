package dev.luka.mixin.render;

import dev.luka.Luka;
import dev.luka.module.render.RenderTweaks;
import net.minecraft.client.renderer.WorldBorderRenderer;
import net.minecraft.client.renderer.state.WorldBorderRenderState;
import net.minecraft.world.level.border.BorderStatus;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Render Tweaks: world border tint and hiding per state (still, closing, widening). The border render state carries the tint
 * (RGB) and the distance fade (alpha); prepare and render skip the border at alpha 0.
 */
@Mixin(WorldBorderRenderer.class)
public abstract class WorldBorderRendererMixin {
    @Inject(method = "extract", at = @At("TAIL"), require = 0)
    private void luka$border(WorldBorder border, float partial, Vec3 camera, double distance, WorldBorderRenderState state, CallbackInfo ci) {
        try {
            if (RenderTweaks.active() == null || border == null) return;
            BorderStatus status = border.getStatus();
            Integer tint = RenderTweaks.borderTint(status);
            if (tint != null) state.tint = tint;
            double alpha = RenderTweaks.borderAlpha(status);
            if (alpha < 1) state.alpha *= alpha;
        } catch (Throwable t) {
            Luka.report("Render Tweaks border", t);
        }
    }
}
