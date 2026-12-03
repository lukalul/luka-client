package dev.luka.mixin.online;

import dev.luka.module.online.RemoteCapes;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.Avatar;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Luka capes: once the player's render state is filled in, a player without a Minecraft cape gets their luka cape as
 * the skin's cape texture. The game's CapeLayer and WingsLayer (elytra without its own texture) then draw it.
 */
@Mixin(AvatarRenderer.class)
public abstract class OnlineCapeMixin {
    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/Avatar;Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;F)V",
            at = @At("TAIL"), require = 0)
    private void luka$lukaCape(Avatar entity, AvatarRenderState state, float partialTick, CallbackInfo ci) {
        RemoteCapes.apply(entity, state);
    }
}
