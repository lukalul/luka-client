package dev.luka.mixin.combat;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.luka.module.combat.NametagsModule;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Nametags: hide all, and the draw range. 1.21.11: every non-player label is EntityRenderer.submitNameTag; players use
 * AvatarRenderer's own override (NametagsAvatarMixin). 26.3 had one submitNameDisplay for both.
 */
@Mixin(EntityRenderer.class)
public abstract class NametagsEntityMixin {
    @Inject(method = "submitNameTag(Lnet/minecraft/client/renderer/entity/state/EntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/CameraRenderState;)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void luka$nametagSkip(EntityRenderState state, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera, CallbackInfo ci) {
        try {
            if (NametagsModule.skip(state)) ci.cancel();
        } catch (Throwable t) {
            dev.luka.Luka.report("nametag skip", t);
        }
    }
}
