package dev.luka.mixin.render;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.luka.module.render.RenderTweaks;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Render Tweaks > "Entity detail distance" (2026-12-03, as in luka 1.8.9): a player or mob farther away than the setting is
 * drawn without its render layers (armour, held items, capes, elytra, heads, stuck arrows); its body stays. Default 128 =
 * no limit (every layer drawn, as vanilla).
 */
@Mixin(LivingEntityRenderer.class)
public abstract class EntityDetailMixin {
    @SuppressWarnings({"rawtypes", "unchecked"})
    @Redirect(method = "submit(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/CameraRenderState;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/entity/layers/RenderLayer;submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/client/renderer/entity/state/EntityRenderState;FF)V"),
            require = 0)
    private void luka$layer(RenderLayer layer, PoseStack poseStack, SubmitNodeCollector collector, int light, EntityRenderState state, float yRot, float xRot) {
        double max = RenderTweaks.layerDistanceSq();
        if (max >= 0 && state.distanceToCameraSq > max) return;
        layer.submit(poseStack, collector, light, state, yRot, xRot);
    }
}
