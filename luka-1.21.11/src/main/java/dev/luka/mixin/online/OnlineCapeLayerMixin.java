package dev.luka.mixin.online;

import dev.luka.module.online.RemoteCapes;
import net.minecraft.client.renderer.entity.layers.CapeLayer;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * The game draws capes solid (Minecraft capes have no see-through pixels); a luka cape may have cut-out parts, so it is
 * drawn with the cut-out entity type instead. Minecraft capes stay as they are.
 */
@Mixin(CapeLayer.class)
public abstract class OnlineCapeLayerMixin {
    @Redirect(method = "submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/client/renderer/entity/state/AvatarRenderState;FF)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/rendertype/RenderTypes;entitySolid(Lnet/minecraft/resources/Identifier;)Lnet/minecraft/client/renderer/rendertype/RenderType;"),
            require = 0)
    private RenderType luka$capeType(Identifier texture) {
        return RemoteCapes.isLukaCape(texture) ? RenderTypes.entityCutout(texture) : RenderTypes.entitySolid(texture);
    }
}
