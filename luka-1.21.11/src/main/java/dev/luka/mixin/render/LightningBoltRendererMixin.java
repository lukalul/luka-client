package dev.luka.mixin.render;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.luka.module.render.RenderTweaks;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.LightningBoltRenderer;
import net.minecraft.client.renderer.entity.state.LightningBoltRenderState;
import net.minecraft.client.renderer.state.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Render Tweaks: hide lightning bolts, or tint them (vanilla 0.45, 0.45, 0.5 at 0.3 alpha in every quad vertex). */
@Mixin(LightningBoltRenderer.class)
public abstract class LightningBoltRendererMixin {
    private static final String SET_COLOR = "Lcom/mojang/blaze3d/vertex/VertexConsumer;setColor(FFFF)Lcom/mojang/blaze3d/vertex/VertexConsumer;";

    @Inject(method = "submit(Lnet/minecraft/client/renderer/entity/state/LightningBoltRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/CameraRenderState;)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void luka$hideBolt(LightningBoltRenderState state, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera, CallbackInfo ci) {
        if (RenderTweaks.skipBolt()) ci.cancel();
    }

    @ModifyArg(method = "quad", at = @At(value = "INVOKE", target = SET_COLOR), index = 0, require = 0)
    private static float luka$red(float v) { return RenderTweaks.boltChannel(0, v); }

    @ModifyArg(method = "quad", at = @At(value = "INVOKE", target = SET_COLOR), index = 1, require = 0)
    private static float luka$green(float v) { return RenderTweaks.boltChannel(1, v); }

    @ModifyArg(method = "quad", at = @At(value = "INVOKE", target = SET_COLOR), index = 2, require = 0)
    private static float luka$blue(float v) { return RenderTweaks.boltChannel(2, v); }

    @ModifyArg(method = "quad", at = @At(value = "INVOKE", target = SET_COLOR), index = 3, require = 0)
    private static float luka$alpha(float v) { return RenderTweaks.boltChannel(3, v); }
}
