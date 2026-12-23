package dev.envoy.mixins;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dev.envoy.Envoy;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.RendererLivingEntity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;

@Mixin(RendererLivingEntity.class)
public abstract class MixinRendererLivingEntity {

    @Inject(method = "passSpecialRender(Lnet/minecraft/entity/EntityLivingBase;DDD)V", at = @At("HEAD"), cancellable = true, require = 0)
    private void envoy$replaceLivingName(EntityLivingBase entity, double x, double y, double z, CallbackInfo callback) {
        // A server leaves its tag set when a player turns invisible: like the game's own name, it is not drawn for anyone
        // who cannot see that player (team mates who see each other while invisible keep it).
        if (entity instanceof EntityPlayer && entity != Minecraft.getMinecraft().thePlayer
            && entity.isInvisibleToPlayer(Minecraft.getMinecraft().thePlayer)) return;
        if (Envoy.onRenderName(entity, x, y, z)) callback.cancel();
    }
}
