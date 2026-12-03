package dev.luka.mixin.render;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.luka.module.render.OverlayTweaks;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Overlay Tweaks: your first-person arm (renderHand, only used for the first-person hand) gets the invisible-arm alpha as
 * its tint. Vanilla already draws it with the translucent entity render type.
 */
@Mixin(AvatarRenderer.class)
public abstract class AvatarRendererMixin {
    @Redirect(method = "renderHand", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/SubmitNodeCollector;submitModelPart(Lnet/minecraft/client/model/geom/ModelPart;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/rendertype/RenderType;IILnet/minecraft/client/renderer/texture/TextureAtlasSprite;)V"),
            require = 0)
    private void luka$armTint(SubmitNodeCollector collector, ModelPart part, PoseStack pose, RenderType type, int light, int overlay, TextureAtlasSprite uv) {
        int tint;
        try {
            tint = OverlayTweaks.armTint();
        } catch (Throwable t) {
            tint = -1;
        }
        if (tint == -1) collector.submitModelPart(part, pose, type, light, overlay, uv);
        else collector.submitModelPart(part, pose, type, light, overlay, uv, false, false, tint, null, 0);
    }
}
