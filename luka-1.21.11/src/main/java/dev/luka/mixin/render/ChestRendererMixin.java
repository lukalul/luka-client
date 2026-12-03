package dev.luka.mixin.render;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.luka.module.render.BlockEntityBake;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.ChestRenderer;
import net.minecraft.client.renderer.blockentity.state.ChestRenderState;
import net.minecraft.client.renderer.state.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** "Baked chests": the renderer draws nothing for a shut chest that is in the terrain (an opening, open or breaking one is drawn as vanilla does) (BlockEntityBake). */
@Mixin(ChestRenderer.class)
public abstract class ChestRendererMixin {
    @Inject(method = "submit(Lnet/minecraft/client/renderer/blockentity/state/ChestRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/CameraRenderState;)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void luka$skipBaked(ChestRenderState state, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera, CallbackInfo ci) {
        if (BlockEntityBake.skipChest(state)) ci.cancel();
    }
}
