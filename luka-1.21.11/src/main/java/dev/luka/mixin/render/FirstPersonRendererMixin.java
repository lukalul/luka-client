package dev.luka.mixin.render;

import dev.luka.module.render.OverlayTweaks;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Overlay Tweaks "Invisible arm visibility": above 0 % the bare arm is drawn while invisible (faded by AvatarRendererMixin). */
@Mixin(ItemInHandRenderer.class)
public abstract class FirstPersonRendererMixin {
    @Redirect(method = "renderArmWithItem", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/player/AbstractClientPlayer;isInvisible()Z"), require = 0)
    private boolean luka$armInvisible(AbstractClientPlayer player) {
        boolean invisible = player.isInvisible();
        try {
            return OverlayTweaks.armSeesInvisible(invisible);
        } catch (Throwable t) {
            dev.luka.Luka.report("Overlay Tweaks invisible arm", t);
            return invisible;
        }
    }
}
