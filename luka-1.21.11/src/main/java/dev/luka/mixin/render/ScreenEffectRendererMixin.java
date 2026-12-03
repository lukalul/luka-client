package dev.luka.mixin.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.luka.module.render.OverlayTweaks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.ScreenEffectRenderer;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.util.ARGB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Overlay Tweaks: in-block texture brightness, the underwater ripple, and the on-screen flames (skip, strength, height).
 * 1.21.11 draws them with renderTex / renderWater / renderFire into buffers (26.3 submitted nodes).
 */
@Mixin(ScreenEffectRenderer.class)
public abstract class ScreenEffectRendererMixin {
    /** renderTex shades the in-block texture with ARGB.colorFromFloat(1, 0.1, 0.1, 0.1). */
    @Redirect(method = "renderTex", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/ARGB;colorFromFloat(FFFF)I"), require = 0)
    private static int luka$blockShade(float a, float r, float g, float b) {
        int vanilla = ARGB.colorFromFloat(a, r, g, b);
        try {
            return OverlayTweaks.blockShade(vanilla);
        } catch (Throwable t) {
            return vanilla;
        }
    }

    @Inject(method = "renderWater", at = @At("HEAD"), cancellable = true, require = 0)
    private static void luka$water(Minecraft mc, PoseStack pose, MultiBufferSource buffers, CallbackInfo ci) {
        if (OverlayTweaks.skipWaterTexture()) ci.cancel();
    }

    @Inject(method = "renderFire", at = @At("HEAD"), cancellable = true, require = 0)
    private static void luka$fire(PoseStack pose, MultiBufferSource buffers, TextureAtlasSprite sprite, CallbackInfo ci) {
        if (OverlayTweaks.skipFlames()) ci.cancel();
    }

    /** Every flame vertex is coloured with setColor(1, 1, 1, 0.9). */
    @Redirect(method = "renderFire", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/vertex/VertexConsumer;setColor(FFFF)Lcom/mojang/blaze3d/vertex/VertexConsumer;"), require = 0)
    private static VertexConsumer luka$flameColor(VertexConsumer out, float r, float g, float b, float a) {
        int vanilla = ARGB.colorFromFloat(a, r, g, b);
        int color;
        try {
            color = OverlayTweaks.flameColor(vanilla);
        } catch (Throwable t) {
            color = vanilla;
        }
        return out.setColor(color);
    }

    /** Both flame quads are moved into place with translate(±0.24, -0.3, 0); the y is lowered. */
    @ModifyArg(method = "renderFire", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;translate(FFF)V"),
            index = 1, require = 0)
    private static float luka$flameY(float y) {
        return OverlayTweaks.flameY(y);
    }
}
