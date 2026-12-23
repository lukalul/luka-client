package dev.envoy.mixins;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dev.envoy.Envoy;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.RendererLivingEntity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;

@Mixin(RendererLivingEntity.class)
public abstract class MixinRendererLivingEntity<T extends EntityLivingBase> {
    @Shadow
    protected abstract boolean canRenderName(T entity);

    @Inject(method = "renderName(Lnet/minecraft/entity/EntityLivingBase;DDD)V", at = @At("HEAD"), cancellable = true, require = 0)
    private void envoy$replaceLivingName(T entity, double x, double y, double z, CallbackInfo callback) {
        // A server leaves its tag set when a player turns invisible and hides the name through the scoreboard team, so an
        // invisible player's tag follows the game's own name rule: hidden for enemies, still there for team mates.
        if (entity instanceof EntityPlayer && entity.isInvisible() && entity != Minecraft.getMinecraft().thePlayer && !canRenderName(entity)) return;
        if (Envoy.onRenderName(entity, x, y, z)) callback.cancel();
    }
}
