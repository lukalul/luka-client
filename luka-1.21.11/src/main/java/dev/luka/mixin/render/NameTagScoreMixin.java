package dev.luka.mixin.render;

import dev.luka.module.render.NameTagCache;
import net.minecraft.client.entity.ClientAvatarEntity;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** "Fast name tags": a player's score line (below-name objective) kept like the name tag (NameTagCache.stable, slot 1). */
@Mixin(AvatarRenderer.class)
public abstract class NameTagScoreMixin {
    @Redirect(method = "extractRenderState", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/entity/ClientAvatarEntity;belowNameDisplay()Lnet/minecraft/network/chat/Component;"),
            require = 0)
    private Component luka$stableScore(ClientAvatarEntity avatar) {
        Component fresh = avatar.belowNameDisplay();
        try {
            return NameTagCache.stable(avatar, 1, fresh);
        } catch (Throwable t) {
            dev.luka.Luka.report("name tag cache", t);
            return fresh;
        }
    }
}
