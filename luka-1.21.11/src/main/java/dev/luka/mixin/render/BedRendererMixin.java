package dev.luka.mixin.render;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.luka.module.render.BlockEntityBake;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BedRenderer;
import net.minecraft.client.renderer.blockentity.state.BedRenderState;
import net.minecraft.client.renderer.state.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** "Baked beds": the renderer draws nothing for a bed that is in the terrain (BlockEntityBake). */
@Mixin(BedRenderer.class)
public abstract class BedRendererMixin {
    @Inject(method = "submit(Lnet/minecraft/client/renderer/blockentity/state/BedRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/CameraRenderState;)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void luka$skipBaked(BedRenderState state, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera, CallbackInfo ci) {
        if (BlockEntityBake.skipBed(state)) ci.cancel();
    }
}
