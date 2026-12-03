package dev.luka.mixin.render;

import dev.luka.module.render.OverlayTweaks;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.Gui;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Overlay Tweaks: portal swirl and pumpkin mask strength. The pumpkin view is a camera overlay of the carved pumpkin
 * (misc/pumpkinblur) drawn by extractTextureOverlay, which also draws the powder snow frost; only the pumpkin is changed.
 */
@Mixin(Gui.class)
public abstract class HudOverlayMixin {
    @Unique
    private boolean luka$pumpkin;

    @Inject(method = "renderPortalOverlay", at = @At("HEAD"), cancellable = true, require = 0)
    private void luka$portal(GuiGraphics g, float alpha, CallbackInfo ci) {
        if (OverlayTweaks.skipPortal()) ci.cancel();
    }

    @ModifyArg(method = "renderPortalOverlay", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphics;blitSprite(Lcom/mojang/blaze3d/pipeline/RenderPipeline;Lnet/minecraft/client/renderer/texture/TextureAtlasSprite;IIIII)V"),
            index = 6, require = 0)
    private int luka$portalColor(int color) {
        return OverlayTweaks.portalColor(color);
    }

    @Inject(method = "renderTextureOverlay", at = @At("HEAD"), cancellable = true, require = 0)
    private void luka$textureOverlay(GuiGraphics g, Identifier texture, float alpha, CallbackInfo ci) {
        luka$pumpkin = texture != null && texture.getPath().contains("pumpkinblur");
        if (luka$pumpkin && OverlayTweaks.skipPumpkin()) ci.cancel();
    }

    @ModifyArg(method = "renderTextureOverlay", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphics;blit(Lcom/mojang/blaze3d/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIFFIIIII)V"),
            index = 10, require = 0)
    private int luka$pumpkinColor(int color) {
        return luka$pumpkin ? OverlayTweaks.pumpkinColor(color) : color;
    }
}
