package dev.luka.mixin.tickcull;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.luka.perf.TickCull;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.state.CameraRenderState;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Marks a living entity as drawn when LivingEntityRenderer.submit runs to its end for its render state (TickCull). A mob
 * the level renderer left out (outside the view, in a hidden section under Sodium/VulkanMod culling, beyond the entity
 * distance) or whose submit was cancelled never gets here, so it counts as not drawn.
 */
@Mixin(LivingEntityRenderer.class)
public abstract class TickCullDrawnMixin {
    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;F)V",
            at = @At("RETURN"))
    private void luka$remember(LivingEntity entity, LivingEntityRenderState state, float partialTick, CallbackInfo ci) {
        if (state instanceof TickCull.StateLink link) link.luka$setSource(entity);
    }

    @Inject(method = "submit(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/CameraRenderState;)V",
            at = @At("RETURN"))
    private void luka$drawn(LivingEntityRenderState state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera, CallbackInfo ci) {
        if (state instanceof TickCull.StateLink link) {
            LivingEntity entity = link.luka$source();
            if (entity != null) {
                link.luka$setSource(null);
                TickCull.drawn(entity);
            }
        }
    }
}
